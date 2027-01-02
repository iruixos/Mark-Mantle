package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hunt;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Sign;
import org.bukkit.block.data.Directional;
import org.bukkit.block.sign.Side;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

final class LootCaches implements Listener {
  private static final Material CHEST = Material.WAXED_COPPER_CHEST;
  private static final Material SIGN = Material.SPRUCE_WALL_SIGN;
  private static final Material LIGHT = Material.GLOWSTONE;
  private static final List<BlockFace> FACES =
      List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
  private static final long LIFETIME = Duration.ofMinutes(5).toMillis();
  private static final int MIN_DISTANCE = 3;
  private static final int MAX_DISTANCE = 10;
  private static final List<Integer> HEIGHT_OFFSETS = List.of(1, 0, -1);
  private final NamespacedKey marker = MarkAndMantle.guildKey("loot-cache");
  private final NamespacedKey privateDrop = MarkAndMantle.guildKey("private-loot-owner");
  private final NamespacedKey personalHunt = MarkAndMantle.guildKey("personal-cache-hunt");
  private final NamespacedKey soloCache = MarkAndMantle.guildKey("solo-cache");
  private final NamespacedKey dropOwner = MarkAndMantle.guildKey("gear-entitlement-owner");
  private final NamespacedKey decor = MarkAndMantle.guildKey("cache-decoration");
  private final NamespacedKey signState = MarkAndMantle.guildKey("cache-sign-state");

  private record GearClaim(UUID owner, String hunt) {}

  private final Set<GearClaim> pendingPlacements = new HashSet<>();
  private final Map<Item, GearClaim> loadedSlips = new HashMap<>();
  private final Map<Block, BlockDisplay> pedestals = new HashMap<>();
  private final Map<Block, Long> nextCleanup = new HashMap<>();
  private final StructureProtection protection;
  private final MarkAndMantle plugin;

  enum Access {
    OWNER_ONLY,
    PARTICIPANTS,
    PUBLIC
  }

  private final Access access;
  private final Map<Block, Cache> caches = new HashMap<>();

  private record ChunkKey(World world, int x, int z) {
    static ChunkKey of(Block block) {
      return new ChunkKey(block.getWorld(), block.getX() >> 4, block.getZ() >> 4);
    }
  }

  private final Map<ChunkKey, Set<Block>> chestsByChunk = new HashMap<>();
  private final Map<Block, Cache> protectedBlocks = new HashMap<>();

  boolean intersects(World world, BoundingBox box) {
    return protectedBlocks.keySet().stream()
        .anyMatch(
            b ->
                b.getWorld().equals(world)
                    && box.overlaps(
                        new BoundingBox(
                            b.getX(),
                            b.getY(),
                            b.getZ(),
                            b.getX() + 1,
                            b.getY() + 1,
                            b.getZ() + 1)));
  }

  private record Cache(
      Block chest,
      BlockFace front,
      long expires,
      Material oldChest,
      Material oldLight,
      Material oldSign,
      UUID owner,
      Access access,
      Set<UUID> participants) {
    Cache(
        Block chest,
        BlockFace front,
        long expires,
        Material oldChest,
        Material oldLight,
        Material oldSign) {
      this(chest, front, expires, oldChest, oldLight, oldSign, null, Access.PUBLIC, Set.of());
    }

    Block light() {
      return chest.getRelative(BlockFace.DOWN);
    }

    Block sign() {
      return chest.getRelative(front);
    }

    List<Block> blocks() {
      return List.of(chest, light(), sign());
    }

    String markerValue() {
      String legacy =
          String.join(
              ",",
              front.name(),
              Long.toString(expires),
              oldChest.name(),
              oldLight.name(),
              oldSign.name());
      if (owner == null) return legacy;
      return legacy
          + ","
          + owner
          + ","
          + access
          + ","
          + participants.stream()
              .sorted()
              .map(UUID::toString)
              .collect(java.util.stream.Collectors.joining(";"));
    }

    boolean permits(UUID player) {
      return access == Access.PUBLIC
          || owner.equals(player)
          || access == Access.PARTICIPANTS && participants.contains(player);
    }
  }

  LootCaches(MarkAndMantle plugin, StructureProtection protection)
      throws java.io.IOException, org.bukkit.configuration.InvalidConfigurationException {
    this.plugin = plugin;
    this.protection = protection;
    var path = plugin.getDataFolder().toPath().resolve("config.yml");
    var yaml = new org.bukkit.configuration.file.YamlConfiguration();
    yaml.load(path.toFile());
    String key = "bounties.loot-cache.access";
    String configured = yaml.getString(key, "OWNER_ONLY");
    try {
      access = Access.valueOf(configured.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException invalid) {
      throw new IllegalArgumentException(
          key + " must be OWNER_ONLY, PARTICIPANTS or PUBLIC", invalid);
    }
    if (!yaml.contains(key)) {
      yaml.set(key, access.name());
      yaml.setComments(
          key,
          List.of(
              "OWNER_ONLY, PARTICIPANTS (credited killer and recorded contributors), or PUBLIC"));
      GuildData.saveYaml(yaml, path);
    }
  }

  void start() {
    Bukkit.getPluginManager().registerEvents(this, plugin);
    for (World world : Bukkit.getWorlds()) {
      for (Chunk chunk : world.getLoadedChunks()) {
        recover(chunk);
        if (chunk.isEntitiesLoaded())
          for (var entity : chunk.getEntities()) retireStaleSlip(entity);
      }
    }
    Bukkit.getScheduler()
        .runTaskTimer(
            plugin,
            () -> {
              long now = System.currentTimeMillis();
              for (Cache cache : new ArrayList<>(caches.values())) {
                if (cache.expires() <= now) {
                  remove(cache, true);
                }
              }
            },
            20,
            20);
  }

  boolean place(Player player, Hunt hunt, Set<UUID> participants) {
    var origin = player.getLocation();
    return place(
        player,
        hunt,
        participants,
        false,
        block -> {
          if (block == null
              && player.isOnline()
              && plugin.gearAvailable(player, hunt.id().toString())) {
            fallback(player, hunt, origin);
          }
        });
  }

  boolean placePersonal(Player player, Hunt hunt) {
    return place(
        player,
        hunt,
        Set.of(),
        true,
        block -> {
          if (block != null)
            player.sendMessage(
                Component.text(
                    "You can also collect your equipment from your personal copper chest nearby."));
        });
  }

  void restoreChest(Player player, Hunt hunt, CommandSender sender) {
    var claim = new GearClaim(player.getUniqueId(), hunt.id().toString());
    if (pendingPlacements.contains(claim)) {
      sender.sendMessage(
          Component.text(
              "A reward chest placement is already in progress for " + player.getName() + "."));
      return;
    }
    String label = hunt.rank() + "-rank copper reward chest for " + player.getName();
    for (var cache : caches.values()) {
      Block block = cache.chest();
      if (claim.owner().equals(cache.owner())
          && cache.expires() > System.currentTimeMillis()
          && block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
          && block.getState() instanceof Container tile
          && cache
              .markerValue()
              .equals(tile.getPersistentDataContainer().get(marker, PersistentDataType.STRING))
          && claim
              .hunt()
              .equals(
                  tile.getPersistentDataContainer().get(personalHunt, PersistentDataType.STRING))) {
        reportChest(sender, player, "Existing " + label, block);
        return;
      }
    }
    String retry =
        "Could not place a chest for "
            + player.getName()
            + ". Try again with the hunter on clear, unprotected ground, or claim saved gear at the issuing lectern.";
    boolean started =
        place(
            player,
            hunt,
            Set.of(),
            true,
            block -> {
              if (block != null) reportChest(sender, player, "Placed " + label, block);
              else if (!player.isOnline())
                sender.sendMessage(Component.text("The hunter went offline before placement."));
              else if (!plugin.gearAvailable(player, claim.hunt()))
                sender.sendMessage(Component.text("The equipment is no longer awaiting a chest."));
              else sender.sendMessage(Component.text(retry));
            });
    if (!started) sender.sendMessage(Component.text(retry));
  }

  private static void reportChest(CommandSender sender, Player player, String label, Block chest) {
    var message =
        Component.text(
            label
                + " in "
                + chest.getWorld().getName()
                + " at "
                + chest.getX()
                + ", "
                + chest.getY()
                + ", "
                + chest.getZ()
                + ".");
    sender.sendMessage(message);
    if (!player.equals(sender)) player.sendMessage(message);
  }

  private boolean place(
      Player player,
      Hunt hunt,
      Set<UUID> participants,
      boolean personal,
      Consumer<Block> finished) {
    var claim = new GearClaim(player.getUniqueId(), hunt.id().toString());
    if (pendingPlacements.contains(claim)) return true;
    var origin = player.getLocation();
    Cache site = findSite(origin);
    if (site == null) return false;
    var cache =
        new Cache(
            site.chest(),
            site.front(),
            site.expires(),
            site.oldChest(),
            site.oldLight(),
            site.oldSign(),
            claim.owner(),
            personal ? Access.OWNER_ONLY : access,
            Set.copyOf(participants));
    BoundingBox box = footprint(cache);
    World world = cache.chest().getWorld();
    if (!StructureProtection.automaticSite(plugin.getServer(), world, box)
        || plugin.hasProtectedBlocks(world, box) || protection.registeredRegion(world, box) != null)
      return false;
    pendingPlacements.add(claim);
    boolean placed;
    try {
      placed =
          player.isOnline()
              && player.getWorld().equals(world)
              && origin.distanceSquared(player.getLocation()) <= 100
              && plugin.gearAvailable(player, claim.hunt())
              && siteStillFree(cache)
              && StructureProtection.automaticSite(plugin.getServer(), world, box)
              && !plugin.hasProtectedBlocks(world, box)
              && protection.registeredRegion(world, box) == null
              && write(cache, player, hunt, personal);
    } finally {
      pendingPlacements.remove(claim);
    }
    finished.accept(placed ? cache.chest() : null);
    return true;
  }

  private static BoundingBox footprint(Cache cache) {
    return BoundingBox.of(cache.light())
        .union(BoundingBox.of(cache.chest()))
        .union(BoundingBox.of(cache.sign()));
  }

  private boolean siteStillFree(Cache cache) {
    if (!free(cache.chest())
        || !free(cache.light())
        || !free(cache.sign())
        || !cache.chest().getRelative(BlockFace.UP).getType().isAir()
        || !safeFloor(cache.light().getRelative(BlockFace.DOWN))
        || !canReachChest(cache.sign())) return false;
    for (BlockFace face : FACES) {
      Block adjacent = cache.chest().getRelative(face);
      if (!adjacent.getWorld().isChunkLoaded(adjacent.getX() >> 4, adjacent.getZ() >> 4)
          || adjacent.getType() == CHEST) return false;
    }
    return true;
  }

  private boolean write(Cache cache, Player player, Hunt hunt, boolean personal) {
    BlockState chestBefore = cache.chest().getState();
    String identity = UUID.randomUUID().toString();
    BlockState signBefore = cache.sign().getState();
    try {
      setFacing(cache.chest(), CHEST, cache.front());
      Container container = (Container) cache.chest().getState();
      container.getPersistentDataContainer().set(decor, PersistentDataType.STRING, identity);
      container
          .getPersistentDataContainer()
          .set(marker, PersistentDataType.STRING, cache.markerValue());
      container
          .getPersistentDataContainer()
          .set(personalHunt, PersistentDataType.STRING, hunt.id().toString());
      if (!personal)
        container.getPersistentDataContainer().set(soloCache, PersistentDataType.BYTE, (byte) 1);
      if (!container.update(false, false)) {
        throw new IllegalStateException("Could not stock the loot chest");
      }

      setFacing(cache.sign(), SIGN, cache.front());
      Sign sign = (Sign) cache.sign().getState();
      var front = sign.getSide(Side.FRONT);
      front.line(1, Component.text(hunt.rank() + " Rank", hunt.rank().color));
      front.line(2, Component.text(hunt.contract().name()));
      if (personal) {
        front.line(0, Component.text(player.getName()));
        front.line(3, Component.text("Personal loot"));
      }
      front.setGlowingText(true);
      sign.setWaxed(true);
      sign.getPersistentDataContainer().set(decor, PersistentDataType.STRING, identity);
      container
          .getPersistentDataContainer()
          .set(signState, PersistentDataType.STRING, signature(sign));
      if (!sign.update(false, false) || !container.update(false, false)) {
        throw new IllegalStateException("Could not write the loot sign");
      }
    } catch (RuntimeException failure) {
      signBefore.update(true, false);
      chestBefore.update(true, false);

      plugin.getLogger().warning("Could not place a bounty loot chest: " + failure.getMessage());
      return false;
    }
    track(cache);
    displayPedestal(cache);
    Location effect = cache.chest().getLocation().add(0.5, 0.5, 0.5);
    World world = effect.getWorld();
    world.strikeLightningEffect(effect);
    world.spawnParticle(Particle.EXPLOSION_EMITTER, effect, 1);
    world.playSound(effect, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 1.1f);
    return true;
  }

  void fallback(Player owner, Hunt hunt, Location target) {
    String id = hunt.id().toString();
    if (access == Access.PUBLIC) {
      dropClaim(target, owner.getUniqueId(), id, false);
    } else if (!plugin.redeemGear(owner, owner.getUniqueId(), id)) {
      dropClaim(owner.getLocation(), owner.getUniqueId(), id, true);
    }
  }

  private void dropClaim(Location location, UUID owner, String hunt, boolean restricted) {
    ItemStack claim = new ItemStack(Material.PAPER);
    claim.editMeta(meta -> meta.displayName(Component.text("Guild equipment claim")));
    Item dropped =
        location
            .getWorld()
            .dropItem(
                location,
                claim,
                entity -> {
                  entity.setCanMobPickup(false);
                  entity
                      .getPersistentDataContainer()
                      .set(dropOwner, PersistentDataType.STRING, owner.toString());
                  entity
                      .getPersistentDataContainer()
                      .set(personalHunt, PersistentDataType.STRING, hunt);
                  if (restricted) {
                    entity.setOwner(owner);
                    entity.setInvulnerable(true);
                    entity
                        .getPersistentDataContainer()
                        .set(privateDrop, PersistentDataType.STRING, owner.toString());
                  }
                });
    if (dropped.isValid()) loadedSlips.put(dropped, new GearClaim(owner, hunt));
  }

  void retireClaims(UUID owner, String hunt) {
    var key = new GearClaim(owner, hunt);
    var retired =
        loadedSlips.entrySet().stream()
            .filter(entry -> key.equals(entry.getValue()))
            .map(Map.Entry::getKey)
            .toList();
    for (Item item : retired) {
      loadedSlips.remove(item);
      item.remove();
    }
  }

  @EventHandler
  public void unloaded(org.bukkit.event.entity.EntityRemoveEvent event) {
    if (event.getEntity() instanceof Item item) loadedSlips.remove(item);
  }

  private record Column(int x, int z, double distanceSquared) {}

  private Cache findSite(Location player) {
    World world = player.getWorld();
    List<Column> columns = new ArrayList<>();
    for (int x = player.getBlockX() - MAX_DISTANCE; x <= player.getBlockX() + MAX_DISTANCE; x++) {
      for (int z = player.getBlockZ() - MAX_DISTANCE; z <= player.getBlockZ() + MAX_DISTANCE; z++) {
        double dx = x + 0.5 - player.getX();
        double dz = z + 0.5 - player.getZ();
        double distanceSquared = dx * dx + dz * dz;
        if (distanceSquared >= MIN_DISTANCE * MIN_DISTANCE
            && distanceSquared <= MAX_DISTANCE * MAX_DISTANCE) {
          columns.add(new Column(x, z, distanceSquared));
        }
      }
    }
    columns.sort(Comparator.comparingDouble(Column::distanceSquared));
    for (Column column : columns) {
      if (!world.isChunkLoaded(column.x() >> 4, column.z() >> 4)) continue;
      for (int dy : HEIGHT_OFFSETS) {
        int y = player.getBlockY() + dy;
        if (y - 2 < world.getMinHeight() || y + 1 >= world.getMaxHeight()) {
          continue;
        }
        Cache cache = siteAt(world.getBlockAt(column.x(), y, column.z()), player);
        if (cache != null) {
          return cache;
        }
      }
    }
    return null;
  }

  private Cache siteAt(Block chest, Location player) {
    Block light = chest.getRelative(BlockFace.DOWN);
    if (!chest.getType().isAir()
        || !light.getType().isAir()
        || !chest.getRelative(BlockFace.UP).getType().isAir()
        || !safeFloor(light.getRelative(BlockFace.DOWN))
        || !free(chest)
        || !free(light)) {
      return null;
    }

    for (BlockFace face : FACES) {
      Block neighbor = chest.getRelative(face);
      if (!neighbor.getWorld().isChunkLoaded(neighbor.getX() >> 4, neighbor.getZ() >> 4)
          || neighbor.getType() == CHEST) {
        return null;
      }
    }
    List<BlockFace> fronts = new ArrayList<>(FACES);
    fronts.sort(
        Comparator.comparingDouble(
            face ->
                -face.getModX() * (player.getX() - chest.getX() - 0.5)
                    - face.getModZ() * (player.getZ() - chest.getZ() - 0.5)));
    for (BlockFace front : fronts) {
      Block sign = chest.getRelative(front);
      if ((sign.getX() >> 4) != (chest.getX() >> 4)
          || (sign.getZ() >> 4) != (chest.getZ() >> 4)
          || !free(sign)
          || !canReachChest(sign)) {
        continue;
      }
      return new Cache(
          chest,
          front,
          System.currentTimeMillis() + LIFETIME,
          chest.getType(),
          light.getType(),
          sign.getType());
    }
    return null;
  }

  private static boolean canReachChest(Block sign) {
    Block below = sign.getRelative(BlockFace.DOWN);
    return (safeFloor(below) && sign.getRelative(BlockFace.UP).getType().isAir())
        || (below.getType().isAir() && safeFloor(below.getRelative(BlockFace.DOWN)));
  }

  private static boolean safeFloor(Block block) {
    Material material = block.getType();
    return material.isOccluding() && material != Material.MAGMA_BLOCK;
  }

  private boolean free(Block block) {
    return block.getType().isAir()
        && StructureProtection.automaticSite(plugin.getServer(), block.getWorld(), BoundingBox.of(block))
        && !protectedBlocks.containsKey(block)
        && block
            .getWorld()
            .getNearbyEntities(BoundingBox.of(block), entity -> entity instanceof Player)
            .isEmpty();
  }

  private static void setFacing(Block block, Material material, BlockFace facing) {
    Directional shape = (Directional) material.createBlockData();
    shape.setFacing(facing);
    block.setBlockData(shape, false);
  }

  private void track(Cache cache) {
    Cache previous = caches.get(cache.chest());
    if (previous != null) untrack(previous);
    caches.put(cache.chest(), cache);
    chestsByChunk
        .computeIfAbsent(ChunkKey.of(cache.chest()), ignored -> new HashSet<>())
        .add(cache.chest());
    for (Block block : cache.blocks()) {
      protectedBlocks.put(block, cache);
    }
  }

  private static String signature(Sign sign) {
    return sign.getBlockData().getAsString()
        + "|"
        + HallMetadata.signText(sign)
        + "|"
        + sign.isOperatorFeaturesAllowed();
  }

  private void displayPedestal(Cache cache) {
    if (!cache.light().getType().isAir() || pedestals.containsKey(cache.chest())) return;
    var display =
        cache
            .light()
            .getWorld()
            .spawn(
                cache.light().getLocation(),
                BlockDisplay.class,
                entity -> {
                  entity.setPersistent(false);
                  entity
                      .getPersistentDataContainer()
                      .set(decor, PersistentDataType.STRING, cache.markerValue());
                  entity.setBlock(LIGHT.createBlockData());
                  entity.setBrightness(new Display.Brightness(15, 15));
                });
    if (display.isValid() && caches.get(cache.chest()) == cache)
      pedestals.put(cache.chest(), display);
    else display.remove();
  }

  void stop() {
    var displays = List.copyOf(pedestals.values());
    pedestals.clear();
    caches.clear();
    protectedBlocks.clear();
    chestsByChunk.clear();
    nextCleanup.clear();
    loadedSlips.clear();
    pendingPlacements.clear();
    for (BlockDisplay display : displays) {
      try {
        display.remove();
      } catch (RuntimeException failure) {
        plugin
            .getLogger()
            .log(
                java.util.logging.Level.WARNING,
                "Could not remove a reward display during shutdown",
                failure);
      }
    }
  }

  private void untrack(Cache cache) {
    Block chest = cache.chest();
    if (caches.get(chest) != cache) return;
    caches.remove(chest);
    ChunkKey key = ChunkKey.of(chest);
    var chests = chestsByChunk.get(key);
    chests.remove(chest);
    if (chests.isEmpty()) chestsByChunk.remove(key);
    nextCleanup.remove(chest);
    for (Block block : cache.blocks()) protectedBlocks.remove(block, cache);
    var display = pedestals.remove(chest);
    if (display != null) display.remove();
  }

  private void recover(Chunk chunk) {
    // Filter before fetching tile state. Recovery only reads its marker on this thread.
    for (BlockState state : chunk.getTileEntities(block -> block.getType() == CHEST, false)) {
      if (state.getType() != CHEST || !(state instanceof Container container)) {
        continue;
      }
      String saved = container.getPersistentDataContainer().get(marker, PersistentDataType.STRING);
      if (saved == null) {
        continue;
      }
      try {
        String[] parts = saved.split(",", -1);
        if (parts.length != 5 && parts.length != 8) {
          continue;
        }
        BlockFace face = BlockFace.valueOf(parts[0]);
        if (!FACES.contains(face)) {
          continue;
        }
        Set<UUID> participants = new HashSet<>();
        if (parts.length == 8 && !parts[7].isEmpty())
          for (String id : parts[7].split(";")) participants.add(UUID.fromString(id));
        Cache cache =
            new Cache(
                state.getBlock(),
                face,
                Long.parseLong(parts[1]),
                Material.valueOf(parts[2]),
                Material.valueOf(parts[3]),
                Material.valueOf(parts[4]),
                parts.length == 8 ? UUID.fromString(parts[5]) : null,
                parts.length == 8 ? Access.valueOf(parts[6]) : Access.PUBLIC,
                Set.copyOf(participants));
        if (cache.oldChest().isAir() && cache.oldLight().isAir() && cache.oldSign().isAir()) {
          track(cache);
          if (container.getPersistentDataContainer().has(decor)) displayPedestal(cache);
        }
      } catch (IllegalArgumentException failure) {
        plugin.getLogger().warning("Ignored invalid bounty chest marker at " + state.getLocation());
      }
    }
  }

  private void remove(Cache cache, boolean expired) {
    if (caches.get(cache.chest()) != cache) return;
    if (!cache
        .chest()
        .getWorld()
        .isChunkLoaded(cache.chest().getX() >> 4, cache.chest().getZ() >> 4)) {
      return;
    }
    if (!(cache.chest().getState() instanceof Container container)
        || !cache
            .markerValue()
            .equals(
                container.getPersistentDataContainer().get(marker, PersistentDataType.STRING))) {
      untrack(cache);
      return;
    }

    if (!readyToRemove(cache, expired, container)) return;
    long now = System.currentTimeMillis();
    if (now < nextCleanup.getOrDefault(cache.chest(), 0L)) return;
    nextCleanup.put(cache.chest(), now + 15000);
    if (protection.registeredRegion(cache.chest().getWorld(), footprint(cache)) != null
        || caches.get(cache.chest()) != cache) return;
    if (cache.chest().getState() instanceof Container current
        && cache
            .markerValue()
            .equals(current.getPersistentDataContainer().get(marker, PersistentDataType.STRING))
        && readyToRemove(cache, expired, current)) clear(cache, current);
  }

  private boolean readyToRemove(Cache cache, boolean expired, Container container) {
    Inventory inventory = container.getInventory();
    // Never remove an open container, even when its expiry has elapsed.
    // A player may still be holding the reward on their inventory cursor.
    if (!inventory.getViewers().isEmpty()
        || (!inventory.isEmpty() && (!expired || cache.access() != Access.PUBLIC))) {
      return false;
    }
    var markerData = container.getPersistentDataContainer();
    String unclaimed =
        markerData.has(soloCache) ? markerData.get(personalHunt, PersistentDataType.STRING) : null;
    boolean available = unclaimed != null && plugin.gearAvailable(cache.owner(), unclaimed);
    return !available || (expired && cache.access() == Access.PUBLIC);
  }

  private void clear(Cache cache, Container container) {
    var markerData = container.getPersistentDataContainer();
    String unclaimed =
        markerData.has(soloCache) ? markerData.get(personalHunt, PersistentDataType.STRING) : null;
    boolean available = unclaimed != null && plugin.gearAvailable(cache.owner(), unclaimed);
    if (!cache.sign().getType().isAir()) {
      if (ownsSign(cache.sign(), markerData)) {
        cache.sign().setType(cache.oldSign(), false);
      } else {
        // A foreign or legacy sign may depend on this chest for support. Leave its
        // backing and any physical contents intact, retiring only MAM's service.
        for (var key : List.of(marker, personalHunt, soloCache, decor, signState))
          markerData.remove(key);
        if (!container.update(false, false)) return;
        untrack(cache);
        if (available) dropClaim(cache.chest().getLocation(), cache.owner(), unclaimed, false);
        return;
      }
    }
    Inventory inventory = container.getInventory();
    ItemStack[] pending = inventory.getContents();
    inventory.clear();
    cache.chest().setType(cache.oldChest(), false);
    // Older glowstone pedestals have no ownership marker. Leave them in place.
    untrack(cache);
    if (available)
      dropClaim(cache.chest().getLocation().add(0.5, 0.5, 0.5), cache.owner(), unclaimed, false);
    for (ItemStack item : pending) {
      if (item != null && !item.isEmpty()) {
        cache
            .chest()
            .getWorld()
            .dropItemNaturally(cache.chest().getLocation().add(0.5, 0.5, 0.5), item);
      }
    }
  }

  private boolean ownsSign(Block block, org.bukkit.persistence.PersistentDataContainer chestData) {
    String identity = chestData.get(decor, PersistentDataType.STRING);
    if (identity == null || block.getType() != SIGN || !(block.getState() instanceof Sign sign))
      return false;
    var tags = sign.getPersistentDataContainer();
    return identity.equals(tags.get(decor, PersistentDataType.STRING))
        && tags.getKeys().equals(Set.of(decor))
        && sign.getAllowedEditorUniqueId() == null
        && signature(sign).equals(chestData.get(signState, PersistentDataType.STRING));
  }

  boolean isRewardInventory(Inventory inventory) {
    return cacheFor(inventory) != null;
  }

  private Cache cacheFor(Inventory inventory) {
    Location location = inventory.getLocation();
    return location == null ? null : caches.get(location.getBlock());
  }

  @EventHandler
  public void load(ChunkLoadEvent event) {
    recover(event.getChunk());
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void unload(ChunkUnloadEvent event) {
    if (chestsByChunk.isEmpty()) return;
    Chunk chunk = event.getChunk();
    var chests = chestsByChunk.get(new ChunkKey(chunk.getWorld(), chunk.getX(), chunk.getZ()));
    if (chests == null) return;
    for (Block chest : List.copyOf(chests)) {
      Cache cache = caches.get(chest);
      if (cache != null) untrack(cache);
    }
  }

  @EventHandler
  public void close(InventoryCloseEvent event) {
    Cache cache = cacheFor(event.getInventory());
    if (cache != null && plugin.isEnabled()) {
      // Wait until vanilla has finished closing the view and handling its cursor.
      Bukkit.getScheduler().runTask(plugin, () -> remove(cache, false));
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void open(InventoryOpenEvent event) {
    Cache cache = cacheFor(event.getInventory());
    if (cache != null && (!(event.getPlayer() instanceof Player viewer)
        || !GuildAccess.canTransact(viewer))) {
      event.setCancelled(true);
      return;
    }
    if (cache != null && !cache.permits(event.getPlayer().getUniqueId())) {
      event.setCancelled(true);
      event
          .getPlayer()
          .sendMessage(
              Component.text(
                  "This bounty reward belongs to another hunter.",
                  net.kyori.adventure.text.format.NamedTextColor.RED));
      return;
    }
    if (cache != null && cache.chest().getState() instanceof Container container) {
      String hunt =
          container.getPersistentDataContainer().get(personalHunt, PersistentDataType.STRING);
      if (hunt != null && event.getPlayer() instanceof Player player) {
        event.setCancelled(true);
        Bukkit.getScheduler()
            .runTask(
                plugin,
                () -> {
                  if (!GuildAccess.canTransact(player)
                      || !player.getWorld().equals(cache.chest().getWorld())
                      || player.getLocation().distanceSquared(cache.chest().getLocation()) > 100)
                    return;
                  // The block can change between the inventory event and this task.
                  if (caches.get(cache.chest()) != cache
                      || !cache
                          .chest()
                          .getWorld()
                          .isChunkLoaded(cache.chest().getX() >> 4, cache.chest().getZ() >> 4)
                      || cache.chest().getType() != CHEST
                      || !(cache.chest().getState(false) instanceof Container current)) return;
                  var tags = current.getPersistentDataContainer();
                  if (!cache.markerValue().equals(tags.get(marker, PersistentDataType.STRING))
                      || !hunt.equals(tags.get(personalHunt, PersistentDataType.STRING))) return;
                  String denied = LwcProtection.access(player, cache.chest(), true);
                  if (denied == null) denied = protection.boardAccess(player, cache.chest());
                  if (denied != null) {
                    player.sendMessage(
                        Component.text(denied, net.kyori.adventure.text.format.NamedTextColor.RED));
                    return;
                  }
                  if (plugin.redeemGear(player, cache.owner(), hunt)) remove(cache, false);
                });
      }
    }
  }

  @EventHandler
  public void loadItems(EntitiesLoadEvent event) {
    event.getEntities().forEach(this::retireStaleSlip);
  }

  private boolean hasClaimTag(PersistentDataContainer tags) {
    return tags.has(dropOwner) || tags.has(personalHunt);
  }

  private GearClaim prepareSlip(Item item, PersistentDataContainer tags) {
    // Old slips could be immortal. Reset their age only on the transition to a finite lifetime.
    if (item.isUnlimitedLifetime()) {
      item.setUnlimitedLifetime(false);
      item.setTicksLived(1);
    }
    UUID owner = MarkAndMantle.readUuid(tags, dropOwner);
    UUID hunt = MarkAndMantle.readUuid(tags, personalHunt);
    if (owner == null
        || hunt == null
        || (tags.has(privateDrop) && !owner.equals(MarkAndMantle.readUuid(tags, privateDrop)))) {
      loadedSlips.remove(item);
      return null;
    }
    return new GearClaim(owner, hunt.toString());
  }

  private void retireStaleSlip(org.bukkit.entity.Entity entity) {
    if (!(entity instanceof Item item)) return;
    var tags = item.getPersistentDataContainer();
    if (!hasClaimTag(tags)) return;
    GearClaim slip = prepareSlip(item, tags);
    if (slip == null) return;
    if (plugin.gearAvailable(slip.owner(), slip.hunt())) loadedSlips.put(item, slip);
    else item.remove();
  }

  @EventHandler(ignoreCancelled = true)
  public void privatePickup(EntityPickupItemEvent event) {
    Item item = event.getItem();
    var tags = item.getPersistentDataContainer();
    if (!hasClaimTag(tags)) {
      // Older owner-bound physical gear has just the private pickup restriction.
      if (tags.has(privateDrop)
          && !event.getEntity().getUniqueId().equals(MarkAndMantle.readUuid(tags, privateDrop)))
        event.setCancelled(true);
      return;
    }
    event.setCancelled(true);
    GearClaim slip = prepareSlip(item, tags);
    if (slip == null) {
      item.setPickupDelay(40);
      return;
    }
    if (tags.has(privateDrop) && !slip.owner().equals(event.getEntity().getUniqueId())) return;
    if (event.getEntity() instanceof Player player) {
      if (plugin.redeemGear(player, slip.owner(), slip.hunt())) item.remove();
      else item.setPickupDelay(40);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void privateHopper(InventoryPickupItemEvent event) {
    if (event.getItem().getPersistentDataContainer().has(dropOwner)
        || event.getItem().getPersistentDataContainer().has(privateDrop)) event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void privateMerge(ItemMergeEvent event) {
    if (event.getEntity().getPersistentDataContainer().has(dropOwner)
        || event.getTarget().getPersistentDataContainer().has(dropOwner)
        || event.getEntity().getPersistentDataContainer().has(privateDrop)
        || event.getTarget().getPersistentDataContainer().has(privateDrop))
      event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void transportTarget(
      io.papermc.paper.event.entity.ItemTransportingEntityValidateTargetEvent event) {
    if (caches.containsKey(event.getBlock())) event.setAllowed(false);
  }

  @EventHandler(ignoreCancelled = true)
  public void transfer(InventoryMoveItemEvent event) {
    if (cacheFor(event.getSource()) != null || cacheFor(event.getDestination()) != null) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void breakBlock(BlockBreakEvent event) {
    if (protectedBlocks.containsKey(event.getBlock())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void changeBlock(EntityChangeBlockEvent event) {
    if (protectedBlocks.containsKey(event.getBlock())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void burn(BlockBurnEvent event) {
    if (protectedBlocks.containsKey(event.getBlock())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void joinChest(BlockPlaceEvent event) {
    Block chest = event.getBlockPlaced();
    if (chest.getType() == CHEST
        && FACES.stream().anyMatch(face -> caches.containsKey(chest.getRelative(face)))) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void lockCache(PlayerInteractEvent event) {
    Block target = event.getClickedBlock();
    if (target != null
        && protectedBlocks.containsKey(target)
        && HallProtection.lockCreation(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler
  public void protectWax(PlayerInteractEvent event) {
    if (event.getAction() == Action.RIGHT_CLICK_BLOCK
        && caches.containsKey(event.getClickedBlock())
        && event.getItem() != null
        && org.bukkit.Tag.ITEMS_AXES.isTagged(event.getItem().getType())) {
      event.setUseItemInHand(Event.Result.DENY);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void physics(BlockPhysicsEvent event) {
    if (protectedBlocks.containsKey(event.getBlock())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void flow(BlockFromToEvent event) {
    if (protectedBlocks.containsKey(event.getToBlock())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void entityExplosion(EntityExplodeEvent event) {
    event.blockList().removeIf(protectedBlocks::containsKey);
  }

  @EventHandler(ignoreCancelled = true)
  public void blockExplosion(BlockExplodeEvent event) {
    event.blockList().removeIf(protectedBlocks::containsKey);
  }

  @EventHandler(ignoreCancelled = true)
  public void extend(BlockPistonExtendEvent event) {
    if (event.getBlocks().stream().anyMatch(protectedBlocks::containsKey)) {
      event.setCancelled(true);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void retract(BlockPistonRetractEvent event) {
    if (event.getBlocks().stream().anyMatch(protectedBlocks::containsKey)) {
      event.setCancelled(true);
    }
  }
}
