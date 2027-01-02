package com.iruixos.markandmantle;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.*;
import org.bukkit.scheduler.*;

/** The production survey schedules real BukkitRunnables here. One call to tick advances the test clock. */
final class FixtureServer {
    final Map<String, Plugin> plugins = new HashMap<>();
    final Map<UUID, Player> players = new HashMap<>();
    final Map<Integer, org.bukkit.map.MapView> maps = new HashMap<>();
    final UUID worldId = UUID.randomUUID();
    final Map<Integer, Runnable> tasks = new LinkedHashMap<>();
    final Set<Integer> repeating = new HashSet<>();
    final Thread mainThread = Thread.currentThread();
    final Map<Long, CompletableFuture<Chunk>> probes = new LinkedHashMap<>();
    private final WorldBorder border = stub(WorldBorder.class, (name, args) -> switch (name) {
        case "isInside" -> true;
        default -> unexpected(name);
    });
    final World world = stub(World.class, (name, args) -> switch (name) {
        case "getUID" -> worldId;
        case "getName" -> "staging";
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        case "getWorldBorder" -> border;
        case "isChunkLoaded", "isChunkGenerated" -> false;
        case "getChunkAtAsync" -> probes.computeIfAbsent(Chunk.getChunkKey((int) args[0], (int) args[1]), k -> new CompletableFuture<>());
        default -> unexpected(name);
    });
    int tick, lastId;
    double tps = 20;

    FixtureServer() throws Exception {
        var manager = stub(PluginManager.class, (name, args) -> switch (name) {
            case "getPlugin" -> plugins.get(args[0]);
            case "registerEvents" -> null;
            default -> unexpected(name);
        });
        var scheduler = stub(BukkitScheduler.class, (name, args) -> switch (name) {
            case "runTask", "runTaskTimer" -> {
                int id = ++lastId;
                tasks.put(id, (Runnable) args[1]);
                if (name.equals("runTaskTimer")) repeating.add(id);
                yield stub(BukkitTask.class, (call, params) -> switch (call) {
                    case "getTaskId" -> id;
                    default -> unexpected(call);
                });
            }
            case "getPendingTasks", "getActiveWorkers" -> List.of();
            case "cancelTask" -> { cancel((int) args[0]); yield null; }
            default -> unexpected(name);
        });
        var server = stub(Server.class, (name, args) -> switch (name) {
            case "getPluginManager" -> manager;
            case "getScheduler" -> scheduler;
            case "getWorld" -> worldId.equals(args[0]) ? world : null;
            case "getPlayer" -> players.get(args[0]);
            case "getPlayerExact" -> players.values().stream().filter(p -> p.getName().equals(args[0])).findFirst().orElse(null);
            case "getMap" -> maps.get(args[0]);
            case "getOnlinePlayers" -> players.values();
            case "isPrimaryThread" -> Thread.currentThread() == mainThread;
            case "getCurrentTick" -> tick;
            case "getSpawnRadius" -> 0;
            case "getTPS" -> new double[]{tps, tps, tps};
            case "createBlockData" -> {
                var material = (org.bukkit.Material) args[0];
                Class<? extends org.bukkit.block.data.BlockData> type = switch (material) {
                    case CAMPFIRE -> org.bukkit.block.data.Lightable.class;
                    case LANTERN -> org.bukkit.block.data.type.Lantern.class;
                    case LADDER -> org.bukkit.block.data.Directional.class;
                    default -> org.bukkit.block.data.BlockData.class;
                };
                yield stub(type, (method, arguments) -> switch (method) {
                    case "getMaterial" -> material;
                    case "createBlockState" -> stub(org.bukkit.block.Barrel.class, (barrelMethod, unused) -> {
                        if (barrelMethod.equals("getInventory")) return null;
                        return unexpected(barrelMethod);
                    });
                    case "setLit", "setHanging", "setFacing" -> null;
                    default -> unexpected(method);
                });
            }
            case "getMinecraftVersion" -> "26.4.1";
            case "getBukkitVersion", "getVersion" -> "26.4.1-fixture";
            default -> unexpected(name);
        });
        // Bukkit.setServer logs the Paper build via a server-only service provider.
        var singleton = Bukkit.class.getDeclaredField("server");
        singleton.setAccessible(true);
        singleton.set(null, server);
    }

    private void cancel(int id) {
        tasks.remove(id);
        repeating.remove(id);
    }

    void tick() {
        tick++;
        for (int id : List.copyOf(tasks.keySet())) {
            var task = tasks.get(id);
            if (task == null) continue;
            if (!repeating.contains(id)) cancel(id);
            task.run();
        }
    }

    static Object unexpected(String method) { throw new AssertionError("Unhandled fixture API call " + method); }
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static <T> T stub(Class<T> type, BiFunction<String, Object[], Object> dispatch) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (self, m, args) -> switch (m.getName()) {
                    case "equals" -> self == args[0];
                    case "hashCode" -> System.identityHashCode(self);
                    case "toString" -> "Fixture(" + type.getSimpleName() + ")";
                    default -> dispatch.apply(m.getName(), args);
                }));
    }
}
