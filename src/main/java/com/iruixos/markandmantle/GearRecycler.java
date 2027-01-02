package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.RecyclingLedger.Sale;
import com.iruixos.markandmantle.RecyclingStations.Spot;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.ToLongFunction;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;

/**
 * The chest's menu is backed by personal deposits or the hall's durable sale. Its vanilla slots
 * stay empty.
 */
final class GearRecycler implements Listener {
  private static final NamespacedKey DEPOSITS = MarkAndMantle.guildKey("recycling-deposits");
  private static final long WINDOW = TimeUnit.SECONDS.toNanos(15);

  record Confirmation(
      String hall, GuildData.Point button, RecyclingGear.Quote quote, long started) {
    boolean matches(String where, GuildData.Point pressed, RecyclingGear.Quote current, long now) {
      return where.equals(hall)
          && button.equals(pressed)
          && quote.equals(current)
          && now - started < WINDOW;
    }
  }

  private static final class Menu implements InventoryHolder {
    final Spot spot;
    final UUID owner, sale;
    final int firstSlot;
    final Inventory inventory;

    Menu(Spot spot, Player viewer, Sale payout) {
      this.spot = spot;
      owner = viewer.getUniqueId();
      sale = payout == null ? null : payout.id();
      firstSlot = payout == null ? 0 : payout.firstSlot();
      inventory =
          Bukkit.createInventory(
              this,
              27,
              Component.text(
                  payout == null ? "Guild Recycling · Your Gear" : "Guild Recycling · Payout"));
    }

    public Inventory getInventory() {
      return inventory;
    }
  }

  private final MarkAndMantle plugin;
  private final GuildData guild;
  private final RecyclingGear gear;
  private final RecyclingRates rates;
  private final ToLongFunction<UUID> reputation;
  private final BountyLoot catalogue;
  private final RecyclingLedger ledger;
  private final DeliveryJournal deliveries;
  final RecyclingStations stations;
  private final Map<UUID, Confirmation> confirmations = new HashMap<>();
  private final Map<UUID, Menu> viewers = new HashMap<>();
  private boolean stopping;

  GearRecycler(
      MarkAndMantle plugin,
      GuildData guild,
      RecyclingGear gear,
      BountyLoot catalogue,
      RecyclingLedger ledger,
      DeliveryJournal deliveries,
      RecyclingStations stations,
      RecyclingRates rates,
      ToLongFunction<UUID> reputation) {
    this.plugin = plugin;
    this.guild = guild;
    this.gear = gear;
    this.rates = rates;
    this.reputation = reputation;
    this.catalogue = catalogue;
    this.ledger = ledger;
    this.deliveries = deliveries;
    this.stations = stations;
  }

  void start() {
    guild.halls.values().forEach(stations::registerSaved);
    Bukkit.getPluginManager().registerEvents(this, plugin);
    Bukkit.getScheduler()
        .runTaskTimer(plugin, () -> guild.halls.values().forEach(stations::ensure), 1, 20);
  }

  @EventHandler
  public void worldLoad(org.bukkit.event.world.WorldLoadEvent event) {
    guild.halls.values().stream()
        .filter(h -> h.world().equals(event.getWorld().getUID()))
        .forEach(stations::registerSaved);
  }

  void stop() {
    stopping = true;
    for (Player p : Bukkit.getOnlinePlayers())
      if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu)
        p.closeInventory();
    List.copyOf(viewers.values()).forEach(this::leave);
    confirmations.clear();
  }

  boolean hasPayout(Hall h) {
    return ledger.active(h.blockRecordIdentity()) != null;
  }

  private List<ItemStack> tray(Player p) {
    byte[] bytes = p.getPersistentDataContainer().get(DEPOSITS, PersistentDataType.BYTE_ARRAY);
    if (bytes == null) return new ArrayList<>();
    StoredItemData.checkDeposits(bytes);
    var result = new ArrayList<ItemStack>();
    for (ItemStack item : ItemStack.deserializeItemsFromBytes(bytes)) {
      if (item == null || item.isEmpty()) continue;
      var issued = gear.identify(item);
      // A crash can leave the player's old deposit snapshot after the durable sale committed.
      if (issued == null || !ledger.spent(issued.id())) result.add(item);
    }
    if (result.size() > 27) throw new IllegalStateException("Invalid guild deposit inventory");
    return result;
  }

  private void saveTransfer(Player p, List<ItemStack> contents, ItemStack[] inventory)
      throws IOException {
    DurableFiles.checkWritable();
    var pdc = p.getPersistentDataContainer();
    byte[] before = pdc.get(DEPOSITS, PersistentDataType.BYTE_ARRAY);
    ItemStack[] previous = p.getInventory().getStorageContents();
    byte[] bytes = contents.isEmpty() ? null : ItemStack.serializeItemsAsBytes(contents);
    if (bytes != null) StoredItemData.checkDeposits(bytes);
    try {
      if (bytes == null) pdc.remove(DEPOSITS);
      else pdc.set(DEPOSITS, PersistentDataType.BYTE_ARRAY, bytes);
      p.getInventory().setStorageContents(inventory);
      p.saveData(); // player storage and deposits are in the same saved player generation
    } catch (RuntimeException failure) {
      if (before == null) pdc.remove(DEPOSITS);
      else pdc.set(DEPOSITS, PersistentDataType.BYTE_ARRAY, before);
      p.getInventory().setStorageContents(previous);
      throw new IOException("Could not save guild deposits", failure);
    }
    confirmations.remove(p.getUniqueId());
  }

  void returnGear(Player p) {
    if (!GuildAccess.canTransact(p)) {
      p.sendMessage("You cannot withdraw deposits right now.");
      return;
    }
    try {
      var items = tray(p);
      if (items.isEmpty()) {
        p.sendMessage("Your recycling deposit is empty.");
        return;
      }
      ItemStack[] result = MarkAndMantle.withRewards(p.getInventory().getStorageContents(), items);
      if (result == null) {
        p.sendMessage(
            "Make room for your deposited gear, or withdraw individual items at an idle station.");
        return;
      }
      saveTransfer(p, List.of(), result);
      if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu menu
          && menu.sale == null) menu.inventory.clear();
      p.sendMessage("Your unexchanged bounty gear is back in your inventory.");
    } catch (IOException | RuntimeException failure) {
      failed(p, failure);
    }
  }

  private boolean access(Player p, Spot spot) {
    if (!plugin.servingHall(spot.hall())
        || !GuildAccess.canTransact(p)
        || !p.getWorld().getUID().equals(spot.hall().world())
        || !spot.loaded(p.getWorld())) return false;
    Block chest = spot.chest(p.getWorld()), button = spot.button(p.getWorld());
    if (!stations.serving(spot)
        || !spot.equals(stations.at(chest))
        || p.getLocation().distanceSquared(chest.getLocation().add(.5, .5, .5)) > 49
        || !spot.owns(chest)
        || !spot.buttonMatches(button)
        || !((Chest) chest.getState(false)).getBlockInventory().isEmpty()
        || !(chest.getBlockData() instanceof org.bukkit.block.data.type.Chest data)
        || data.getType() != org.bukkit.block.data.type.Chest.Type.SINGLE
        || chest.getType()
            != (hasPayout(spot.hall()) ? RecyclingStations.OUTPUT : RecyclingStations.INPUT))
      return false;
    var protection = plugin.bountyStructures().protection();
    return protection.boardAccess(p, chest) == null
        && protection.boardAccess(p, button) == null
        && LwcProtection.access(p, chest, true) == null
        && LwcProtection.access(p, button, true) == null;
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void interact(PlayerInteractEvent event) {
    Block block = event.getClickedBlock();
    if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null) return;
    Spot spot = stations.at(block);
    if (spot == null || !stations.fixture(block)) return;
    boolean allowed = event.useInteractedBlock() != Event.Result.DENY;
    Player player = event.getPlayer();
    if (allowed && maintenanceStorage(player, block, spot)) return;
    event.setCancelled(true);
    if (!allowed
        || event.getHand() != EquipmentSlot.HAND
        || block.getType() == RecyclingStations.SIGN) return;
    try {
      if (HallProtection.lockCreation(player) || !access(player, spot)) {
        player.sendMessage(
            stations.changingChest(spot, block.getWorld())
                ? "The chest is closing. Try it again in a moment."
                : "This recycling station is unavailable to you.");
        return;
      }
      if (stations.isButton(block)) {
        var visual = (org.bukkit.block.data.type.Switch) block.getBlockData();
        visual.setPowered(true);
        player.sendBlockChange(block.getLocation(), visual);
        player.playSound(block.getLocation(), Sound.BLOCK_STONE_BUTTON_CLICK_ON, .6f, 1f);
        Bukkit.getScheduler()
            .runTaskLater(
                plugin,
                () -> {
                  if (player.isOnline()
                      && player.getWorld().equals(block.getWorld())
                      && spot.loaded(block.getWorld()))
                    player.sendBlockChange(block.getLocation(), block.getBlockData());
                },
                4);
        press(player, spot);
      } else open(player, spot);
    } catch (IllegalArgumentException rejected) {
      player.sendMessage(rejected.getMessage());
    } catch (RuntimeException | IOException failure) {
      failed(player, failure);
    }
  }

  private static void privateMessage(Player p, Sale sale, long now) {
    long seconds = Math.max(1, (sale.privateUntil() - now + 999) / 1000);
    p.sendMessage(
        "This payout is reserved for its owner. Public collection opens in "
            + seconds
            + " seconds.");
  }

  private void open(Player p, Spot spot) {
    var sale = ledger.active(spot.hall().blockRecordIdentity());
    long now = System.currentTimeMillis();
    if (sale != null && !sale.availableTo(p.getUniqueId(), now)) {
      privateMessage(p, sale, now);
      return;
    }
    var menu = new Menu(spot, p, sale);
    if (sale == null) {
      showDeposits(menu, tray(p));
      p.sendMessage(
          "Click bounty gear to deposit it, or click deposited gear to take it back. Close the chest and press the station button to see your payout.");
    } else {
      showPayout(menu, sale);
      p.sendMessage("Click a payout stack to move it into your inventory.");
      if (sale.quote().lots().size() > RecyclingRates.CHEST_SLOTS)
        p.sendMessage(
            "Payout page "
                + (sale.firstSlot() / RecyclingRates.CHEST_SLOTS + 1)
                + " of "
                + Math.ceilDiv(sale.quote().lots().size(), RecyclingRates.CHEST_SLOTS)
                + ".");
    }
    if (p.openInventory(menu.inventory) != null
        && p.getOpenInventory().getTopInventory().getHolder(false) == menu) {
      Menu previous = viewers.get(menu.owner);
      if (previous != null) leave(previous);
      boolean first = viewers.values().stream().noneMatch(other -> other.spot.equals(spot));
      viewers.put(menu.owner, menu);
      if (first) stations.openLid(spot);
    }
  }

  private void leave(Menu menu) {
    if (viewers.remove(menu.owner, menu)
        && viewers.values().stream().noneMatch(other -> other.spot.equals(menu.spot)))
      stations.closeLid(menu.spot, stopping);
  }

  @EventHandler
  public void closed(InventoryCloseEvent event) {
    if (event.getInventory().getHolder(false) instanceof Menu menu
        && menu.owner.equals(event.getPlayer().getUniqueId())) leave(menu);
  }

  private void press(Player p, Spot spot) throws IOException {
    String hall = spot.hall().blockRecordIdentity();
    var sale = ledger.active(hall);
    if (sale != null) {
      if (sale.availableTo(p.getUniqueId(), System.currentTimeMillis()))
        p.sendMessage("Open the waxed copper chest to collect the remaining payout.");
      else privateMessage(p, sale, System.currentTimeMillis());
      return;
    }
    var items = tray(p);
    var quote = gear.quote(items, ledger::spent, rates);
    UUID owner = p.getUniqueId();
    long now = System.nanoTime();
    var previous = confirmations.get(owner);
    if (previous == null || !previous.matches(hall, spot.button(), quote, now)) {
      var armed = new Confirmation(hall, spot.button(), quote, now);
      confirmations.put(owner, armed);
      p.sendMessage(
          Component.text(
              "Recycle "
                  + items.size()
                  + " item(s) for a guaranteed "
                  + quote.description()
                  + "? This consumes the gear. Press this button again within 15 seconds to confirm.",
              NamedTextColor.GOLD));
      expire(p, armed, 300);
      return;
    }
    var bonus = rates.loot.roll(quote.ids(), () -> reputation.applyAsLong(owner), gear);
    ledger.sell(hall, owner, p.getName(), quote.withBonus(bonus), System.currentTimeMillis());
    confirmations.entrySet().removeIf(e -> e.getValue().hall().equals(hall));
    p.sendMessage(
        Component.text(
            "Exchanged for "
                + quote.description()
                + ". Open the waxed copper chest. Only you can claim for the first 10 minutes.",
            NamedTextColor.GREEN));
    if (!bonus.isEmpty()) {
      p.sendMessage(
          Component.text(
              "Guild recycling bonus! Your chest also contains "
                  + RecyclingGear.Quote.describe(bonus)
                  + ".",
              NamedTextColor.GOLD));
      bonusChime(p, spot.chest(p.getWorld()).getLocation().add(.5, .5, .5));
    }
    closeMenus(hall);
    exchangeChime(spot, p.getWorld());
    stations.ensure(spot.hall());
    // The ledger is already authoritative if this final player cleanup has to be replayed.
    saveTransfer(p, List.of(), p.getInventory().getStorageContents());
  }

  private void bonusChime(Player player, Location station) {
    // The ordinary exchange chime ends on tick six.
    for (int note = 0; note < 2; note++) {
      float pitch = note == 0 ? 1.5f : 2f;
      Bukkit.getScheduler()
          .runTaskLater(
              plugin,
              () -> {
                if (player.isOnline() && player.getWorld().equals(station.getWorld()))
                  player.playSound(
                      station, Sound.BLOCK_NOTE_BLOCK_BELL, SoundCategory.BLOCKS, .6f, pitch);
              },
              9 + 3L * note);
    }
  }

  private void exchangeChime(Spot spot, World world) {
    Location at = spot.chest(world).getLocation().add(.5, .5, .5);
    world.playSound(at, Sound.BLOCK_NOTE_BLOCK_CHIME, SoundCategory.BLOCKS, .45f, 1f);
    for (int step = 1; step <= 2; step++) {
      float pitch = step == 1 ? 1.26f : 1.50f;
      Bukkit.getScheduler()
          .runTaskLater(
              plugin,
              () -> {
                if (Bukkit.getWorld(spot.hall().world()) == world
                    && world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4))
                  world.playSound(
                      at, Sound.BLOCK_NOTE_BLOCK_CHIME, SoundCategory.BLOCKS, .45f, pitch);
              },
              3L * step);
    }
  }

  private void expire(Player player, Confirmation armed, long ticks) {
    Bukkit.getScheduler()
        .runTaskLater(
            plugin,
            () -> {
              if (confirmations.get(player.getUniqueId()) != armed) return;
              long left = WINDOW - (System.nanoTime() - armed.started());
              if (left > 0) {
                expire(player, armed, Math.max(1, TimeUnit.NANOSECONDS.toMillis(left) / 50));
                return;
              }
              confirmations.remove(player.getUniqueId());
              if (player.isOnline())
                player.sendMessage(
                    "Recycling confirmation expired. Your deposited gear is still yours.");
            },
            ticks);
  }

  private static void showDeposits(Menu menu, List<ItemStack> items) {
    menu.inventory.clear();
    for (int i = 0; i < items.size(); i++) menu.inventory.setItem(i, items.get(i).clone());
  }

  private static void showPayout(Menu menu, Sale sale) {
    menu.inventory.clear();
    for (int i = 0; i < sale.pageSize(); i++) {
      int slot = sale.firstSlot() + i;
      if (!sale.taken(slot)) menu.inventory.setItem(i, sale.quote().lots().get(slot).item());
    }
  }

  private void closeMenus(String hall) {
    for (Player p : Bukkit.getOnlinePlayers()) {
      if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu menu
          && menu.spot.hall().blockRecordIdentity().equals(hall)) {
        leave(menu);
        Bukkit.getScheduler()
            .runTask(
                plugin,
                () -> {
                  if (p.getOpenInventory().getTopInventory().getHolder(false) == menu)
                    p.closeInventory();
                });
      }
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void click(InventoryClickEvent event) {
    if (!(event.getView().getTopInventory().getHolder(false) instanceof Menu menu)) return;
    event.setCancelled(true);
    if (!(event.getWhoClicked() instanceof Player p)
        || !menu.owner.equals(p.getUniqueId())
        || !access(p, menu.spot)) return;
    if (event.getClickedInventory() == null || !event.getCursor().isEmpty()) return;
    switch (event.getClick()) {
      case LEFT, RIGHT, SHIFT_LEFT, SHIFT_RIGHT -> {}
      default -> {
        return;
      }
    }
    try {
      Sale sale = ledger.active(menu.spot.hall().blockRecordIdentity());
      if (!Objects.equals(menu.sale, sale == null ? null : sale.id())) return;
      if (sale == null) moveDeposit(p, menu, event);
      else if (event.getClickedInventory() == menu.inventory
          && sale.availableTo(p.getUniqueId(), System.currentTimeMillis()))
        collect(p, menu, sale, event.getSlot());
    } catch (IllegalArgumentException rejected) {
      p.sendMessage(rejected.getMessage());
    } catch (RuntimeException | IOException failure) {
      failed(p, failure);
    }
  }

  private void moveDeposit(Player p, Menu menu, InventoryClickEvent event) throws IOException {
    var items = tray(p);
    ItemStack[] storage = p.getInventory().getStorageContents();
    int slot = event.getSlot();
    if (event.getClickedInventory() == menu.inventory) {
      if (slot < 0 || slot >= items.size() || !items.get(slot).equals(menu.inventory.getItem(slot)))
        return;
      ItemStack[] result = MarkAndMantle.withRewards(storage, List.of(items.remove(slot)));
      if (result == null) {
        p.sendMessage("Make room to take back that item.");
        return;
      }
      storage = result;
    } else {
      if (event.getClickedInventory() != p.getInventory() || slot < 0 || slot >= storage.length)
        return;
      ItemStack item = storage[slot];
      if (item == null || item.isEmpty()) return;
      if (items.size() >= 27) {
        p.sendMessage("Your deposit is full.");
        return;
      }
      ItemStack accepted = catalogue.forDeposit(item);
      if (accepted == null) {
        p.sendMessage("This item was not recognized as Mark & Mantle bounty gear.");
        return;
      }
      items.add(accepted);
      gear.quote(items, ledger::spent, rates);
      storage = storage.clone();
      storage[slot] = null;
    }
    saveTransfer(p, items, storage);
    showDeposits(menu, items);
  }

  private void collect(Player p, Menu menu, Sale sale, int visibleSlot) throws IOException {
    if (menu.firstSlot != sale.firstSlot()) {
      p.sendMessage("More payout stacks are ready. Reopen the chest to collect them.");
      return;
    }
    int slot = menu.firstSlot + visibleSlot;
    if (visibleSlot < 0 || visibleSlot >= sale.pageSize() || sale.taken(slot)) return;
    String kind = RecyclingLedger.kind(slot);
    var reserved = deliveries.get(kind, sale.id(), sale.owner());
    if (reserved != null && !reserved.recipient().equals(p.getUniqueId())) {
      p.sendMessage("This stack is already being delivered to another player.");
      return;
    }
    if (reserved == null) {
      var items = List.of(sale.quote().lots().get(slot).item());
      if (MarkAndMantle.withRewards(p.getInventory().getStorageContents(), items) == null) {
        p.sendMessage("Make room for that stack. It is still in the chest.");
        return;
      }
      reserved = deliveries.stage(p, kind, sale.id(), sale.owner(), items, 0);
    }
    if (!deliveries.apply(p, reserved)) {
      p.sendMessage("Make room for your reserved stack.");
      return;
    }
    Sale left = ledger.active(sale.hall());
    if (left == null) {
      menu.inventory.clear();
      closeMenus(sale.hall());
      stations.ensure(menu.spot.hall());
      p.sendMessage("Payout collected. The recycling station is ready for gear.");
    } else if (left.firstSlot() != sale.firstSlot()) {
      closeMenus(sale.hall());
      p.sendMessage("More payout stacks are ready. Reopen the chest to collect them.");
    } else {
      for (Player viewer : Bukkit.getOnlinePlayers())
        if (viewer.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu other
            && sale.id().equals(other.sale)
            && other.firstSlot == left.firstSlot()) showPayout(other, left);
    }
  }

  private void failed(Player p, Exception failure) {
    plugin
        .getLogger()
        .log(Level.SEVERE, "Guild recycling could not finish for " + p.getUniqueId(), failure);
    p.sendMessage(
        "The guild could not finish that action. Reopen the chest to check your saved deposit or payout.");
  }

  @EventHandler
  public void quit(PlayerQuitEvent event) {
    UUID id = event.getPlayer().getUniqueId();
    Menu menu = viewers.get(id);
    if (menu != null) leave(menu);
    confirmations.remove(id);
    try {
      for (var claim : deliveries.pending(id))
        if (claim.kind().startsWith("recycle-") && ledger.outstanding(claim))
          ledger.acknowledge(claim);
    } catch (IOException failure) {
      plugin
          .getLogger()
          .log(Level.WARNING, "Could not release a reserved recycling stack for " + id, failure);
    }
  }

  @EventHandler
  public void drag(InventoryDragEvent event) {
    if (event.getView().getTopInventory().getHolder(false) instanceof Menu)
      event.setCancelled(true);
  }

  private boolean stationInventory(Inventory inventory) {
    if (inventory instanceof DoubleChestInventory both)
      return stationInventory(both.getLeftSide()) || stationInventory(both.getRightSide());
    if (!(inventory.getHolder(false) instanceof Chest chest)) return false;
    return stations.fixture(chest.getBlock());
  }

  @EventHandler(ignoreCancelled = true)
  public void vanillaOpen(InventoryOpenEvent event) {
    Inventory inventory = event.getInventory();
    if (!stationInventory(inventory)) return;
    if (inventory.getHolder(false) instanceof Chest chest
        && event.getPlayer() instanceof Player player
        && maintenanceStorage(player, chest.getBlock(), stations.at(chest.getBlock()))) return;
    event.setCancelled(true);
  }

  // An operator can recover unexpected vanilla contents inserted by an external world editor.
  private boolean maintenanceStorage(Player p, Block block, Spot spot) {
    if (spot == null
        || !spot.owns(block)
        || !(block.getState(false) instanceof Chest chest)
        || chest.getBlockInventory().isEmpty()
        || !plugin.recyclerMaintenance(p, block)) return false;
    return plugin.bountyStructures().protection().boardAccess(p, block) == null
        && LwcProtection.access(p, block, true) == null;
  }

  @EventHandler(ignoreCancelled = true)
  public void hopper(InventoryMoveItemEvent event) {
    if (stationInventory(event.getSource()) || stationInventory(event.getDestination()))
      event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void transport(
      io.papermc.paper.event.entity.ItemTransportingEntityValidateTargetEvent event) {
    if (stations.fixture(event.getBlock())) event.setAllowed(false);
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void lock(PlayerInteractEvent event) {
    if (stations.fixture(event.getClickedBlock()) && HallProtection.lockCreation(event.getPlayer()))
      event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void flow(BlockFromToEvent event) {
    if (stations.fixture(event.getToBlock())) event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void change(org.bukkit.event.entity.EntityChangeBlockEvent event) {
    if (protectedBlock(event.getBlock())) event.setCancelled(true);
  }

  @EventHandler
  public void hopperSearch(HopperInventorySearchEvent event) {
    if (event.getInventory() != null && stations.fixture(event.getSearchBlock()))
      event.setInventory(null);
  }

  private boolean protectedBlock(Block b) {
    return stations.protectedBlock(b);
  }

  @EventHandler(ignoreCancelled = true)
  public void breakBlock(BlockBreakEvent event) {
    if (protectedBlock(event.getBlock())) event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void place(BlockPlaceEvent event) {
    Block b = event.getBlockPlaced();
    if (protectedBlock(b)) {
      event.setCancelled(true);
      return;
    }
    if (b.getBlockData() instanceof org.bukkit.block.data.type.Chest)
      for (BlockFace f : List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST))
        if (stations.fixture(b.getRelative(f))) {
          event.setCancelled(true);
          return;
        }
  }

  @EventHandler(ignoreCancelled = true)
  public void blast(EntityExplodeEvent event) {
    event.blockList().removeIf(this::protectedBlock);
  }

  @EventHandler(ignoreCancelled = true)
  public void blast(BlockExplodeEvent event) {
    event.blockList().removeIf(this::protectedBlock);
  }

  @EventHandler(ignoreCancelled = true)
  public void push(BlockPistonExtendEvent event) {
    if (event.getBlocks().stream()
        .anyMatch(b -> protectedBlock(b) || protectedBlock(b.getRelative(event.getDirection()))))
      event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void pull(BlockPistonRetractEvent event) {
    if (event.getBlocks().stream()
        .anyMatch(b -> protectedBlock(b) || protectedBlock(b.getRelative(event.getDirection()))))
      event.setCancelled(true);
  }
}
