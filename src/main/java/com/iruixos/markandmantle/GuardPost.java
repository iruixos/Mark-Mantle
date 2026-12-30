package com.iruixos.markandmantle;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import java.util.EnumSet;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.EntityEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Idle behaviour for one guard. Its post is the actual safe spawn, including any fallback offset. */
final class GuardPost implements Goal<IronGolem> {
  private static final GoalKey<IronGolem> KEY =
      GoalKey.of(IronGolem.class, MarkAndMantle.guildKey("guard-entrance"));
  private static final NamespacedKey POPPY_DAY = MarkAndMantle.guildKey("last-poppy-day");
  private static final int WANDER_RADIUS = 20;
  private static final int RETRY_TICKS = 20;
  private static final int OFFER_TICKS = 200;
  static final int GREETING_RADIUS = 4;

  final IronGolem guard;
  private final Location home;
  private int lastAttempt = -RETRY_TICKS;
  private boolean returning;
  private boolean walking;
  private boolean chasingCreeper;
  private Player guest;
  private int remaining;

  GuardPost(IronGolem guard, Location home) {
    this.guard = guard;
    this.home = home.clone();
  }

  void fight() {
    returning = true;
    withdraw();
  }

  void chasingCreeper(boolean chasing) {
    chasingCreeper = chasing;
    if (chasing) fight();
  }

  private boolean idle() {
    return !chasingCreeper && guard.getTarget() == null && home.getWorld().equals(guard.getWorld());
  }

  private boolean needsReturn() {
    double distance = guard.getLocation().distanceSquared(home);
    if (distance <= 2 * 2) returning = false;
    else if (distance >= WANDER_RADIUS * WANDER_RADIUS) returning = true;
    return returning;
  }

  public GoalKey<IronGolem> getKey() {
    return KEY;
  }

  public EnumSet<GoalType> getTypes() {
    return EnumSet.of(GoalType.MOVE, GoalType.LOOK);
  }

  public boolean shouldActivate() {
    return idle()
        && (guest != null
            || (needsReturn()
                && guard.getTicksLived() - lastAttempt >= RETRY_TICKS
                && home.getWorld().isChunkLoaded(home.getBlockX() >> 4, home.getBlockZ() >> 4)));
  }

  public boolean shouldStayActive() {
    return idle() && (guest != null || (walking && needsReturn() && guard.getPathfinder().hasPath()));
  }

  public void start() {
    if (guest != null) {
      guard.getPathfinder().stopPathfinding();
      return;
    }
    lastAttempt = guard.getTicksLived();
    walking = guard.getPathfinder().moveTo(home, 1.0);
  }

  public void tick() {
    if (guest != null && idle()) guard.lookAt(guest);
  }

  public void stop() {
    if (walking) guard.getPathfinder().stopPathfinding();
    walking = false;
    withdraw();
  }

  // Use the main world's dawn for every hall, even when players travel between dimensions.
  private static long day() {
    return Math.floorDiv(Bukkit.getWorlds().getFirst().getFullTime(), 24000L);
  }

  private static boolean available(Player player) {
    Long last = player.getPersistentDataContainer().get(POPPY_DAY, PersistentDataType.LONG);
    return last == null || last < day();
  }

  private boolean near(Player player) {
    return player.isOnline()
        && !player.isDead()
        && !player.isInvisible()
        && player.getGameMode() != GameMode.SPECTATOR
        && player.hasPermission(MarkAndMantle.USE_PERMISSION)
        && player.getWorld().equals(guard.getWorld())
        && player.getLocation().distanceSquared(guard.getLocation()) <= GREETING_RADIUS * GREETING_RADIUS
        && player.canSee(guard)
        && guard.hasLineOfSight(player);
  }

  void greet(Player player) {
    if (guest != null || !idle() || needsReturn() || !near(player) || !available(player)) return;
    guest = player;
    remaining = OFFER_TICKS;
    // Only the intended recipient sees the prompt and the native golem gesture.
    player.sendEntityEffect(EntityEffect.IRON_GOLEM_ROSE, guard);
    player.sendActionBar(
        Component.text("The Guild Guard offers you a poppy. Right-click to accept.", NamedTextColor.GOLD));
  }

  void checkGreeting() {
    if (guest != null && (--remaining <= 0 || !idle() || !near(guest))) withdraw();
  }

  void withdraw() {
    if (guest == null) return;
    Player previous = guest;
    guest = null;
    if (previous.isOnline() && guard.isValid() && previous.getWorld().equals(guard.getWorld()))
      previous.sendEntityEffect(EntityEffect.IRON_GOLEM_SHEATH, guard);
  }

  boolean accept(Player player) {
    if (guest != player) return false;
    if (!guard.isValid() || !idle() || !near(player) || !available(player)) {
      withdraw();
      return false;
    }
    if (!player.getInventory().addItem(new ItemStack(Material.POPPY)).isEmpty()) {
      player.sendActionBar(Component.text("Make room for the poppy and try again.", NamedTextColor.YELLOW));
      return true;
    }
    player.getPersistentDataContainer().set(POPPY_DAY, PersistentDataType.LONG, day());
    withdraw();
    player.sendActionBar(Component.text("You received a poppy.", NamedTextColor.GREEN));
    return true;
  }

  void remove() {
    withdraw();
    guard.remove();
  }
}
