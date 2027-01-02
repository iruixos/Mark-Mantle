package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

final class GuildTraders implements Listener {
  private static final NamespacedKey TRADER = MarkAndMantle.guildKey("guild-trader");
  private static final int POST_RADIUS = 3;

  private record Post(WanderingTrader npc, Location location) {}

  private final Map<String, Post> traders = new HashMap<>();
  private final Set<String> refreshing = new HashSet<>();
  private final GuildData data;
  private final Predicate<Hall> active;
  private final StructureProtection protection;
  private GuildTraderShop shop;
  private boolean stopped;

  void install(GuildTraderShop replacement) {
    shop = replacement;
  }

  GuildTraders(GuildData data, Predicate<Hall> active, GuildTraderShop shop,
      StructureProtection protection) {
    this.data = data;
    this.protection = protection;
    this.active = active;
    this.shop = shop;
  }

  void start(MarkAndMantle plugin) {
    Bukkit.getPluginManager().registerEvents(this, plugin);
    Bukkit.getScheduler().runTaskTimer(plugin, this::refresh, 1L, 40L);
  }

  void refresh() {
    if (stopped) return;
    for (String id : List.copyOf(traders.keySet())) if (!data.halls.containsKey(id)) retire(id);
    for (Hall hall : List.copyOf(data.halls.values())) ensure(hall);
  }

  void ensure(Hall hall) {
    // Spawning and removing entities can synchronously dispatch plugin events.
    if (stopped || !hall.equals(data.halls.get(hall.id())) || !refreshing.add(hall.id())) return;
    try {
      reconcile(hall);
    } finally {
      refreshing.remove(hall.id());
    }
  }

  private void reconcile(Hall hall) {
    World world = Bukkit.getWorld(hall.world());
    Point local = hall.layout().trader;
    Point post = hall.at(local);
    if (world == null || !loaded(world, post)) {
      retire(hall.id());
      return;
    }
    var current = traders.get(hall.id());
    // An earlier runtime can leave a tagged trader standing on a fallback tile.
    // Remove those before testing occupancy, even if our own trader is healthy.
    var posts =
        new BoundingBox(
            post.x() - POST_RADIUS,
            post.y(),
            post.z() - POST_RADIUS,
            post.x() + POST_RADIUS + 1,
            post.y() + 3,
            post.z() + POST_RADIUS + 1);
    for (Entity extra :
        world.getNearbyEntities(
            posts,
            entity ->
                entity instanceof WanderingTrader
                    && (current == null || !entity.equals(current.npc))
                    && hall.id()
                        .equals(
                            entity
                                .getPersistentDataContainer()
                                .get(TRADER, PersistentDataType.STRING)))) {
      extra.remove();
    }
    if (stopped || !active.test(hall)) {
      retire(hall.id());
      return;
    }
    if (current != null && current.npc.isValid()) {
      var at = current.location;
      Point ground = new Point(at.getBlockX(), post.y(), at.getBlockZ());
      if (world.equals(current.npc.getWorld())
          && loaded(world, ground)
          && current.npc.getLocation().distanceSquared(at) < .0001
          && HallBuilder.standingHeight(world, ground) == at.getY()) return;
    }
    retire(hall.id());
    // A nearby open tile can serve a customized hall without moving any of its blocks.
    for (int radius = 0; radius <= POST_RADIUS; radius++) {
      for (int dx = -radius; dx <= radius; dx++)
        for (int dz = -radius; dz <= radius; dz++) {
          if (Math.abs(dx) + Math.abs(dz) != radius) continue;
          int across = local.x() + dx;
          int row = local.z() + dz;
          if (!hall.layout().traderArea(across, row)) continue;
          var spot = new Point(across, local.y(), row);
          if (spot.equals(hall.layout().receptionist)) continue;
          var point = hall.at(spot);
          if (!loaded(world, point)) continue;
          double y = HallBuilder.standingHeight(world, point);
          if (Double.isNaN(y)) continue;
          var at = new Location(world, point.x() + .5, y, point.z() + .5);
          var body =
              new BoundingBox(
                  at.getX() - .3,
                  at.getY(),
                  at.getZ() - .3,
                  at.getX() + .3,
                  at.getY() + 1.95,
                  at.getZ() + .3);
          if (!world.getNearbyEntities(body, entity -> entity instanceof LivingEntity).isEmpty())
            continue;
          if (hall.layout() == HallLayout.RED_MESA) {
            Point door = hall.at(RedMesaLodge.MEETING_DOOR);
            at.setDirection(new Vector(door.x() - point.x(), 0, door.z() - point.z()));
          } else {
            at.setDirection(hall.facing().direction(-Integer.signum(across), 0).getDirection());
          }
          var trader =
              world.spawn(
                  at,
                  WanderingTrader.class,
                  npc -> {
                    if (hall.layout() == HallLayout.RED_MESA) npc.setBodyYaw(at.getYaw());
                    npc.getPersistentDataContainer()
                        .set(TRADER, PersistentDataType.STRING, hall.id());
                    npc.customName(Component.text("Guild Trader", NamedTextColor.GOLD));
                    npc.setCustomNameVisible(true);
                    npc.setAI(false);
                    npc.setGravity(false);
                    npc.setInvulnerable(true);
                    npc.setCollidable(false);
                    npc.setCanPickupItems(false);
                    npc.setCanDrinkPotion(false);
                    npc.setCanDrinkMilk(false);
                    npc.setDespawnDelay(0);
                    npc.setPersistenceRequired(true);
                    npc.setPersistent(false);
                  });
          // Spawn listeners can remove a hall or stop the plugin before spawn returns.
          if (!stopped
              && trader.isValid()
              && hall.equals(data.halls.get(hall.id()))
              && active.test(hall)) traders.put(hall.id(), new Post(trader, at));
          else trader.remove();
          return;
        }
    }
  }

  private static boolean loaded(World world, Point point) {
    int x = point.x() >> 4, z = point.z() >> 4;
    return world.isChunkLoaded(x, z) && world.getChunkAt(x, z).isEntitiesLoaded();
  }

  void retire(String id) {
    var trader = traders.remove(id);
    if (trader != null) trader.npc.remove();
  }

  void stop() {
    stopped = true;
    List.copyOf(traders.keySet()).forEach(this::retire);
  }

  private static boolean isTrader(Entity entity) {
    return entity instanceof WanderingTrader
        && entity.getPersistentDataContainer().has(TRADER, PersistentDataType.STRING);
  }

  private boolean withinReach(Player player, String id, Entity trader) {
    Hall hall = data.halls.get(id);
    Post post = traders.get(id);
    return hall != null
        && active.test(hall)
        && post != null
        && trader.equals(post.npc)
        && trader.isValid()
        && GuildAccess.canTransact(player)
        && player.getWorld().equals(trader.getWorld())
        && player.getLocation().distanceSquared(trader.getLocation()) <= 64
        && protection.canTrade(player, trader);
  }

  @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
  public void interact(PlayerInteractEntityEvent event) {
    Entity target = event.getRightClicked();
    if (!isTrader(target)) return;
    var trader = (WanderingTrader) target;
    event.setCancelled(true);
    Player player = event.getPlayer();
    if (event.getHand() != EquipmentSlot.HAND
        || !player.hasPermission(MarkAndMantle.USE_PERMISSION)
        || player.getOpenInventory().getTopInventory().getHolder(false) instanceof GuildInventory)
      return;
    String id = trader.getPersistentDataContainer().get(TRADER, PersistentDataType.STRING);
    if (!withinReach(player, id, trader)) return;
    var opened = shop;
    opened.open(
        player,
        trader,
        () -> {
          if (opened != shop) {
            player.closeInventory();
            player.sendMessage(
                Component.text(
                    "Trader offers changed. Reopen the shop for current prices.",
                    NamedTextColor.YELLOW));
            return false;
          }
          if (withinReach(player, id, trader)) return true;
          player.closeInventory();
          player.sendMessage(
              Component.text("Visit the Guild Trader to make a purchase.", NamedTextColor.YELLOW));
          return false;
        });
  }

  @EventHandler(ignoreCancelled = true)
  public void interactAt(PlayerInteractAtEntityEvent event) {
    interact(event);
  }

  @EventHandler(ignoreCancelled = true)
  public void damage(EntityDamageEvent event) {
    if (isTrader(event.getEntity())) event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void mount(EntityMountEvent event) {
    if (isTrader(event.getEntity())) event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void transform(EntityTransformEvent event) {
    if (isTrader(event.getEntity())) event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void leash(PlayerLeashEntityEvent event) {
    if (isTrader(event.getEntity())) event.setCancelled(true);
  }
}
