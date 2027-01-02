package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;

/** Optional, fail-closed adapters; no hard dependency on protection plugins. */
final class StructureProtection {
  private static final String UNREADABLE_RECORD =
      "Bounty structure record unreadable; repair the saved record first";
  private final MarkAndMantle plugin;
  private final boolean core, guard;
  private final Set<UUID> uncertainWorlds = new HashSet<>();
  private boolean unknownWorld;
  private final java.util.concurrent.Semaphore historySlots = new java.util.concurrent.Semaphore(2);

  void quarantine(UUID world) {
    if (world == null) unknownWorld = true;
    else uncertainWorlds.add(world);
  }

  boolean uncertain(UUID world) {
    return unknownWorld || uncertainWorlds.contains(world);
  }

  StructureProtection(MarkAndMantle plugin) {
    this.plugin = plugin;
    core = plugin.getConfig().getBoolean("bounties.structures.protection.coreprotect", true);
    guard = plugin.getConfig().getBoolean("bounties.structures.protection.worldguard", true);
    // Companion plugins may soft-depend on us and enable later in the same startup.
    Bukkit.getScheduler().runTask(plugin, this::logIntegrations);
  }

  private void logIntegrations() {
    plugin.getLogger().info("Structure protection integrations:");
    plugin.getLogger().info("  CoreProtect block history: " + CoreProtectHistory.status(core));
    logStatus("WorldGuard", guard);
    logStatus("LWC", true);
    logStatus(
        "Nexora", plugin.getConfig().getBoolean("bounties.structures.protection.nexora", true));
    logStatus(
        "WayBridge",
        plugin.getConfig().getBoolean("bounties.structures.protection.waybridge", true));
  }

  private void logStatus(String name, boolean enabled) {
    plugin.getLogger().info("  " + name + ": " + status(name, enabled));
  }

  private String status(String name, boolean enabled) {
    if (!enabled) return "DISABLED (configuration)";
    Plugin other = Bukkit.getPluginManager().getPlugin(name);
    if (other == null) return "NOT INSTALLED (material checks active)";
    if (!other.isEnabled()) return "UNAVAILABLE (plugin disabled; fails closed)";
    try {
      switch (name) {
        case "Nexora", "WayBridge" -> {
          String method = name.equals("Nexora") ? "hasRegisteredGates" : "hasProtectedBlocks";
          if (other
                  .getClass()
                  .getMethod(method, World.class, org.bukkit.util.BoundingBox.class)
                  .getReturnType()
              != boolean.class) return "UNAVAILABLE (incompatible API; fails closed)";
        }
        case "LWC" -> {
          if (!LwcProtection.ready(other))
            return "UNAVAILABLE (lock records unavailable; fails closed)";
        }
        case "WorldGuard" -> {
          var loader = other.getClass().getClassLoader();
          loader.loadClass("com.sk89q.worldguard.WorldGuard").getMethod("getInstance");
          loader
              .loadClass("com.sk89q.worldedit.bukkit.BukkitAdapter")
              .getMethod("adapt", World.class);
        }
      }
      return "ACTIVE (v" + other.getPluginMeta().getVersion() + "; API detected)";
    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
      return "UNAVAILABLE (API missing or incompatible; fails closed)";
    }
  }

  String region(World world, int x, int z, int radius) {
    var box =
        new org.bukkit.util.BoundingBox(
            x - radius,
            world.getMinHeight(),
            z - radius,
            x + radius + 1,
            world.getMaxHeight(),
            z + radius + 1);
    if (!automaticSite(plugin.getServer(), world, box)) return "Server border or protected spawn";
    return registeredRegion(world, box);
  }

  // Bounty terrain and reward chests are placed without an administrator selecting each block.
  // Test the complete footprint, including a spawn square wholly enclosed by a larger survey.
  static boolean automaticSite(org.bukkit.Server server, World world, BoundingBox box) {
    var border = world.getWorldBorder();
    if (!border.isInside(new org.bukkit.Location(world, box.getMinX(), 0, box.getMinZ()))
        || !border.isInside(new org.bukkit.Location(world, Math.ceil(box.getMaxX()) - 1, 0,
            Math.ceil(box.getMaxZ()) - 1))) return false;
    int radius = server.getSpawnRadius();
    if (radius <= 0 || server.getRespawnWorld() != world) return true;
    var spawn = world.getSpawnLocation();
    return box.getMaxX() <= (long) spawn.getBlockX() - radius
        || box.getMaxZ() <= (long) spawn.getBlockZ() - radius
        || box.getMinX() > (long) spawn.getBlockX() + radius
        || box.getMinZ() > (long) spawn.getBlockZ() + radius
        || server.getOperators().isEmpty();
  }

  /** Current claims, locks and registered infrastructure also apply to operator-placed halls. */
  String registeredRegion(World world, BoundingBox box) {
    if (uncertain(world.getUID())) return UNREADABLE_RECORD;
    if (deathChest(world, box)) return "VanillaPlusSuite death chest inside edit area";
    String portal = registered("Nexora", "hasRegisteredGates", world, box);
    if (portal != null) return portal;
    String warp = registered("WayBridge", "hasProtectedBlocks", world, box);
    if (warp != null) return warp;
    String lock = LwcProtection.region(world, box);
    if (lock != null) return lock;
    Plugin wg = Bukkit.getPluginManager().getPlugin("WorldGuard");
    if (!guard || wg == null) return null;
    if (!wg.isEnabled()) return "WorldGuard installed but unavailable";
    try {
      ClassLoader cl = wg.getClass().getClassLoader();
      Class<?> wgClass = cl.loadClass("com.sk89q.worldguard.WorldGuard");
      Object instance = wgClass.getMethod("getInstance").invoke(null);
      Object platform = wgClass.getMethod("getPlatform").invoke(instance);
      Object container =
          cl.loadClass("com.sk89q.worldguard.internal.platform.WorldGuardPlatform")
              .getMethod("getRegionContainer")
              .invoke(platform);
      Class<?> adapter = cl.loadClass("com.sk89q.worldedit.bukkit.BukkitAdapter");
      Object adapted = adapter.getMethod("adapt", World.class).invoke(null, world);
      Object manager =
          cl.loadClass("com.sk89q.worldguard.protection.regions.RegionContainer")
              .getMethod("get", cl.loadClass("com.sk89q.worldedit.world.World"))
              .invoke(container, adapted);
      if (manager == null) return "WorldGuard region manager unavailable";
      Class<?> vec = cl.loadClass("com.sk89q.worldedit.math.BlockVector3");
      var at = vec.getMethod("at", int.class, int.class, int.class);
      Object min =
          at.invoke(
              null, box.getMin().getBlockX(), box.getMin().getBlockY(), box.getMin().getBlockZ());
      Object max =
          at.invoke(
              null,
              (int) Math.ceil(box.getMaxX()) - 1,
              (int) Math.ceil(box.getMaxY()) - 1,
              (int) Math.ceil(box.getMaxZ()) - 1);
      Object regionBox =
          cl.loadClass("com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion")
              .getConstructor(String.class, vec, vec)
              .newInstance("mam-survey", min, max);
      Object regions =
          manager
              .getClass()
              .getMethod(
                  "getApplicableRegions",
                  cl.loadClass("com.sk89q.worldguard.protection.regions.ProtectedRegion"))
              .invoke(manager, regionBox);
      for (Object region : (Iterable<?>) regions) {
        String id = (String) region.getClass().getMethod("getId").invoke(region);
        if (!"__global__".equals(id)) return "WorldGuard protected region: " + id;
      }
      // The spatial iterator omits __global__. The result set still evaluates its members,
      // owners, passthrough, flag groups and inherited defaults for an unaffiliated actor.
      Object association =
          cl.loadClass("com.sk89q.worldguard.domains.Association").getField("NON_MEMBER").get(null);
      Object actor =
          cl.loadClass("com.sk89q.worldguard.protection.association.Associables")
              .getMethod("constant", association.getClass())
              .invoke(null, association);
      Class<?> flags = cl.loadClass("com.sk89q.worldguard.protection.flags.Flags");
      Class<?> flag = cl.loadClass("com.sk89q.worldguard.protection.flags.Flag");
      var query =
          cl.loadClass("com.sk89q.worldguard.protection.ApplicableRegionSet")
              .getMethod(
                  "queryValue",
                  cl.loadClass("com.sk89q.worldguard.protection.association.RegionAssociable"),
                  flag);
      Object build = query.invoke(regions, actor, flags.getField("BUILD").get(null));
      for (String operation : new String[] {"BLOCK_PLACE", "BLOCK_BREAK"}) {
        Object action = query.invoke(regions, actor, flags.getField(operation).get(null));
        if ("DENY".equals(String.valueOf(action))
            || (action == null && !"ALLOW".equals(String.valueOf(build))))
          return "WorldGuard global construction restriction";
      }
      return null;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
      return "WorldGuard protection query failed: " + failure.getClass().getSimpleName();
    }
  }

  // Older suite builds have no death chest module. Resolve again if the provider is replaced on
  // reload.
  private Plugin graveProvider;
  private java.lang.reflect.Method graveQuery;

  boolean deathChest(World world, BoundingBox box) {
    Plugin suite = Bukkit.getPluginManager().getPlugin("VanillaPlusSuite");
    if (suite == null) return false;
    try {
      if (graveProvider != suite) {
        graveProvider = suite;
        graveQuery = null;
        try {
          graveQuery =
              suite.getClass().getMethod("hasProtectedDeathChests", World.class, BoundingBox.class);
        } catch (NoSuchMethodException olderSuite) {
          return false;
        }
      }
      return graveQuery != null
          && (!suite.isEnabled() || !Boolean.FALSE.equals(graveQuery.invoke(suite, world, box)));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
      return true;
    }
  }

  boolean canTrade(Player player, org.bukkit.entity.Entity trader) {
    Plugin wg = Bukkit.getPluginManager().getPlugin("WorldGuard");
    if (!guard || wg == null) return true;
    if (!wg.isEnabled()) return false;
    try {
      Object query = wg.getClass().getMethod("createProtectionQuery").invoke(wg);
      return Boolean.TRUE.equals(query.getClass()
          .getMethod("testEntityInteract", Object.class, org.bukkit.entity.Entity.class)
          .invoke(query, player, trader));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
      return false;
    }
  }

  String boardAccess(Player player, Block board) {
    Plugin wg = Bukkit.getPluginManager().getPlugin("WorldGuard");
    if (!guard || wg == null) return null;
    if (!wg.isEnabled()) return "WorldGuard installed but unavailable";
    try {
      // Delegate to WorldGuard's block-specific use handler, including bypass and per-world
      // settings.
      Object query = wg.getClass().getMethod("createProtectionQuery").invoke(wg);
      return Boolean.TRUE.equals(
              query
                  .getClass()
                  .getMethod("testBlockInteract", Object.class, Block.class)
                  .invoke(query, player, board))
          ? null
          : "WorldGuard denies access to this board";
    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
      return "WorldGuard board access unavailable";
    }
  }

  private String registered(
      String name, String method, World world, org.bukkit.util.BoundingBox box) {
    if (!plugin
        .getConfig()
        .getBoolean(
            "bounties.structures.protection." + name.toLowerCase(java.util.Locale.ROOT), true))
      return null;
    Plugin other = Bukkit.getPluginManager().getPlugin(name);
    if (other == null) return null;
    if (!other.isEnabled()) return name + " installed but unavailable";
    try {
      return (boolean)
              other
                  .getClass()
                  .getMethod(method, World.class, org.bukkit.util.BoundingBox.class)
                  .invoke(other, world, box)
          ? registeredInfrastructure(name)
          : null;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
      return name + " protection API unavailable; update companion plugin";
    }
  }

  private static String registeredInfrastructure(String name) {
    return name + " registered infrastructure inside safety area";
  }

  /**
   * Enrich an emitted notice using physical signs in loaded chunks and WayBridge's exact
   * registration lookup.
   */
  String describeHallDenial(World world, BoundingBox footprint, String reason) {
    if (!reason.equals(registeredInfrastructure("WayBridge"))) return reason;
    var matches = new ArrayList<Point>();
    Plugin bridge = Bukkit.getPluginManager().getPlugin("WayBridge");
    if (bridge != null && bridge.isEnabled()) {
      try {
        var registeredSign = bridge.getClass().getMethod("isRegisteredSign", Block.class);
        var area =
            footprint.clone().expand(1); // WayBridge includes a one-block margin on every side.
        var min = area.getMin();
        int lastChunkX = ((int) Math.ceil(area.getMaxX()) - 1) >> 4;
        int lastChunkZ = ((int) Math.ceil(area.getMaxZ()) - 1) >> 4;
        for (int x = min.getBlockX() >> 4; x <= lastChunkX; x++) {
          for (int z = min.getBlockZ() >> 4; z <= lastChunkZ; z++) {
            if (!world.isChunkLoaded(x, z)) continue;
            var tiles =
                world
                    .getChunkAt(x, z)
                    .getTileEntities(b -> area.contains(b.getX(), b.getY(), b.getZ()), false);
            for (var tile : tiles) {
              if (!(tile instanceof Sign)) continue;
              Block sign = tile.getBlock();
              if (Boolean.TRUE.equals(registeredSign.invoke(bridge, sign)))
                matches.add(new Point(sign.getX(), sign.getY(), sign.getZ()));
            }
          }
        }
      } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
        // The area denial still applies if an exact sign cannot be identified.
      }
    }
    if (matches.isEmpty()) return reason + " | exact sign location unavailable";
    matches.sort(
        Comparator.comparingInt(Point::x).thenComparingInt(Point::y).thenComparingInt(Point::z));
    return reason
        + " | registered signs found at "
        + matches.stream()
            .map(p -> HallSiteChecks.coordinates(p.x(), p.y(), p.z()))
            .collect(Collectors.joining(", "));
  }

  /**
   * Optional evidence for a new wilderness site. The survey can finish even if the read is still
   * running.
   */
  CompletableFuture<java.util.Optional<Point>> recordedPlacement(
      World world, int x, int z, int radius) {
    Plugin cp = core ? Bukkit.getPluginManager().getPlugin("CoreProtect") : null;
    if (cp == null || !cp.isEnabled() || !historySlots.tryAcquire())
      return CompletableFuture.completedFuture(java.util.Optional.empty());
    String name = world.getName();
    return CompletableFuture.supplyAsync(
        () -> {
          try {
            return CoreProtectHistory.findPlacement(cp, name, x, z, radius);
          } finally {
            historySlots.release();
          }
        });
  }
}
