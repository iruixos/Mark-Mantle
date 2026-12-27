package com.iruixos.check;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import net.coreprotect.CoreProtect;
import net.coreprotect.CoreProtectAPI;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Disposable flat test world only. Mutates blocks, runs a restricted rollback
 * and restore, and shuts the test server down. See README.md for the two boots.
 */
public final class PlacementHistoryProbe extends JavaPlugin {
    private static final String ACTOR = "HistoryTester88";
    private CoreProtect core;
    private CoreProtectAPI api;
    private Method query;
    private Block target;
    private Block crystal;
    private Location origin;
    private String world;

    @Override public void onEnable() {
        String stage = System.getProperty("mam.disposable.history", "");
        if (!stage.equals("seed") && !stage.equals("restart")) {
            getLogger().warning("No disposable test stage specified. Leaving the world untouched.");
            return;
        }
        Bukkit.getScheduler().runTaskLater(this, () -> {
            try {
                core = (CoreProtect) Bukkit.getPluginManager().getPlugin("CoreProtect");
                api = core.getAPI();
                require(core.isEnabled() && api.isEnabled() && api.APIVersion() == 13, "live CoreProtect API 13");
                Plugin mam = Bukkit.getPluginManager().getPlugin("MarkAndMantle");
                require(mam != null && mam.isEnabled(), "live Mark and Mantle");
                Class<?> history = mam.getClass().getClassLoader().loadClass("com.iruixos.markandmantle.CoreProtectHistory");
                query = history.getDeclaredMethod("findPlacement", Plugin.class, String.class, int.class, int.class, int.class);
                query.setAccessible(true);
                var level = Bukkit.getWorlds().getFirst();
                world = level.getName();
                target = level.getBlockAt(24, 120, 24);
                crystal = level.getBlockAt(30, 120, 24);
                target.getChunk().addPluginChunkTicket(this);
                origin = target.getLocation();
                if (stage.equals("seed")) {
                    require(target.isEmpty() && crystal.isEmpty(), "unused test coordinates");
                    target.setType(Material.DIAMOND_BLOCK, false);
                    crystal.getRelative(0, -1, 0).setType(Material.STONE, false);
                    crystal.setType(Material.ICE_CRYSTAL, false);
                    require(api.logPlacement(ACTOR, target.getState()), "queued diamond block");
                    require(api.logPlacement(ACTOR, crystal.getState()), "queued new ice crystal");
                }
                Bukkit.getScheduler().runTaskAsynchronously(this, () -> checkHistory(stage));
            } catch (Throwable error) {
                fail(error);
            }
        }, 30);
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private void fail(Throwable error) {
        getLogger().log(Level.SEVERE, "HISTORY PROBE FAILED", error);
        Bukkit.getScheduler().runTask(this, Bukkit::shutdown);
    }

    private void checkHistory(String stage) {
        try {
            await("committed API placements", () -> recorded(target, Material.DIAMOND_BLOCK, false)
                    && recorded(crystal, Material.ICE_CRYSTAL, false));
            require(placed(world, 22, 26, 2).isPresent(), "placement at survey boundary");
            require(placed(world, 22, 26, 1).isEmpty(), "outside survey");
            require(placed(world + "_nether", 24, 24, 0).isEmpty(), "wrong world");
            require(placed(world, 30, 24, 0).isPresent(), "ice crystal history");
            require(type(target) == Material.DIAMOND_BLOCK && type(crystal) == Material.ICE_CRYSTAL, "world state");
            getLogger().info("PASS " + stage + " API 13 and Mark and Mantle placement reads, including a 26.4 ice crystal");
            if (stage.equals("seed")) {
                require(api.performRollback(3600, List.of(ACTOR), List.of(), List.of(Material.DIAMOND_BLOCK),
                        List.of(), List.of(1), 2, origin) != null, "rollback accepted");
                await("rollback", () -> type(target).isAir() && recorded(target, Material.DIAMOND_BLOCK, true));
                require(placed(world, 24, 24, 0).isPresent(), "rolled-back placement still protects survey");
                require(type(crystal) == Material.ICE_CRYSTAL, "rollback scope");
                require(api.performRestore(3600, List.of(ACTOR), List.of(), List.of(Material.DIAMOND_BLOCK),
                        List.of(), List.of(1), 2, origin) != null, "restore accepted");
                await("restore", () -> type(target) == Material.DIAMOND_BLOCK && recorded(target, Material.DIAMOND_BLOCK, false));
                getLogger().info("PASS scoped rollback, restored block, retained history and untouched neighbouring crystal");
            }
            getLogger().info("HISTORY PROBE COMPLETE " + stage);
            Bukkit.getScheduler().runTask(this, Bukkit::shutdown);
        } catch (Throwable error) {
            fail(error);
        }
    }

    private void await(String label, Callable<Boolean> check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(18);
        do {
            if (check.call()) return;
            Thread.sleep(250);
        } while (System.nanoTime() < end);
        throw new AssertionError("timeout waiting for " + label);
    }

    private Material type(Block block) throws Exception {
        return Bukkit.getScheduler().callSyncMethod(this, block::getType).get(5, TimeUnit.SECONDS);
    }

    private Optional<?> placed(String name, int x, int z, int radius) throws Exception {
        return (Optional<?>) query.invoke(null, core, name, x, z, radius);
    }

    private boolean recorded(Block block, Material material, boolean rolledBack) {
        var records = api.blockLookup(block, 3600);
        return records != null && records.stream().map(api::parseResult).anyMatch(record ->
                record.getActionId() == 1 && ACTOR.equals(record.getPlayer()) && record.getType() == material
                && record.isRolledBack() == rolledBack);
    }
}
