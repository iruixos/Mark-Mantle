package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Contributions;
import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Hunt;
import com.iruixos.markandmantle.GuildData.MemberSpec;
import com.iruixos.markandmantle.GuildData.MemberState;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.EvokerFangs;
import org.bukkit.entity.Frostbite;
import org.bukkit.entity.IceBall;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PiglinBrute;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Raider;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntitySpellCastEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

final class Encounters implements Listener {
  private static final NamespacedKey SPAWN_BONUS = NamespacedKey.minecraft("random_spawn_bonus");
  private static final int OWNER_RANGE = 80;
  private static final int APPROACH_RANGE = 70;
  private static final int PACK_SPAWN_BATCH = 4;
  // The S watchtower has a single exit at (0, 3). Keep the approach to it clear.
  private static final int[][] TOWER_POSTS = {
    {-4, 4}, {4, -4}, {4, 4}, {-4, -4}, {0, -4}, {-4, 0}, {4, 0}
  };
  private static final int FROSTBITE_FREEZE_TICKS = 60; // Same duration as a native melee hit.
  private static final Title.Times SLAIN_TIMES =
      Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(2), Duration.ofMillis(500));
  private final MarkAndMantle plugin;
  private final GuildData data;
  private final BountyLoot equipmentLoot;
  private final LootCaches lootCaches;
  private final int aggroRange;
  private final int tetherRange;
  private final NamespacedKey ownerKey;
  private final NamespacedKey huntKey;
  private final NamespacedKey helperKey;
  private final NamespacedKey contributorsKey = MarkAndMantle.guildKey("loot-contributors");
  private final Map<UUID, BossBar> bars = new HashMap<>();
  private final Map<UUID, Long> completionUntil = new HashMap<>();
  private final Map<UUID, Runnable> pendingDeaths = new HashMap<>();
  private final Map<UUID, Integer> settlingHunts = new HashMap<>();
  private final Map<UUID, Long> nextStrikes = new HashMap<>();
  private final Map<UUID, Integer> nextAbilityMember = new HashMap<>();
  private final Map<UUID, List<UUID>> helpers = new HashMap<>();

  Encounters(
      MarkAndMantle plugin,
      GuildData data,
      int aggroRange,
      BountyLoot equipmentLoot,
      LootCaches lootCaches) {
    this.plugin = plugin;
    this.data = data;
    this.equipmentLoot = equipmentLoot;
    this.lootCaches = lootCaches;
    this.aggroRange = aggroRange;
    this.tetherRange = Math.max(36, aggroRange * 2);
    ownerKey = MarkAndMantle.guildKey("owner");
    huntKey = MarkAndMantle.guildKey("hunt");
    helperKey = MarkAndMantle.guildKey("reinforcement");
  }

  void tick() {
    // A party can continue with just a guest online. Include its leader once and skip
    // abandoned sessions without looking up every offline player on every update.
    Set<UUID> owners = new java.util.LinkedHashSet<>();
    for (Player player : Bukkit.getOnlinePlayers()) {
      Hunt hunt = data.huntFor(player.getUniqueId());
      if (hunt == null || hunt.complete() || player.isDead()) {
        if (hunt != null
            && hunt.complete()
            && !player.isDead()
            && System.nanoTime() < completionUntil.getOrDefault(player.getUniqueId(), 0L)) continue;
        hideBar(player);
      } else {
        owners.add(data.leaderOf(player.getUniqueId()));
      }
    }
    for (UUID owner : owners) {
      Hunt hunt = data.hunts.get(owner);
      if (hunt == null || hunt.complete() || settling(hunt)) continue;
      try {
        driveHunt(owner, hunt);
      } catch (RuntimeException failure) {
        plugin
            .getLogger()
            .log(java.util.logging.Level.SEVERE, "Could not update hunt " + hunt.id(), failure);
      }
    }
  }

  private void driveHunt(UUID owner, Hunt hunt) {
    Hall hall = data.halls.get(hunt.hall());
    var roster = data.roster(owner);
    if (roster.size() == 1) {
      Player solo = Bukkit.getPlayer(owner);
      if (solo == null) return;
      if (canDrive(solo, hall)) tickHunt(solo, hunt);
      else hideBar(solo);
      return;
    }
    var online = roster.stream().map(Bukkit::getPlayer).filter(java.util.Objects::nonNull).toList();
    if (online.isEmpty()) return;
    var locations =
        hunt.entities().stream()
            .map(Encounters::resolve)
            .filter(java.util.Objects::nonNull)
            .map(Entity::getLocation)
            .toList();
    Player player =
        online.stream()
            .filter(p -> canDrive(p, hall))
            .min(java.util.Comparator.comparingDouble(p -> driverDistance(p, hunt, locations)))
            .orElse(null);
    if (player == null) {
      online.forEach(this::hideBar);
      return;
    }
    tickHunt(player, hunt);
    for (Player member : online) {
      if (member.equals(player)) continue;
      BossBar source = bars.get(player.getUniqueId());
      if (source == null
          || !eligible(member, player.getWorld())
          || driverDistance(member, hunt, locations) > 48 * 48) {
        hideBar(member);
        continue;
      }
      BossBar bar =
          bars.computeIfAbsent(
              member.getUniqueId(),
              ignored -> {
                BossBar created =
                    BossBar.bossBar(
                        source.name(), source.progress(), source.color(), source.overlay());
                member.showBossBar(created);
                return created;
              });
      bar.name(source.name());
      bar.progress(source.progress());
      bar.color(source.color());
    }
  }

  private static boolean canDrive(Player player, Hall hall) {
    return hall != null
        && !player.isDead()
        && player.hasPermission(MarkAndMantle.USE_PERMISSION)
        && player.getWorld().getUID().equals(hall.world());
  }

  private double driverDistance(Player player, Hunt hunt, List<Location> locations) {
    double nearest = Double.POSITIVE_INFINITY;
    Location observer = player.getLocation();
    for (Location location : locations)
      if (location.getWorld().equals(observer.getWorld()))
        nearest = Math.min(nearest, observer.distanceSquared(location));
    if (Double.isFinite(nearest)) return nearest;
    Point point = hunt.site() == null ? new Point(hunt.x(), 0, hunt.z()) : hunt.site();
    double x = player.getX() - point.x(), z = player.getZ() - point.z();
    return x * x + z * z;
  }

  private void tickHunt(Player player, Hunt hunt) {
    World world = player.getWorld();
    if (hunt.contract().pack()) {
      tickPack(player, hunt);
      return;
    }
    if (pendingDeaths.containsKey(hunt.target())) return;
    Mob mob = hunt.target() == null ? null : resolve(hunt.target());
    if (mob != null && mob.getWorld().equals(world)) {
      applyAggroRange(mob);
      repairWolfStats(mob, hunt.contract().combat(), hunt.rank());
      tether(mob, world, hunt.site());
      if (mob.getWorld().equals(world)) alertDefender(mob, hunt);
      if (!mob.isValid() || data.huntFor(player.getUniqueId()) != hunt) return;
      if (mob.getWorld().equals(world) && player.getWorld().equals(world))
        updateFight(player, hunt, mob);
      else hideBar(player);
      return;
    }
    hideBar(player);
    if (world.getDifficulty() == Difficulty.PEACEFUL || plugin.bountyStructures().pending(hunt))
      return;
    Point last = hunt.lastPosition();
    if (mob == null && hunt.target() != null && last != null && !entitiesLoaded(world, last))
      return;
    Point place = hunt.site();
    if (place == null) {
      if (!near(player.getLocation(), new Point(hunt.x(), 0, hunt.z()), hunt.radius())) return;
      place = plugin.bountyStructures().spawn(hunt);
      if (place == null) place = findSite(player, hunt);
    }
    if (place == null || !near(player.getLocation(), place, APPROACH_RANGE)) return;
    Point spot = nearbySite(world, place);
    if (spot == null
        && world.isChunkLoaded(place.x() >> 4, place.z() >> 4)
        && plugin.bountyStructures().spawn(hunt) == null) spot = findSite(player, hunt);
    if (spot == null) return;
    if (hunt.site() != null
        && hunt.lastPosition() == null
        && plugin.bountyStructures().spawn(hunt) == null
        && !discoveryRange(player, hunt, spot)) return;
    spawn(player, hunt, spot, mob);
  }

  private static boolean entitiesLoaded(World world, Point point) {
    int x = point.x() >> 4, z = point.z() >> 4;
    return world.isChunkLoaded(x, z) && world.getChunkAt(x, z).isEntitiesLoaded();
  }

  static Point nearbySite(World world, Point anchor) {
    // Search nearest columns first, including adjacent loaded chunks at a boundary.
    for (int radius = 0; radius <= 4; radius++) {
      for (int dx = -radius; dx <= radius; dx++)
        for (int dz = -radius; dz <= radius; dz++) {
          if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
          int x = anchor.x() + dx, z = anchor.z() + dz;
          if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
          if (safeAt(world, x, anchor.y(), z)) return new Point(x, anchor.y(), z);
          Point point = surface(world, x, z);
          if (point != null && Math.abs(point.y() - anchor.y()) <= 8) return point;
        }
    }
    return null;
  }

  private void tether(Mob mob, World world, Point anchor) {
    if (anchor == null || near(mob.getLocation(), anchor, tetherRange)) return;
    Point home = nearbySite(world, anchor);
    if (home != null && mob.teleport(pointLocation(world, home))) mob.setTarget(null);
  }

  private void tickPack(Player player, Hunt hunt) {
    World world = player.getWorld();
    if (world.getDifficulty() == Difficulty.PEACEFUL || plugin.bountyStructures().pending(hunt)) {
      hideBar(player);
      return;
    }
    Point anchor = hunt.site();
    if (anchor == null) {
      if (!near(player.getLocation(), new Point(hunt.x(), 0, hunt.z()), hunt.radius())) return;
      anchor = plugin.bountyStructures().spawn(hunt);
      if (anchor == null) anchor = findSite(player, hunt);
      if (anchor == null || !near(player.getLocation(), anchor, APPROACH_RANGE)) return;
    }
    var specs = hunt.contract().members();
    Map<Integer, Mob> existing = new HashMap<>();
    Map<Integer, Mob> attackers = new HashMap<>();
    for (int i = 0; i < specs.size(); i++) {
      MemberState state = hunt.members().get(i);
      if (state.defeated() || state.entity() == null) continue;
      Mob mob = resolve(state.entity());
      if (mob == null) continue;
      existing.put(i, mob);
      if (!mob.getWorld().equals(world)) continue;
      tether(mob, world, anchor);
      if (!mob.getWorld().equals(world) || !player.getWorld().equals(world)) continue;
      CombatLoadout combat = specs.get(i).combat();
      applyAggroRange(mob);
      repairWolfStats(mob, combat, hunt.rank());
      alertDefender(mob, hunt);
      if (data.huntFor(player.getUniqueId()) != hunt) return;
      if (!mob.isValid() || !mob.getWorld().equals(world) || !player.getWorld().equals(world)) continue;
      double distance = mob.getLocation().distanceSquared(player.getLocation());
      if (distance <= 14 * 14 && hasAttack(combat, hunt.rank())) attackers.put(i, mob);
    }
    long now = System.nanoTime();
    if (!attackers.isEmpty() && attackReady(hunt, now)) {
      int caster =
          selectCaster(
              specs.size(),
              nextAbilityMember.getOrDefault(hunt.id(), 0),
              i ->
                  attackers.containsKey(i)
                      && castAttack(player, hunt, attackers.get(i), specs.get(i).combat(), now));
      if (caster >= 0) nextAbilityMember.put(hunt.id(), (caster + 1) % specs.size());
    }
    if (existing.isEmpty()
        && hunt.site() != null
        && near(player.getLocation(), anchor, APPROACH_RANGE)
        && world.isChunkLoaded(anchor.x() >> 4, anchor.z() >> 4)
        && plugin.bountyStructures().spawn(hunt) == null) {
      Point safe = nearbySite(world, anchor);
      anchor = safe != null ? safe : findSite(player, hunt);
      if (anchor == null
          || (hunt.defeatedCount() == 0
              && hunt.entities().isEmpty()
              && !discoveryRange(player, hunt, anchor))) {
        hideBar(player);
        return;
      }
    }
    Hunt updated = spawnPackBatch(player, hunt, anchor, world, existing);
    Location observer = player.getLocation();
    if (existing.values().stream()
        .anyMatch(
            m ->
                m.isValid()
                    && m.getWorld().equals(observer.getWorld())
                    && m.getLocation().distanceSquared(observer) <= 48 * 48))
      updatePackBar(player, updated);
    else hideBar(player);
  }

  static int selectCaster(int count, int first, java.util.function.IntPredicate cast) {
    for (int offset = 0; offset < count; offset++) {
      int index = (first + offset) % count;
      if (cast.test(index)) return index;
    }
    return -1;
  }

  Hunt spawnPackBatch(
      Player player, Hunt hunt, Point anchor, World world, Map<Integer, Mob> existing) {
    if (!player.getWorld().equals(world) || !near(player.getLocation(), anchor, APPROACH_RANGE))
      return hunt;
    UUID owner = data.leaderOf(player.getUniqueId());
    var specs = hunt.contract().members();
    Hunt updated = hunt;
    List<Mob> spawned = new ArrayList<>(PACK_SPAWN_BATCH);
    List<Mob> displaced = new ArrayList<>();
    boolean committed = false;
    try {
      for (int i = 0; i < specs.size() && spawned.size() < PACK_SPAWN_BATCH; i++) {
        MemberState state = hunt.members().get(i);
        Mob old = existing.get(i);
        if (state.defeated()
            || pendingDeaths.containsKey(state.entity())
            || (old != null && old.getWorld().equals(world))) continue;
        Point last = state.position();
        if (old == null && state.entity() != null && last != null && !entitiesLoaded(world, last))
          continue;
        boolean sentry =
            i > 0 && hunt.rank() == Rank.S && anchor.equals(plugin.bountyStructures().spawn(hunt));
        Point spot = packPosition(world, anchor, i, existing.values(), sentry);
        if (spot == null || !player.getWorld().equals(world)) continue;
        if (old != null) updated = snapshot(updated, i, old, owner);
        Mob mob = createMob(player, updated, spot, specs.get(i), i);
        spawned.add(mob);
        if (!mob.isValid() || !mob.getWorld().equals(world)) {
          mob.remove();
          spawned.removeLast();
          continue;
        }
        if (old != null) displaced.add(old);
        existing.put(i, mob);
        updated =
            updated.withMember(
                i, new MemberState(mob.getUniqueId(), spot, false), anchor, Set.of());
      }
      if (spawned.isEmpty()) return hunt;
      // Spawning dispatches synchronous events. Recheck the hunt and every staged member before
      // publishing IDs.
      if (data.hunts.get(owner) != hunt
          || spawned.stream().anyMatch(m -> !m.isValid() || !m.getWorld().equals(world))
          || !save(owner, hunt, updated)) return hunt;
      committed = true;
      displaced.forEach(Entity::remove);
      if (hunt.defeatedCount() == 0 && hunt.entities().isEmpty())
        player.sendMessage(
            Component.text(
                "You found "
                    + hunt.contract().name()
                    + ". Defeat all "
                    + specs.size()
                    + " targets.",
                hunt.rank().color));
      for (Mob mob : spawned)
        world.spawnParticle(
            Particle.SOUL_FIRE_FLAME, mob.getLocation().add(0, 1, 0), 12, 0.3, 0.5, 0.3, 0.015);
      return updated;
    } finally {
      if (!committed) spawned.forEach(Entity::remove);
    }
  }

  static float completionProgress(int defeated, int total) {
    return total <= 0 ? 0 : Math.clamp((float) defeated / total, 0, 1);
  }

  private void updatePackBar(Player player, Hunt hunt) {
    BossBar.Color color =
        switch (hunt.rank()) {
          case S -> BossBar.Color.RED;
          case A -> BossBar.Color.YELLOW;
          case B -> BossBar.Color.BLUE;
          case C -> BossBar.Color.GREEN;
          default -> BossBar.Color.WHITE;
        };
    Component title =
        Component.text(
            hunt.contract().name()
                + " | Defeated "
                + hunt.defeatedCount()
                + "/"
                + hunt.contract().count(),
            hunt.rank().color);
    float progress = completionProgress(hunt.defeatedCount(), hunt.contract().count());
    BossBar bar =
        bars.computeIfAbsent(
            player.getUniqueId(),
            ignored -> {
              BossBar created = BossBar.bossBar(title, progress, color, BossBar.Overlay.PROGRESS);
              player.showBossBar(created);
              return created;
            });
    bar.name(title);
    bar.progress(progress);
  }

  private Point packPosition(
      World world, Point anchor, int index, java.util.Collection<Mob> mobs, boolean sentry) {
    // Keep the leader inside. Try the surveyed perimeter before falling back to the normal
    // search so the entire pack doesn't jam in the doorway on a rear approach.
    if (sentry) {
      for (int offset = 0; offset < TOWER_POSTS.length; offset++) {
        int[] post = TOWER_POSTS[(index - 1 + offset) % TOWER_POSTS.length];
        int x = anchor.x() + post[0], z = anchor.z() + post[1];
        if (!world.isChunkLoaded(x >> 4, z >> 4) || !safeAt(world, x, anchor.y(), z)) continue;
        Point point = new Point(x, anchor.y(), z);
        if (clearOfPack(world, point, mobs)) return point;
      }
    }
    for (int attempt = 0; attempt <= 48; attempt++) {
      // Every slot can reuse the anchor after earlier members on a small island die.
      int radius = (attempt == 0 && index == 0) || attempt == 48 ? 0 : 2 + attempt / 8 * 2;
      double angle = (index * 2.399963 + attempt * Math.PI / 4);
      int x = anchor.x() + (int) Math.round(radius * Math.cos(angle)),
          z = anchor.z() + (int) Math.round(radius * Math.sin(angle));
      if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
      Point p =
          safeAt(world, x, anchor.y(), z) ? new Point(x, anchor.y(), z) : surface(world, x, z);
      if (p == null || Math.abs(p.y() - anchor.y()) > 5) continue;
      if (clearOfPack(world, p, mobs)) return p;
    }
    return null;
  }

  private static boolean clearOfPack(World world, Point point, java.util.Collection<Mob> mobs) {
    Location location = pointLocation(world, point);
    return mobs.stream()
        .noneMatch(e -> e.getWorld().equals(world) && e.getLocation().distanceSquared(location) < 4);
  }

  private void updateFight(Player player, Hunt hunt, Mob mob) {
    if (mob.getLocation().distanceSquared(player.getLocation()) > 48 * 48) {
      hideBar(player);
      return;
    }
    double max = mob.getAttribute(Attribute.MAX_HEALTH).getValue();
    if (hunt.rank() == Rank.A || hunt.rank() == Rank.S) {
      BossBar.Color color = hunt.rank() == Rank.S ? BossBar.Color.RED : BossBar.Color.YELLOW;
      BossBar bar =
          bars.computeIfAbsent(
              player.getUniqueId(),
              ignored -> {
                BossBar created = BossBar.bossBar(mob.name(), 1, color, BossBar.Overlay.PROGRESS);
                player.showBossBar(created);
                return created;
              });
      bar.progress((float) Math.clamp(mob.getHealth() / max, 0, 1));
    }
    if (hunt.rank() == Rank.A
        && hunt.contract().combat().abilities().isEmpty()
        && !hunt.reinforcements()
        && mob.getHealth() <= max / 2) {
      if (save(data.leaderOf(player.getUniqueId()), hunt, hunt.calledReinforcements())) {
        callReinforcements(player, hunt, mob);
      }
    }
    long now = System.nanoTime();
    CombatLoadout combat = hunt.contract().combat();
    if (mob.getWorld().equals(player.getWorld())
        && mob.getLocation().distanceSquared(player.getLocation()) <= 14 * 14
        && hasAttack(combat, hunt.rank())
        && attackReady(hunt, now)) castAttack(player, hunt, mob, combat, now);
  }

  private static Mob resolve(UUID id) {
    Entity entity = Bukkit.getEntity(id);
    return entity instanceof Mob mob && mob.isValid() && !mob.isDead() ? mob : null;
  }

  static Point surface(World world, int x, int z) {
    int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
    return safeAt(world, x, y, z) ? new Point(x, y, z) : null;
  }

  private static boolean safeAt(World world, int x, int y, int z) {
    if (y <= world.getMinHeight() || y + 2 >= world.getMaxHeight()) {
      return false;
    }
    Material floor = world.getBlockAt(x, y - 1, z).getType();
    if (!floor.isSolid()
        || !floor.isOccluding()
        || floor == Material.MAGMA_BLOCK
        || floor == Material.ICE
        || org.bukkit.Tag.LOGS.isTagged(floor)) {
      return false;
    }
    for (int above = 0; above < 3; above++) {
      Material space = world.getBlockAt(x, y + above, z).getType();
      if (!space.isAir()
          && space != Material.SHORT_GRASS
          && space != Material.FERN
          && space != Material.SNOW) {
        return false;
      }
    }
    return world.getWorldBorder().isInside(new Location(world, x + 0.5, y, z + 0.5));
  }

  static Point bandColumn(int x, int z, int radius, java.util.random.RandomGenerator random) {
    double angle = random.nextDouble(Math.PI * 2);
    double distance = random.nextDouble(radius * 0.37, radius * 0.94);
    return new Point(
        x + (int) Math.round(Math.cos(angle) * distance),
        0,
        z + (int) Math.round(Math.sin(angle) * distance));
  }

  // Both async probes may have finished before this main-thread check runs.
  static Point ordinarySite(World world, int x, int z, Point column) {
    if (!world.isChunkLoaded(x >> 4, z >> 4)
        || !world.isChunkLoaded(column.x() >> 4, column.z() >> 4)
        || surface(world, x, z) == null) return null;
    return surface(world, column.x(), column.z());
  }

  private static boolean discoveryRange(Player player, Hunt hunt, Point site) {
    Location observer = player.getLocation();
    return near(observer, new Point(hunt.x(), 0, hunt.z()), hunt.radius())
        && Math.abs(site.y() - observer.getY()) <= 32;
  }

  private static Point discoveryColumn(Location observer, int x, int z, int minimumRange) {
    World world = observer.getWorld();
    Point column = new Point(x, 0, z);
    if (!near(observer, column, APPROACH_RANGE)
        || near(observer, column, minimumRange)
        || !world.isChunkLoaded(x >> 4, z >> 4)) return null;
    Point point = surface(world, x, z);
    return point != null && Math.abs(point.y() - observer.getY()) <= 32 ? point : null;
  }

  private static Point findSite(Player player, Hunt hunt) {
    Location observer = player.getLocation();
    for (int attempt = 0; attempt < 32; attempt++) {
      Point column = bandColumn(hunt.x(), hunt.z(), hunt.radius(), ThreadLocalRandom.current());
      Point site = discoveryColumn(observer, column.x(), column.z(), 16);
      if (site != null) return site;
    }
    // Old contracts have no validated anchor. Their dry map center may be an isolated island.
    for (int radius : new int[] {18, 8, 3, 0}) {
      for (int spoke = 0; spoke < (radius == 0 ? 1 : 8); spoke++) {
        double angle = spoke * Math.PI / 4;
        Point site =
            discoveryColumn(
                observer,
                hunt.x() + (int) Math.round(radius * Math.cos(angle)),
                hunt.z() + (int) Math.round(radius * Math.sin(angle)),
                2);
        if (site != null) return site;
      }
    }
    return null;
  }

  private void spawn(Player player, Hunt hunt, Point point, Mob displaced) {
    UUID owner = data.leaderOf(player.getUniqueId());
    Hunt updated = displaced == null ? hunt : snapshot(hunt, 0, displaced, owner);
    World world = player.getWorld();
    Mob mob = createMob(player, updated, point, hunt.contract().members().getFirst(), 0);
    boolean committed = false;
    try {
      if (mob.isValid() && mob.getWorld().equals(world) && data.hunts.get(owner) == hunt)
        committed = save(owner, hunt, updated.withTarget(point, mob.getUniqueId()));
    } finally {
      if (!committed) mob.remove();
    }
    if (!committed) return;
    if (displaced != null) displaced.remove();
    player.sendMessage(
        Component.text(
            "You found " + hunt.contract().name() + ". Look for the marked target.",
            hunt.rank().color));
    mob.getWorld()
        .spawnParticle(
            Particle.SOUL_FIRE_FLAME, mob.getLocation().add(0, 1, 0), 20, 0.4, 0.7, 0.4, 0.015);
  }

  private Mob createMob(Player player, Hunt hunt, Point point, MemberSpec spec, int index) {
    UUID owner = data.leaderOf(player.getUniqueId());
    return (Mob)
        player
            .getWorld()
            .spawnEntity(
                pointLocation(player.getWorld(), point),
                spec.mob(),
                org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM,
                entity -> {
                  Mob target = (Mob) entity;
                  tag(target, owner, hunt.id(), false);
                  restoreContributions(target, hunt.contributions().get(index));
                  target.customName(Component.text(spec.name(), hunt.rank().color));
                  target.setCustomNameVisible(true);
                  target.setPersistent(true);
                  target.setPersistenceRequired(true);
                  target.setCanPickupItems(false);
                  applyAggroRange(target);
                  initializeCombat(target, spec, hunt.rank());
                });
  }

  // Species state changes (especially untaming wolves) can reset vanilla attributes.
  // Set age, tame state and equipment before applying the contract's combat values.
  static void initializeCombat(Mob target, MemberSpec spec, Rank rank) {
    if (target instanceof Zombie zombie) {
      zombie.setAdult();
      zombie.setCanBreakDoors(false);
      suppressNativeReinforcements(zombie);
    }
    protectSpecies(target);
    if (target instanceof org.bukkit.entity.Wolf wolf) {
      wolf.setAdult();
      wolf.setTamed(false);
      wolf.setAngry(true);
    }
    applyLoadout(target, spec.combat(), rank);
  }

  private static void protectSpecies(Entity target) {
    if (target instanceof PiglinBrute brute) brute.setImmuneToZombification(true);
    if (target instanceof Raider raider) raider.setCanJoinRaid(false);
  }

  private static void applyLoadout(Mob target, CombatLoadout loadout, Rank rank) {
    var equipment = target.getEquipment();
    if (equipment != null) loadout.equip(equipment, rank, target.getType());
    var health = target.getAttribute(Attribute.MAX_HEALTH);
    health.setBaseValue(loadout.healthFor(rank));
    target.setHealth(health.getValue());
    var attack = target.getAttribute(Attribute.ATTACK_DAMAGE);
    if (attack != null) attack.setBaseValue(loadout.attackDamageFor(rank));
  }

  // Repair wolves already spawned by dev.5 without resurrecting them or resetting
  // their combat progress. Preserve the fraction of health they had remaining.
  static void repairWolfStats(Mob mob, CombatLoadout combat, Rank rank) {
    if (!(mob instanceof org.bukkit.entity.Wolf)) return;
    var health = mob.getAttribute(Attribute.MAX_HEALTH);
    double configured = combat.healthFor(rank);
    if (Double.compare(health.getBaseValue(), configured) != 0) {
      double fraction = Math.clamp(mob.getHealth() / health.getValue(), 0, 1);
      health.setBaseValue(configured);
      mob.setHealth(Math.clamp(fraction * health.getValue(), 0, health.getValue()));
    }
    var attack = mob.getAttribute(Attribute.ATTACK_DAMAGE);
    double damage = combat.attackDamageFor(rank);
    if (attack != null && Double.compare(attack.getBaseValue(), damage) != 0)
      attack.setBaseValue(damage);
  }

  private void applyAggroRange(Mob mob) {
    var range = mob.getAttribute(Attribute.FOLLOW_RANGE);
    if (range == null) return;
    if (range.getBaseValue() != aggroRange) range.setBaseValue(aggroRange);
    // Vanilla adds a random follow-range modifier at spawn. Leave other modifiers alone.
    if (range.getModifier(SPAWN_BONUS) != null) range.removeModifier(SPAWN_BONUS);
  }

  private static void suppressNativeReinforcements(Zombie zombie) {
    var chance = zombie.getAttribute(Attribute.SPAWN_REINFORCEMENTS);
    if (chance == null) return;
    chance.setBaseValue(0);
    for (var modifier : List.copyOf(chance.getModifiers())) chance.removeModifier(modifier);
  }

  private void callReinforcements(Player player, Hunt hunt, Mob target) {
    World world = target.getWorld();
    Location center = target.getLocation();
    player.sendMessage(Component.text("The target called for reinforcements!", hunt.rank().color));
    world.playSound(center, Sound.EVENT_RAID_HORN, 0.65f, 1);
    CombatLoadout waveGear =
        hunt.rank() == Rank.A && hunt.contract().armouredReinforcements()
            ? CombatLoadout.ironReinforcement()
            : null;
    int spawned = 0;
    for (int attempt = 0;
        attempt < 12 && spawned < hunt.contract().reinforcementLimit();
        attempt++) {
      double angle = attempt * Math.PI / 6;
      int x = center.getBlockX() + (int) Math.round(5 * Math.cos(angle));
      int z = center.getBlockZ() + (int) Math.round(5 * Math.sin(angle));
      if (!world.isChunkLoaded(x >> 4, z >> 4)) {
        continue;
      }
      Point point = surface(world, x, z);
      if (point == null || Math.abs(center.getY() - point.y()) > 3) {
        continue;
      }
      Entity minion =
          world.spawnEntity(
              pointLocation(world, point),
              EntityType.HUSK,
              org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM,
              entity -> {
                Zombie zombie = (Zombie) entity;
                tag(zombie, data.leaderOf(player.getUniqueId()), hunt.id(), true);
                zombie.customName(
                    Component.text("Guild Bounty Reinforcement", NamedTextColor.GRAY));
                zombie.setAdult();
                suppressNativeReinforcements(zombie);
                if (waveGear != null) applyLoadout(zombie, waveGear, hunt.rank());
                zombie.setCanPickupItems(false);
                zombie.setPersistent(false);
              });
      if (minion instanceof Mob mob && mob.isValid()) {
        // Both spawning and assigning a target invoke other plugins synchronously.
        if (!active(player, hunt, target)) {
          mob.remove();
          return;
        }
        mob.setTarget(player);
        if (!active(player, hunt, target) || !mob.isValid()) {
          mob.remove();
          return;
        }
        helpers.computeIfAbsent(hunt.id(), ignored -> new ArrayList<>()).add(mob.getUniqueId());
        spawned++;
      }
    }
  }

  private static final int WIND_UP_TICKS = 30;
  private static final int HEAVY_WIND_UP_TICKS = 40;
  private static final double AREA_RADIUS = 3;
  private static final double CHARGE_RADIUS = 2.5;

  // Only ground effects mark a danger circle. Dashes show their approach to the locked
  // position. A heal, shield or call for help is telegraphed at the caster instead.
  private void telegraph(
      Player player,
      Hunt hunt,
      Mob target,
      Location mark,
      CombatLoadout.Ability ability,
      boolean heavy,
      int windUp) {
    World world = mark.getWorld();
    Runnable pulse =
        () -> {
          if (!active(player, hunt, target)) return;
          Location from = target.getLocation();
          switch (ability) {
            case GROUND_SLAM, SPLASH_POTION -> {
              Particle particle =
                  ability == CombatLoadout.Ability.SPLASH_POTION
                      ? Particle.WITCH
                      : heavy ? Particle.SOUL_FIRE_FLAME : Particle.FLAME;
              for (int i = 0; i < 16; i++) {
                double angle = i * Math.PI / 8;
                world.spawnParticle(
                    particle,
                    mark.getX() + Math.cos(angle) * AREA_RADIUS,
                    mark.getY() + 0.15,
                    mark.getZ() + Math.sin(angle) * AREA_RADIUS,
                    1, 0, 0, 0, 0);
              }
            }
            case CHARGE -> {
              var step = mark.toVector().subtract(from.toVector()).multiply(1.0 / 12);
              from.add(0, 0.25, 0);
              for (int i = 0; i < 12; i++)
                world.spawnParticle(Particle.CRIT, from.add(step), 1, 0, 0, 0, 0);
            }
            case HEAL, SHIELD, REINFORCEMENTS -> {
              Particle effect =
                  switch (ability) {
                    case HEAL -> Particle.HEART;
                    case SHIELD -> Particle.ENCHANT;
                    default -> Particle.CLOUD;
                  };
              world.spawnParticle(effect, from.add(0, 1.5, 0), 5, 0.4, 0.4, 0.4, 0.02);
            }
          }
        };
    for (int delay = 0; delay < windUp; delay += 5)
      Bukkit.getScheduler().runTaskLater(plugin, pulse, delay);
    if (heavy)
      Bukkit.getScheduler()
          .runTaskLater(
              plugin,
              () -> {
                if (active(player, hunt, target))
                  world.playSound(mark, Sound.BLOCK_ANVIL_PLACE, 0.8f, 0.75f);
              },
              windUp - 10);
  }

  private Set<UUID> warnNearby(Player driver, Location mark, String message) {
    Set<UUID> roster = data.roster(driver.getUniqueId());
    Set<UUID> warned = new HashSet<>();
    for (Player ally : mark.getWorld().getNearbyPlayers(mark, 16)) {
      if (roster.contains(ally.getUniqueId()) && eligible(ally, mark.getWorld())) {
        ally.sendActionBar(Component.text(message, NamedTextColor.RED));
        warned.add(ally.getUniqueId());
      }
    }
    return warned;
  }

  private static boolean eligible(Player player, World world) {
    return player != null
        && player.isOnline()
        && !player.isDead()
        && world.equals(player.getWorld())
        && player.hasPermission(MarkAndMantle.USE_PERMISSION);
  }

  private static boolean hasAttack(CombatLoadout combat, Rank rank) {
    return !combat.abilities().isEmpty() || combat.usesHeavyStrike(rank);
  }

  private boolean attackReady(Hunt hunt, long now) {
    return now >= nextStrikes.computeIfAbsent(hunt.id(), ignored -> now + 6_000_000_000L);
  }

  private boolean castAttack(Player player, Hunt hunt, Mob mob, CombatLoadout combat, long now) {
    if (!mob.isValid() || !mob.getWorld().equals(player.getWorld())) return false;
    Hunt current = data.hunts.get(data.leaderOf(player.getUniqueId()));
    if (current == null || current.complete() || !current.id().equals(hunt.id())) return false;
    boolean heavy = combat.usesHeavyStrike(hunt.rank());
    CombatLoadout.Ability ability;
    if (heavy) {
      if (!mob.hasLineOfSight(player)) return false;
      ability = CombatLoadout.Ability.GROUND_SLAM;
    } else {
      var available =
          combat.abilities().stream()
              .filter(a -> a != CombatLoadout.Ability.REINFORCEMENTS || !current.reinforcements())
              .filter(
                  a ->
                      a != CombatLoadout.Ability.HEAL
                          || mob.getHealth()
                              < mob.getAttribute(Attribute.MAX_HEALTH).getValue() * 0.8)
              .toList();
      if (available.isEmpty()) return false;
      ability = available.get(ThreadLocalRandom.current().nextInt(available.size()));
    }
    nextStrikes.put(hunt.id(), now + combat.abilityCooldown() * 1_000_000_000L);
    Location mark = player.getLocation().clone();
    World world = mark.getWorld();
    String warning =
        switch (ability) {
          case GROUND_SLAM ->
              heavy ? "Heavy strike! Leave the ring or take cover!" : "Ground slam! Leave the ring!";
          case CHARGE -> "Charge! Dodge sideways!";
          case SPLASH_POTION -> "Slowing potion! Leave the ring!";
          case HEAL -> "Target is preparing to heal!";
          case SHIELD -> "Target is raising a shield!";
          case REINFORCEMENTS -> "Target is calling for help!";
        };
    Set<UUID> warned = warnNearby(player, mark, warning);
    world.playSound(mark, Sound.ENTITY_WITHER_AMBIENT, 0.5f, heavy ? 0.9f : 1.25f);
    int windUp = heavy ? HEAVY_WIND_UP_TICKS : WIND_UP_TICKS;
    telegraph(player, hunt, mob, mark, ability, heavy, windUp);
    Bukkit.getScheduler()
        .runTaskLater(
            plugin,
            () -> {
              if (!active(player, hunt, mob)) return;
              switch (ability) {
                case GROUND_SLAM -> {
                  world.spawnParticle(Particle.EXPLOSION, mark, 1);
                  world.playSound(mark, Sound.ENTITY_GENERIC_EXPLODE, 0.75f, 1.2f);
                  double damage =
                      heavy
                          ? combat.heavyAttackDamageFor(hunt.rank())
                          : combat.groundSlamDamageFor(hunt.rank());
                  if (damage > 0)
                    for (Player ally : world.getNearbyPlayers(mark, AREA_RADIUS))
                      if (inRange(ally, warned, mark, AREA_RADIUS)
                          && (!heavy || mob.hasLineOfSight(ally))) ally.damage(damage, mob);
                }
                case CHARGE -> {
                  var direction = mark.toVector().subtract(mob.getLocation().toVector()).setY(0);
                  if (direction.lengthSquared() > 0.01)
                    mob.setVelocity(direction.normalize().multiply(0.9).setY(0.15));
                  world.spawnParticle(Particle.CLOUD, mob.getLocation(), 12, 0.3, 0.3, 0.3, 0.03);
                  Bukkit.getScheduler()
                      .runTaskLater(
                          plugin,
                          () -> {
                            if (!active(player, hunt, mob)) return;
                            double damage = combat.chargeDamageFor(hunt.rank());
                            if (damage <= 0) return;
                            Location end = mob.getLocation();
                            for (Player ally : world.getNearbyPlayers(end, CHARGE_RADIUS))
                              if (inRange(ally, warned, end, CHARGE_RADIUS)
                                  && mob.hasLineOfSight(ally)) {
                                ally.damage(damage, mob);
                              }
                          },
                          8);
                }
                case SPLASH_POTION -> {
                  world.spawnParticle(Particle.WITCH, mark, 35, 1, 0.5, 1, 0.05);
                  world.playSound(mark, Sound.ENTITY_SPLASH_POTION_BREAK, 0.8f, 1);
                  for (Player ally : world.getNearbyPlayers(mark, AREA_RADIUS))
                    if (inRange(ally, warned, mark, AREA_RADIUS))
                      ally.addPotionEffect(
                          new PotionEffect(PotionEffectType.SLOWNESS, 100, 0));
                }
                case SHIELD -> {
                  mob.addPotionEffect(
                      new PotionEffect(PotionEffectType.RESISTANCE, 100, 1));
                  world.spawnParticle(
                      Particle.ENCHANT, mob.getLocation().add(0, 1, 0), 30, 0.5, 0.7, 0.5, 0.05);
                }
                case HEAL -> {
                  double max = mob.getAttribute(Attribute.MAX_HEALTH).getValue();
                  mob.setHealth(Math.min(max, mob.getHealth() + max * 0.15));
                  world.spawnParticle(
                      Particle.HEART, mob.getLocation().add(0, 1, 0), 6, 0.4, 0.5, 0.4, 0);
                }
                case REINFORCEMENTS -> {
                  UUID owner = data.leaderOf(player.getUniqueId());
                  Hunt latest = data.hunts.get(owner);
                  if (latest != null
                      && !latest.reinforcements()
                      && save(owner, latest, latest.calledReinforcements()))
                    callReinforcements(player, latest, mob);
                }
              }
            },
            windUp);
    return true;
  }

  private static boolean inRange(Player player, Set<UUID> warned, Location center, double radius) {
    return warned.contains(player.getUniqueId())
        && eligible(player, center.getWorld())
        && player.getLocation().distanceSquared(center) <= radius * radius;
  }

  private boolean active(Player player, Hunt hunt, Mob target) {
    Hunt current = data.hunts.get(data.leaderOf(player.getUniqueId()));
    Hall hall = data.halls.get(hunt.hall());
    return eligible(player, target.getWorld())
        && hall != null
        && hall.world().equals(target.getWorld().getUID())
        && current != null
        && !current.complete()
        && current.tracks(target.getUniqueId())
        && current.id().equals(hunt.id())
        && target.isValid();
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void rangedDamage(EntityDamageByEntityEvent event) {
    if (!(event.getDamager() instanceof Projectile projectile)
        || !(projectile.getShooter() instanceof Mob shooter)) {
      return;
    }
    Hunt hunt = data.hunts.get(owner(shooter));
    if (hunt == null || hunt.complete() || !hunt.tracks(shooter.getUniqueId())) {
      return;
    }
    CombatLoadout combat =
        hunt.contract().pack()
            ? hunt.contract().members().get(hunt.memberIndex(shooter.getUniqueId())).combat()
            : hunt.contract().combat();
    Double damage = combat.rangedDamage();
    if (damage == null && combat.rangedMultiplier() != 1)
      damage = event.getDamage() * combat.rangedMultiplier();
    if (damage != null) {
      if (damage == 0) {
        event.setCancelled(true);
      } else {
        event.setDamage(damage);
      }
    }
  }

  // Wait for damage scaling, shields, friendly-fire checks and other plugins' vetoes.
  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void freezingHit(EntityDamageByEntityEvent event) {
    Player victim = freezingVictim(event);
    if (victim != null)
      victim.addPotionEffect(
          new PotionEffect(PotionEffectType.FREEZING, FROSTBITE_FREEZE_TICKS, 0, false, true));
  }

  Player freezingVictim(EntityDamageByEntityEvent event) {
    if (event.isCancelled()
        || !(event.getDamager() instanceof IceBall shot)
        || !(shot.getShooter() instanceof Frostbite shooter)
        || !(event.getEntity() instanceof Player victim)
        || event.getFinalDamage() <= 0
        || !shooter.isValid()
        || !sameHunt(shooter, shot)) return null;
    UUID owner = owner(shooter);
    Hunt hunt = owner == null ? null : data.hunts.get(owner);
    if (hunt == null
        || hunt.complete()
        || !hunt.tracks(shooter.getUniqueId())
        || blocksCombat(shooter, victim, true)) return null;
    return victim;
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void suppressDrops(EntityDeathEvent event) {
    if (owner(event.getEntity()) != null) {
      event.getDrops().clear();
      event.setDroppedExp(0);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void death(EntityDeathEvent event) {
    UUID owner = owner(event.getEntity());
    if (owner == null || event.isCancelled()) return;
    Hunt hunt = data.hunts.get(owner);
    if (hunt == null || hunt.complete() || !hunt.tracks(event.getEntity().getUniqueId())) {
      return;
    }
    Entity source =
        damageActor(
            event.getDamageSource().getDirectEntity(), event.getDamageSource().getCausingEntity());
    UUID responsible = playerId(source);
    Player killer =
        responsible == null ? event.getEntity().getKiller() : Bukkit.getPlayer(responsible);
    Location spot = event.getEntity().getLocation();
    Set<UUID> roster = data.roster(owner);
    boolean group = roster.size() > 1;
    Player player = group ? killer : Bukkit.getPlayer(owner);
    Hall issuingHall = data.halls.get(hunt.hall());
    boolean credited =
        issuingHall != null
            && issuingHall.world().equals(spot.getWorld().getUID())
            && player != null
            && !player.isDead()
            && player.getWorld().equals(spot.getWorld())
            && player.getLocation().distanceSquared(spot) <= OWNER_RANGE * OWNER_RANGE
            && killer != null
            && (!group
                || (roster.contains(killer.getUniqueId()) && eligible(killer, spot.getWorld())));
    Set<UUID> participants = contributors(event.getEntity());
    if (killer != null) participants.add(killer.getUniqueId());
    if (group) participants.retainAll(roster);
    UUID victim = event.getEntity().getUniqueId();
    // Preserve eligibility at the kill. Wait for final dispatch before publishing any state or
    // rewards.
    Runnable previous =
        pendingDeaths.put(
            victim,
            () -> {
              Hunt current = data.hunts.get(owner);
              if (!event.isCancelled()
                  && (event.getEntity().isDead() || event.getEntity().getHealth() <= 0)
                  && current != null
                  && !current.complete()
                  && current.id().equals(hunt.id())
                  && current.tracks(victim))
                settleDeath(owner, current, victim, spot, roster, participants, credited);
            });
    if (previous == null)
      Bukkit.getScheduler()
          .runTask(
              plugin,
              () -> {
                Runnable settlement = pendingDeaths.remove(victim);
                if (settlement != null) settlement.run();
              });
  }

  void drainDeaths() {
    var deaths = List.copyOf(pendingDeaths.values());
    pendingDeaths.clear();
    deaths.forEach(Runnable::run);
  }

  private void settleDeath(
      UUID owner,
      Hunt hunt,
      UUID victim,
      Location spot,
      Set<UUID> roster,
      Set<UUID> participants,
      boolean credited) {
    // Sibling deaths can arrive in the same tick. Apply each to the latest staged pack state.
    settlingHunts.merge(hunt.id(), 1, Integer::sum);
    class Settlement {
      Hunt before;
      Hunt after;

      void stage(GuildData staged) throws IOException {
        before = staged.hunts.get(owner);
        if (before == null
            || before.complete()
            || !before.id().equals(hunt.id())
            || !before.tracks(victim)) return;
        after =
            before.contract().pack()
                ? before.withMember(
                    before.memberIndex(victim),
                    new MemberState(null, null, credited),
                    before.site(),
                    credited ? participants : Set.of())
                : credited ? before.finish() : before.withTarget(null, null);
        if (!after.complete()) {
          staged.setHunt(owner, after);
          return;
        }
        var round = plugin.currentRound(staged.halls.get(before.hall()), before.rank());
        if (roster.size() > 1) {
          participants.addAll(after.participants());
          participants.retainAll(roster);
          Map<UUID, List<ItemStack>> equipment = new HashMap<>();
          for (UUID contributor : participants) {
            equipment.put(
                contributor,
                equipmentLoot.roll(before.rank(), before.contract(), ThreadLocalRandom.current()));
          }
          staged.completeParty(owner, after, participants, equipment, round);
        } else {
          staged.completeSolo(
              owner,
              after,
              equipmentLoot.roll(before.rank(), before.contract(), ThreadLocalRandom.current()),
              round);
        }
      }

      void release() {
        settlingHunts.computeIfPresent(hunt.id(), (id, count) -> count == 1 ? null : count - 1);
      }

      void committed() {
        release();
        if (after != null) publishDeath(owner, before, after, spot, roster, participants, credited);
      }

      void failed(Exception failure) {
        release();
        plugin
            .getLogger()
            .log(
                java.util.logging.Level.SEVERE,
                "Could not persist bounty target death " + victim,
                failure);
      }
    }
    var settlement = new Settlement();
    data.submit(settlement::stage, settlement::committed, settlement::failed);
  }

  private void publishDeath(
      UUID owner,
      Hunt hunt,
      Hunt updated,
      Location spot,
      Set<UUID> roster,
      Set<UUID> participants,
      boolean credited) {
    boolean group = roster.size() > 1;
    Player player = Bukkit.getPlayer(owner);
    if (hunt.contract().pack() && !updated.complete()) {
      for (UUID member : roster) {
        Player ally = Bukkit.getPlayer(member);
        if (ally == null) continue;
        if (bars.containsKey(member)) updatePackBar(ally, updated);
        ally.sendMessage(
            Component.text(
                credited
                    ? "Target defeated: "
                        + updated.defeatedCount()
                        + "/"
                        + updated.contract().count()
                    : "A bounty target will return to the search area.",
                hunt.rank().color));
      }
      return;
    }
    cleanFight(owner, hunt);
    if (updated.complete()) {
      if (updated.contract().pack()) {
        for (UUID member : roster) {
          Player ally = Bukkit.getPlayer(member);
          if (ally == null
              || !ally.getWorld().equals(spot.getWorld())
              || ally.getLocation().distanceSquared(spot) > OWNER_RANGE * OWNER_RANGE) continue;
          updatePackBar(ally, updated);
          completionUntil.put(member, System.nanoTime() + 1_000_000_000L);
        }
      }
      plugin.bountyStructures().defeated(hunt);
      participants.addAll(updated.participants());
      if (!group && player != null && player.getWorld().equals(spot.getWorld())) {
        if (data.hasPendingGear(owner) && !lootCaches.place(player, hunt, participants)) {
          lootCaches.fallback(player, updated, spot);
        }
      }
      if (group) {
        for (UUID member : roster) {
          Player ally = Bukkit.getPlayer(member);
          if (ally == null) continue;
          if (participants.contains(member)) {
            showBountySlain(ally, hunt);
            ally.sendMessage(
                Component.text(
                    "Party bounty complete. Claim your payout and equipment at the issuing lectern.",
                    hunt.rank().color));
            if (ally.getWorld().equals(spot.getWorld())
                && !ally.isDead()
                && ally.getLocation().distanceSquared(spot) <= OWNER_RANGE * OWNER_RANGE) {
              lootCaches.placePersonal(ally, updated);
            }
          } else
            ally.sendMessage(
                Component.text(
                    "Party bounty complete. No reward earned: no recorded contribution.",
                    NamedTextColor.GRAY));
        }
      } else if (player != null) showBountySlain(player, hunt);
    }
    if (player != null && !group) {
      String message =
          credited
              ? "Bounty complete. Return to "
                  + data.halls.get(hunt.hall()).name()
                  + " and use the "
                  + hunt.rank()
                  + "-rank lectern."
              : "Your bounty target will return to the search area.";
      player.sendMessage(Component.text(message, hunt.rank().color));
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void recordContribution(EntityDamageByEntityEvent event) {
    UUID owner = owner(event.getEntity());
    Hunt hunt = owner == null ? null : data.hunts.get(owner);
    if (hunt == null
        || hunt.complete()
        || !hunt.tracks(event.getEntity().getUniqueId())
        || event.getFinalDamage() <= 0) return;
    UUID attacker =
        playerId(damageActor(event.getDamager(), event.getDamageSource().getCausingEntity()));
    Player participant = attacker == null ? null : Bukkit.getPlayer(attacker);
    Hall hall = data.halls.get(hunt.hall());
    if (participant == null
        || hall == null
        || !hall.world().equals(event.getEntity().getWorld().getUID())
        || !participant.getWorld().equals(event.getEntity().getWorld())) return;
    var roster = data.roster(owner);
    if (roster.size() > 1) {
      if (!roster.contains(participant.getUniqueId())) return;
      if (!participant.hasPermission(MarkAndMantle.USE_PERMISSION) || participant.isDead()) return;
      var key = damageKey(participant.getUniqueId());
      var pdc = event.getEntity().getPersistentDataContainer();
      double accumulated = pdc.getOrDefault(key, PersistentDataType.DOUBLE, 0d);
      accumulated +=
          Math.min(
              event.getFinalDamage(),
              ((org.bukkit.entity.LivingEntity) event.getEntity()).getHealth());
      pdc.set(key, PersistentDataType.DOUBLE, accumulated);
      double minimum =
          Math.clamp(
              plugin.getConfig().getDouble("bounties.parties.minimum-contribution-damage", 2),
              0,
              100);
      if (accumulated < minimum) return;
    }
    Set<UUID> ids = contributors(event.getEntity());
    if (ids.size() < 64 && ids.add(participant.getUniqueId()))
      writeContributors(event.getEntity(), ids);
  }

  private static NamespacedKey damageKey(UUID player) {
    return MarkAndMantle.guildKey("contribution-" + player);
  }

  private void writeContributors(Entity target, Set<UUID> ids) {
    target
        .getPersistentDataContainer()
        .set(
            contributorsKey,
            PersistentDataType.STRING,
            ids.stream()
                .sorted()
                .map(UUID::toString)
                .collect(java.util.stream.Collectors.joining(";")));
  }

  private Hunt snapshot(Hunt hunt, int index, Entity target, UUID owner) {
    Contributions saved = hunt.contributions().getOrDefault(index, Contributions.EMPTY);
    Set<UUID> ids = contributors(target);
    ids.addAll(saved.qualified());
    var damage = new HashMap<>(saved.damage());
    for (UUID player : data.roster(owner)) {
      Double amount =
          target.getPersistentDataContainer().get(damageKey(player), PersistentDataType.DOUBLE);
      if (amount != null && Double.isFinite(amount) && amount > 0)
        damage.merge(player, amount, Math::max);
    }
    return hunt.withContributions(index, new Contributions(ids, damage));
  }

  private void restoreContributions(Entity target, Contributions saved) {
    if (saved == null) return;
    Set<UUID> ids = contributors(target);
    if (ids.addAll(saved.qualified())) writeContributors(target, ids);
    var pdc = target.getPersistentDataContainer();
    saved
        .damage()
        .forEach(
            (player, amount) -> {
              NamespacedKey key = damageKey(player);
              if (amount > pdc.getOrDefault(key, PersistentDataType.DOUBLE, 0d))
                pdc.set(key, PersistentDataType.DOUBLE, amount);
            });
  }

  private static Entity damageActor(Entity direct, Entity causing) {
    if (direct instanceof EvokerFangs fangs && fangs.getOwner() != null) return fangs.getOwner();
    if (direct instanceof Projectile projectile
        && projectile.getShooter() instanceof Entity shooter) return shooter;
    return causing == null ? direct : causing;
  }

  private static UUID playerId(Entity actor) {
    if (actor instanceof Player player) return player.getUniqueId();
    return actor instanceof Tameable pet && pet.isTamed() ? pet.getOwnerUniqueId() : null;
  }

  private boolean sameHunt(Mob mob, Entity other) {
    if (!(other instanceof Mob || other instanceof Projectile)) return false;
    String hunt = mob.getPersistentDataContainer().get(huntKey, PersistentDataType.STRING);
    return hunt != null
        && hunt.equals(other.getPersistentDataContainer().get(huntKey, PersistentDataType.STRING));
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void rememberShooterHunt(ProjectileLaunchEvent event) {
    Projectile shot = event.getEntity();
    if (!(shot.getShooter() instanceof Mob shooter)) return;
    String hunt = shooter.getPersistentDataContainer().get(huntKey, PersistentDataType.STRING);
    // An arrow can outlive its shooter. Store only the hunt ID so mob recovery ignores the
    // projectile.
    if (hunt != null)
      shot.getPersistentDataContainer().set(huntKey, PersistentDataType.STRING, hunt);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void protectProjectileImpact(ProjectileHitEvent event) {
    Projectile shot = event.getEntity();
    Entity hit = event.getHitEntity();
    if (hit == null || !(shot instanceof AbstractArrow || shot instanceof IceBall)) return;
    Entity shooter = damageActor(shot, null);
    // Stop tipped arrows and ice balls before impact effects are applied. An unloaded
    // shooter cannot authorize another hit on a player or pet.
    if ((hit instanceof Mob mob && sameHunt(mob, shooter))
        || blocksCombat(shooter, hit, true)
        || (shooter == shot && shot.getPersistentDataContainer().has(huntKey)
            && playerId(hit) != null)) {
      event.setCancelled(true);
      shot.remove();
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void protectFromSplash(PotionSplashEvent event) {
    var potion = event.getEntity();
    if (!(potion.getShooter() instanceof Mob caster) || owner(caster) == null) {
      if (potion.getPersistentDataContainer().has(huntKey)) event.setCancelled(true);
      return;
    }
    // Damage events alone miss poison, weakness, and slowness. Limit the entire splash
    // to valid opponents, including after the Witch has left the encounter.
    Hunt hunt = data.hunts.get(owner(caster));
    if (hunt == null || hunt.complete() || !hunt.tracks(caster.getUniqueId())) {
      event.setCancelled(true);
      return;
    }
    for (var hit : List.copyOf(event.getAffectedEntities()))
      if (playerId(hit) == null || blocksCombat(caster, hit, true)) event.setIntensity(hit, 0);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void restrictSpells(EntitySpellCastEvent event) {
    if (owner(event.getEntity()) != null
        && event.getSpell() != org.bukkit.entity.Spellcaster.Spell.FANGS) {
      event.setCancelled(true);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void protectBogged(org.bukkit.event.player.PlayerShearEntityEvent event) {
    if (event.getEntity() instanceof org.bukkit.entity.Bogged && owner(event.getEntity()) != null)
      event.setCancelled(true);
  }

  private boolean blocksCombat(Entity marked, Entity opponent, boolean outgoing) {
    if (!(marked instanceof Mob mob)) return false;
    UUID owner = owner(marked);
    if (owner == null) return false;
    if (sameHunt(mob, opponent)) return true;
    UUID participant = playerId(opponent);
    if (participant == null) return false;
    Hunt hunt = data.hunts.get(owner);
    if (hunt == null
        || hunt.complete()
        || !hunt.id()
            .toString()
            .equals(marked.getPersistentDataContainer().get(huntKey, PersistentDataType.STRING)))
      return true;
    Hall hall = data.halls.get(hunt.hall());
    if (hall == null || !hall.world().equals(marked.getWorld().getUID())) return true;
    Set<UUID> roster = data.roster(owner);
    if (roster.size() > 1)
      return !roster.contains(participant)
          || !eligible(Bukkit.getPlayer(participant), marked.getWorld());
    // Friends may assist a solo owner. A passerby stays out of native combat until they join the
    // fight.
    return outgoing && !owner.equals(participant) && !contributors(marked).contains(participant);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void protectPartyTarget(EntityDamageByEntityEvent event) {
    Entity actor = damageActor(event.getDamager(), event.getDamageSource().getCausingEntity());
    if (blocksCombat(event.getEntity(), actor, false)
        || blocksCombat(actor, event.getEntity(), true)) event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void target(EntityTargetLivingEntityEvent event) {
    if (event.getEntity() instanceof Mob mob && blocksCombat(mob, event.getTarget(), true))
      event.setTarget(nearestHunter(mob));
  }

  // A follow attribute alone leaves acquisition to species-specific goals and activation ranges.
  // Only wake idle, tracked defenders. Once fighting, their own AI handles pursuit and attacks.
  void alertDefender(Mob mob, Hunt hunt) {
    if (hunt.complete()
        || mob.getTarget() != null
        || !mob.hasAI()
        || !mob.isAware()
        || !mob.isValid()
        || mob.isDead()) return;
    UUID owner = owner(mob);
    if (owner == null || data.hunts.get(owner) != hunt || !hunt.tracks(mob.getUniqueId())) return;
    Player visible = nearestHunter(mob);
    if (visible == null) {
      if (hunt.rank() == Rank.S) investigateTower(mob, hunt, owner);
      return;
    }
    // Paper's direct Mob.setTarget does not request a target event. Honour other plugins' vetoes.
    var event =
        new EntityTargetLivingEntityEvent(
            mob, visible, EntityTargetEvent.TargetReason.CLOSEST_PLAYER);
    Bukkit.getPluginManager().callEvent(event);
    if (!event.isCancelled()
        && event.getTarget() == visible
        && mob.getTarget() == null
        && data.hunts.get(owner) == hunt
        && active(visible, hunt, mob)
        && canNotice(visible)
        && !blocksCombat(mob, visible, true)
        && mob.getLocation().distanceSquared(visible.getLocation()) <= (double) aggroRange * aggroRange
        && mob.hasLineOfSight(visible)) mob.setTarget(visible);
  }

  // A tower has a single door and solid rear wall. Walk to a visible perimeter post on the
  // hunter's side. This is a navigation hint only. A real sight line is required to acquire them.
  private void investigateTower(Mob mob, Hunt hunt, UUID owner) {
    Point center = plugin.bountyStructures().spawn(hunt);
    if (center == null) return;
    World world = mob.getWorld();
    Location origin = pointLocation(world, center);
    Location from = mob.getLocation();
    if (Math.abs(from.getX() - origin.getX()) > 8
        || Math.abs(from.getZ() - origin.getZ()) > 8
        || Math.abs(from.getY() - center.y()) > 2) return;
    for (UUID member : data.roster(owner)) {
      Player player = Bukkit.getPlayer(member);
      if (!eligible(player, world) || !canNotice(player) || blocksCombat(mob, player, true)) continue;
      Location here = player.getLocation();
      if (origin.distanceSquared(here) > (double) aggroRange * aggroRange) continue;
      double dx = here.getX() - origin.getX(), dz = here.getZ() - origin.getZ();
      double edge = Math.max(Math.abs(dx), Math.abs(dz));
      if (edge < 4) continue;
      int x = center.x() + (int) Math.round(4 * dx / edge);
      int z = center.z() + (int) Math.round(4 * dz / edge);
      if (!world.isChunkLoaded(x >> 4, z >> 4) || !safeAt(world, x, center.y(), z)) continue;
      Location post = new Location(world, x + 0.5, center.y(), z + 0.5);
      if (from.distanceSquared(post) < 1 || !player.hasLineOfSight(post.clone().add(0, 1.5, 0)))
        continue;
      var pathfinder = mob.getPathfinder();
      var path = pathfinder.hasPath() ? pathfinder.getCurrentPath() : null;
      var destination = path == null ? null : path.getFinalPoint();
      if (destination != null && post.distanceSquared(destination) < 1) return;
      pathfinder.moveTo(post, 1.1);
      return;
    }
  }

  private static boolean canNotice(Player player) {
    return player.getGameMode() != org.bukkit.GameMode.CREATIVE
        && player.getGameMode() != org.bukkit.GameMode.SPECTATOR
        && !player.isInvisible()
        && !player.isMarkedInvulnerable();
  }

  private Player nearestHunter(Mob source) {
    Location from = source.getLocation();
    Player nearest = null;
    double distance = (double) aggroRange * aggroRange;
    for (UUID id : data.roster(owner(source))) {
      Player candidate = Bukkit.getPlayer(id);
      if (!eligible(candidate, from.getWorld())
          || blocksCombat(source, candidate, true)
          || !canNotice(candidate)) continue;
      double next = candidate.getLocation().distanceSquared(from);
      if (next <= distance && source.hasLineOfSight(candidate)) {
        nearest = candidate;
        distance = next;
      }
    }
    return nearest;
  }

  private Set<UUID> contributors(Entity target) {
    Set<UUID> result = new HashSet<>();
    String saved =
        target.getPersistentDataContainer().get(contributorsKey, PersistentDataType.STRING);
    if (saved != null)
      for (String id : saved.split(";")) {
        try {
          result.add(UUID.fromString(id));
        } catch (IllegalArgumentException ignored) {
        }
      }
    return result;
  }

  private static void showBountySlain(Player player, Hunt hunt) {
    Component title = Component.text("Bounty Slain", hunt.rank().color);
    Component subtitle =
        Component.text("You've successfully slain " + hunt.contract().name(), NamedTextColor.WHITE);
    player.showTitle(Title.title(title, subtitle, SLAIN_TIMES));
    player.playSound(
        player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.MASTER, 1.0f, 1.0f);
  }

  @EventHandler(ignoreCancelled = true)
  public void protectFromFire(EntityCombustEvent event) {
    if (event.getClass() == EntityCombustEvent.class && owner(event.getEntity()) != null) {
      event.setCancelled(true);
    } else if (event instanceof EntityCombustByEntityEvent hit
        && event.getEntity() instanceof Mob mob
        && sameHunt(mob, damageActor(hit.getCombuster(), null))) {
      event.setCancelled(true);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void transform(EntityTransformEvent event) {
    if (owner(event.getEntity()) != null) {
      event.setCancelled(true);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void tame(org.bukkit.event.entity.EntityTameEvent event) {
    if (owner(event.getEntity()) != null) event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void portal(EntityPortalEvent event) {
    if (owner(event.getEntity()) != null) {
      event.setCancelled(true);
    }
  }

  @EventHandler
  public void unloaded(EntitiesUnloadEvent event) {
    boolean changed = false;
    try {
      for (Entity entity : event.getEntities()) {
        UUID owner = owner(entity);
        Hunt hunt = owner == null ? null : data.hunts.get(owner);
        if (hunt == null || hunt.complete() || !hunt.tracks(entity.getUniqueId())) continue;
        Hunt updated = checkpoint(owner, hunt, entity);
        if (updated == hunt) continue;
        if (!changed) {
          data.flushWrites();
          Hunt latest = data.hunts.get(owner);
          if (latest == null || latest.complete() || !latest.tracks(entity.getUniqueId())) continue;
          if (latest != hunt) updated = checkpoint(owner, latest, entity);
          if (updated == latest) continue;
        }
        data.hunts.put(owner, updated);
        changed = true;
      }
      if (changed) data.save();
    } catch (IOException error) {
      plugin.getLogger().severe("Could not save bounty target positions: " + error.getMessage());
    }
  }

  @EventHandler
  public void loaded(EntitiesLoadEvent event) {
    reconcile(event.getEntities());
  }

  private Hunt checkpoint(UUID owner, Hunt hunt, Entity entity) {
    boolean pack = hunt.contract().pack();
    int index = pack ? hunt.memberIndex(entity.getUniqueId()) : 0;
    Hunt updated = snapshot(hunt, index, entity, owner);
    Hall hall = data.halls.get(hunt.hall());
    if (hall == null || !hall.world().equals(entity.getWorld().getUID())) return updated;
    Point position = point(entity.getLocation());
    if (pack) {
      if (position.equals(hunt.members().get(index).position())) return updated;
      return updated.withMember(
          index, new MemberState(entity.getUniqueId(), position, false), hunt.site(), Set.of());
    }
    return position.equals(hunt.lastPosition())
        ? updated
        : updated.withTarget(position, hunt.target());
  }

  void reconcileLoaded() {
    for (World world : Bukkit.getWorlds()) reconcile(world.getEntities());
  }

  private void reconcile(java.util.Collection<? extends Entity> entities) {
    for (Entity entity : entities) {
      UUID owner = owner(entity);
      if (owner == null) {
        continue;
      }
      Hunt hunt = data.hunts.get(owner);
      if (hunt == null
          || hunt.complete()
          || !hunt.id()
              .toString()
              .equals(entity.getPersistentDataContainer().get(huntKey, PersistentDataType.STRING))
          || !hunt.tracks(entity.getUniqueId())
              && !entity.getPersistentDataContainer().has(helperKey)) {
        entity.remove();
      } else {
        if (entity instanceof Mob mob && blocksCombat(mob, mob.getTarget(), true))
          mob.setTarget(nearestHunter(mob));
        protectSpecies(entity);
        if (entity instanceof Zombie zombie) suppressNativeReinforcements(zombie);
        if (entity.getPersistentDataContainer().has(helperKey)) {
          var ids = helpers.computeIfAbsent(hunt.id(), ignored -> new ArrayList<>());
          if (!ids.contains(entity.getUniqueId())) ids.add(entity.getUniqueId());
        } else {
          int index = hunt.contract().pack() ? hunt.memberIndex(entity.getUniqueId()) : 0;
          restoreContributions(entity, hunt.contributions().get(index));
        }
      }
    }
  }

  void cleanFight(UUID owner, Hunt hunt) {
    for (UUID member : data.roster(owner)) {
      Player player = Bukkit.getPlayer(member);
      if (player != null) hideBar(player);
    }
    nextStrikes.remove(hunt.id());
    nextAbilityMember.remove(hunt.id());
    List<UUID> minions = helpers.remove(hunt.id());
    if (minions != null) {
      for (UUID uuid : minions) {
        Entity entity = Bukkit.getEntity(uuid);
        if (entity != null) {
          entity.remove();
        }
      }
    }
  }

  boolean recover(UUID owner) {
    owner = data.leaderOf(owner);
    Hunt hunt = data.hunts.get(owner);
    if (hunt == null || hunt.complete() || settling(hunt) || !data.halls.containsKey(hunt.hall()))
      return false;
    Hunt updated = hunt;
    List<Entity> previous = new ArrayList<>();
    World world = Bukkit.getWorld(data.halls.get(hunt.hall()).world());
    for (UUID id : hunt.entities()) {
      int index = hunt.contract().pack() ? hunt.memberIndex(id) : 0;
      Entity mob = Bukkit.getEntity(id);
      if (mob == null) {
        // Older saves only have the damage ledger in the entity's chunk.
        if (world == null) return false;
        Point last =
            hunt.contract().pack() ? hunt.members().get(index).position() : hunt.lastPosition();
        if (last == null) last = hunt.site();
        if (last != null && world.isChunkGenerated(last.x() >> 4, last.z() >> 4)) {
          for (Entity entity : world.getChunkAt(last.x() >> 4, last.z() >> 4).getEntities())
            if (id.equals(entity.getUniqueId())) {
              mob = entity;
              break;
            }
        }
      }
      if (mob != null) {
        updated = snapshot(updated, index, mob, owner);
        previous.add(mob);
      }
    }
    if (!save(owner, hunt, updated.resetMembers())) return false;
    cleanFight(owner, hunt);
    previous.forEach(Entity::remove);
    return true;
  }

  void hideBar(Player player) {
    completionUntil.remove(player.getUniqueId());
    BossBar bar = bars.remove(player.getUniqueId());
    if (bar != null) {
      player.hideBossBar(bar);
    }
  }

  void shutdown() throws IOException {
    for (Player player : Bukkit.getOnlinePlayers()) {
      hideBar(player);
    }
    for (var entry : data.hunts.entrySet()) {
      Hunt hunt = entry.getValue();
      for (UUID id : hunt.entities()) {
        Mob mob = resolve(id);
        if (mob != null) hunt = checkpoint(entry.getKey(), hunt, mob);
      }
      entry.setValue(hunt);
    }
    data.save();
  }

  private boolean settling(Hunt hunt) {
    return settlingHunts.containsKey(hunt.id())
        || (!pendingDeaths.isEmpty()
            && hunt.entities().stream().anyMatch(pendingDeaths::containsKey));
  }

  private boolean save(UUID owner, Hunt expected, Hunt replacement) {
    if (settling(expected)) return false;
    try {
      return data.replaceHunt(owner, expected, replacement);
    } catch (IOException error) {
      plugin.getLogger().severe("Could not write bounty state: " + error.getMessage());
      return false;
    }
  }

  private void tag(Mob mob, UUID owner, UUID hunt, boolean helper) {
    mob.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, owner.toString());
    mob.getPersistentDataContainer().set(huntKey, PersistentDataType.STRING, hunt.toString());
    if (helper) {
      mob.getPersistentDataContainer().set(helperKey, PersistentDataType.BYTE, (byte) 1);
    }
  }

  private UUID owner(Entity mob) {
    return MarkAndMantle.readUuid(mob.getPersistentDataContainer(), ownerKey);
  }

  static boolean near(Location location, Point point, int area) {
    double dx = location.getX() - point.x();
    double dz = location.getZ() - point.z();
    return dx * dx + dz * dz <= area * area;
  }

  static Point point(Location location) {
    return new Point(location.getBlockX(), location.getBlockY(), location.getBlockZ());
  }

  static Location pointLocation(World world, Point point) {
    return new Location(world, point.x() + 0.5, point.y(), point.z() + 0.5);
  }
}
