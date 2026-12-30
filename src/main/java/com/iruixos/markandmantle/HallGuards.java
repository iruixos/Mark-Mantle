package com.iruixos.markandmantle;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent.TargetReason;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

final class HallGuards implements Listener {
  private static final NamespacedKey GUARD = MarkAndMantle.guildKey("hall-guard");
  private static final int PATROL_RADIUS = 24;
  private static final double DAMAGE = 100.0;
  private static final List<Integer> POST_WIDTHS = List.of(3, 5, 7);
  private static final List<Integer> POST_ROWS = List.of(-2, -4, 0, 2);
  // The Tideglass exchange opens at row 18 onto the wharf at rows 19 and 20.
  private static final List<Integer> AFT_ROWS = List.of(20, 19);
  private static final List<Integer> AFT_WIDTHS = List.of(3, -3, 5, -5, 2, -2, 4, -4);
  private static final List<Integer> FLOOR_OFFSETS = List.of(0, 1, -1, 2, -2, 3, -3);
  private final Map<String, GuardPost[]> pairs = new HashMap<>();
  private final BooleanSupplier greeting;
  private Set<UUID> nearby = Set.of();
  private int greetingTick;
  private final List<IronGolem> addedGuards = new ArrayList<>();
  private final GuildData data;
  private final Predicate<Hall> active;
  private boolean patrolling;
  private boolean stopped;

  HallGuards(GuildData data, Predicate<Hall> active) {
    this(data, active, () -> ThreadLocalRandom.current().nextInt(20) == 0);
  }

  HallGuards(GuildData data, Predicate<Hall> active, BooleanSupplier greeting) {
    this.greeting = greeting;
    this.data = data;
    this.active = active;
  }

  void start(MarkAndMantle plugin) {
    Bukkit.getPluginManager().registerEvents(this, plugin);
    sweepLoadedGuards();
    Bukkit.getScheduler().runTaskTimer(plugin, this::patrol, 1L, 40L);
    Bukkit.getScheduler().runTaskTimer(plugin, this::checkSight, 1L, 1L);
  }

  void sweepLoadedGuards() {
    for (World world : Bukkit.getWorlds()) {
      world.getEntitiesByClass(IronGolem.class).forEach(this::removeIfUnowned);
    }
  }

  @EventHandler
  public void added(EntityAddToWorldEvent event) {
    if (event.getEntity() instanceof IronGolem golem && guard(golem)) addedGuards.add(golem);
  }

  private GuardPost post(IronGolem golem) {
    String id = golem.getPersistentDataContainer().get(GUARD, PersistentDataType.STRING);
    var posts = pairs.get(id);
    if (posts != null)
      for (GuardPost post : posts) if (post != null && post.guard == golem) return post;
    return null;
  }

  private void removeIfUnowned(IronGolem golem) {
    if (guard(golem) && post(golem) == null) golem.remove();
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void interact(PlayerInteractEntityEvent event) {
    if (event.getHand() != EquipmentSlot.HAND || !(event.getRightClicked() instanceof IronGolem golem))
      return;
    GuardPost post = post(golem);
    if (post != null && post.accept(event.getPlayer())) event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void interactAt(PlayerInteractAtEntityEvent event) {
    interact(event);
  }

  private void checkAddedGuards() {
    if (addedGuards.isEmpty()) return;
    // Finish the add/chunk-load callback before inspecting or removing its entities.
    var added = List.copyOf(addedGuards);
    addedGuards.clear();
    added.forEach(this::removeIfUnowned);
  }

  void checkSight() {
    checkAddedGuards();
    if (pairs.isEmpty()) {
      nearby = Set.of();
      return;
    }
    boolean scan = ++greetingTick % 10 == 0;
    Set<UUID> here = scan ? new HashSet<>() : null;
    for (var pair : pairs.values()) {
      for (var post : pair) {
        if (post == null || !post.guard.isValid()) continue;
        watch(post);
        post.checkGreeting();
        if (scan) checkPassersby(post, here);
      }
    }
    if (scan) nearby = here;
  }

  // One roll per approach, including where two guards' greeting areas overlap.
  private void checkPassersby(GuardPost post, Set<UUID> here) {
    var at = post.guard.getLocation();
    int radius = GuardPost.GREETING_RADIUS;
    for (Player player : at.getWorld().getNearbyPlayers(at, radius)) {
      UUID id = player.getUniqueId();
      if (player.getLocation().distanceSquared(at) <= radius * radius
          && here.add(id)
          && !nearby.contains(id)
          && greeting.getAsBoolean()) post.greet(player);
    }
  }

  private static void watch(GuardPost post) {
    var guard = post.guard;
    var target = guard.getTarget();
    if (target == null) return;
    post.fight();
    if (!visibleEnemy(guard, target)) {
      guard.setTarget(null);
      guard.getPathfinder().stopPathfinding();
    }
  }

  void patrol() {
    if (patrolling || stopped) return;
    patrolling = true;
    try {
      checkAddedGuards();
      patrolHalls();
    } finally {
      patrolling = false;
    }
  }

  private void patrolHalls() {
    for (var id : List.copyOf(pairs.keySet())) {
      if (!data.halls.containsKey(id)) retire(id);
    }
    for (Hall hall : List.copyOf(data.halls.values())) {
      if (stopped) return;
      World world = Bukkit.getWorld(hall.world());
      if (world == null || !active.test(hall) || !entitiesLoaded(world, hall.x(), hall.z())) {
        retire(hall.id());
        continue;
      }
      var middle = hall.at(new Point(0, 1, hall.layout().back / 2));
      var center = new Location(world, middle.x() + 0.5, middle.y(), middle.z() + 0.5);
      var enemies =
          world.getNearbyLivingEntities(
              center,
              PATROL_RADIUS,
              target ->
                  hostile(target)
                      && !(target instanceof Creeper)
                      && target.getLocation().distanceSquared(center)
                          <= PATROL_RADIUS * PATROL_RADIUS);
      var guards = pairs.computeIfAbsent(hall.id(), ignored -> new GuardPost[2]);
      for (int slot = 0; slot < guards.length; slot++) {
        if (pairs.get(hall.id()) != guards) break;
        var post = guards[slot];
        if (post != null
            && (!post.guard.isValid() || !world.equals(post.guard.getWorld()))) {
          guards[slot] = null;
          post.remove();
          post = null;
        }
        if (post == null) {
          var feet = findPost(world, hall, slot);
          if (feet != null && pairs.get(hall.id()) == guards)
            post = spawn(world, feet, hall, center, guards, slot);
        }
        if (post == null || !post.guard.isValid()) continue;
        watch(post);
        // The patrol radius limits new encounters. Do not abandon a visible quarry at its edge.
        var sentry = post.guard;
        if (sentry.getTarget() != null) continue;
        var location = sentry.getLocation();
        var nearest =
            enemies.stream()
                .filter(e -> visibleEnemy(sentry, e))
                .min(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(location)))
                .orElse(null);
        if (nearest != null) {
          post.fight();
          sentry.setTarget(nearest);
        }
      }
    }
  }

  private static boolean entitiesLoaded(World world, int x, int z) {
    return world.isChunkLoaded(x >> 4, z >> 4)
        && world.getChunkAt(x >> 4, z >> 4).isEntitiesLoaded();
  }

  private static Location findPost(World world, Hall hall, int slot) {
    boolean aft = hall.layout() == HallLayout.TIDEGLASS && slot == 1;
    for (int row : aft ? AFT_ROWS : POST_ROWS) {
      for (int across : aft ? AFT_WIDTHS : POST_WIDTHS) {
        var p = hall.at(new Point(slot == 0 ? -across : across, 0, row));
        if (!entitiesLoaded(world, p.x() - 1, p.z() - 1)
            || !entitiesLoaded(world, p.x() + 1, p.z() + 1)
            || !entitiesLoaded(world, p.x() - 1, p.z() + 1)
            || !entitiesLoaded(world, p.x() + 1, p.z() - 1)) continue;
        for (int dy : FLOOR_OFFSETS) {
          int y = p.y() + dy;
          if (y <= world.getMinHeight() || y + 3 > world.getMaxHeight()) continue;
          var feet = new Location(world, p.x() + 0.5, y, p.z() + 0.5);
          var body =
              new BoundingBox(
                  feet.getX() - 0.7,
                  y,
                  feet.getZ() - 0.7,
                  feet.getX() + 0.7,
                  y + 2.7,
                  feet.getZ() + 0.7);
          if (world.getWorldBorder().isInside(feet)
              && world
                  .getBlockAt(p.x(), y - 1, p.z())
                  .getBlockData()
                  .isFaceSturdy(BlockFace.UP, BlockSupport.CENTER)
              && !feet.getBlock().isLiquid()
              && !world.hasCollisionsIn(body)
              && world.getNearbyEntities(body, e -> e instanceof LivingEntity).isEmpty())
            return feet;
        }
      }
    }
    return null;
  }

  private GuardPost spawn(
      World world, Location post, Hall hall, Location center, GuardPost[] pair, int slot) {
    boolean ready = false;
    try {
      IronGolem guard =
          world.spawn(
              post,
              IronGolem.class,
              golem -> {
                // Publish the owner before Paper dispatches synchronous spawn/add events.
                pair[slot] = new GuardPost(golem, post);
                golem.getPersistentDataContainer().set(GUARD, PersistentDataType.STRING, hall.id());
                golem.customName(Component.text("Guild Guard"));
                golem.setPlayerCreated(true);
                golem.setInvulnerable(true);
                golem.setPersistent(false);
                golem.setPersistenceRequired(true);
                golem.setCanPickupItems(false);
                golem.setCollidable(false);
              });
      if (!guard.isValid() || pairs.get(hall.id()) != pair) return null;
      var home = pair[slot];
      Bukkit.getMobGoals().addGoal(guard, 0, new CreeperWatch(home, center));
      Bukkit.getMobGoals().addGoal(guard, 1, home);
      ready = true;
      return home;
    } finally {
      if (!ready && pair[slot] != null) {
        pair[slot].remove();
        pair[slot] = null;
      }
    }
  }

  // Vanilla golems explicitly exclude creepers from both targeting and their melee goal.
  private static final class CreeperWatch implements Goal<IronGolem> {
    private static final GoalKey<IronGolem> KEY =
        GoalKey.of(IronGolem.class, MarkAndMantle.guildKey("guard-creeper"));
    private final GuardPost post;
    private final IronGolem guard;
    private final Location center;
    private Creeper target;
    private Creeper unreachable;
    private int pathFailure;
    private int lastScan = -10, lastPath = -10, lastStrike = -20;

    CreeperWatch(GuardPost post, Location center) {
      this.post = post;
      this.guard = post.guard;
      this.center = center;
    }

    public GoalKey<IronGolem> getKey() {
      return KEY;
    }

    public EnumSet<GoalType> getTypes() {
      return EnumSet.of(GoalType.MOVE, GoalType.LOOK);
    }

    private boolean inRange(LivingEntity entity, int radius) {
      return entity.isValid()
          && !entity.isDead()
          && center.getWorld().equals(entity.getWorld())
          && entity.getLocation().distanceSquared(center) <= radius * radius;
    }

    public boolean shouldActivate() {
      int now = guard.getTicksLived();
      if (now - lastScan < 5 || !guard.isValid() || !center.getWorld().equals(guard.getWorld()))
        return false;
      lastScan = now;
      var at = guard.getLocation();
      if (now - pathFailure >= 40) unreachable = null;
      var nearest =
          at
              .getWorld()
              .getNearbyEntitiesByType(
                  Creeper.class,
                  center,
                  PATROL_RADIUS,
                  c -> c != unreachable && inRange(c, PATROL_RADIUS) && visibleEnemy(guard, c))
              .stream()
              .min(Comparator.comparingDouble(c -> c.getLocation().distanceSquared(at)))
              .orElse(null);
      if (nearest == null) return false;
      var event = new EntityTargetLivingEntityEvent(guard, nearest, TargetReason.CLOSEST_ENTITY);
      if (!event.callEvent() || event.getTarget() != nearest) return false;
      target = nearest;
      return true;
    }

    public boolean shouldStayActive() {
      return target != null
          && guard.isValid()
          && center.getWorld().equals(guard.getWorld())
          && visibleEnemy(guard, target);
    }

    public void start() {
      post.chasingCreeper(true);
      lastPath = guard.getTicksLived() - 10;
    }

    public void tick() {
      if (!shouldStayActive()) return;
      guard.lookAt(target);
      int now = guard.getTicksLived();
      if (guard.getLocation().distanceSquared(target.getLocation()) <= 2.5 * 2.5) {
        if (now - lastStrike >= 20) {
          lastStrike = now;
          guard.attack(target);
        }
      } else if (now - lastPath >= 5) {
        lastPath = now;
        if (!guard.getPathfinder().moveTo(target, 1.1)) {
          unreachable = target;
          pathFailure = now;
          target = null;
        }
      }
    }

    public void stop() {
      post.chasingCreeper(false);
      guard.getPathfinder().stopPathfinding();
      target = null;
    }
  }

  void retire(String id) {
    var guards = pairs.remove(id);
    if (guards != null) for (var guard : guards) if (guard != null) guard.remove();
  }

  void stop() {
    stopped = true;
    List.copyOf(pairs.keySet()).forEach(this::retire);
    checkAddedGuards();
  }

  private static boolean guard(Entity entity) {
    return entity instanceof IronGolem
        && entity.getPersistentDataContainer().has(GUARD, PersistentDataType.STRING);
  }

  private static boolean hostile(Entity target) {
    return target instanceof Enemy && !(target instanceof Player);
  }

  private static boolean visibleEnemy(IronGolem guard, Entity target) {
    return hostile(target)
        && target instanceof LivingEntity mob
        && mob.isValid()
        && !mob.isDead()
        && !mob.isInvisible()
        && guard.getWorld().equals(mob.getWorld())
        && guard.hasLineOfSight(mob);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void target(EntityTargetLivingEntityEvent event) {
    if (guard(event.getEntity())
        && event.getTarget() != null
        && !visibleEnemy((IronGolem) event.getEntity(), event.getTarget()))
      event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void damage(EntityDamageEvent event) {
    if (guard(event.getEntity())) event.setCancelled(true);
    else if (event instanceof EntityDamageByEntityEvent attack) {
      Entity actor =
          guard(attack.getDamager())
              ? attack.getDamager()
              : attack.getDamageSource().getCausingEntity();
      if (guard(actor)) {
        if (visibleEnemy((IronGolem) actor, event.getEntity())) {
          var post = post((IronGolem) actor);
          if (post != null) post.fight();
          event.setDamage(DAMAGE);
        } else event.setCancelled(true);
      }
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void knockback(EntityPushedByEntityAttackEvent event) {
    if (guard(event.getPushedBy())
        && !visibleEnemy((IronGolem) event.getPushedBy(), event.getEntity()))
      event.setCancelled(true);
  }
}
