package com.iruixos.markandmantle;

import com.destroystokyo.paper.event.block.AnvilDamagedEvent;
import io.papermc.paper.event.player.PlayerBedFailEnterEvent;
import io.papermc.paper.event.player.PlayerItemFrameChangeEvent;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Barrel;
import org.bukkit.block.BlastFurnace;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Gate;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.Event.Result;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.inventory.HopperInventorySearchEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;

final class HallProtection implements Listener {
  static final String BYPASS = "markandmantle.hall.bypass";
  static final String USAGE = "/mam guildhall maintenance <on|off|status>";
  final HallRegions regions = new HallRegions();
  private final HallRegions suspended = new HallRegions();
  private final HallRegions approaches = new HallRegions();

  void index(GuildData.Hall hall, boolean readOnly) {
    remove(hall);
    regions.add(hall);
    approaches.addApproach(hall);
    if (readOnly) suspended.add(hall);
  }

  void remove(GuildData.Hall hall) {
    regions.remove(hall);
    suspended.remove(hall);
    approaches.remove(hall);
  }

  // Even a fully lit template can border a dark bank, a cave opening or deep water.
  // Leave players, spawners, commands, scripted encounters and raid mechanics alone.
  @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
  public void ambientSpawn(CreatureSpawnEvent event) {
    if (!(event.getEntity() instanceof org.bukkit.entity.Enemy)) return;
    switch (event.getSpawnReason()) {
      case NATURAL, CHUNK_GEN, JOCKEY, PATROL, REINFORCEMENTS, VILLAGE_INVASION -> {
        Location p = event.getLocation();
        if (approaches.contains(p.getWorld().getUID(), p.getBlockX(), p.getBlockY(), p.getBlockZ()))
          event.setCancelled(true);
      }
      default -> {}
    }
  }

  private final Set<UUID> maintenance = new HashSet<>();
  private final boolean publicStorage;
  private final Predicate<Inventory> rewardCache;
  private Predicate<Block> recyclingButton = block -> false;

  void recyclingButton(Predicate<Block> test) {
    recyclingButton = test;
  }

  HallProtection(boolean publicStorage, Predicate<Inventory> rewardCache) {
    this.publicStorage = publicStorage;
    this.rewardCache = rewardCache;
  }

  boolean editing(Player player) {
    return player != null
        && maintenance.contains(player.getUniqueId())
        && player.hasPermission(BYPASS);
  }

  // LWC's NORMAL interaction handler dispatches "create" for either mouse button.
  // Cancelling that click at LOWEST leaves ordinary reads and existing lock ACLs intact.
  static boolean lockCreation(Player player) {
    var other = org.bukkit.Bukkit.getPluginManager().getPlugin("LWC");
    if (other == null) return false;
    if (!other.isEnabled()) return true;
    try {
      Object lwc = other.getClass().getMethod("getLWC").invoke(other);
      Object user = lwc.getClass().getMethod("wrapPlayer", CommandSender.class).invoke(lwc, player);
      return (boolean) user.getClass().getMethod("hasAction", String.class).invoke(user, "create");
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      return true;
    }
  }

  void maintenance(CommandSender sender, String[] args) {
    if (!(sender instanceof Player player) || !player.hasPermission(BYPASS)) {
      sender.sendMessage(
          Component.text("Hall maintenance requires an in-game builder with " + BYPASS + "."));
      return;
    }
    String mode = args.length == 1 ? "status" : args[1];
    if (args.length > 2) {
      player.sendMessage(Component.text(USAGE));
      return;
    }
    if (mode.equalsIgnoreCase("on")) maintenance.add(player.getUniqueId());
    else if (mode.equalsIgnoreCase("off")) maintenance.remove(player.getUniqueId());
    else if (!mode.equalsIgnoreCase("status")) {
      player.sendMessage(Component.text(USAGE));
      return;
    }
    player.sendMessage(
        Component.text("Your hall maintenance mode is " + (editing(player) ? "on." : "off.")));
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    maintenance.remove(e.getPlayer().getUniqueId());
  }

  boolean maintenanceAt(Block block, Player player) {
    return editing(player) && !suspended.contains(block);
  }

  boolean guarded(Block block, Player player) {
    return regions.contains(block) && !maintenanceAt(block, player);
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void breakBlock(BlockBreakEvent e) {
    if (guarded(e.getBlock(), e.getPlayer())) {
      e.setCancelled(true);
      e.getPlayer().sendActionBar(Component.text("This guild hall is protected."));
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void place(BlockPlaceEvent e) {
    if (guarded(e.getBlockPlaced(), e.getPlayer())
        || e instanceof BlockMultiPlaceEvent multi
            && multi.getReplacedBlockStates().stream()
                .anyMatch(state -> guarded(state.getBlock(), e.getPlayer()))) {
      e.setCancelled(true);
      e.getPlayer().sendActionBar(Component.text("This guild hall is protected."));
    }
  }

  private boolean touches(List<BlockState> blocks) {
    return blocks.stream().anyMatch(state -> regions.contains(state.getBlock()));
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void harvest(PlayerHarvestBlockEvent event) {
    if (guarded(event.getHarvestedBlock(), event.getPlayer())) event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void empty(PlayerBucketEmptyEvent e) {
    if (guarded(e.getBlock(), e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void fill(PlayerBucketFillEvent e) {
    if (guarded(e.getBlock(), e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void sign(SignChangeEvent e) {
    if (guarded(e.getBlock(), e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler
  public void interact(PlayerInteractEvent e) {
    Block block = e.getClickedBlock();
    if (block == null || !guarded(block, e.getPlayer())) return;
    if (suspended.contains(block)) {
      e.setCancelled(true);
      return;
    }
    if (e.getAction() == Action.PHYSICAL) {
      if (block.getType() == Material.FARMLAND || block.getType() == Material.TURTLE_EGG)
        e.setCancelled(true);
      return;
    }
    if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
    // Deny direct item transformations even when vanilla considers the initial interaction a no-op.
    // Ordinary block placement across the outside face is decided at its actual destination.
    if (!e.isBlockInHand() || regions.contains(block.getRelative(e.getBlockFace()))) {
      e.setUseItemInHand(Result.DENY);
    }
    boolean usable =
        switch (block.getType()) {
          case LECTERN,
              CRAFTING_TABLE,
              ANVIL,
              CHIPPED_ANVIL,
              DAMAGED_ANVIL,
              CARTOGRAPHY_TABLE,
              GRINDSTONE,
              SMITHING_TABLE,
              STONECUTTER,
              LOOM,
              ENCHANTING_TABLE,
              ENDER_CHEST,
              BELL ->
              true;
          default -> {
            var data = block.getBlockData();
            if (data instanceof Bed bed) {
              // An empty bed can set spawn even when it is too early to sleep.
              // Occupied beds skip Paper's failed-enter event, so keep the guard for those.
              yield !bed.isOccupied() || block.getWorld().isBedWorks();
            }
            yield data instanceof Door
                || data instanceof Gate
                || block.getState(false) instanceof Container;
          }
        };
    if (!usable && !recyclingButton.test(block)) e.setUseInteractedBlock(Result.DENY);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void bedFailure(PlayerBedFailEnterEvent e) {
    if (!e.getWillExplode()) return;
    // Paper reports the head even when the player clicked the foot.
    Block head = e.getBed();
    if (guarded(head, e.getPlayer())
        || head.getBlockData() instanceof Bed bed
            && guarded(head.getRelative(bed.getFacing().getOppositeFace()), e.getPlayer())) {
      e.setWillExplode(false);
    }
  }

  // Physical block inventories only. Personal menus and the player's own inventory have separate
  // owners.
  private boolean locked(Inventory inventory, boolean transfer) {
    if (inventory instanceof DoubleChestInventory doubleChest) {
      return locked(doubleChest.getLeftSide(), transfer)
          || locked(doubleChest.getRightSide(), transfer);
    }
    Location at = inventory.getLocation();
    if (at == null
        || at.getWorld() == null
        || !regions.contains(
            at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ())) return false;
    var holder = inventory.getHolder(false);
    if (transfer) return holder instanceof BlockInventoryHolder;
    return holder instanceof Container
        && !(holder instanceof Chest || holder instanceof Barrel || holder instanceof BlastFurnace);
  }

  @EventHandler(ignoreCancelled = true)
  public void open(InventoryOpenEvent e) {
    Inventory inventory = e.getInventory();
    if (!publicStorage
        && e.getPlayer() instanceof Player p
        && !editing(p)
        && locked(inventory, false)
        && !rewardCache.test(inventory)) {
      e.setCancelled(true);
      p.sendActionBar(Component.text("Guild storage is locked."));
    }
  }

  @EventHandler
  public void hopperSearch(HopperInventorySearchEvent e) {
    // Block hoppers can look up containers even on servers that skip inventory move events.
    if (e.getInventory() != null
        && (regions.contains(e.getBlock()) || regions.contains(e.getSearchBlock()))) {
      e.setInventory(null);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void transfer(InventoryMoveItemEvent e) {
    if (locked(e.getSource(), true) || locked(e.getDestination(), true)) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void wear(AnvilDamagedEvent e) {
    Location at = e.getInventory().getLocation();
    if (at != null && regions.contains(at.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void blast(EntityExplodeEvent e) {
    e.blockList().removeIf(regions::contains);
  }

  @EventHandler(ignoreCancelled = true)
  public void blast(BlockExplodeEvent e) {
    e.blockList().removeIf(regions::contains);
  }

  @EventHandler(ignoreCancelled = true)
  public void ignite(BlockIgniteEvent e) {
    if (guarded(e.getBlock(), e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void burn(BlockBurnEvent e) {
    if (regions.contains(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void prime(TNTPrimeEvent e) {
    if (regions.contains(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void spread(BlockSpreadEvent e) {
    if (regions.contains(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void flow(BlockFromToEvent e) {
    if (regions.contains(e.getToBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void fluidLevel(FluidLevelChangeEvent e) {
    if (regions.contains(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void absorb(SpongeAbsorbEvent e) {
    e.getBlocks().removeIf(s -> regions.contains(s.getBlock()));
  }

  @EventHandler(ignoreCancelled = true)
  public void transform(EntityChangeBlockEvent e) {
    if (guarded(e.getBlock(), e.getEntity() instanceof Player p ? p : null)) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void form(BlockFormEvent e) {
    if (regions.contains(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void grow(StructureGrowEvent e) {
    if (e.getBlocks().stream().anyMatch(state -> guarded(state.getBlock(), e.getPlayer())))
      e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void fertilize(BlockFertilizeEvent e) {
    if (e.getBlocks().stream().anyMatch(state -> guarded(state.getBlock(), e.getPlayer())))
      e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void portal(PortalCreateEvent e) {
    if (touches(e.getBlocks())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void extend(BlockPistonExtendEvent e) {
    if (piston(e.getBlock(), e.getDirection(), e.getBlocks(), e.getDirection()))
      e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void retract(BlockPistonRetractEvent e) {
    // A retracting sticky piston moves cargo toward its base.
    BlockFace head = ((Directional) e.getBlock().getBlockData()).getFacing();
    if (piston(e.getBlock(), head, e.getBlocks(), head.getOppositeFace())) e.setCancelled(true);
  }

  private boolean piston(Block base, BlockFace head, List<Block> moved, BlockFace movement) {
    return regions.contains(base)
        || regions.contains(base.getRelative(head))
        || moved.stream()
            .anyMatch(b -> regions.contains(b) || regions.contains(b.getRelative(movement)));
  }

  @EventHandler(ignoreCancelled = true)
  public void dispense(BlockDispenseEvent e) {
    Block source = e.getBlock();
    if (regions.contains(source)
        || source.getBlockData() instanceof Directional d
            && regions.contains(source.getRelative(d.getFacing()))) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void projectile(ProjectileHitEvent e) {
    Block hit = e.getHitBlock();
    if (hit != null && hit.getType() == Material.DECORATED_POT && regions.contains(hit))
      e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void placeEntity(EntityPlaceEvent e) {
    if (guarded(e.getEntity().getLocation().getBlock(), e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void hangingPlace(HangingPlaceEvent e) {
    if (guarded(e.getEntity().getLocation().getBlock(), e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void hangingBreak(HangingBreakEvent e) {
    Player player =
        e instanceof HangingBreakByEntityEvent hit && hit.getRemover() instanceof Player p
            ? p
            : null;
    if (guarded(e.getEntity().getLocation().getBlock(), player)) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void frame(PlayerItemFrameChangeEvent e) {
    if (guarded(e.getItemFrame().getLocation().getBlock(), e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void fade(BlockFadeEvent e) {
    if (regions.contains(e.getBlock())) e.setCancelled(true);
  }

  private boolean receptionist(Entity entity) {
    return entity instanceof Villager v
        && regions.contains(v.getLocation().getBlock())
        && v.getPersistentDataContainer().has(MarkAndMantle.guildKey("receptionist"));
  }

  @EventHandler(ignoreCancelled = true)
  public void damage(EntityDamageEvent e) {
    if (receptionist(e.getEntity())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void convert(EntityTransformEvent e) {
    if (receptionist(e.getEntity())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void mount(EntityMountEvent e) {
    if (receptionist(e.getEntity())) e.setCancelled(true);
  }
}
