package com.iruixos.markandmantle;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Chest;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;

/** LWC Paper 2.5.0. Coordinate lookup must work even when the protected block is now air. */
final class LwcProtection {
    private LwcProtection() {}
    private static final String UNAVAILABLE = "LWC lock records unavailable";
    private static final String LOCKED = "LWC lock inside the edit footprint";

    private record Cell(int x, int y, int z) {}
    private static final class Locks {
        final Map<String,Map<Long,List<Cell>>> worlds = new HashMap<>();
        void add(String world, int x, int y, int z) {
            worlds.computeIfAbsent(world,k -> new HashMap<>()).computeIfAbsent(Chunk.getChunkKey(x>>4,z>>4),
                    k -> new ArrayList<>()).add(new Cell(x,y,z));
        }
        boolean overlaps(String world, BoundingBox box) {
            var chunks = worlds.get(world);
            if (chunks == null) return false;
            int firstX = box.getMin().getBlockX() >> 4, firstZ = box.getMin().getBlockZ() >> 4;
            int lastX = (int)Math.floor(Math.nextDown(box.getMaxX())) >> 4;
            int lastZ = (int)Math.floor(Math.nextDown(box.getMaxZ())) >> 4;
            for (int cx = firstX; cx <= lastX; cx++) for (int cz = firstZ; cz <= lastZ; cz++) {
                for (Cell cell : chunks.getOrDefault(Chunk.getChunkKey(cx,cz),List.of())) {
                    if (cell.x < box.getMaxX() && cell.x+1 > box.getMinX() && cell.y < box.getMaxY()
                            && cell.y+1 > box.getMinY() && cell.z < box.getMaxZ() && cell.z+1 > box.getMinZ()) return true;
                }
            }
            return false;
        }
    }

    // In 2.5.0 registration, relocation, precache and removal publish to ProtectionCache. Never
    // keep a negative result through a change of cache generation, DB connection or plugin instance.
    private record Revision(Object db, Object connection, Object cache, long writes, int removals, int size, boolean complete) {}
    private static Revision indexed;
    private static Locks cached;
    private static CompletableFuture<Locks> stored;
    private static long retryAt;

    private static Object api(Plugin plugin) throws ReflectiveOperationException {
        if (!plugin.isEnabled() || !"2.5.0".equals(plugin.getPluginMeta().getVersion()))
            throw new IllegalStateException(UNAVAILABLE);
        Object lwc = plugin.getClass().getMethod("getLWC").invoke(plugin);
        if (lwc == null || !lwc.getClass().getField("ENABLED").getBoolean(null)) throw new IllegalStateException(UNAVAILABLE);
        return lwc;
    }

    static boolean ready(Plugin plugin) throws ReflectiveOperationException {
        Object db = database(api(plugin));
        return Boolean.TRUE.equals(db.getClass().getMethod("isConnectionUsable").invoke(db));
    }

    private static Object database(Object lwc) throws ReflectiveOperationException {
        return lwc.getClass().getMethod("getPhysicalDatabase").invoke(lwc);
    }

    static String region(World world, BoundingBox box) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("LWC");
        if (plugin == null) return null;
        try {
            Object lwc = api(plugin);
            return locks(lwc).overlaps(world.getName(),box) ? LOCKED : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return UNAVAILABLE;
        }
    }

    private static Locks locks(Object lwc) throws ReflectiveOperationException {
        Object db = database(lwc);
        if (!Boolean.TRUE.equals(db.getClass().getMethod("isConnectionUsable").invoke(db))) throw new IllegalStateException();
        Object cache = lwc.getClass().getMethod("getProtectionCache").invoke(lwc);
        Object counter = cache.getClass().getMethod("getMethodCounter").invoke(cache);
        var references = (Map<?,?>)cache.getClass().getMethod("getReferences").invoke(cache);
        var revision = new Revision(db,db.getClass().getMethod("getConnection").invoke(db),cache,
                (long)references.getClass().getMethod("getWrites").invoke(references),
                (int)counter.getClass().getMethod("get",String.class).invoke(counter,"removeProtection"),
                references.size(), (boolean)db.getClass().getMethod("hasAllProtectionsCached").invoke(db));
        if (!revision.equals(indexed)) {
            // Keep at most one SQL reader, even when other plugins churn the cache during the read.
            if (stored != null && !stored.isDone() && !revision.complete()) throw new IllegalStateException();
            cached = null;
            indexed = revision;
            if (stored != null && stored.isDone()) stored = null;
            retryAt = 0;
        }
        if (cached == null) {
            Locks current = new Locks();
            if (!revision.complete()) {
                if (stored == null) {
                    if (retryAt != 0 && System.nanoTime() - retryAt < 0) throw new IllegalStateException();
                    stored = loadStored(db);
                }
                if (!stored.isDone()) throw new IllegalStateException();
                try { current = stored.join(); }
                catch (RuntimeException failure) {
                    retryAt = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
                    throw failure;
                } finally { stored = null; }
            }
            // Include newly registered/moved in-memory protections before LWC's save thread flushes them.
            Class<?> protection = lwc.getClass().getClassLoader().loadClass("com.griefcraft.model.Protection");
            Method world = protection.getMethod("getWorld"), x = protection.getMethod("getX");
            Method y = protection.getMethod("getY"), z = protection.getMethod("getZ");
            for (Object lock : references.keySet()) {
                current.add((String)world.invoke(lock),(int)x.invoke(lock),(int)y.invoke(lock),(int)z.invoke(lock));
            }
            cached = current;
        }
        return cached;
    }

    private static CompletableFuture<Locks> loadStored(Object db) throws ReflectiveOperationException {
        String prefix = (String)db.getClass().getMethod("getPrefix").invoke(db);
        if (prefix == null || !prefix.matches("[A-Za-z0-9_]*")) throw new IllegalStateException();
        Object type = db.getClass().getMethod("getType").invoke(db);
        if ("SQLite".equals(String.valueOf(type))) {
            String path = (String)db.getClass().getMethod("getDatabasePath").invoke(db);
            String url = "jdbc:sqlite:" + Path.of(path).toAbsolutePath().toUri().toASCIIString() + "?mode=ro";
            return CompletableFuture.supplyAsync(() -> {
                try (var connection = DriverManager.getConnection(url)) { return rows(connection,prefix); }
                catch (SQLException failure) { throw new IllegalStateException(UNAVAILABLE,failure); }
            });
        }
        if (!"MySQL".equals(String.valueOf(type))) throw new IllegalStateException();
        // A separate PhysDB owns this read connection. LWC supplies its own driver and credentials.
        Object reader = db.getClass().getConstructor(type.getClass()).newInstance(type);
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (!Boolean.TRUE.equals(reader.getClass().getMethod("connect").invoke(reader))) throw new IllegalStateException();
                try {
                    Connection connection = (Connection)reader.getClass().getMethod("getConnection").invoke(reader);
                    return rows(connection,prefix);
                } finally { reader.getClass().getMethod("dispose").invoke(reader); }
            } catch (ReflectiveOperationException | SQLException failure) {
                throw new IllegalStateException(UNAVAILABLE,failure);
            }
        });
    }

    private static Locks rows(Connection connection, String prefix) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            var locks = new Locks();
            try (var rows = statement.executeQuery("SELECT world,x,y,z FROM " + prefix + "protections")) {
                while (rows.next()) locks.add(rows.getString(1),rows.getInt(2),rows.getInt(3),rows.getInt(4));
            }
            return locks;
        }
    }

    static String access(Player player, Block block, boolean withdraw) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("LWC");
        if (plugin == null) return null;
        try {
            Object lwc = api(plugin);
            Locks current = locks(lwc);
            Object cache = lwc.getClass().getMethod("getProtectionCache").invoke(lwc);
            String denial = checkBlock(lwc,cache,current,player,block,withdraw);
            if (denial != null) return denial;
            if (block.getBlockData() instanceof Chest chest && chest.getType() != Chest.Type.SINGLE) {
                Class<?> matcher = lwc.getClass().getClassLoader().loadClass("com.griefcraft.util.matchers.DoubleChestMatcher");
                BlockFace face = (BlockFace)matcher.getMethod("getNeighboringChestBlockFace",Chest.class).invoke(null,chest);
                return checkBlock(lwc,cache,current,player,block.getRelative(face),withdraw);
            }
            return null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return UNAVAILABLE;
        }
    }

    private static String checkBlock(Object lwc, Object cache, Locks current, Player player, Block block, boolean withdraw)
            throws ReflectiveOperationException {
        Object lock = cache.getClass().getMethod("getProtection",Block.class).invoke(cache,block);
        if (lock == null) {
            // The normal LWC interaction loads a lock's ACL. An uncached on-disk lock or failed
            // vendor lookup cannot authorize an inventory transfer or an outstanding board offer.
            return current.overlaps(block.getWorld().getName(),BoundingBox.of(block)) ? UNAVAILABLE : null;
        }
        var loader = lwc.getClass().getClassLoader();
        Class<?> protection = loader.loadClass("com.griefcraft.model.Protection");
        if (!Boolean.TRUE.equals(lwc.getClass().getMethod("canAccessProtection",Player.class,protection)
                .invoke(lwc,player,lock))) return "LWC denies access to this fixture";
        if (!withdraw) return null;
        String type = ((Enum<?>)protection.getMethod("getType").invoke(lock)).name();
        if (!type.equals("DONATION") && !type.equals("DISPLAY")) return null;
        if (Boolean.TRUE.equals(lwc.getClass().getMethod("canAdminProtection",Player.class,protection).invoke(lwc,player,lock))
                || Boolean.TRUE.equals(lwc.getClass().getMethod("isMod",Player.class).invoke(lwc,player))) return null;
        var kind = loader.loadClass("com.griefcraft.model.Permission$Type");
        var access = protection.getMethod("getAccess",String.class,kind);
        Object individual = kind.getField("PLAYER").get(null), group = kind.getField("GROUP").get(null);
        if (hasPlayerAccess(access,lock,player.getUniqueId().toString(),individual)
                || hasPlayerAccess(access,lock,player.getName(),individual)) return null;
        Object permissions = lwc.getClass().getMethod("getPermissions").invoke(lwc);
        if (permissions != null) {
            var groups = loader.loadClass("com.griefcraft.integration.IPermissions").getMethod("getGroups",Player.class);
            for (Object name : (Iterable<?>)groups.invoke(permissions,player))
                if (hasPlayerAccess(access,lock,(String)name,group)) return null;
        }
        return "LWC denies item withdrawal";
    }

    private static boolean hasPlayerAccess(Method access, Object lock, String name, Object kind)
            throws ReflectiveOperationException {
        return ((Enum<?>)access.invoke(lock,name,kind)).name().equals("PLAYER");
    }
}
