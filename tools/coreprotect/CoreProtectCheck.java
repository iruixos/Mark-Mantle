package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Statement;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;
import net.coreprotect.CoreProtect;
import net.coreprotect.config.Config;
import net.coreprotect.config.ConfigHandler;
import net.coreprotect.consumer.Consumer;
import net.coreprotect.database.Database;
import net.coreprotect.database.DatabaseType;
import org.bukkit.Material;
import static com.iruixos.markandmantle.FixtureServer.check;

/** Exercise the packaged plugin and the vendor's schema, connection factory and JDBC driver in a temporary world. */
public final class CoreProtectCheck {
    private static final String PREFIX = "audit42_";
    private final BoardWorld world;
    private final StructureProtection protection;

    private CoreProtectCheck(BoardWorld world) {
        this.world = world;
        protection = new StructureProtection(new MarkAndMantle());
    }

    private boolean recorded() {
        return protection.recordedPlacement(world.world, 100, -200, 3).join().isPresent();
    }

    private void history(Statement sql, DatabaseType engine) throws Exception {
        check(!recorded(), "missing world supplied a placement");
        sql.executeUpdate("INSERT INTO " + PREFIX + "world(id,world) VALUES(1,'willowmere'),(2,'other')");
        sql.executeUpdate("INSERT INTO " + PREFIX + "block(wid,action,x,y,z) VALUES" +
                "(2,1,100,72,-200),(1,0,100,72,-200),(1,1,104,72,-200),(1,1,100,72,-204)");
        check(!recorded(), "wrong world, action or columns in placement query");
        var actors = java.util.List.of("#water", "#lava", "#vine", "#amethyst", "#gravity", "#fire", "#enderman");
        for (int i = 0; i < actors.size(); i++) {
            int actor = 100 + i;
            sql.executeUpdate("INSERT INTO " + PREFIX + "user(rowid,user) VALUES(" + actor + ",'" + actors.get(i) + "')");
            sql.executeUpdate("INSERT INTO " + PREFIX + "block(user,wid,action,x,y,z) VALUES(" + actor + ",1,1,100,-40,-200)");
        }
        check(!recorded(), "environmental events vetoed a wilderness site");
        for (String actor : java.util.List.of("builder", "#custom-plugin", "#dispenser")) {
            sql.executeUpdate("INSERT INTO " + PREFIX + "user(rowid,user) VALUES(107,'" + actor + "')");
            sql.executeUpdate("INSERT INTO " + PREFIX + "block(user,wid,action,x,y,z) VALUES(107,1,1,101,72,-199)");
            check(protection.recordedPlacement(world.world, 100, -200, 3).join().orElseThrow().equals(new Point(101,72,-199)),
                    "lost placement in mixed environmental and " + actor + " history");
            sql.executeUpdate("DELETE FROM " + PREFIX + "block WHERE user=107");
            sql.executeUpdate("DELETE FROM " + PREFIX + "user WHERE rowid=107");
        }
        sql.executeUpdate("UPDATE " + PREFIX + "user SET uuid='00000000-0000-0000-0000-000000000001' WHERE rowid=100");
        check(recorded(), "UUID-bearing actor was treated as an environmental event");
        sql.executeUpdate("UPDATE " + PREFIX + "user SET uuid=NULL WHERE rowid=100");
        sql.executeUpdate("INSERT INTO " + PREFIX + "block(wid,action,x,y,z,rolled_back) VALUES(1,1,103,300,-203,1)");
        Consumer.consumer_id.put(0, new Integer[]{1,1});
        check(recorded(), "busy consumer masked committed placement at corner column");
        check(protection.region(world.world, 100, -200, 3) == null, "historical placement became a claim");
        Config.getGlobal().BLOCK_PLACE = false;
        check(recorded(), "disabling new logging hid historic rows");
        Config.getGlobal().BLOCK_PLACE = true;
        ConfigHandler.prefix = "missing_";
        check(!recorded(), "unavailable table counted as a placement");
        ConfigHandler.prefix = PREFIX;
        ConfigHandler.databaseReachable = false;
        check(!recorded() && protection.region(world.world, 100, -200, 3) == null, "database outage blocked site");
        ConfigHandler.databaseReachable = true;
        ConfigHandler.databaseType = DatabaseType.CLICKHOUSE;
        check(!recorded(), "unsupported backend supplied a placement");
        ConfigHandler.databaseType = engine;
        check(recorded(), "history did not recover after outage");
        sql.executeUpdate("DELETE FROM " + PREFIX + "block WHERE rolled_back=1");
        check(!recorded(), "placement result cached across queries");
        Consumer.consumer_id.put(0, new Integer[]{0,0});
        System.out.println("PASS " + engine + " read-only world-specific placement history with a busy queue and optional database availability");
    }

    private Path stage(Point point, long restoringSince) throws Exception {
        return stage(point, Material.STONE_BRICKS, restoringSince);
    }

    private Path stage(Point point, Material material, long restoringSince) throws Exception {
        Path file = Path.of("bounty-structures", UUID.randomUUID() + ".yml");
        Files.createDirectories(file.getParent());
        var blockData = world.data(material);
        new StructureRecord(BoardWorld.ID, point, Map.of(point,"minecraft:air"), Map.of(point,blockData.getAsString()),
                0,0,0, Set.of(),false,Map.of(),Map.of(),restoringSince).write(file);
        world.cells.put(point, world.new Cell(blockData));
        return file;
    }

    private static void awaitCleanup(Runnable cleanup, BooleanSupplier ready) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (true) {
            cleanup.run();
            if (ready.getAsBoolean()) return;
            check(System.nanoTime() < deadline, "cleanup did not reach the expected state");
            Thread.sleep(25);
        }
    }

    private void restoration(Statement sql) throws Exception {
        var clean = new Point(500, 70, 500);
        var occupied = new Point(600, 70, 600);
        Path cleanFile = stage(clean, 0);
        Path occupiedFile = stage(occupied, 0);
        var restored = new Point(700, 70, 700);
        Path alreadyUnlinked = stage(restored, System.currentTimeMillis());
        world.block(restored).setType(Material.AIR, false);
        var backlog = new java.util.ArrayList<Path>();
        for (int i = 0; i < 7; i++) backlog.add(stage(new Point(800 + 64 * i, 70, 800), 0));
        var hearth = new Point(1400, 70, 800);
        Path campfire = stage(hearth, Material.CAMPFIRE, 0);
        var food = new org.bukkit.inventory.ItemStack() {
            @Override public Material getType() { return Material.POTATO; }
            @Override public boolean isEmpty() { return false; }
        };
        world.cells.get(hearth).cooking = food;
        sql.executeUpdate("INSERT INTO " + PREFIX + "block(wid,action,x,y,z) VALUES(1,1,605,-40,605)");
        var plugin = new MarkAndMantle();
        WillowmereCheck.field("hallWork").set(plugin, HallWork.INLINE);
        plugin.getConfig().set("bounties.structures.site-pool.enabled", false);
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled", false);
        plugin.getConfig().set("bounties.structures.debug.operators", false);
        var service = new BountyStructures(plugin, new GuildData(Path.of("bounty-state.yml"), Map.of()));
        service.start();
        // The terrain is durable. A previous retirement removed the name but could not confirm its directory flush.
        check(service.isGeneratedBlock(world.block(restored)), "restoration was never indexed");
        Files.delete(alreadyUnlinked);
        var cleanup = world.repeating.getFirst();
        Consumer.consumer_id.put(0, new Integer[]{1,1});
        cleanup.run();
        check(backlog.stream().filter(Files::exists).count() >= 3, "one maintenance pass swept the structure backlog");
        awaitCleanup(cleanup, () -> Files.notExists(cleanFile) && Files.notExists(occupiedFile)
                && backlog.stream().noneMatch(Files::exists) && !service.isGeneratedBlock(world.block(restored)));
        check(world.block(clean).getType() == Material.AIR && world.block(occupied).getType() == Material.AIR,
                "recorded placement or queue delayed restoration");
        check(!service.isGeneratedBlock(world.block(restored)), "already unlinked terrain record was never retired");
        check(Files.exists(campfire) && world.cells.get(hearth).cooking == food, "restoration discarded cooking food");
        world.cells.get(hearth).cooking = null;
        awaitCleanup(cleanup, () -> Files.notExists(campfire));
        check(world.block(hearth).getType().isAir(), "empty campfire never restored");
        Consumer.consumer_id.put(0, new Integer[]{0,0});
        System.out.println("PASS owned bounty terrain restores with recorded placements nearby and undrained CoreProtect queues");
        System.out.println("PASS interrupted terrain-record retirement releases its index after the directory flush is retried");
        System.out.println("PASS structure maintenance bounds work per pass and services the entire backlog");
        System.out.println("PASS occupied bounty campfire preserves its food and restores after collection");
        var original = new StructureRecord(BoardWorld.ID, restored, Map.of(restored, "minecraft:air"),
                Map.of(restored, "minecraft:stone_bricks"), 0, 0, 0, Set.of(), false, Map.of(), Map.of(), 0);
        Path file = Path.of("journal-write-check.yml");
        original.write(file);
        byte[] before = Files.readAllBytes(file);
        var uncertain = DurableFiles.class.getDeclaredField("uncertainPublish");
        uncertain.setAccessible(true);
        uncertain.set(null, new java.io.IOException("simulated unconfirmed publication"));
        try {
            original.edited(Set.of(restored)).write(file);
            throw new AssertionError("terrain journal overwrote an uncertain publication");
        } catch (java.io.IOException expected) {
            check(java.util.Arrays.equals(before, Files.readAllBytes(file)), "changed a suspended terrain journal");
        } finally {
            uncertain.set(null, null);
        }
        System.out.println("PASS an unconfirmed publication suspends later terrain journal writes");
    }

    private static void existingHalls(Statement sql, CoreProtect provider) throws Exception {
        var registry = Path.of("roof-guild.yml");
        var profiles = new java.util.HashMap<String, Map<GuildData.Rank, java.util.List<GuildData.Contract>>>();
        for (var layout : HallLayout.values()) profiles.put(layout.defaultProfile, Map.of());
        var guild = new GuildData(registry, profiles);
        for (var hall : guild.halls.values()) {
            for (var p : hall.layout().style.standards(hall)) {
                sql.executeUpdate("INSERT INTO " + PREFIX + "block(wid,action,x,y,z) VALUES(1,1," + p.x() + "," + p.y() + "," + p.z() + ")");
            }
        }
        Consumer.consumer_id.put(0, new Integer[]{1,1});
        var loaded = new BoardWorld();
        loaded.plugins.put("CoreProtect", provider);
        new RoofUpgradeCheck(false, loaded).verifyOld();
        Consumer.consumer_id.put(0, new Integer[]{0,0});
        System.out.println("PASS six RC16 halls with history in every crest column and an active CoreProtect placement queue");
    }

    public static void main(String[] args) throws Exception {
        DatabaseType engine = DatabaseType.valueOf(args[0]);
        var world = new BoardWorld();
        var provider = new CoreProtect();
        world.plugins.put("CoreProtect", provider);
        Config.getGlobal().API_ENABLED = true;
        Config.getGlobal().BLOCK_PLACE = true;
        ConfigHandler.path = Path.of(".").toAbsolutePath() + File.separator;
        ConfigHandler.prefix = PREFIX;
        ConfigHandler.databaseType = engine;
        ConfigHandler.serverRunning = true;
        ConfigHandler.databaseReachable = true;
        Consumer.initialize();
        // Represent a quiet, live consumer and step its counters explicitly between lookup and commit.
        var consumer = Consumer.class.getDeclaredField("consumerThread");
        consumer.setAccessible(true);
        var original = consumer.get(null);
        var stop = new CountDownLatch(1);
        var idle = Thread.ofVirtual().start(() -> {
            try { stop.await(); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
        });
        consumer.set(null, idle);
        try {
            try (var schema = Database.getConnection(false, 1000)) {
                Database.createDatabaseTables(PREFIX, true, schema, engine, false);
            }
            try (var connection = Database.getConnection(false, 1000); var sql = connection.createStatement()) {
                check(connection.getMetaData().getDatabaseProductName().equalsIgnoreCase(engine.name()), "wrong active engine");
                var fixture = new CoreProtectCheck(world);
                if (args.length == 2 && args[1].equals("baseline")) {
                    var observe = StructureProtection.class.getDeclaredMethod("observeHistory", org.bukkit.World.class, int.class, int.class, int.class);
                    var observation = ((java.util.concurrent.CompletableFuture<?>) observe.invoke(fixture.protection, world.world, 100, -200, 3)).join();
                    var commit = StructureProtection.class.getDeclaredMethod("atCommit", observation.getClass());
                    check(String.valueOf(commit.invoke(fixture.protection, observation)).contains("no verified history adapter"), "baseline changed");
                    System.out.println("PASS beta.1 reproduces the DuckDB deferral on a healthy vendor connection");
                    return;
                }
                fixture.history(sql, engine);
                if (args.length == 2 && args[1].equals("history-only")) return;
                try (var notices = new RetryLogCheck.Notices(new MarkAndMantle().getLogger())) {
                    fixture.restoration(sql);
                    check(notices.messages.size() == 1 && notices.messages.getFirst().contains("campfire is in use"),
                            "unexpected restoration deferrals: " + notices.messages);
                    notices.messages.clear();
                    HallHistoryCheck.run(world, sql);
                    check(notices.messages.isEmpty(), "CoreProtect triggered maintenance deferrals: " + notices.messages);
                }
                if (Files.isRegularFile(Path.of("roof-guild.yml"))) existingHalls(sql, provider);
                var previewWorld = new BoardWorld();
                previewWorld.plugins.put("CoreProtect", provider);
                new HallPreviewCheck(previewWorld).run(sql);
            }
        } finally {
            Database.closeConnection();
            consumer.set(null, original);
            stop.countDown();
            idle.join();
        }
        String active = engine == DatabaseType.DUCKDB ? ConfigHandler.duckdb : ConfigHandler.sqlite;
        String inactive = engine == DatabaseType.DUCKDB ? ConfigHandler.sqlite : ConfigHandler.duckdb;
        check(Files.size(Path.of(active)) > 0 && Files.notExists(Path.of(inactive)), "unexpected database files");
    }
}
