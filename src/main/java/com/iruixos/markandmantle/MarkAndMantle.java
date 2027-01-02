package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Contract;
import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Hunt;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Prize;
import com.iruixos.markandmantle.GuildData.Rank;
import com.iruixos.markandmantle.HallBuilder.Facing;
import com.iruixos.markandmantle.HallBuilder.Plan;
import com.iruixos.markandmantle.HallBuilder.Site;
import io.papermc.paper.ServerBuildInfo;
import io.papermc.paper.registry.data.dialog.ActionButton;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Rotatable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;

public final class MarkAndMantle extends JavaPlugin implements Listener {
  static final String USE_PERMISSION = "markandmantle.use";
  static final String ADMIN_PERMISSION = "markandmantle.admin";
  private static final String DISPLAY_NAME = "Mark & Mantle";
  private String lootRecoveryWarning;
  private static final String LEGACY_PLUGIN_NAME = "BountyGuild";
  private static final long PREVIEW_LIFETIME = 120_000;
  private static final long OFFER_LIFETIME = 120_000;
  private static final Particle.DustOptions CUT = new Particle.DustOptions(Color.RED, 0.9f);
  private static final Particle.DustOptions FILL = new Particle.DustOptions(Color.AQUA, 0.9f);
  private static final String PREVIEW_USAGE =
      "/markandmantle guildhall preview <id> <north|east|south|west> [x z] [--layout <id>] [--profile <id>] [--floor-y <y>]";
  private static final String BOUNTY_USAGE = "/markandmantle bounty [status|forfeit|abandon|claim]";
  private static final String COOLDOWN_USAGE =
      "/markandmantle bountycooldown reset <player|uuid> <rank|all>";
  private static final String ROTATION_USAGE = "/markandmantle bounty rotate <profile> <rank|all>";
  private final Map<StationKey, Station> stations = new HashMap<>();
  private final Map<ChunkKey, List<Station>> rankSigns = new HashMap<>();
  private final Map<ChunkKey, List<HallAddition>> hallAdditions = new HashMap<>();
  private final Map<ChunkKey, List<Hall>> interiorUpdates = new HashMap<>();
  private final Map<String, HallJournal> pendingHalls = new HashMap<>();
  private HallWork hallWork = new HallWork(this);
  private final HallEditChecks hallEdits = new HallEditChecks(this);
  private final Set<String> activeHallWrites = new HashSet<>();
  private final Set<String> queuedExpansions = new HashSet<>();

  private record ExpansionWait(String reason, boolean automatic, int delay) {}

  private final Map<String, ExpansionWait> expansionWaits = new HashMap<>();
  private final Map<String, HallObstructions.Report> obstructionReports = new HashMap<>();
  private final Set<String> surveyRequests = new HashSet<>();
  private final Map<String, HallJournal> occupiedRetries = new HashMap<>();
  private final Set<String> unreadableHallJournals = new HashSet<>();
  private final Map<ChunkKey, List<HallBoardUpdate>> boardUpdates = new HashMap<>();
  private final Set<String> blockedBoards = new HashSet<>();
  private final Map<UUID, Preview> previews = new HashMap<>();
  private final Map<UUID, UUID> previewRequests = new HashMap<>();
  private final Map<UUID, List<Offer>> offers = new HashMap<>();
  private final Map<Rank, Long> cooldownMillis = new EnumMap<>(Rank.class);
  private final Map<Rank, Integer> turnInXp = new EnumMap<>(Rank.class);
  private final Map<Rank, Integer> forfeitXp = new EnumMap<>(Rank.class);
  private final Map<UUID, UUID> forfeitConfirmations = new HashMap<>();
  private int forfeitLockoutMinutes;
  private final Map<UUID, UUID> accepting = new HashMap<>();
  private Parties parties;
  private GuildProgression progression;
  private final Map<UUID, Station> pendingStations = new HashMap<>();
  private final Map<UUID, org.bukkit.scheduler.BukkitTask> searchTimers = new HashMap<>();
  private static final double STATION_RADIUS = 6.0;
  private GuildData data;
  private GuildWrites guildWrites;
  private final Set<UUID> claiming = new HashSet<>();

  GuildWrites guildWrites() {
    return guildWrites;
  }

  HallWork hallWork() {
    return hallWork;
  }

  private Encounters encounters;
  private BountyLoot equipmentLoot;
  private BountyStructures bountyStructures;
  private final NamespacedKey receptionistKey = guildKey("receptionist");
  private NamespacedKey paperworkKey;
  private NamespacedKey payoutKey;
  private NamespacedKey forfeitKey;
  private int cutFill;
  private int minDistance;
  private int maxDistance;
  private int remoteDistance;
  private int remoteChance;
  private int searchRadius;
  private BountyRotation bountyRotation;

  private record StationKey(UUID world, Point point) {}

  private record ChunkKey(UUID world, int x, int z) {}

  private record HallAddition(
      Hall hall,
      Point position,
      NamespacedKey marker,
      BlockData blockData,
      BlockFace supportFace,
      Material support,
      List<String> signLines,
      BlockFace legacyRotation,
      boolean trackPlacement,
      HallStyle style,
      boolean patternOnly) {
    byte version() {
      return (byte) (legacyRotation == null ? 1 : 2);
    }
  }

  private record Station(Hall hall, Rank rank) {}

  private record Preview(Site site, Plan plan, long until) {}

  private record Offer(
      UUID token,
      Station station,
      Contract contract,
      BountyRotation.Round round,
      long until,
      UUID pendingSearch) {
    static Offer forStatus(Station station, UUID pendingSearch) {
      return new Offer(
          UUID.randomUUID(),
          station,
          null,
          null,
          System.currentTimeMillis() + OFFER_LIFETIME,
          pendingSearch);
    }
  }

  private record Bounds(int minX, int maxX, int minZ, int maxZ) {
    static Bounds at(int x, int z, Facing facing, HallLayout layout) {
      return at(x, z, facing, layout.extent());
    }

    static Bounds at(int x, int z, Facing facing, HallLayout.Extent extent) {
      Point first = facing.point(x, 0, z, extent.left(), 0, extent.front());
      Point last = facing.point(x, 0, z, extent.right(), 0, extent.rear());
      return new Bounds(
          Math.min(first.x(), last.x()),
          Math.max(first.x(), last.x()),
          Math.min(first.z(), last.z()),
          Math.max(first.z(), last.z()));
    }

    boolean overlaps(Bounds other) {
      return minX <= other.maxX && maxX >= other.minX && minZ <= other.maxZ && maxZ >= other.minZ;
    }
  }

  private DiagnosticsLog diagnosticsLog;
  DeliveryJournal deliveries;
  private StartupMaps startupMaps;
  private BountyMap.Index bountyMapIndex;

  private BountyMap.Index bountyMaps() {
    if (bountyMapIndex == null) bountyMapIndex = new BountyMap.Index(data);
    return bountyMapIndex;
  }

  private final LinkedHashMap<UUID, String> recentPlayerNames = new LinkedHashMap<>();

  @Override
  public void onEnable() {
    hallWork = new HallWork(this);
    printStartupBanner();
    int aggroRange;
    try {
      migrateLegacyData();
      try {
        diagnosticsLog = new DiagnosticsLog(getLogger(), getDataFolder().toPath());
      } catch (IOException | SecurityException failure) {
        getLogger().log(Level.WARNING, "Could not open the Mark & Mantle diagnostics log", failure);
      }
      saveDefaultConfig();
      new YamlConfiguration().load(getDataFolder().toPath().resolve("config.yml").toFile());
      validatePartySettings();
      var recyclingRates = RecyclingRates.load(this);
      data =
          new GuildData(
              getDataFolder().toPath().resolve("guild-state.yml"), ProfileContracts.load(this));
      deliveries = new DeliveryJournal(getDataFolder().toPath().resolve("reward-deliveries"));
      progression = GuildProgression.load(this, data);
      bountyStructures = new BountyStructures(this, data);
      bountyStructures.start();
      Path recyclingFolder = getDataFolder().toPath().resolve("recycling");
      var issuer = new RecyclingGear(recyclingFolder);
      var exchangeLedger = new RecyclingLedger(recyclingFolder.resolve("exchanges"));
      EquipmentLootConfig loot = EquipmentLootConfig.load(this, issuer);
      equipmentLoot = loot.catalogue();
      lootRecoveryWarning = loot.warning();
      deliveries.recycling(exchangeLedger, equipmentLoot, issuer);
      exchangeLedger.releaseOfflineReservations(deliveries, id -> Bukkit.getPlayer(id) == null);
      bountyStructures.recyclingGear(issuer);
      recycler =
          new GearRecycler(
              this,
              data,
              issuer,
              equipmentLoot,
              exchangeLedger,
              deliveries,
              new RecyclingStations(this, exchangeLedger, recyclingFolder),
              recyclingRates,
              progression::reputation);
      for (Rank rank : Rank.values()) {
        cooldownMillis.put(rank, setting("bounties.cooldown-minutes." + rank, 0, 10080) * 60_000L);
        turnInXp.put(rank, setting("bounties.turn-in-xp." + rank, 0, 100_000));
        forfeitXp.put(rank, setting("bounties.forfeit.xp-penalty." + rank, 0, 100_000));
      }
      forfeitLockoutMinutes = setting("bounties.forfeit.lockout-minutes", 0, 10080);
      cutFill = setting("placement.max-cut-fill", 0, 12);
      minDistance = setting("bounties.min-distance", 150, 12000);
      maxDistance = setting("bounties.max-distance", minDistance, 12000);
      remoteDistance = setting("bounties.remote-distance", maxDistance, 16000);
      remoteChance = setting("bounties.remote-chance-percent", 0, 100);
      searchRadius = setting("bounties.search-radius", 40, 180);
      aggroRange = setting("bounties.aggro-range", 8, 128);
      bountyRotation = new BountyRotation(this);
      parties = new Parties(this, data, accepting::containsKey);
      lootCaches = new LootCaches(this, bountyStructures.protection());
      for (String key : List.of("hall-protection.enabled", "hall-protection.public-storage")) {
        if (!getConfig().isBoolean(key))
          throw new IllegalArgumentException(key + " must be true or false");
      }
      if (getConfig().getBoolean("hall-protection.enabled", true)) {
        hallProtection =
            new HallProtection(
                getConfig().getBoolean("hall-protection.public-storage", false),
                lootCaches::isRewardInventory);
        hallProtection.recyclingButton(recycler.stations::isButton);
      }
    } catch (IOException | InvalidConfigurationException | IllegalArgumentException error) {
      getLogger()
          .log(Level.SEVERE, "Could not load " + DISPLAY_NAME + ": " + error.getMessage(), error);
      getServer().getPluginManager().disablePlugin(this);
      return;
    }
    paperworkKey = guildKey("paperwork");
    payoutKey = guildKey("last-payout");
    forfeitKey = guildKey("last-forfeit");
    lootCaches.start();
    encounters = new Encounters(this, data, aggroRange, equipmentLoot, lootCaches);
    guildWrites = new GuildWrites(getLogger());
    data.backgroundWrites(guildWrites);
    getServer()
        .getScheduler()
        .runTaskTimer(
            this,
            () -> {
              guildWrites.tick();
              data.pumpWrites();
            },
            1,
            1);
    if (!getServer().getWorlds().isEmpty())
      HallBuilder.warmRuntime(getServer().getWorlds().getFirst());
    startHalls();
    // Retire only our own patrol while this hall has an active writer. A guard
    // wandering under the new balcony must not indefinitely block its own upgrade.
    hallGuards = new HallGuards(data, this::servingHall);
    hallGuards.start(this);
    guildTraders = new GuildTraders(data, this::servingHall, GuildTraderShop.load(this),
        bountyStructures.protection());
    guildTraders.start(this);
    traderEditor = new TraderEditor(this, guildTraders);
    getServer().getScheduler().runTaskTimer(this, traderEditor::tick, 5, 5);
    recycler.start();
    progression.start();
    if (hallProtection != null) getServer().getPluginManager().registerEvents(hallProtection, this);
    getServer().getPluginManager().registerEvents(this, this);
    for (World world : Bukkit.getWorlds()) {
      world.getEntitiesByClass(Villager.class).forEach(this::refreshReceptionist);
    }
    restoreMaps();
    for (Player online : Bukkit.getOnlinePlayers()) rememberName(online);
    if (lootRecoveryWarning != null) {
      long tenMinutes = 10 * 60 * 20L;
      getServer()
          .getScheduler()
          .runTaskTimer(
              this,
              () -> Bukkit.getOnlinePlayers().forEach(this::warnOperatorAboutLoot),
              1L,
              tenMinutes);
    }
    getServer().getPluginManager().registerEvents(encounters, this);
    getServer().getScheduler().runTask(this, encounters::reconcileLoaded);
    getServer().getScheduler().runTask(this, () -> Bukkit.getWorlds().forEach(this::upgradeHalls));
    rankSigns.forEach(
        (chunk, signs) -> {
          World world = Bukkit.getWorld(chunk.world());
          if (world != null) {
            lowerRankSigns(world, signs);
          }
        });
    getServer().getScheduler().runTaskTimer(this, encounters::tick, 20, 10);
    getServer().getScheduler().runTaskTimer(this, this::showPreviews, 5, 10);
    getServer().getScheduler().runTaskTimer(this, this::showSearchBoundaries, 1, 5);
  }

  private void migrateLegacyData() throws IOException {
    if (getServer().getPluginManager().getPlugin(LEGACY_PLUGIN_NAME) != null) {
      throw new IOException("Remove the BountyGuild JAR before starting Mark & Mantle.");
    }
    Path current = getDataFolder().toPath();
    Path legacy = current.resolveSibling(LEGACY_PLUGIN_NAME);
    if (Files.notExists(legacy)) {
      return;
    }
    if (!Files.isDirectory(legacy)) {
      throw new IOException(legacy + " must be a directory.");
    }
    if (Files.exists(current)) {
      throw new IOException(
          "Both "
              + legacy
              + " and "
              + current
              + " exist. Keep the intended data in "
              + current
              + " and move the other directory aside.");
    }
    Files.move(legacy, current);
    getLogger().info("Migrated BountyGuild data to " + current.getFileName() + ".");
  }

  static NamespacedKey guildKey(String key) {
    // Keep the persisted keys used by existing entities, items, players, and chunks.
    return NamespacedKey.fromString("bountyguild:" + key);
  }

  static UUID readUuid(PersistentDataContainer tags, NamespacedKey key) {
    if (!tags.has(key, PersistentDataType.STRING)) return null;
    String value = tags.get(key, PersistentDataType.STRING);
    if (value == null || value.length() != 36) return null;
    try {
      UUID id = UUID.fromString(value);
      return id.toString().equalsIgnoreCase(value) ? id : null;
    } catch (IllegalArgumentException malformed) {
      return null;
    }
  }

  private void printStartupBanner() {
    ServerBuildInfo server = ServerBuildInfo.buildInfo();
    String build = server.buildNumber().isPresent() ? " #" + server.buildNumber().getAsInt() : "";
    List<String> lines =
        List.of(
            "[MM] " + DISPLAY_NAME + " v" + getPluginMeta().getVersion(),
            "     by iruixos",
            "     "
                + server.brandName()
                + " "
                + server.minecraftVersionId()
                + build
                + " / MC "
                + getServer().getMinecraftVersion());
    int width = lines.stream().mapToInt(String::length).max().orElseThrow();
    String border = "+" + "-".repeat(width + 2) + "+";
    getLogger().info(border);
    for (String line : lines) {
      getLogger().info("| " + line + " ".repeat(width - line.length()) + " |");
    }
    getLogger().info(border);
  }

  @Override
  public void onDisable() {
    try {
      if (traderEditor != null) stopComponent("trader editor", traderEditor::close);
      stopComponent("hall work", hallWork::close);
      if (encounters != null) stopComponent("pending encounters", encounters::drainDeaths);
      if (guildWrites != null) stopComponent("pending guild writes", this::drainGuildWrites);
      if (recycler != null) stopComponent("gear recycling", recycler::stop);
      if (hallGuards != null) stopComponent("hall guards", hallGuards::stop);
      if (guildTraders != null) stopComponent("guild traders", guildTraders::stop);
      if (progression != null) stopComponent("guild progression", progression::stop);
      hallProtection = null;
      if (lootCaches != null) stopComponent("reward chests", lootCaches::stop);
      if (bountyStructures != null) stopComponent("bounty surveys", bountyStructures::shutdown);
      accepting.clear();
      previews.clear();
      previewRequests.clear();
      pendingStations.clear();
      if (encounters != null) stopComponent("encounter checkpoints", encounters::shutdown);
    } finally {
      if (guildWrites != null) {
        stopComponent("final guild writes", this::drainGuildWrites);
        guildWrites.close();
      }
      if (diagnosticsLog != null) {
        diagnosticsLog.close();
        diagnosticsLog = null;
      }
    }
  }

  private void drainGuildWrites() throws IOException {
    do {
      guildWrites.drain();
      data.flushWrites();
    } while (guildWrites.hasPending());
  }

  private void stopComponent(String name, java.io.Closeable cleanup) {
    try {
      cleanup.close();
    } catch (IOException | RuntimeException failure) {
      getLogger().log(Level.SEVERE, "Could not shut down " + name, failure);
    }
  }

  void logSurveyRejection(String message) {
    if (diagnosticsLog != null) diagnosticsLog.surveyRejection(message);
  }

  private LootCaches lootCaches;
  private HallProtection hallProtection;
  private HallGuards hallGuards;
  private GuildTraders guildTraders;
  private TraderEditor traderEditor;
  private GearRecycler recycler;

  /** Main-thread, read-only API for companion plugins; no chunk loads. */
  public boolean hasProtectedBlocks(World world, org.bukkit.util.BoundingBox box) {
    if (!Bukkit.isPrimaryThread() || data == null || bountyStructures == null || lootCaches == null)
      return true;
    if (bountyStructures.protection().deathChest(world, box)) return true;
    if (bountyStructures.intersects(world, box) || lootCaches.intersects(world, box)) return true;
    if (!unreadableHallJournals.isEmpty()) return true;
    return data.halls.values().stream().anyMatch(hall -> hallIntersects(world, box, hall))
        || pendingHalls.values().stream()
            .anyMatch(entry -> hallIntersects(world, box, entry.footprint()));
  }

  /** Main-thread LWC coordinate check. An unavailable lock index defers the companion edit. */
  public boolean hasLockedBlock(org.bukkit.block.Block block) {
    return !Bukkit.isPrimaryThread()
        || block == null
        || LwcProtection.region(block.getWorld(), org.bukkit.util.BoundingBox.of(block)) != null;
  }

  /** Main-thread integration query for harvest and mining provenance. */
  public boolean isGeneratedBlock(org.bukkit.block.Block block) {
    if (!Bukkit.isPrimaryThread() || data == null || bountyStructures == null) return true;
    if (bountyStructures.isGeneratedBlock(block)) return true;
    if (hallProtection != null) return hallProtection.regions.contains(block);
    var box = org.bukkit.util.BoundingBox.of(block);
    return data.halls.values().stream()
        .anyMatch(hall -> hallIntersects(block.getWorld(), box, hall));
  }

  private boolean hallIntersects(World world, org.bukkit.util.BoundingBox box, Hall hall) {
    if (!hall.world().equals(world.getUID())) return false;
    var extent = hall.extent();
    Point first = hall.at(new Point(extent.left() - 2, extent.low() - 12, extent.front() - 2));
    Point last = hall.at(new Point(extent.right() + 2, extent.high() + 2, extent.rear() + 2));
    return box.overlaps(
        new org.bukkit.util.BoundingBox(
            Math.min(first.x(), last.x()),
            Math.min(first.y(), last.y()),
            Math.min(first.z(), last.z()),
            Math.max(first.x(), last.x()) + 1,
            Math.max(first.y(), last.y()) + 1,
            Math.max(first.z(), last.z()) + 1));
  }

  BountyStructures bountyStructures() {
    return bountyStructures;
  }

  private int setting(String key, int min, int max) {
    if (!getConfig().isInt(key)) {
      throw new IllegalArgumentException(key + " must be a whole number");
    }
    int value = getConfig().getInt(key);
    if (value < min || value > max) {
      throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
    }
    return value;
  }

  private void validatePartySettings() {
    setting("bounties.parties.max-members", 2, 8);
    setting("bounties.parties.invite-seconds", 15, 600);
    validatePartyNumber("minimum-contribution-damage", 100);
    validatePartyNumber("scaling.health-per-member", 1);
    validatePartyNumber("scaling.damage-per-member", 0.5);
  }

  private void validatePartyNumber(String setting, double max) {
    String key = "bounties.parties." + setting;
    Object value = getConfig().get(key);
    if (!(value instanceof Number number)
        || !Double.isFinite(number.doubleValue())
        || number.doubleValue() < 0
        || number.doubleValue() > max) {
      throw new IllegalArgumentException(key + " must be a number between 0 and " + max);
    }
  }

  private void index(Hall hall) {
    index(hall, hallFixtures(hall));
  }

  private void index(Hall hall, Map<ChunkKey, List<HallAddition>> fixtures) {
    if (hallProtection != null) hallProtection.index(hall, false);
    if (hall.layout() == HallLayout.FROSTLINE) indexInteriorUpdates(hall);
    fixtures.forEach(
        (chunk, additions) ->
            hallAdditions.computeIfAbsent(chunk, ignored -> new ArrayList<>()).addAll(additions));
    applyLoadedHallFixtures(hall, fixtures.keySet());
    indexStations(hall);
    // Stonewatch runs on the serial hall worker, including halls without any visitors.
    if (hall.layout() != HallLayout.STONEWATCH
        && hall.boardVersion() < hall.layout().boardVersion()) {
      HallBoardUpdate update = new HallBoardUpdate(hall);
      update.edits.keySet().stream()
          .map(p -> new ChunkKey(hall.world(), p.x() >> 4, p.z() >> 4))
          .distinct()
          .forEach(
              key -> boardUpdates.computeIfAbsent(key, ignored -> new ArrayList<>()).add(update));
    }
  }

  private void indexStations(Hall expected) {
    // Expansion and journal recovery can supply a separate copy of the committed hall.
    // Bind to the registry instance so atStation can still reject a replaced hall's offers.
    Hall hall = data.requireRegisteredHall(expected);
    for (Rank rank : Rank.values()) {
      Station station = new Station(hall, rank);
      stations.put(new StationKey(hall.world(), hall.lectern(rank)), station);
      if (hall.layout() != HallLayout.STONEWATCH || hall.stonewatchBoards()) {
        continue;
      }
      Point sign = hall.rankSign(rank);
      BlockFace facing = hall.rankSignFacing(rank);
      ChunkKey signChunk = new ChunkKey(hall.world(), sign.x() >> 4, sign.z() >> 4);
      ChunkKey supportChunk =
          new ChunkKey(
              hall.world(), (sign.x() - facing.getModX()) >> 4, (sign.z() - facing.getModZ()) >> 4);
      rankSigns.computeIfAbsent(signChunk, ignored -> new ArrayList<>()).add(station);
      if (!supportChunk.equals(signChunk)) {
        rankSigns.computeIfAbsent(supportChunk, ignored -> new ArrayList<>()).add(station);
      }
    }
  }

  private void indexInteriorUpdates(Hall hall) {
    Set<ChunkKey> chunks =
        FrostlineHall.interiorUpdatePoints(hall).stream()
            .map(p -> new ChunkKey(hall.world(), p.x() >> 4, p.z() >> 4))
            .collect(Collectors.toSet());
    chunks.forEach(
        key -> interiorUpdates.computeIfAbsent(key, ignored -> new ArrayList<>()).add(hall));
    World world = Bukkit.getWorld(hall.world());
    if (world != null) {
      updateHallInterior(world, hall);
    }
  }

  private void updateHallInterior(World world, Hall hall) {
    hallEdits.run(
        world,
        hall.id() + "/interior",
        () -> editableHall(hall),
        check ->
            FrostlineHall.updateInterior(
                world,
                hall,
                points -> {
                  check.require(HallSiteChecks.bounds(points), hall);
                  return true;
                }));
  }

  boolean recyclerMaintenance(Player player, Block block) {
    return hallProtection == null
        ? player.hasPermission(ADMIN_PERMISSION)
        : hallProtection.maintenanceAt(block, player);
  }

  boolean editableHall(Hall hall) {
    return hall.equals(data.halls.get(hall.id()))
        && !pendingHalls.containsKey(hall.id())
        && !unreadableHallJournals.contains(hall.id())
        && !unreadableHallJournals.contains("*");
  }

  // Hall removal reserves its ID before the writer publishes its intent. No new payout
  // may be committed in that gap, or the pending removal would lock its own chest.
  boolean servingHall(Hall hall) {
    return !activeHallWrites.contains(hall.id()) && editableHall(hall);
  }

  private void requireHallPlacementRegion(World world, BoundingBox bounds) {
    String reason = bountyStructures.protection().registeredRegion(world, bounds);
    if (reason != null) throw new IllegalStateException(reason);
  }

  private void updateBoards(World world, HallBoardUpdate update) {
    Hall hall = update.oldHall;
    String id = hall.id();
    hallEdits.run(
        world,
        id + "/boards",
        () -> editableHall(hall) && world.getUID().equals(hall.world()),
        check -> updateBoards(world, update, check));
  }

  private void updateBoards(World world, HallBoardUpdate update, HallEditChecks.Check check) {
    Hall hall = update.oldHall;
    String id = hall.id();
    if (update.edits.keySet().stream().anyMatch(p -> !world.isChunkLoaded(p.x() >> 4, p.z() >> 4)))
      return;
    var markers = HallBoardUpdate.markers(world, hall);
    var marker = HallBoardUpdate.marker(hall);
    if (!activeHallWrites.add(id)) return;
    try {
      var footprint = HallSiteChecks.bounds(update.edits.keySet());
      check.require(footprint, hall);
      boolean resuming = markers.has(marker);
      Point conflict = update.conflict(world, resuming);
      if (conflict != null) {
        if (blockedBoards.add(id))
          getLogger()
              .warning(
                  "Kept the existing boards for "
                      + id
                      + " because a station block differs at "
                      + conflict);
        return;
      }
      // Flush the intent before the first world edit, even when retrying a failed marker flush.
      markers.set(marker, PersistentDataType.BYTE, (byte) 1);
      world.save(true);
      // Save listeners can change the world synchronously. Recheck both sides of the terrain flush.
      conflict = update.conflict(world, resuming);
      if (conflict != null)
        throw new IllegalStateException("Board changed during save at " + conflict);
      check.require(footprint, hall);
      update.apply(world);
      world.save(true);
      update.verifyApplied(world);
      check.require(footprint, hall);
      data.updateHall(update.newHall);
    } catch (HallEditChecks.Waiting waiting) {
      throw waiting;
    } catch (IOException | RuntimeException failure) {
      getLogger().log(Level.WARNING, "Could not update boards for " + id, failure);
      return;
    } finally {
      activeHallWrites.remove(id);
    }
    stations.values().removeIf(station -> station.hall().equals(hall));
    indexStations(update.newHall);
    clearStationSessions(hall);
    interiorUpdates
        .values()
        .forEach(
            updates ->
                updates.replaceAll(existing -> existing.equals(hall) ? update.newHall : existing));
    forgetBoardUpdate(hall);
    markers.remove(marker);
  }

  private void forgetBoardUpdate(Hall hall) {
    boardUpdates.values().forEach(list -> list.removeIf(update -> update.oldHall.equals(hall)));
    boardUpdates.values().removeIf(List::isEmpty);
    blockedBoards.remove(hall.id());
  }

  private static Map<ChunkKey, List<HallAddition>> hallFixtures(Hall hall) {
    Map<ChunkKey, List<HallAddition>> fixtures = new HashMap<>();
    switch (hall.layout()) {
      case RED_MESA -> {
        addRoomFixtures(fixtures, hall, RedMesaLodge.LOBBY_FIXTURES, "red_mesa_lobby");
        addRoomFixtures(fixtures, hall, RedMesaLodge.KITCHEN_FIXTURES, "red_mesa_kitchen");
        addRoomFixtures(fixtures, hall, RedMesaLodge.MEETING_FIXTURES, "red_mesa_meeting");
        addRoomFixtures(fixtures, hall, RedMesaLodge.BUNK_FIXTURES, "red_mesa_bunks");
      }
      case FROSTLINE -> {
        addRoomFixtures(fixtures, hall, FrostlineHall.DECORATIONS, "frostline_decor");
        addRoomFixtures(
            fixtures, hall, FrostlineHall.SERVICE_DECORATIONS, "frostline_service_decor");
        addRoomFixtures(fixtures, hall, FrostlineHall.ROOM_DECORATIONS, "frostline_room_decor");
      }
      case STONEWATCH -> {
        for (HallFixture fixture : StonewatchInterior.fixtures(hall)) {
          addFixture(
              fixtures,
              hall,
              fixture,
              StonewatchInterior.marker(hall, fixture.position()),
              null,
              null,
              false);
        }
      }
    }
    HallStyle style = hall.layout().style;
    for (HallFixture fixture : style.fixtures) {
      addFixture(
          fixtures, hall, fixture, HallStyle.marker(hall, fixture.position()), null, style, false);
    }
    for (HallFixture fixture : style.stockStandards()) {
      addFixture(
          fixtures, hall, fixture, HallStyle.marker(hall, fixture.position()), null, style, true);
    }
    return fixtures;
  }

  private void applyLoadedHallFixtures(Hall hall, Set<ChunkKey> affectedChunks) {
    World world = Bukkit.getWorld(hall.world());
    if (world != null) {
      for (ChunkKey chunk : affectedChunks) {
        applyHallFixtures(world, chunk);
      }
    }
  }

  private static void addRoomFixtures(
      Map<ChunkKey, List<HallAddition>> additions,
      Hall hall,
      List<HallFixture> fixtures,
      String room) {
    for (HallFixture fixture : fixtures) {
      Point local = fixture.position();
      String marker =
          room + "/" + hall.id() + "/" + (local.x() + 14) + "_" + local.y() + "_" + local.z();
      addFixture(
          additions,
          hall,
          fixture,
          guildKey(marker),
          fixture.facesEntrance() ? hall.facing().direction(0, 1) : null,
          null,
          false);
    }
  }

  private static void addFixture(
      Map<ChunkKey, List<HallAddition>> additions,
      Hall hall,
      HallFixture fixture,
      NamespacedKey marker,
      BlockFace legacyRotation,
      HallStyle style,
      boolean patternOnly) {
    var expansion = hall.hasExpansion() ? HallExpansion.of(hall.layout()) : null;
    if (expansion != null && expansion.cells.containsKey(fixture.position())) return;
    Point position = hall.at(fixture.position());
    ChunkKey chunk = new ChunkKey(hall.world(), position.x() >> 4, position.z() >> 4);
    BlockFace support = fixture.supportFace(hall.facing());
    HallAddition addition =
        new HallAddition(
            hall,
            position,
            marker,
            fixture.blockData(hall.facing()),
            support,
            expansion == null ? fixture.support() : expansion.support(fixture),
            fixture.signLines(),
            legacyRotation,
            style != null || hall.layout() == HallLayout.STONEWATCH,
            style,
            patternOnly);
    additions.computeIfAbsent(chunk, ignored -> new ArrayList<>()).add(addition);
    // A wall and its cloth can load in either order across a chunk boundary.
    ChunkKey backing =
        new ChunkKey(
            hall.world(),
            (position.x() + support.getModX()) >> 4,
            (position.z() + support.getModZ()) >> 4);
    if (!backing.equals(chunk))
      additions.computeIfAbsent(backing, ignored -> new ArrayList<>()).add(addition);
  }

  @EventHandler
  public void updateHallChunk(ChunkLoadEvent event) {
    Chunk chunk = event.getChunk();
    World world = event.getWorld();
    ChunkKey key = new ChunkKey(world.getUID(), chunk.getX(), chunk.getZ());
    List<Station> signs = rankSigns.get(key);
    List<Hall> updates = interiorUpdates.get(key);
    List<HallBoardUpdate> boards = boardUpdates.get(key);
    if (signs != null || hallAdditions.containsKey(key) || updates != null || boards != null) {
      getServer()
          .getScheduler()
          .runTask(
              this,
              () -> {
                if (signs != null) {
                  lowerRankSigns(world, signs);
                }
                applyHallFixtures(world, key);
                if (updates != null) {
                  for (Hall hall : List.copyOf(updates)) {
                    updateHallInterior(world, hall);
                  }
                }
                if (boards != null)
                  List.copyOf(boards).forEach(update -> updateBoards(world, update));
              });
    }
  }

  private void applyHallFixtures(World world, ChunkKey key) {
    hallEdits.run(
        world,
        "fixtures/" + key.x() + "/" + key.z(),
        () -> hallAdditions.containsKey(key) && world.isChunkLoaded(key.x(), key.z()),
        check -> applyHallFixtures(world, key, check));
  }

  private boolean warnedAboutLighting;

  private void checkFixtureLight(Block block, HallAddition addition) {
    var fixture = addition.blockData();
    if (fixture.getMaterial() != Material.LANTERN && fixture.getMaterial() != Material.WALL_TORCH)
      return;
    if (block.getLightFromBlocks() >= fixture.getLightEmission()
        || !fixture.equals(block.getBlockData())) return;
    try {
      HallWorldSave.recheckLight(block);
    } catch (ReflectiveOperationException | LinkageError unavailable) {
      if (!warnedAboutLighting) {
        warnedAboutLighting = true;
        getLogger()
            .warning(
                "Cannot refresh saved light at "
                    + addition.position()
                    + " in "
                    + addition.hall().id()
                    + ". Check the hall lighting. "
                    + unavailable);
      }
    }
  }

  private void applyHallFixtures(World world, ChunkKey key, HallEditChecks.Check check) {
    List<HallAddition> additions = hallAdditions.get(key);
    if (additions == null || !world.isChunkLoaded(key.x(), key.z())) {
      return;
    }
    // Check each chunk batch once, and only if it still contains outstanding retrofits.
    BoundingBox footprint = null;
    for (HallAddition addition : additions) {
      Point p = addition.position();
      if (!world.isChunkLoaded(p.x() >> 4, p.z() >> 4)) continue;
      Block block = HallBuilder.block(world, p);
      var applied = block.getChunk().getPersistentDataContainer();
      byte previous = applied.getOrDefault(addition.marker(), PersistentDataType.BYTE, (byte) 0);
      byte version = addition.version();
      if (previous >= version) {
        checkFixtureLight(block, addition);
        continue;
      }
      Block support = block.getRelative(addition.supportFace());
      if (!world.isChunkLoaded(support.getX() >> 4, support.getZ() >> 4)) continue;
      if (addition.style() != null && !block.getChunk().isEntitiesLoaded()) continue;
      if (footprint == null) {
        footprint = HallSiteChecks.bounds(additions.stream().map(HallAddition::position).toList());
        check.requireFixtures(
            footprint,
            () ->
                additions.stream()
                        .map(HallAddition::hall)
                        .distinct()
                        .map(HallEditChecks::describeHall)
                        .sorted()
                        .collect(Collectors.joining(" | "))
                    + " | next fixture "
                    + addition.blockData().getMaterial()
                    + " for "
                    + addition.hall().id()
                    + " at "
                    + HallSiteChecks.coordinates(p.x(), p.y(), p.z()));
      }
      if (addition.patternOnly()) {
        if (support.getType() == addition.support()
            && addition.blockData().equals(block.getBlockData())
            && block.getState() instanceof org.bukkit.block.Banner banner
            && banner.getPatterns().isEmpty()
            && HallMetadata.fingerprint(banner) != null) {
          addition.style().placeCrest(block, addition.blockData());
          version = HallFixture.PLACED;
        }
      } else if (addition.legacyRotation() != null
          && block.getType() == addition.blockData().getMaterial()
          && block.getBlockData() instanceof Rotatable display
          && display.getRotation() == addition.legacyRotation()) {
        BlockState state = block.getState();
        state.setBlockData(addition.blockData());
        if (!state.update(false, false)) {
          continue;
        }
      } else if (previous == 0
          && block.getType().isAir()
          && support.getType() == addition.support()
          && addition.blockData().isSupported(block)) {
        HallStyle style = addition.style();
        if (style != null && !world.getNearbyEntities(BoundingBox.of(block)).isEmpty()) continue;
        if (style != null && addition.blockData().getMaterial() == style.banner) {
          style.placeCrest(block, addition.blockData());
        } else {
          block.setBlockData(addition.blockData(), false);
        }
        if (addition.trackPlacement()) {
          version = HallFixture.PLACED;
        }
        if (!addition.signLines().isEmpty()) {
          HallBuilder.sign(world, addition.position(), addition.signLines().toArray(String[]::new));
        }
      }
      applied.set(addition.marker(), PersistentDataType.BYTE, version);
    }
  }

  private void lowerRankSigns(World world, List<Station> signs) {
    for (Station station : signs) {
      hallEdits.run(
          world,
          station.hall().id() + "/sign/" + station.rank(),
          () -> editableHall(station.hall()),
          check ->
              HallBuilder.lowerRankSign(
                  world,
                  station.hall(),
                  station.rank(),
                  box -> {
                    check.require(box, station.hall());
                    return true;
                  }));
    }
  }

  @Override
  public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
    String group = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
    String[] subArgs = Arrays.copyOfRange(args, Math.min(1, args.length), args.length);
    switch (group) {
      case "trader", "editor" -> traderEditor.command(sender, group.equals("editor"), subArgs);
      case "guild" -> {
        if (sender instanceof Player player && player.hasPermission(USE_PERMISSION)) {
          if (subArgs.length > 0 && subArgs[0].equalsIgnoreCase("recycling")) {
            if (subArgs.length == 2 && subArgs[1].equalsIgnoreCase("return"))
              recycler.returnGear(player);
            else
              player.sendMessage(
                  "Use the oxidized chest and its button in a guild hall. To take back all unexchanged deposits, use /mam guild recycling return.");
          } else progression.command(player, subArgs);
        } else error(sender, "Guild services require an in-game adventurer.");
      }
      case "rank" -> rankCommand(sender, subArgs);
      case "party" -> {
        if (sender instanceof Player player && player.hasPermission(USE_PERMISSION))
          parties.command(player, subArgs);
        else error(sender, "Guild parties require an in-game player with bounty permission.");
      }
      case "guildhall" -> {
        if (subArgs.length > 0 && subArgs[0].equalsIgnoreCase("maintenance")) {
          if (hallProtection == null) error(sender, "Guild hall protection is disabled.");
          else hallProtection.maintenance(sender, subArgs);
        } else if (sender.hasPermission(ADMIN_PERMISSION)) {
          hallCommand(sender, subArgs);
        } else {
          error(sender, "You do not have permission to manage guild halls.");
        }
      }
      case "bountycooldown" -> {
        if (!sender.hasPermission(ADMIN_PERMISSION)) {
          error(sender, "You do not have permission to reset bounty cooldowns.");
        } else if (subArgs.length == 3 && subArgs[0].equalsIgnoreCase("reset")) {
          resetCooldown(sender, subArgs[1], subArgs[2]);
        } else {
          sender.sendMessage(Component.text(COOLDOWN_USAGE));
        }
      }
      case "bounty" -> {
        if (subArgs.length > 0
            && (subArgs[0].equalsIgnoreCase("recover")
                || subArgs[0].equalsIgnoreCase("inspect")
                || subArgs[0].equalsIgnoreCase("rewardchest"))) {
          bountyAdmin(sender, subArgs);
        } else if (subArgs.length > 0 && subArgs[0].equalsIgnoreCase("structures")) {
          if (!sender.hasPermission(ADMIN_PERMISSION))
            error(sender, "You do not have permission to inspect bounty structures.");
          else
            try {
              bountyStructures.inspect(
                  sender, subArgs.length == 2 ? Integer.parseInt(subArgs[1]) : 1);
            } catch (IllegalArgumentException invalid) {
              error(sender, "Use /mam bounty structures [page].");
            }
        } else if (subArgs.length > 0 && subArgs[0].equalsIgnoreCase("rotate")) {
          if (!sender.hasPermission(ADMIN_PERMISSION))
            error(sender, "You do not have permission to rotate bounties.");
          else if (subArgs.length != 3) sender.sendMessage(Component.text(ROTATION_USAGE));
          else refreshRotation(sender, subArgs[1], subArgs[2]);
        } else if (!(sender instanceof Player player)) {
          error(sender, "Bounty commands require an in-game player.");
        } else if (!player.hasPermission(USE_PERMISSION)) {
          error(sender, "You do not have permission to use bounties.");
        } else if (!bountyCommand(player, subArgs)) {
          sender.sendMessage(Component.text(BOUNTY_USAGE));
        }
      }
      default -> commandHelp(sender);
    }
    return true;
  }

  private void commandHelp(CommandSender sender) {
    sender.sendMessage(
        Component.text(DISPLAY_NAME + " commands (/mam also works)", NamedTextColor.GOLD));
    if (sender instanceof Player && sender.hasPermission(USE_PERMISSION)) {
      sender.sendMessage(Component.text(BOUNTY_USAGE));
      sender.sendMessage(Component.text("/mam party — open the Guild Party menu"));
      sender.sendMessage(Component.text("/mam guild — guild profile and services"));
      sender.sendMessage(
          Component.text("/mam guild recycling return — recover your unexchanged deposits"));
    }
    if (sender instanceof Player && sender.hasPermission(HallProtection.BYPASS)) {
      sender.sendMessage(Component.text(HallProtection.USAGE));
    }
    if (sender.hasPermission(ADMIN_PERMISSION)) {
      if (TraderEditor.allowed(sender)) {
        sender.sendMessage(Component.text("/mam editor — open the Guild Shop Editor"));
        sender.sendMessage(
            Component.text("/mam trader import <code> | review | confirm <id> | cancel | reload"));
      }
      sender.sendMessage(Component.text(hallUsage(sender)));
      sender.sendMessage(Component.text(COOLDOWN_USAGE));
      sender.sendMessage(Component.text(ROTATION_USAGE));
      sender.sendMessage(Component.text("/markandmantle bounty structures [page]"));
      sender.sendMessage(Component.text("/mam bounty inspect <player|uuid>"));
      sender.sendMessage(Component.text("/mam bounty recover <player|uuid>"));
      sender.sendMessage(Component.text("/mam bounty rewardchest <player|uuid>"));
      sender.sendMessage(Component.text("/mam rank override <player|uuid> <D|C|B|A|S|all|reset>"));
      sender.sendMessage(Component.text("/mam rank info <player|uuid>"));
    }
  }

  private static String hallUsage(CommandSender sender) {
    String shared =
        "/markandmantle guildhall list\n"
            + "/markandmantle guildhall obstructions <id> [page|scan]\n"
            + "/markandmantle guildhall upgrade <id>\n"
            + "/markandmantle guildhall remove <id>";
    return sender instanceof Player
        ? PREVIEW_USAGE + "\n/markandmantle guildhall create <id>\n" + shared
        : shared;
  }

  static Player onlinePlayer(String nameOrId) {
    try {
      return Bukkit.getPlayer(UUID.fromString(nameOrId));
    } catch (IllegalArgumentException notUuid) {
      return Bukkit.getPlayerExact(nameOrId);
    }
  }

  private static UUID knownPlayer(CommandSender sender, String name) {
    try {
      return UUID.fromString(name);
    } catch (IllegalArgumentException notUuid) {
      Player online = Bukkit.getPlayerExact(name);
      if (online != null) return online.getUniqueId();
      var known = Bukkit.getOfflinePlayerIfCached(name);
      if (known != null) return known.getUniqueId();
      error(sender, "Unknown player. Use a cached username or the player's UUID.");
      return null;
    }
  }

  private void bountyAdmin(CommandSender sender, String[] args) {
    if (!sender.hasPermission(ADMIN_PERMISSION)) {
      error(sender, "You do not have permission to inspect or recover bounties.");
      return;
    }
    if (args.length != 2) {
      error(sender, "Use /mam bounty " + args[0] + " <player|uuid>.");
      return;
    }
    if (args[0].equalsIgnoreCase("rewardchest")) {
      Player target = onlinePlayer(args[1]);
      if (!GuildAccess.visible(sender, target)) {
        error(sender, "The hunter must be online. Use their exact name or UUID.");
        return;
      }
      UUID owner = target.getUniqueId();
      Hunt hunt = data.hunts.get(owner);
      if (hunt == null || !hunt.complete()) {
        error(sender, target.getName() + " has no completed bounty awaiting turn-in.");
      } else if (!data.hasPendingGear(owner)) {
        error(sender, "This bounty has no saved equipment for " + target.getName() + ".");
      } else if (!gearAvailable(target, hunt.id().toString())) {
        error(
            sender,
            "That equipment was already claimed or reserved. The recipient can retry a pending delivery with /mam bounty claim.");
      } else {
        lootCaches.restoreChest(target, hunt, sender);
      }
      return;
    }
    UUID id = knownPlayer(sender, args[1]);
    if (id == null) return;
    if (args[0].equalsIgnoreCase("recover")) {
      if (!encounters.recover(id)) {
        error(
            sender,
            "No active bounty could be reset. Inspect the bounty and check the server log.");
        return;
      }
      sender.sendMessage(
          Component.text("Remaining targets reset. Approach the search area to respawn them."));
      return;
    }
    UUID leader = data.leaderOf(id);
    Station pending = pendingStations.get(leader);
    if (pending != null) {
      sender.sendMessage(
          Component.text(
              "Pending "
                  + pending.rank()
                  + "-rank search at "
                  + pending.hall().name()
                  + " | Leader: "
                  + leader));
    }
    var records = deliveries.pending(id);
    if (!records.isEmpty()) {
      String kinds =
          records.stream()
              .map(DeliveryJournal.Entry::kind)
              .distinct()
              .sorted()
              .collect(java.util.stream.Collectors.joining(", "));
      sender.sendMessage(
          Component.text(
              "Saved delivery records for "
                  + id
                  + ": "
                  + records.size()
                  + " ("
                  + kinds
                  + "). Records can remain until a reconnect confirms receipt."));
    }
    Hunt hunt = data.huntFor(id);
    if (hunt == null) {
      if (pending == null && records.isEmpty())
        sender.sendMessage(Component.text("No active bounty or unclaimed payout for " + id + "."));
      return;
    }
    List<UUID> targets = hunt.entities();
    long loaded =
        targets.stream()
            .map(Bukkit::getEntity)
            .filter(entity -> entity != null && entity.isValid())
            .count();
    sender.sendMessage(
        Component.text(
            hunt.rank()
                + "-rank "
                + hunt.contract().name()
                + " | "
                + hunt.id()
                + "\n"
                + (hunt.complete() ? "Payout pending" : "Active")
                + " | Hall: "
                + hunt.hall()
                + " | Search centre: "
                + hunt.x()
                + ", "
                + hunt.z()
                + "\nTargets defeated: "
                + hunt.defeatedCount()
                + "/"
                + hunt.contract().count()
                + " | Loaded/tracked: "
                + loaded
                + "/"
                + targets.size()));
  }

  private void rankCommand(CommandSender sender, String[] args) {
    if (!sender.hasPermission(ADMIN_PERMISSION)) {
      error(sender, "You do not have permission to manage rank access.");
      return;
    }
    if (args.length < 2
        || !(args[0].equalsIgnoreCase("info") && args.length == 2
            || args[0].equalsIgnoreCase("override") && args.length == 3)) {
      error(sender, "Use /mam rank info <player> or /mam rank override <player> <rank|all|reset>.");
      return;
    }
    UUID id = knownPlayer(sender, args[1]);
    if (id == null) return;
    try {
      if (args[0].equalsIgnoreCase("override")) {
        Rank rank =
            args[2].equalsIgnoreCase("reset")
                ? null
                : args[2].equalsIgnoreCase("all")
                    ? Rank.S
                    : Rank.valueOf(args[2].toUpperCase(Locale.ROOT));
        progression.override(id, rank);
        getLogger()
            .info(
                sender.getName()
                    + " set rank override for "
                    + id
                    + " to "
                    + (rank == null ? "reset" : rank));
      }
      sender.sendMessage(
          Component.text(
              "Earned: "
                  + progression.earned(id)
                  + " | Override: "
                  + (progression.override(id) == null ? "None" : progression.override(id))
                  + " | Access: "
                  + progression.access(id)
                  + "\n"
                  + progression.progress(id)));
    } catch (PlayerJournals.Unavailable failure) {
      error(sender, failure.getMessage());
    } catch (IOException ex) {
      error(sender, "Could not save rank override.");
    } catch (IllegalArgumentException invalid) {
      error(sender, "Choose D, C, B, A, S, all or reset.");
    }
  }

  private void hallCommand(CommandSender sender, String[] args) {
    if (args.length == 1 && args[0].equalsIgnoreCase("list")) {
      list(sender);
    } else if (args.length == 2 && args[0].equalsIgnoreCase("remove")) {
      removeHall(sender, args[1]);
    } else if (args.length == 2 && args[0].equalsIgnoreCase("upgrade")) {
      retryExpansion(sender, args[1], false);
    } else if ((args.length == 2 || args.length == 3) && args[0].equalsIgnoreCase("obstructions")) {
      String id = args[1].toLowerCase(Locale.ROOT);
      if (args.length == 3 && args[2].equalsIgnoreCase("scan")) retryExpansion(sender, id, true);
      else showObstructions(sender, id, args.length == 3 ? args[2] : "1");
    } else if (sender instanceof Player player
        && args.length >= 3
        && args[0].equalsIgnoreCase("preview")) {
      preview(player, args);
    } else if (sender instanceof Player player
        && args.length == 2
        && args[0].equalsIgnoreCase("create")) {
      create(player, args[1]);
    } else {
      sender.sendMessage(Component.text(hallUsage(sender)));
    }
  }

  private void restoreMaps() {
    var history =
        progression
            .completedMaps(task -> Bukkit.getScheduler().runTaskAsynchronously(this, task))
            .exceptionally(
                failure -> {
                  getLogger().log(Level.SEVERE, "Could not index completed bounty maps", failure);
                  return Map.of();
                });
    startupMaps = new StartupMaps(data, history, bountyMaps());
    Bukkit.getScheduler()
        .runTaskTimer(
            this,
            task -> {
              if (startupMaps.tick()) {
                startupMaps = null;
                task.cancel();
              }
            },
            1,
            1);
  }

  private void mapUpdated(int id) {
    if (startupMaps != null) startupMaps.updated(id);
  }

  static final class StartupMaps {
    private final GuildData guild;
    private final Iterator<UUID> owners;
    private final Iterator<Integer> retired;
    private final CompletableFuture<Map<Integer, Point>> history;
    private final Set<Integer> handled = new HashSet<>();
    private Iterator<Map.Entry<Integer, Point>> completed;

    private final BountyMap.Index index;

    StartupMaps(
        GuildData guild, CompletableFuture<Map<Integer, Point>> history, BountyMap.Index index) {
      this.index = index;
      this.guild = guild;
      this.history = history;
      owners = List.copyOf(guild.hunts.keySet()).iterator();
      retired = guild.retiredMapIds().iterator();
    }

    void updated(int id) {
      handled.add(id);
    }

    boolean tick() {
      // Budget candidates as well as lookups, including duplicates from party payouts.
      for (int i = 0; i < 4; i++) {
        if (owners.hasNext()) {
          Hunt hunt = guild.hunts.get(owners.next());
          if (hunt != null && !guild.retiredMap(hunt.mapId()) && handled.add(hunt.mapId()))
            BountyMap.restore(hunt);
        } else if (retired.hasNext()) {
          int id = retired.next();
          if (handled.add(id)) BountyMap.retire(id);
        } else {
          if (!history.isDone()) return false;
          if (completed == null) completed = history.join().entrySet().iterator();
          if (!completed.hasNext()) return true;
          var map = completed.next();
          index.historical(map.getKey(), map.getValue());
          if (handled.add(map.getKey()) && !guild.retiredMap(map.getKey()))
            BountyMap.complete(map.getKey(), map.getValue().x(), map.getValue().z());
        }
      }
      return false;
    }
  }

  @EventHandler
  public void mapLoaded(org.bukkit.event.server.MapInitializeEvent event) {
    bountyMaps().initialize(event.getMap());
  }

  private void rememberName(Player player) {
    recentPlayerNames.putLast(player.getUniqueId(), player.getName());
    if (recentPlayerNames.size() > 1024) recentPlayerNames.pollFirstEntry();
  }

  private void warnOperatorAboutLoot(Player player) {
    if (lootRecoveryWarning != null && player.isOp() && player.hasPermission(ADMIN_PERMISSION)) {
      player.sendMessage(
          Component.text("[Mark & Mantle] " + lootRecoveryWarning, NamedTextColor.YELLOW));
    }
  }

  @EventHandler
  public void joined(org.bukkit.event.player.PlayerJoinEvent event) {
    Player player = event.getPlayer();
    rememberName(player);
    warnOperatorAboutLoot(player);
    try {
      deliveries.reconcile(player, data, true);
    } catch (IOException | RuntimeException failure) {
      reportSaveFailure(player, failure);
    }
  }

  private boolean bountyCommand(Player player, String[] args) {
    String action = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
    if (args.length == 1 && action.equals("board")) {
      Offer last = lastBoard(player);
      if (last != null) open(player, last.station());
      else error(player, "Interact with the bounty lectern to open its board.");
      return true;
    }
    if (args.length <= 1 && action.equals("status")) {
      status(player);
      return true;
    }
    if (args.length == 1 && action.equals("claim")) {
      try {
        if (deliveries.reconcile(player, data, false)) return true;
      } catch (IOException | RuntimeException failure) {
        reportSaveFailure(player, failure);
        return true;
      }
      Hunt hunt = data.hunts.get(player.getUniqueId());
      if (hunt != null && hunt.complete() && GuildData.REMOVED_HALL.equals(hunt.hall())) {
        claim(player, hunt);
      } else {
        error(player, "Use the issuing lectern to claim an ordinary payout.");
      }
      return true;
    }
    if (args.length == 1 && List.of("abandon", "forfeit").contains(action)) {
      abandon(player);
      return true;
    }
    return args.length == 2
        && List.of(
                "brief",
                "accept",
                "claim",
                "reissue",
                "forfeit",
                "forfeit-confirm",
                "forfeit-cancel",
                "cancel-search")
            .contains(action)
        && bookAction(player, action, args[1]);
  }

  private Offer lastBoard(Player p) {
    return offers.getOrDefault(p.getUniqueId(), List.of()).stream()
        .filter(o -> o.until() >= System.currentTimeMillis() && atStation(p, o.station()))
        .findFirst()
        .orElse(null);
  }

  boolean canReturnToBoard(Player p) {
    return lastBoard(p) != null;
  }

  @Override
  public List<String> onTabComplete(
      CommandSender sender, Command command, String alias, String[] args) {
    boolean admin = sender.hasPermission(ADMIN_PERMISSION);
    boolean builder = sender instanceof Player && sender.hasPermission(HallProtection.BYPASS);
    boolean canHunt = sender instanceof Player && sender.hasPermission(USE_PERMISSION);
    List<String> choices;
    if (args.length <= 1) {
      choices = new ArrayList<>();
      if (canHunt || admin) {
        choices.add("bounty");
      }
      if (canHunt) choices.addAll(List.of("party", "guild"));
      if (admin || builder) choices.add("guildhall");
      if (admin) {
        if (TraderEditor.allowed(sender)) choices.addAll(List.of("editor", "trader"));
        choices.add("bountycooldown");
        choices.add("rank");
      }
      choices.add("help");
    } else {
      choices =
          switch (args[0].toLowerCase(Locale.ROOT)) {
            case "trader" ->
                TraderEditor.allowed(sender) && args.length == 2 ? TraderEditor.ACTIONS : List.of();
            case "bounty" -> bountyChoices(sender, canHunt, admin, args);
            case "party" ->
                !canHunt
                    ? List.of()
                    : args.length == 2
                        ? List.of("menu", "status", "invite", "leave", "disband")
                        : args.length == 3 && args[1].equalsIgnoreCase("invite")
                            ? Bukkit.getOnlinePlayers().stream()
                                .filter(target -> target != sender && GuildAccess.mutual((Player) sender, target))
                                .map(Player::getName).toList()
                            : List.of();
            case "guildhall" -> {
              if (builder && args.length == 3 && args[1].equalsIgnoreCase("maintenance")) {
                yield List.of("on", "off", "status");
              }
              var options = new ArrayList<String>();
              if (admin) options.addAll(hallChoices(sender, args));
              if (builder && args.length == 2) options.add("maintenance");
              yield options;
            }
            case "bountycooldown" -> admin ? cooldownChoices(sender, args) : List.of();
            case "rank" ->
                !admin
                    ? List.of()
                    : args.length == 2
                        ? List.of("info", "override")
                        : args.length == 3
                            ? recentPlayerNames.values().stream().distinct().sorted().toList()
                            : args.length == 4 && args[1].equalsIgnoreCase("override")
                                ? List.of("D", "C", "B", "A", "S", "all", "reset")
                                : List.of();
            case "guild" ->
                !canHunt
                    ? List.of()
                    : args.length == 2
                        ? List.of(
                            "menu",
                            "progress",
                            "milestones",
                            "titles",
                            "journal",
                            "paperwork",
                            "recycling")
                        : args.length == 3 && args[1].equalsIgnoreCase("recycling")
                            ? List.of("return")
                            : args.length == 3 && args[1].equalsIgnoreCase("paperwork")
                                ? List.of("KEEP", "RETURN", "ARCHIVE")
                                : List.of();
            default -> List.of();
          };
    }
    String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
    return choices.stream()
        .filter(word -> word.toLowerCase(Locale.ROOT).startsWith(prefix))
        .toList();
  }

  private List<String> bountyChoices(CommandSender sender, boolean canHunt, boolean admin, String[] args) {
    if (args.length == 2) {
      List<String> choices = new ArrayList<>();
      if (canHunt) choices.addAll(List.of("status", "forfeit", "abandon", "claim", "board"));
      if (admin)
        choices.addAll(List.of("rotate", "structures", "inspect", "recover", "rewardchest"));
      return choices;
    }
    if (admin && args[1].equalsIgnoreCase("rotate")) {
      if (args.length == 3) return data.profiles.keySet().stream().sorted().toList();
      if (args.length == 4) return List.of("D", "C", "B", "A", "S", "all");
    }
    if (admin && args.length == 3 && args[1].equalsIgnoreCase("rewardchest"))
      return GuildAccess.onlineNames(sender).sorted().toList();
    if (admin
        && args.length == 3
        && (args[1].equalsIgnoreCase("recover") || args[1].equalsIgnoreCase("inspect")))
      return java.util.stream.Stream.concat(
              GuildAccess.onlineNames(sender),
              // Tab completion runs on the server thread. Never load a player file per hunt.
              data.hunts.keySet().stream()
                  .filter(id -> !GuildAccess.visible(sender, Bukkit.getPlayer(id)))
                  .map(
                      id -> {
                        var name = recentPlayerNames.get(id);
                        return name != null ? name : id.toString();
                      }))
          .distinct()
          .sorted()
          .toList();
    return List.of();
  }

  private void refreshRotation(CommandSender sender, String profileId, String rankLabel) {
    String profile = profileId.toLowerCase(Locale.ROOT);
    if (!data.profiles.containsKey(profile)) {
      error(sender, "Unknown profile " + profile);
      return;
    }
    try {
      List<Rank> ranks =
          rankLabel.equalsIgnoreCase("all")
              ? List.of(Rank.values())
              : List.of(Rank.valueOf(rankLabel.toUpperCase(Locale.ROOT)));
      bountyRotation.refresh(profile, ranks);
      sender.sendMessage(
          Component.text(
              "Rotated "
                  + profile
                  + " bounty boards for "
                  + rankLabel.toUpperCase(Locale.ROOT)
                  + ". Active hunts and pending searches are unchanged.",
              NamedTextColor.GREEN));
    } catch (IllegalArgumentException invalid) {
      error(sender, "Choose D, C, B, A, S or all.");
    } catch (IOException failure) {
      error(sender, "Could not save rotation state. No boards changed.");
    }
  }

  private List<String> hallChoices(CommandSender sender, String[] args) {
    if (args.length == 2) {
      return sender instanceof Player
          ? List.of("preview", "create", "list", "obstructions", "upgrade", "remove")
          : List.of("list", "obstructions", "upgrade", "remove");
    }
    String action = args[1].toLowerCase(Locale.ROOT);
    if (action.equals("obstructions") && args.length == 4) {
      var report = obstructionReports.get(args[2].toLowerCase(Locale.ROOT));
      return report == null
          ? List.of("scan")
          : java.util.stream.Stream.concat(
                  java.util.stream.Stream.of("scan"),
                  java.util.stream.IntStream.rangeClosed(1, report.pages())
                      .mapToObj(Integer::toString))
              .toList();
    }
    if ((action.equals("upgrade") || action.equals("obstructions")) && args.length == 3) {
      return data.halls.values().stream()
          .filter(Hall::needsUpgrade)
          .map(Hall::id)
          .sorted()
          .toList();
    }
    if (action.equals("remove") && args.length == 3) {
      return data.halls.keySet().stream().sorted().toList();
    }
    if (!(sender instanceof Player player)) {
      return List.of();
    }
    if (action.equals("preview") && args.length == 3) {
      return HallLayout.ids().stream().filter(id -> !data.halls.containsKey(id)).toList();
    }
    if (action.equals("create") && args.length == 3) {
      Preview preview = previews.get(player.getUniqueId());
      return preview == null || preview.until() < System.currentTimeMillis()
          ? List.of()
          : List.of(preview.site().id());
    }
    return action.equals("preview") ? previewChoices(player, args) : List.of();
  }

  private List<String> previewChoices(Player player, String[] args) {
    if (args.length == 4) {
      return List.of("south", "north", "east", "west");
    }
    int current = args.length - 1;
    int firstOption = 4;
    if (current < firstOption) {
      return List.of();
    }
    Location location = player.getLocation();
    if (current == firstOption) {
      return List.of("--layout", "--profile", "--floor-y", Integer.toString(location.getBlockX()));
    }
    if (!args[firstOption].startsWith("--")) {
      if (current == firstOption + 1) {
        return List.of(Integer.toString(location.getBlockZ()));
      }
      firstOption += 2;
    }
    if ((current - firstOption) % 2 == 1) {
      return switch (args[current - 1].toLowerCase(Locale.ROOT)) {
        case "--profile" -> data.profiles.keySet().stream().sorted().toList();
        case "--layout" -> HallLayout.ids();
        case "--floor-y" -> List.of(Integer.toString(location.getBlockY()));
        default -> List.of();
      };
    }
    Set<String> used = new HashSet<>();
    for (int i = firstOption; i < current; i += 2) {
      used.add(args[i].toLowerCase(Locale.ROOT));
    }
    return List.of("--layout", "--profile", "--floor-y").stream()
        .filter(flag -> !used.contains(flag))
        .toList();
  }

  private static List<String> cooldownChoices(CommandSender sender, String[] args) {
    if (args.length == 2) {
      return List.of("reset");
    }
    if (!args[1].equalsIgnoreCase("reset")) {
      return List.of();
    }
    return switch (args.length) {
      case 3 -> GuildAccess.onlineNames(sender).sorted().toList();
      case 4 -> List.of("D", "C", "B", "A", "S", "all");
      default -> List.of();
    };
  }

  private void list(CommandSender sender) {
    if (data.halls.isEmpty()) {
      sender.sendMessage(Component.text("No guild halls have been placed."));
      return;
    }
    data.halls
        .values()
        .forEach(
            hall -> {
              World world = Bukkit.getWorld(hall.world());
              sender.sendMessage(
                  Component.text(
                      hall.id()
                          + " · "
                          + hall.layout().id
                          + " · "
                          + hall.profile()
                          + " · "
                          + (world == null ? hall.world() : world.getName())
                          + " · "
                          + hall.x()
                          + ", "
                          + hall.floor()
                          + ", "
                          + hall.z()
                          + " · "
                          + hall.facing()
                          + expansionStatus(hall)));
            });
  }

  private String expansionStatus(Hall hall) {
    if (!hall.needsUpgrade()) return "";
    String id = hall.id();
    var pending = pendingHalls.get(id);
    if (pending != null && !pending.upgrade()) return "";
    String status =
        movingBoards(hall, pending)
            ? " · station move "
            : hall.hasExpansion() ? " · repair " : " · expansion ";
    if (queuedExpansions.contains(id))
      return status + (activeHallWrites.contains(id) ? "in progress" : "queued");
    var wait = expansionWaits.get(id);
    if (wait == null) return status + "pending";
    if (wait.automatic()) return status + "waiting · " + wait.reason() + " Retrying automatically.";
    return status + "paused · " + wait.reason() + " Resolve it, then run /mam guildhall upgrade " + id;
  }

  private void resetCooldown(CommandSender sender, String name, String input) {
    Rank rank;
    try {
      rank = input.equalsIgnoreCase("all") ? null : Rank.valueOf(input.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException failure) {
      error(sender, "Choose D, C, B, A, S, or all.");
      return;
    }

    UUID player = knownPlayer(sender, name);
    if (player == null) return;

    try {
      boolean reset = data.resetCooldown(player, rank);
      String subject = rank == null ? "all ranks" : rank + " rank";
      sender.sendMessage(
          Component.text(
              reset
                  ? "Reset bounty cooldowns for " + name + " (" + subject + ")."
                  : name + " has no bounty cooldown to reset for " + subject + ".",
              NamedTextColor.GREEN));
    } catch (IOException failure) {
      getLogger().warning("Could not save the cooldown reset: " + failure.getMessage());
      error(sender, "The cooldown reset could not be saved.");
    }
  }

  private Path blockRecord(Hall hall) {
    return getDataFolder().toPath().resolve("hall-blocks").resolve(hall.id() + ".dat.gz");
  }

  private Path hallJournalFile(Hall hall) {
    return blockRecord(hall).resolveSibling(hall.id() + ".pending");
  }

  void restoreHallIntent(Path file) throws IOException {
    HallJournal entry = HallJournal.read(file);
    Hall hall = entry.hall();
    // Older builds could record a sale while queuing removal. The station aborts before
    // changing terrain when money is owed. Keep the registered hall available for collection.
    if (entry.removal()
        && hall.equals(data.halls.get(hall.id()))
        && recycler != null
        && recycler.hasPayout(hall)) {
      DurableFiles.retire(file);
      getLogger()
          .warning(
              "Cancelled removal of "
                  + hall.id()
                  + " because a recycling payout is waiting. Collect it before removing the hall.");
      return;
    }
    pendingHalls.put(hall.id(), entry);
  }

  private void startHalls() {
    Path directory = getDataFolder().toPath().resolve("hall-blocks");
    try {
      DurableFiles.directory(directory);
      try (var files = Files.newDirectoryStream(directory, "*.pending")) {
        for (Path file : files) {
          try {
            restoreHallIntent(file);
          } catch (IOException | RuntimeException failure) {
            unreadableHallJournals.add(
                file.getFileName().toString().replaceFirst("\\.pending$", ""));
            getLogger().log(Level.SEVERE, "Cannot recover hall journal " + file, failure);
          }
        }
      }
    } catch (IOException | RuntimeException failure) {
      unreadableHallJournals.add("*");
      getLogger().log(Level.SEVERE, "Cannot read hall transactions in " + directory, failure);
    }
    for (Hall hall : List.copyOf(data.halls.values())) {
      if (!pendingHalls.containsKey(hall.id())
          && !unreadableHallJournals.contains("*")
          && !unreadableHallJournals.contains(hall.id())) index(hall);
      else if (hallProtection != null) {
        var intent = pendingHalls.get(hall.id());
        hallProtection.index(intent == null ? hall : intent.footprint(), true);
      }
    }
    if (hallProtection != null) {
      for (HallJournal intent : pendingHalls.values()) {
        if (!data.halls.containsKey(intent.hall().id()))
          hallProtection.index(intent.footprint(), true);
      }
    }
    for (World world : Bukkit.getWorlds()) recoverHalls(world);
  }

  @EventHandler
  public void loadHallWorld(org.bukkit.event.world.WorldLoadEvent event) {
    getServer()
        .getScheduler()
        .runTask(
            this,
            () -> {
              recoverHalls(event.getWorld());
              upgradeHalls(event.getWorld());
            });
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void unloadHallWorld(org.bukkit.event.world.WorldUnloadEvent event) {
    if (hallWork.active(event.getWorld())) event.setCancelled(true);
  }

  private void recoverHalls(World world) {
    for (HallJournal journal : List.copyOf(pendingHalls.values())) {
      if (journal.hall().world().equals(world.getUID())) recoverHall(journal, world);
    }
    boardUpdates.entrySet().stream()
        .filter(entry -> entry.getKey().world().equals(world.getUID()))
        .flatMap(entry -> entry.getValue().stream())
        .distinct()
        .toList()
        .forEach(update -> updateBoards(world, update));
  }

  private void upgradeHalls(World world) {
    if (Bukkit.getWorld(world.getUID()) != world) return;
    for (Hall hall : List.copyOf(data.halls.values())) {
      if (hall.needsUpgrade() && hall.world().equals(world.getUID()) && editableHall(hall))
        queueExpansion(world, hall, null, Bukkit.getConsoleSender());
    }
  }

  private void showObstructions(CommandSender sender, String id, String page) {
    Hall hall = data.halls.get(id);
    if (hall == null) {
      error(sender, "No guild hall has that ID.");
      return;
    }
    var report = obstructionReports.get(id);
    if (report == null) {
      sender.sendMessage(
          Component.text(
              hall.needsUpgrade()
                  ? "No block report for "
                      + id
                      + expansionStatus(hall)
                      + ". Use /mam guildhall obstructions "
                      + id
                      + " scan."
                  : hall.name() + " already has the current layout."));
      return;
    }
    try {
      report.show(sender, Integer.parseInt(page));
    } catch (NumberFormatException invalid) {
      error(sender, "Use " + report.command() + " [page|scan].");
    }
  }

  private void retryExpansion(CommandSender sender, String id, boolean scan) {
    Hall hall = data.halls.get(id.toLowerCase(Locale.ROOT));
    if (hall == null) {
      error(sender, "No guild hall has that ID.");
      return;
    }
    World world = Bukkit.getWorld(hall.world());
    var pending = pendingHalls.get(hall.id());
    if (world == null) error(sender, "Load the hall's world first.");
    else if (!unreadableHallJournals.isEmpty())
      error(sender, "Repair the unreadable hall transaction first.");
    else if (pending != null && !pending.upgrade())
      error(sender, "Finish the pending hall operation first.");
    else if ((pending == null || scan) && !hall.needsUpgrade())
      sender.sendMessage(Component.text(hall.name() + " already has the current layout."));
    else if (activeHallWrites.contains(hall.id())
        || queuedExpansions.contains(hall.id())
        || surveyRequests.contains(hall.id()))
      error(sender, "A hall operation is already in progress.");
    else {
      if (scan) requestSurvey(world, hall, pending, sender);
      else queueExpansion(world, pending == null ? hall : pending.hall(), pending, sender);
      String what =
          movingBoards(hall, pending)
              ? "bounty stations in "
              : hall.hasExpansion() ? "fittings in " : "expansion site for ";
      sender.sendMessage(Component.text("Checking the " + what + hall.name() + "…"));
    }
  }

  private Path obstructionFile(Hall hall) {
    return blockRecord(hall).resolveSibling(hall.id() + ".obstructions.txt");
  }

  // Cache immutable snapshots for the command. File I/O stays on the serial hall worker.
  private void surveyReport(
      Hall hall, HallJournal pending, HallWork work, HallWork.Action operation) throws IOException {
    try {
      operation.run();
    } catch (HallObstructions blocked) {
      Path path = obstructionFile(hall);
      try {
        blocked.report.save(path);
        if (!blocked.report.automatic())
          getLogger()
              .info(
                  upgradeName(hall, pending)
                      + " report for "
                      + hall.id()
                      + " · hall-blocks/"
                      + blocked.report.fileName());
      } catch (IOException | SecurityException error) {
        getLogger()
            .log(
                Level.WARNING,
                "Cannot export " + path + ". Use " + blocked.report.command(),
                error);
      }
      work.step(() -> obstructionReports.put(hall.id(), blocked.report));
      throw blocked;
    }
  }

  private void clearReport(Hall hall) {
    try {
      Files.deleteIfExists(obstructionFile(hall));
    } catch (IOException | SecurityException error) {
      getLogger()
          .warning(
              "Could not retire the previous survey of " + hall.id() + ". " + error.getMessage());
    }
  }

  // A diagnostic scan never begins a journal or authorizes construction. The next upgrade
  // makes an independent survey even if the operator just saw a clear result.
  private void requestSurvey(World world, Hall hall, HallJournal pending, CommandSender sender) {
    String id = hall.id();
    surveyRequests.add(id);
    hallWork.submit(
        world,
        () ->
            GuildAccess.canManage(sender) && Bukkit.getWorld(hall.world()) == world
                && data.halls.get(id) == hall
                && pendingHalls.get(id) == pending
                && !activeHallWrites.contains(id),
        work ->
            surveyReport(
                hall,
                pending,
                work,
                () -> {
                  if (movingBoards(hall, pending)) {
                    moveBoards(world, hall, pending, work, true, sender);
                  } else {
                    var area = HallUpgrade.bounds(hall);
                    work.step(() -> expansionSite(world, hall, area));
                    var original = expansionRecord(hall, pending, work);
                    work.atSite(
                        world,
                        area,
                        () -> {
                          work.step(() -> expansionSite(world, hall, area));
                          var plan = HallUpgrade.plan(world, hall, original, work);
                          if (original.structureVersion() == plan.next.structureVersion())
                            plan.check(world, work, false);
                          work.step(
                              () -> {
                                expansionSite(world, hall, area);
                                plan.clear(world);
                              });
                        });
                  }
                  clearReport(hall);
                  work.step(
                      () -> {
                        obstructionReports.remove(id);
                        expansionWaits.remove(id);
                        sender.sendMessage(
                            Component.text(
                                "No obstructions found at "
                                    + id
                                    + ". To start or resume, use /mam guildhall upgrade "
                                    + id
                                    + ".",
                                NamedTextColor.GREEN));
                      });
                }),
        failure -> {
          if (failure instanceof HallObstructions blocked) {
            expansionWaits.put(id, new ExpansionWait(blocked.getMessage(), false, 0));
            blocked.report.show(sender, 1);
          } else error(sender, "Could not survey " + id + ". " + failure.getMessage());
        },
        () -> surveyRequests.remove(id));
  }

  private HallRemoval.Record expansionRecord(Hall hall, HallJournal pending, HallWork work)
      throws IOException {
    var original = HallRemoval.load(blockRecord(hall), hall, false, work);
    if (pending == null && original.structureVersion() != hall.structureVersion())
      throw new IOException("Terrain and registry disagree. Restore a matching backup.");
    return original;
  }

  private void queueExpansion(World world, Hall hall, HallJournal intent, CommandSender sender) {
    String id = hall.id();
    if (!unreadableHallJournals.isEmpty()
        || pendingHalls.get(id) != intent
        || !queuedExpansions.add(id)) return;
    // Reserve only the hall currently being surveyed. Other halls stay in service while queued.
    boolean[] acquired = {false};
    hallWork.submit(
        world,
        () -> {
          if (Bukkit.getWorld(hall.world()) != world
              || pendingHalls.get(id) != intent
              || intent == null && (data.halls.get(id) != hall || !GuildAccess.canManage(sender))) return false;
          acquired[0] = activeHallWrites.add(id);
          return acquired[0];
        },
        work ->
            surveyReport(hall, intent, work, () -> expandHall(world, hall, intent, sender, work)),
        failure -> expansionFailure(world, hall, sender, failure),
        () -> {
          queuedExpansions.remove(id);
          if (acquired[0]) activeHallWrites.remove(id);
          // Finish a journal before starting another pass. In expanded Stonewatch
          // halls the interior move takes priority over any older exterior repairs.
          var installed = data.halls.get(id);
          if (acquired[0]
              && installed != null
              && !installed.equals(hall)
              && installed.needsUpgrade()
              && editableHall(installed)) queueExpansion(world, installed, null, sender);
        });
  }

  private void expansionFailure(World world, Hall hall, CommandSender sender, Exception failure) {
    String id = hall.id();
    HallJournal pending = pendingHalls.get(id);
    var registered = data.halls.get(id);
    java.util.function.BooleanSupplier current =
        () ->
            data.halls.get(id) == registered
                && Bukkit.getWorld(hall.world()) == world
                && pendingHalls.get(id) == pending;
    Runnable retry =
        () -> {
          if (current.getAsBoolean()) queueExpansion(world, hall, pending, sender);
        };
    if (failure instanceof HallBlocked blocked) {
      expansionWaits.put(id, new ExpansionWait(blocked.getMessage(), true, 0));
      hallEdits.run(
          world,
          id + "/expansion",
          current,
          check -> {
            check.require(blocked.bounds, hall);
            Bukkit.getScheduler().runTask(this, retry);
          });
    } else if (failure instanceof HallObstructions blocked && blocked.report.automatic()) {
      var previous = expansionWaits.get(id);
      int delay =
          previous == null || previous.delay() == 0 ? 100 : Math.min(previous.delay() * 2, 1200);
      if (previous == null || !previous.reason().equals(failure.getMessage()))
        getLogger()
            .warning(
                (movingBoards(hall, pending)
                        ? "Waiting to move stations in "
                        : hall.hasExpansion() ? "Waiting to repair " : "Waiting to expand ")
                    + id
                    + ". "
                    + failure.getMessage());
      expansionWaits.put(id, new ExpansionWait(failure.getMessage(), true, delay));
      Bukkit.getScheduler().runTaskLater(this, retry, delay);
    } else {
      expansionWaits.put(id, new ExpansionWait(failure.getMessage(), false, 0));
      getLogger()
          .log(
              Level.WARNING,
              upgradeName(hall, pending)
                  + " paused for "
                  + HallEditChecks.describeHall(hall)
                  + ". "
                  + failure.getMessage()
                  + " After resolving it, run /mam guildhall upgrade "
                  + id
                  + ".",
              failure instanceof HallObstructions ? null : failure);
    }
    if (sender instanceof Player) error(sender, id + expansionStatus(hall));
  }

  private void expansionSite(World world, Hall hall, BoundingBox area) {
    if (!hall.equals(data.halls.get(hall.id())) || !unreadableHallJournals.isEmpty())
      throw new IllegalStateException("The hall registration or its journal changed.");
    var bounds = Bounds.at(hall.x(), hall.z(), hall.facing(), hall.layout());
    validateBorder(world, bounds, hall.floor());
    if (area.getMinY() < world.getMinHeight() || area.getMaxY() > world.getMaxHeight())
      throw new IllegalArgumentException("The expanded hall exceeds the world height limit.");
    if (data.halls.values().stream()
            .anyMatch(
                other ->
                    !other.id().equals(hall.id())
                        && other.world().equals(hall.world())
                        && (bounds.overlaps(
                                Bounds.at(other.x(), other.z(), other.facing(), other.extent()))
                            || hallIntersects(world, area, other)))
        || pendingHalls.values().stream()
            .anyMatch(
                entry ->
                    !entry.hall().id().equals(hall.id())
                        && hallIntersects(world, area, entry.footprint()))
        || bountyStructures.intersects(world, area)
        || lootCaches.intersects(world, area))
      throw new IllegalArgumentException("The upgrade overlaps other guild infrastructure.");
    String reason = bountyStructures.protection().registeredRegion(world, area);
    if (reason != null) throw new HallBlocked(area, reason + ".");
  }

  private static String upgradeName(Hall hall, HallJournal pending) {
    if (movingBoards(hall, pending)) return "Station move";
    return hall.hasExpansion() ? "Repair" : "Expansion";
  }

  private static boolean movingBoards(Hall hall, HallJournal pending) {
    return pending == null
        ? hall.needsBoardMove()
        : pending.action() == HallJournal.Action.MOVE_BOARDS;
  }

  // An interior change must not invoke the terrain survey, border checks or
  // exterior fitting repair. The terrain archive is retained byte for byte.
  private void moveBoards(World world, Hall hall, HallJournal pending, HallWork work, boolean scan,
      CommandSender sender)
      throws IOException {
    var saved = HallRemoval.load(blockRecord(hall), hall, true, work);
    if (saved.structureVersion() != hall.structureVersion()
        || saved.boardVersion() != hall.boardVersion())
      throw new IOException("Terrain and registry disagree. Restore a matching backup.");
    var update = work.main(() -> new HallBoardUpdate(hall));
    var area = HallSiteChecks.bounds(update.edits.keySet());
    HallWork.Action site =
        () -> {
          if (!hall.equals(data.halls.get(hall.id())) || !unreadableHallJournals.isEmpty())
            throw new IOException("The hall registration or its journal changed.");
          // A single cheap query normally suffices. On a hit, narrow the check
          // to the edited blocks, so a protected roof or a gap between desks
          // never blocks the move. Defer only on the offending block.
          boolean overlap =
              bountyStructures.intersects(world, area) || lootCaches.intersects(world, area);
          var protection = bountyStructures.protection();
          boolean claimed = protection.registeredRegion(world, area) != null;
          if (overlap || claimed)
            for (var p : update.edits.keySet()) {
              var cell = HallSiteChecks.bounds(List.of(p));
              if (overlap
                  && (bountyStructures.intersects(world, cell)
                      || lootCaches.intersects(world, cell)))
                throw new IOException(
                    "The station at " + p + " overlaps other guild infrastructure.");
              if (claimed) {
                String reason = protection.registeredRegion(world, cell);
                if (reason != null) throw new HallBlocked(cell, reason + ".");
              }
            }
        };
    work.step(site);
    work.atSite(
        world,
        area,
        () -> {
          HallWork.Action check =
              () -> {
                site.run();
                update.survey(world, pending != null);
              };
          work.step(check);
          if (scan) return;
          if (pending == null)
            beginHall(new HallJournal(hall, HallJournal.Action.MOVE_BOARDS), work, sender);
          work.step(
              () -> {
                check.run();
                update.apply(world);
                update.verifyApplied(world);
              });
          HallWorldSave.flush(world, work);
          work.registry(
              data,
              staged -> {
                site.run();
                update.verifyApplied(world);
                if (!hall.equals(staged.halls.get(hall.id())))
                  throw new IOException("Hall changed.");
                staged.updateHall(update.newHall);
              });
        });
  }

  private void expandHall(
      World world, Hall hall, HallJournal pending, CommandSender sender, HallWork work)
      throws IOException {
    DurableFiles.checkWritable();
    var file = blockRecord(hall);
    boolean moving = movingBoards(hall, pending);
    var original = moving ? null : expansionRecord(hall, pending, work);
    var next = moving ? hall.withBoardVersion(2) : HallUpgrade.target(hall, original);
    if (pending != null && work.main(() -> next.equals(data.halls.get(hall.id())))) {
      // The world and registry were committed before shutdown. Never repeat a completed build.
      HallRemoval.verifyRecord(file, next);
    } else if (moving) {
      moveBoards(world, hall, pending, work, false, sender);
    } else {
      var area = HallUpgrade.bounds(hall);
      HallWork.Action site = () -> expansionSite(world, hall, area);
      work.step(site);
      work.atSite(world, area, () -> applyExpansion(world, hall, pending, original, work, site, sender));
    }
    finishHall(next, work);
    work.step(
        () -> {
          unindexHall(hall);
          index(next);
          if (recycler != null) {
            recycler.stations.registerSaved(next);
            recycler.stations.ensure(next);
          }
          if (guildTraders != null) guildTraders.ensure(next);
          sender.sendMessage(
              Component.text(
                  (moving
                          ? "Moved bounty stations in "
                          : hall.hasExpansion() ? "Updated fittings in " : "Expanded ")
                      + next.name()
                      + " ("
                      + next.id()
                      + ") in place. "
                      + "Use /mam guildhall remove "
                      + next.id()
                      + " to restore recorded terrain.",
                  NamedTextColor.GREEN));
        });
  }

  private void applyExpansion(
      World world,
      Hall hall,
      HallJournal pending,
      HallRemoval.Record original,
      HallWork work,
      HallWork.Action site,
      CommandSender sender)
      throws IOException {
    work.step(site);
    HallUpgrade plan = HallUpgrade.plan(world, hall, original, work);
    HallWork.Action guard =
        () -> {
          site.run();
          plan.clear(world);
        };
    work.step(
        () -> {
          if (hallGuards != null) hallGuards.retire(hall.id());
          guard.run();
        });
    if (pending == null) beginHall(new HallJournal(hall, HallJournal.Action.UPGRADE), work, sender);
    if (original.structureVersion() != plan.next.structureVersion())
      HallRemoval.extend(blockRecord(hall), hall, plan.record);
    plan.check(world, work, false);
    try {
      plan.apply(world, work, guard);
    } catch (HallObstructions lateChange) {
      // Stop on the first unsafe write, then inventory all other changes without writing.
      plan.check(world, work, false);
      throw lateChange;
    }
    HallWorldSave.flush(world, work);
    plan.check(world, work, true);
    work.registry(
        data,
        staged -> {
          site.run();
          if (!hall.equals(staged.halls.get(hall.id()))) throw new IOException("Hall changed.");
          staged.updateHall(plan.next);
        });
  }

  // Authorize on the main thread just before the first durable intent. Once persisted,
  // transaction recovery must still run after the original administrator disconnects.
  private void beginHall(HallJournal journal, HallWork work, CommandSender sender) throws IOException {
    work.step(
        () -> {
          if (!GuildAccess.canManage(sender)) throw new IOException("Hall administration access changed.");
          if (!unreadableHallJournals.isEmpty())
            throw new IOException("Repair the unreadable hall journal first.");
        });
    journal.write(hallJournalFile(journal.hall()));
    work.step(
        () -> {
          pendingHalls.put(journal.hall().id(), journal);
          if (hallGuards != null) hallGuards.retire(journal.hall().id());
          if (guildTraders != null) guildTraders.retire(journal.hall().id());
          if (hallProtection != null
              && (journal.upgrade() || !data.halls.containsKey(journal.hall().id())))
            hallProtection.index(journal.footprint(), true);
        });
  }

  private void finishHall(Hall hall, HallWork work) throws IOException {
    DurableFiles.retire(hallJournalFile(hall));
    clearReport(hall);
    work.step(
        () -> {
          pendingHalls.remove(hall.id());
          occupiedRetries.remove(hall.id());
          expansionWaits.remove(hall.id());
          obstructionReports.remove(hall.id());
          if (hallProtection != null && !data.halls.containsKey(hall.id()))
            hallProtection.remove(hall);
        });
  }

  private void replaceIntent(Hall hall, HallJournal.Action action, HallWork work)
      throws IOException {
    var replacement = new HallJournal(hall, action);
    replacement.publish(hallJournalFile(hall));
    work.step(() -> pendingHalls.put(hall.id(), replacement));
  }

  private void retryWhenClear(HallJournal journal, HallRemoval.Occupied occupied) {
    if (occupiedRetries.putIfAbsent(journal.hall().id(), journal) != null) return;
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (!occupiedRetries.remove(journal.hall().id(), journal)
                  || pendingHalls.get(journal.hall().id()) != journal) return;
              World world = Bukkit.getWorld(journal.hall().world());
              if (world == null) return; // WorldLoadEvent resumes it.
              if (HallRemoval.stillOccupied(world, occupied.point))
                retryWhenClear(journal, occupied);
              else recoverHall(journal, world);
            },
            100);
  }

  private void recoverHall(HallJournal journal, World world) {
    recoverHall(journal, world, Bukkit.getConsoleSender());
  }

  private void recoverHall(HallJournal journal, World world, CommandSender sender) {
    Hall hall = journal.hall();
    if (journal.upgrade()) {
      queueExpansion(world, hall, journal, sender);
      return;
    }
    if (pendingHalls.get(hall.id()) != journal
        || !unreadableHallJournals.isEmpty()
        || !activeHallWrites.add(hall.id())) return;
    hallWork.submit(
        world,
        () -> pendingHalls.get(hall.id()) == journal,
        work -> {
          DurableFiles.checkWritable();
          Hall registered = work.main(() -> data.halls.get(hall.id()));
          if (registered != null
              && !registered.blockRecordIdentity().equals(hall.blockRecordIdentity()))
            throw new IOException("Registered hall identity differs from the transaction");
          if (journal.action() == HallJournal.Action.DISCARD_UNREGISTERED && registered != null)
            throw new IOException("Refusing to discard the original terrain for a registered hall");
          java.util.function.Consumer<BoundingBox> guard =
              volume -> {
                if (bountyStructures.protection().registeredRegion(world, volume) != null)
                  throw new HallBlocked(volume);
              };
          if (journal.removal() && registered != null) {
            completeRemoval(world, registered, journal.action(), sender, guard, work);
          } else if (journal.action() == HallJournal.Action.CREATE && registered != null) {
            HallRemoval.verifyRecord(blockRecord(hall), hall);
            finishHall(hall, work);
            work.step(
                () -> {
                  unindexHall(registered);
                  index(registered);
                  if (registered.needsUpgrade())
                    Bukkit.getScheduler().runTaskLater(this, () -> upgradeHalls(world), 2);
                });
          } else {
            if (journal.action() == HallJournal.Action.CREATE) {
              var result =
                  HallRemoval.undo(blockRecord(hall), world, hall, journal.action(), guard, work);
              work.step(
                  () -> {
                    guard.accept(result.footprint());
                    removeReceptionists(world, hall);
                    clearHallMarkers(world, hall);
                  });
              HallWorldSave.flush(world, work);
              work.step(
                  () -> {
                    guard.accept(result.footprint());
                    if (result.skipped() > 0)
                      getLogger()
                          .warning(
                              "Preserved "
                                  + result.skipped()
                                  + " changed blocks while recovering "
                                  + hall.id());
                  });
              replaceIntent(hall, HallJournal.Action.DISCARD_UNREGISTERED, work);
            } else if (!Files.notExists(
                blockRecord(hall), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
              // Never retire unrelated terrain restored alongside a stale intent.
              HallRemoval.verifyRetired(blockRecord(hall), journal);
            }
            DurableFiles.retire(blockRecord(hall));
            finishHall(hall, work);
          }
        },
        failure -> {
          if (failure instanceof HallBlocked blocked) {
            hallEdits.run(
                world,
                hall.id() + "/transaction",
                () -> pendingHalls.get(hall.id()) == journal,
                check -> {
                  check.require(blocked.bounds, hall);
                  Bukkit.getScheduler().runTask(this, () -> recoverHall(journal, world, sender));
                });
          } else if (failure instanceof HallRemoval.Occupied occupied) {
            retryWhenClear(journal, occupied);
            if (sender instanceof Player) error(sender, occupied.getMessage());
          } else {
            getLogger().log(Level.SEVERE, "Hall transaction retained for " + hall.id(), failure);
            if (sender instanceof Player)
              error(sender, "Hall transaction retained: " + failure.getMessage());
          }
        },
        () -> activeHallWrites.remove(hall.id()));
  }

  private static final class HallBlocked extends RuntimeException {
    final BoundingBox bounds;

    HallBlocked(BoundingBox bounds) {
      this(bounds, "The site is protected.");
    }

    HallBlocked(BoundingBox bounds, String reason) {
      super(reason);
      this.bounds = bounds.clone();
    }
  }

  private void removeHall(CommandSender sender, String id) {
    Hall hall = data.halls.get(id.toLowerCase(Locale.ROOT));
    if (hall == null) {
      error(sender, "No guild hall has that ID.");
      return;
    }
    World world = Bukkit.getWorld(hall.world());
    if (world == null) {
      error(sender, "Load the hall's world before removing it.");
      return;
    }
    if (activeHallWrites.contains(hall.id())) {
      error(sender, "Another operation is changing this hall.");
      return;
    }
    try {
      if (unreadableHallJournals.contains("*") || unreadableHallJournals.contains(hall.id()))
        throw new IOException("Repair the unreadable hall journal first.");
      HallJournal pending = pendingHalls.get(hall.id());
      if (recycler != null && recycler.hasPayout(hall)) {
        error(sender, "Collect the remaining recycling payout before removing this hall.");
        return;
      }
      boolean suspendedUpgrade =
          pending != null
              && pending.upgrade()
              && pending.hall().blockRecordIdentity().equals(hall.blockRecordIdentity());
      if (pending == null || suspendedUpgrade) {
        var journal =
            new HallJournal(
                hall,
                suspendedUpgrade
                        && pending.action() == HallJournal.Action.MOVE_BOARDS
                        && hall.needsBoardMove()
                    ? HallJournal.Action.REMOVE_DURING_MOVE
                    : HallJournal.Action.REMOVE);
        activeHallWrites.add(hall.id());
        hallWork.submit(
            world,
            () -> true,
            work -> {
              if (suspendedUpgrade) {
                if (!work.main(() -> GuildAccess.canManage(sender)))
                  throw new IOException("Hall administration access changed.");
                journal.publish(hallJournalFile(hall));
                work.step(() -> pendingHalls.put(hall.id(), journal));
              } else {
                beginHall(journal, work, sender);
              }
            },
            failure ->
                error(sender, "The removal intent could not be saved: " + failure.getMessage()),
            () -> {
              activeHallWrites.remove(hall.id());
              if (pendingHalls.get(hall.id()) == journal) recoverHall(journal, world, sender);
            });
      } else if (!pending.removal() || !pending.hall().equals(hall)) {
        throw new IOException("Finish the pending hall transaction first.");
      } else {
        recoverHall(pending, world, sender);
      }
    } catch (IOException | RuntimeException failure) {
      getLogger().log(Level.WARNING, "Could not remove guild hall " + hall.id(), failure);
      error(sender, "The hall could not be removed: " + failure.getMessage());
    }
  }

  private void completeRemoval(
      World world,
      Hall hall,
      HallJournal.Action action,
      CommandSender sender,
      java.util.function.Consumer<BoundingBox> guard,
      HallWork work)
      throws IOException {
    DurableFiles.checkWritable();
    work.step(
        () -> {
          unindexHall(hall);
          // Protect the partially restored hall across retries and server restarts.
          if (hallProtection != null) hallProtection.index(hall.expanded(), true);
        });
    if (recycler != null) recycler.stations.remove(world, hall, guard, work);
    var result = HallRemoval.undo(blockRecord(hall), world, hall, action, guard, work);
    work.step(
        () -> {
          guard.accept(result.footprint());
          removeReceptionists(world, hall);
        });
    HallWorldSave.flush(world, work);
    work.step(
        () -> {
          guard.accept(result.footprint());
          clearHallMarkers(world, hall);
        });
    HallWorldSave.flush(world, work);
    var affected = new java.util.concurrent.atomic.AtomicReference<Map<UUID, Hunt>>();
    work.registry(
        data,
        staged -> {
          guard.accept(result.footprint());
          affected.set(staged.unregisterHall(hall));
        });
    work.step(() -> unregisterRemovedHall(hall, affected.get()));
    DurableFiles.retire(blockRecord(hall));
    finishHall(hall, work);
    work.step(
        () -> {
          sender.sendMessage(
              Component.text(
                  "Removed "
                      + hall.name()
                      + " and reverted "
                      + result.reverted()
                      + " blocks. Skipped "
                      + result.skipped()
                      + " changed blocks.",
                  NamedTextColor.GREEN));
          if (!result.recorded())
            sender.sendMessage(
                Component.text(
                    "This older hall used template matching. Original terrain was not recorded.",
                    NamedTextColor.GRAY));
        });
  }

  private void unregisterRemovedHall(Hall hall, Map<UUID, Hunt> affected) {
    if (hallProtection != null) hallProtection.remove(hall);
    for (var entry : affected.entrySet()) {
      UUID owner = entry.getKey();
      Hunt hunt = entry.getValue();
      if (!hunt.complete()) BountyMap.retire(hunt.mapId());
      for (UUID targetId : hunt.entities()) {
        Entity target = Bukkit.getEntity(targetId);
        if (target != null) {
          target.remove();
        }
      }
      encounters.cleanFight(owner, hunt);
      Player player = Bukkit.getPlayer(owner);
      if (player != null) {
        player.sendMessage(
            Component.text(
                hall.name()
                    + " was removed. "
                    + (hunt.complete()
                        ? "Collect your completed bounty with /markandmantle bounty claim."
                        : "Your unfinished bounty was cancelled."),
                NamedTextColor.GOLD));
      }
    }
  }

  private void removeReceptionists(World world, Hall hall) {
    // Entity loading is separate from block loading on Paper.
    var deskChunk = HallBuilder.block(world, hall.at(hall.layout().receptionist)).getChunk();
    deskChunk.getEntities();
    if (hall.layout() == HallLayout.RED_MESA) {
      Point former = hall.at(RedMesaLodge.FORMER_RECEPTIONIST);
      if (deskChunk.getX() != (former.x() >> 4) || deskChunk.getZ() != (former.z() >> 4))
        world.getChunkAt(former.x() >> 4, former.z() >> 4).getEntities();
    }
    for (Villager villager : world.getEntitiesByClass(Villager.class)) {
      if (hall.id()
          .equals(
              villager
                  .getPersistentDataContainer()
                  .get(receptionistKey, PersistentDataType.STRING))) {
        villager.remove();
      }
    }
  }

  private void clearHallMarkers(World world, Hall hall) {
    Bounds bounds = Bounds.at(hall.x(), hall.z(), hall.facing(), hall.layout());
    for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++) {
      for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++) {
        var markers = world.getChunkAt(x, z).getPersistentDataContainer();
        for (NamespacedKey key : Set.copyOf(markers.getKeys())) {
          String name = key.getKey();
          if (key.getNamespace().equals("bountyguild")
              && (name.startsWith("hall_decor/")
                  || name.startsWith("stonewatch_interior/")
                  || name.startsWith("frostline_")
                  || name.startsWith("willowmere_boards/")
                  || name.startsWith("red_mesa_"))
              && name.startsWith("/" + hall.id() + "/", name.indexOf('/'))) {
            markers.remove(key);
          }
        }
      }
    }
    if (hall.layout() == HallLayout.FROSTLINE) FrostlineHall.clearInteriorMarker(world, hall);
  }

  private void unindexHall(Hall hall) {
    if (hallProtection != null) hallProtection.remove(hall);
    stations.values().removeIf(station -> station.hall().equals(hall));
    rankSigns.values().forEach(signs -> signs.removeIf(station -> station.hall().equals(hall)));
    rankSigns.values().removeIf(List::isEmpty);
    interiorUpdates.values().forEach(updates -> updates.remove(hall));
    interiorUpdates.values().removeIf(List::isEmpty);
    forgetBoardUpdate(hall);
    hallAdditions
        .values()
        .forEach(
            additions -> additions.removeIf(addition -> addition.hall().id().equals(hall.id())));
    hallAdditions.values().removeIf(List::isEmpty);
    clearStationSessions(hall);
    previews.values().removeIf(preview -> preview.site().id().equals(hall.id()));
  }

  private void clearStationSessions(Hall hall) {
    List.copyOf(pendingStations.entrySet())
        .forEach(
            entry -> {
              if (entry.getValue().hall().equals(hall)) finishSearch(entry.getKey());
            });
    offers
        .values()
        .removeIf(list -> list.stream().anyMatch(offer -> offer.station().hall().equals(hall)));
  }

  private void preview(Player player, String[] args) {
    UUID owner = player.getUniqueId();
    previews.remove(owner);
    previewRequests.remove(owner);
    try {
      String id = args[1].toLowerCase(Locale.ROOT);
      if (!Hall.validId(id) || data.halls.containsKey(id)) {
        throw new IllegalArgumentException(
            "Choose an unused hall ID with 1 to 24 letters, digits, or hyphens.");
      }
      Facing facing = Facing.valueOf(args[2].toUpperCase(Locale.ROOT));
      World world = player.getWorld();
      int x = player.getLocation().getBlockX();
      int z = player.getLocation().getBlockZ();
      int arg = 3;
      if (arg < args.length && !args[arg].startsWith("--")) {
        if (arg + 1 >= args.length) {
          throw new IllegalArgumentException("Provide both X and Z coordinates.");
        }
        x = coordinate(args[arg++]);
        z = coordinate(args[arg++]);
      }
      HallLayout layout = HallLayout.forHallId(id);
      String profile = null;
      Integer floor = null;
      while (arg < args.length) {
        String flag = args[arg++];
        if (arg == args.length) {
          throw new IllegalArgumentException("Missing value after " + flag + ".");
        }
        String value = args[arg++];
        switch (flag.toLowerCase(Locale.ROOT)) {
          case "--profile" -> profile = value.toLowerCase(Locale.ROOT);
          case "--layout" -> layout = HallLayout.parse(value);
          case "--floor-y" -> floor = coordinate(value);
          default -> throw new IllegalArgumentException("Unknown option " + flag + ".");
        }
      }
      if (profile == null) {
        profile = layout.defaultProfile;
      }
      if (!data.profiles.containsKey(profile)) {
        throw new IllegalArgumentException("Unknown profile " + profile + ".");
      }
      Bounds bounds = Bounds.at(x, z, facing, layout);
      validateBounds(world, bounds, floor);
      Site site = new Site(id, displayName(id), profile, world, x, z, facing, floor, layout);
      UUID token = UUID.randomUUID();
      previewRequests.put(owner, token);
      player.sendMessage(Component.text("Surveying the hall site…", NamedTextColor.GRAY));
      List<CompletableFuture<?>> chunks = new ArrayList<>();
      for (int cx = bounds.minX() >> 4; cx <= bounds.maxX() >> 4; cx++) {
        for (int cz = bounds.minZ() >> 4; cz <= bounds.maxZ() >> 4; cz++) {
          chunks.add(world.getChunkAtAsync(cx, cz));
        }
      }
      CompletableFuture.allOf(chunks.toArray(CompletableFuture<?>[]::new))
          .whenComplete(
              (ignored, failure) -> {
                if (isEnabled()) {
                  Bukkit.getScheduler()
                      .runTask(this, () -> finishPreview(player, site, token, failure));
                }
              });
    } catch (IllegalArgumentException failure) {
      error(player, failure.getMessage());
    }
  }

  private void finishPreview(Player player, Site site, UUID token, Throwable failure) {
    UUID owner = player.getUniqueId();
    if (!currentHallRequest(player, site, token)) return;
    if (failure != null) {
      previewRequests.remove(owner, token);
      error(player, "The terrain could not be loaded for the preview.");
      return;
    }
    hallWork.submit(
        site.world(),
        () -> currentHallRequest(player, site, token),
        work -> {
          HallWork.Action guard =
              () -> {
                if (!currentHallRequest(player, site, token))
                  throw new IllegalStateException("Preview superseded.");
              };
          Plan plan = HallBuilder.plan(site, cutFill, work, guard);
          work.step(
              () -> {
                guard.run();
                validateHallSite(site, plan, player);
                previews.put(
                    owner, new Preview(site, plan, System.currentTimeMillis() + PREVIEW_LIFETIME));
                player.sendMessage(
                    Component.text(
                        plan.hall().name()
                            + " · "
                            + site.layout().dimensions()
                            + " · floor Y "
                            + plan.hall().floor()
                            + " · max cut "
                            + plan.cut()
                            + " · max fill "
                            + plan.fill()
                            + " · "
                            + plan.edits().size()
                            + " blocks affected",
                        NamedTextColor.GREEN));
                player.sendMessage(
                    Component.text(
                        "Green outlines the hall. Red marks cuts and blue marks fills.",
                        NamedTextColor.GRAY));
                player.sendMessage(
                    Component.text(
                        "Step clear of the outline and build with /mam guildhall create "
                            + site.id()
                            + " within two minutes.",
                        NamedTextColor.GRAY));
              });
        },
        problem -> {
          if (player.isOnline()
              && player.getWorld() == site.world()
              && !previewRequests.containsKey(owner)) error(player, problem.getMessage());
        },
        () -> previewRequests.remove(owner, token));
  }

  private boolean currentHallRequest(Player player, Site site, UUID token) {
    UUID owner = player.getUniqueId();
    if (!token.equals(previewRequests.get(owner))) return false;
    if (isEnabled()
        && player.isOnline()
        && player.getWorld() == site.world()
        && player.hasPermission(ADMIN_PERMISSION)) return true;
    previewRequests.remove(owner, token);
    return false;
  }

  private void validateHallSite(Site site, Plan plan, Player previewer) {
    var volume = HallSiteChecks.bounds(plan);
    Bounds footprint = Bounds.at(site.x(), site.z(), site.facing(), site.layout());
    Bounds edits =
        new Bounds(
            Math.min(footprint.minX(), volume.getMin().getBlockX()),
            Math.max(footprint.maxX(), (int) volume.getMaxX() - 1),
            Math.min(footprint.minZ(), volume.getMin().getBlockZ()),
            Math.max(footprint.maxZ(), (int) volume.getMaxZ() - 1));
    validateBounds(site.world(), edits, plan.hall().floor());
    if (!unreadableHallJournals.isEmpty())
      throw new IllegalArgumentException("Repair the unreadable hall journal first.");
    if (data.halls.containsKey(site.id())
        || pendingHalls.containsKey(site.id())
        || !Files.notExists(blockRecord(plan.hall()))) {
      throw new IllegalArgumentException(
          "This hall ID already has a registration or terrain record.");
    }
    requireHallPlacementRegion(site.world(), volume);
    if (hasProtectedBlocks(site.world(), volume)) {
      throw new IllegalArgumentException("The hall overlaps registered guild infrastructure.");
    }
    HallSiteChecks.occupants(site.world(), volume, plan.edits(), previewer);
  }

  private void validateBounds(World world, Bounds bounds, Integer floor) {
    validateBorder(world, bounds, floor);
    for (Hall existing : data.halls.values()) {
      if (existing.world().equals(world.getUID())
          && bounds.overlaps(
              Bounds.at(existing.x(), existing.z(), existing.facing(), existing.extent()))) {
        throw new IllegalArgumentException("The footprint overlaps " + existing.name() + ".");
      }
    }
  }

  private void validateBorder(World world, Bounds bounds, Integer floor) {
    if (floor != null && (floor < world.getMinHeight() || floor >= world.getMaxHeight())) {
      throw new IllegalArgumentException("Floor Y is outside this world's building height.");
    }
    for (int x : new int[] {bounds.minX(), bounds.maxX()}) {
      for (int z : new int[] {bounds.minZ(), bounds.maxZ()}) {
        if (Math.abs(x) >= 29_999_000
            || Math.abs(z) >= 29_999_000
            || !world.getWorldBorder().isInside(new Location(world, x + 0.5, 64, z + 0.5))) {
          throw new IllegalArgumentException("The hall footprint crosses the world border.");
        }
      }
    }
  }

  private void create(Player player, String id) {
    Preview preview = previews.get(player.getUniqueId());
    if (preview == null
        || !preview.site().id().equalsIgnoreCase(id)
        || preview.until() <= System.currentTimeMillis()
        || player.getWorld() != preview.site().world()) {
      error(player, "Create a fresh preview for this hall first.");
      return;
    }
    Site site = preview.site();
    Hall hall = preview.plan().hall();
    if (!activeHallWrites.add(hall.id())) {
      error(player, "Another operation is changing this hall.");
      return;
    }
    player.sendMessage(
        Component.text("Validating and building " + hall.name() + "…", NamedTextColor.GRAY));
    hallWork.submit(
        site.world(),
        () -> true,
        work -> {
          HallWork.Action guard =
              () -> {
                if (previews.get(player.getUniqueId()) != preview
                    || preview.until() <= System.currentTimeMillis()
                    || !player.isOnline()
                    || player.getWorld() != site.world()
                    || !player.hasPermission(ADMIN_PERMISSION))
                  throw new IllegalArgumentException("Create a fresh preview for this hall first.");
              };
          Plan current = HallBuilder.plan(site, cutFill, work, guard);
          work.step(
              () -> {
                guard.run();
                if (!current.hall().equals(hall)
                    || !current.edits().equals(preview.plan().edits())
                    || !current.before().equals(preview.plan().before()))
                  throw new IllegalArgumentException(
                      "The site changed after previewing. Preview it again.");
                validateHallSite(site, current, null);
              });
          beginHall(new HallJournal(hall, HallJournal.Action.DISCARD_UNREGISTERED), work, player);
          placeHall(player, site.world(), current, work);
        },
        failure -> {
          var journal = pendingHalls.get(hall.id());
          if (journal != null) {
            getLogger().log(Level.WARNING, "Could not finish creation of " + hall.id(), failure);
            recoverHall(journal, site.world());
          }
          error(
              player,
              failure.getMessage() == null ? "Guild hall placement failed." : failure.getMessage());
        },
        () -> activeHallWrites.remove(hall.id()));
  }

  private void placeHall(Player player, World world, Plan current, HallWork work)
      throws IOException {
    Hall hall = current.hall();
    try {
      HallRemoval.prepare(blockRecord(hall), current, work);
    } catch (java.nio.file.FileAlreadyExistsException conflict) {
      // Someone restored a record after the preview. No edits were started and we own only the
      // intent.
      finishHall(hall, work);
      throw new IOException("Existing original terrain for " + hall.id(), conflict);
    }
    var volume = HallSiteChecks.bounds(current);
    HallWork.Action guard =
        () -> {
          requireHallPlacementRegion(world, volume);
          HallSiteChecks.occupants(world, volume, current.edits());
        };
    work.step(guard);
    replaceIntent(hall, HallJournal.Action.CREATE, work);
    HallBuilder.place(world, current, work, guard);
    work.step(
        () -> {
          guard.run();
          Point desk = hall.at(hall.layout().receptionist);
          Location location = Encounters.pointLocation(world, desk);
          location.setYaw(hall.facing().yaw());
          Villager receptionist =
              world.spawn(
                  location,
                  Villager.class,
                  villager -> {
                    villager.customName(Component.text("Guild Receptionist", NamedTextColor.GOLD));
                    villager.setCustomNameVisible(true);
                    dressReceptionist(villager, hall);
                    villager.setAI(false);
                    villager.setInvulnerable(true);
                    villager.setCollidable(false);
                    villager.setPersistent(true);
                    villager
                        .getPersistentDataContainer()
                        .set(receptionistKey, PersistentDataType.STRING, hall.id());
                  });
          if (!receptionist.isValid()) {
            throw new IllegalStateException("The server cancelled the receptionist spawn.");
          }
          // The current template placed these fixtures. Persist their versions with the hall blocks
          // so registering or reloading this hall never schedules them as legacy terrain edits.
          var fixtures = hallFixtures(hall);
          fixtures.forEach(
              (chunk, additions) -> {
                var markers = world.getChunkAt(chunk.x(), chunk.z()).getPersistentDataContainer();
                for (HallAddition addition : additions) {
                  Point p = addition.position();
                  if (chunk.x() == (p.x() >> 4) && chunk.z() == (p.z() >> 4)) {
                    markers.set(addition.marker(), PersistentDataType.BYTE, addition.version());
                  }
                }
              });
          if (hall.layout() == HallLayout.FROSTLINE) FrostlineHall.markInteriorCurrent(world, hall);
        });
    HallWorldSave.flush(world, work);
    work.registry(
        data,
        staged -> {
          requireHallPlacementRegion(world, volume);
          staged.addHall(hall);
        });
    finishHall(hall, work);
    work.step(() -> index(hall, hallFixtures(hall)));
    if (recycler != null) recycler.stations.ensureNew(world, hall, work);
    work.step(
        () -> {
          if (guildTraders != null) guildTraders.ensure(hall);
          previews.remove(player.getUniqueId());
          player.sendMessage(
              Component.text(
                  hall.name() + " generated. Its five bounty lecterns are ready.",
                  NamedTextColor.GREEN));
        });
  }

  private void showPreviews() {
    long now = System.currentTimeMillis();
    previews.values().removeIf(preview -> preview.until() < now);
    offers.values().removeIf(list -> list.stream().allMatch(offer -> offer.until() < now));
    previews.forEach(
        (id, preview) -> {
          Player player = Bukkit.getPlayer(id);
          if (player != null
              && player.getWorld() == preview.site().world()
              && Encounters.near(
                  player.getLocation(), new Point(preview.site().x(), 0, preview.site().z()), 90)) {
            for (Point p : preview.plan().edges()) {
              player.spawnParticle(
                  Particle.HAPPY_VILLAGER, p.x() + 0.5, p.y() + 0.1, p.z() + 0.5, 1);
            }
            for (HallBuilder.GradeMarker marker : preview.plan().grading()) {
              Point p = marker.point();
              player.spawnParticle(
                  Particle.DUST,
                  p.x() + 0.5,
                  p.y() + 0.1,
                  p.z() + 0.5,
                  1,
                  0,
                  0,
                  0,
                  0,
                  marker.fill() ? FILL : CUT);
            }
          }
        });
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void guardHallLock(PlayerInteractEvent event) {
    var action = event.getAction();
    if (action != org.bukkit.event.block.Action.LEFT_CLICK_BLOCK
        && action != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return;
    Block block = event.getClickedBlock();
    if (event.getHand() != EquipmentSlot.HAND
        || block == null
        || station(block) == null
            && (hallProtection == null || !hallProtection.regions.contains(block))) return;
    Player player = event.getPlayer();
    if ((hallProtection == null || !hallProtection.maintenanceAt(block, player))
        && HallProtection.lockCreation(player)) {
      event.setCancelled(true);
      player.sendActionBar(
          Component.text("Lock registration requires guild hall maintenance mode."));
    }
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void lectern(PlayerInteractEvent event) {
    if (event.getHand() != EquipmentSlot.HAND
        || event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
        || event.getClickedBlock() == null) {
      return;
    }
    Station station = station(event.getClickedBlock());
    if (station == null) {
      return;
    }
    event.setCancelled(true);
    Player player = event.getPlayer();
    if (player.hasPermission(USE_PERMISSION) && atStation(player, station)) {
      open(player, station);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void takeBook(PlayerTakeLecternBookEvent event) {
    var lectern = event.getLectern();
    if (lectern != null && station(lectern.getBlock()) != null) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void breakLectern(BlockBreakEvent event) {
    if (station(event.getBlock()) != null) {
      event.setCancelled(true);
      error(event.getPlayer(), "This lectern belongs to an active guild hall.");
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void entityExplosion(EntityExplodeEvent event) {
    event.blockList().removeIf(block -> station(block) != null);
  }

  @EventHandler(ignoreCancelled = true)
  public void blockExplosion(BlockExplodeEvent event) {
    event.blockList().removeIf(block -> station(block) != null);
  }

  @EventHandler
  public void loadHallEntities(EntitiesLoadEvent event) {
    for (Entity entity : event.getEntities()) {
      if (entity instanceof Villager villager) refreshReceptionist(villager);
    }
    // A saved painting or item frame can occupy an otherwise empty wall mount.
    var chunk = event.getChunk();
    var key = new ChunkKey(event.getWorld().getUID(), chunk.getX(), chunk.getZ());
    if (hallAdditions.containsKey(key)) {
      getServer().getScheduler().runTask(this, () -> applyHallFixtures(event.getWorld(), key));
    }
  }

  private void refreshReceptionist(Villager villager) {
    var tags = villager.getPersistentDataContainer();
    if (!tags.has(receptionistKey, PersistentDataType.STRING)) return;
    Hall hall = data.halls.get(tags.get(receptionistKey, PersistentDataType.STRING));
    if (hall != null && hall.world().equals(villager.getWorld().getUID()) && editableHall(hall)) {
      dressReceptionist(villager, hall);
      if (hall.layout() == HallLayout.RED_MESA) {
        // Moving one block can cross a chunk boundary. Finish the entity load before teleporting.
        getServer().getScheduler().runTask(this, () -> moveRedMesaReceptionist(villager, hall));
      }
    }
  }

  private void moveRedMesaReceptionist(Villager villager, Hall hall) {
    if (!villager.isValid() || !editableHall(hall)) return;
    Location from = villager.getLocation();
    World world = from.getWorld();
    if (!hall.world().equals(world.getUID())
        || !Encounters.point(from).equals(hall.at(RedMesaLodge.FORMER_RECEPTIONIST))) return;
    Point desk = hall.at(hall.layout().receptionist);
    double y = HallBuilder.standingHeight(world, desk);
    if (Double.isNaN(y)) return;
    var destination =
        new Location(world, desk.x() + .5, y, desk.z() + .5, from.getYaw(), from.getPitch());
    float bodyYaw = villager.getBodyYaw();
    if (villager.teleport(destination)) villager.setBodyYaw(bodyYaw);
  }

  private static void dressReceptionist(Villager villager, Hall hall) {
    Villager.Type type = hall.layout().style.receptionistType();
    if (villager.getVillagerType() != type) villager.setVillagerType(type);
    if (villager.getProfession() != Villager.Profession.LIBRARIAN)
      villager.setProfession(Villager.Profession.LIBRARIAN);
    if (hall.layout() == HallLayout.WILLOWMERE) {
      float yaw = Location.normalizeYaw(hall.facing().yaw() - 90);
      villager.setRotation(yaw, 0);
      villager.setBodyYaw(yaw);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void receptionist(PlayerInteractEntityEvent event) {
    if (event.getRightClicked().getPersistentDataContainer().has(receptionistKey)) {
      event.setCancelled(true);
      if (event.getHand() == EquipmentSlot.HAND && event.getPlayer().hasPermission(USE_PERMISSION))
        progression.menu(event.getPlayer());
    }
  }

  @EventHandler
  public void leavePreviewWorld(PlayerChangedWorldEvent event) {
    UUID owner = event.getPlayer().getUniqueId();
    previews.remove(owner);
    previewRequests.remove(owner);
  }

  @EventHandler
  public void quit(PlayerQuitEvent event) {
    Player player = event.getPlayer();
    UUID id = player.getUniqueId();
    if (traderEditor != null) traderEditor.disconnect(player);
    parties.disconnect(id);
    offers.remove(id);
    forfeitConfirmations.remove(id);
    finishSearch(id);
    previews.remove(id);
    previewRequests.remove(id);
    encounters.hideBar(player);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void cancelSearchOnDeath(PlayerDeathEvent event) {
    Player player = event.getEntity();
    UUID id = player.getUniqueId();
    if (!pendingStations.containsKey(id)) return;
    finishSearch(id);
    error(player, "Bounty search cancelled on death. No penalty applied.");
  }

  private Station station(Block block) {
    return stations.get(
        new StationKey(
            block.getWorld().getUID(), new Point(block.getX(), block.getY(), block.getZ())));
  }

  private void open(Player player, Station station) {
    if (!progression.ready(player)) return;
    UUID id = player.getUniqueId();
    forfeitConfirmations.remove(id);
    Hunt hunt = data.huntFor(id);
    if (!matches(hunt, station) && !progression.eligible(id, station.rank())) {
      offers.remove(id);
      GuildDialogs.show(
          player,
          station.rank() + "-Rank Bounties",
          List.of(
              Component.text(station.rank() + "-Rank Locked\n\n", NamedTextColor.DARK_RED)
                  .append(
                      Component.text(
                          "Current rank: "
                              + progression.earned(id)
                              + "\n\n"
                              + progression.progress(id),
                          NamedTextColor.BLACK))
                  .append(
                      Component.text(
                          "\n\nVisit the receptionist for your guild profile.",
                          NamedTextColor.BLACK))),
          true);
      return;
    }
    UUID pendingSearch = accepting.get(data.leaderOf(id));
    if (pendingSearch == null && !matches(hunt, station)) {
      openLedger(player, station, rotation(station, id));
      return;
    }
    String heading = station.rank() + "-Rank Bounty";
    Offer status = Offer.forStatus(station, pendingSearch);
    UUID token = status.token();
    offers.put(id, List.of(status));
    List<Component> pages = new ArrayList<>();
    Component introduction =
        Component.text("", NamedTextColor.BLACK)
            .append(Component.text(heading + "\n", station.rank().bookHeadingColor()));
    if (pendingSearch != null) {
      Component pendingPage =
          introduction
              .append(Component.text("\nPreparing bounty location…\n\n", NamedTextColor.GOLD))
              .append(
                  Component.text(
                      id.equals(data.leaderOf(id))
                          ? "Stay beside the issuing lectern. A/S searches show your green boundary.\n\n"
                          : "Your party leader is preparing the shared bounty.\n\n",
                      NamedTextColor.BLACK));
      if (id.equals(data.leaderOf(id)))
        pendingPage =
            pendingPage.append(
                action("Cancel search", "cancel-search", token, NamedTextColor.DARK_RED));
      pages.add(pendingPage);
    } else {
      Component activePage =
          introduction
              .append(
                  Component.text(
                      "\n"
                          + hunt.contract().name()
                          + "\n\n"
                          + (hunt.contract().pack()
                              ? "Defeated "
                                  + hunt.defeatedCount()
                                  + "/"
                                  + hunt.contract().count()
                                  + "\n\n"
                              : "")))
              .append(
                  Component.text(
                      hunt.complete() ? "Your reward is ready.\n\n" : "Your hunt is active.\n\n"))
              .append(
                  action(
                      hunt.complete() ? "Claim reward" : "Replace book or map",
                      hunt.complete() ? "claim" : "reissue",
                      token));
      if (!hunt.complete() && id.equals(data.leaderOf(id)))
        activePage =
            activePage
                .append(Component.text("\n\n"))
                .append(action("Forfeit bounty", "forfeit", token, NamedTextColor.DARK_RED));
      pages.add(activePage);
      if (hunt.complete())
        pages.add(
            Component.text(
                    "Bounty Paperwork\n\nCurrent: " + progression.paperLabel(id) + "\n\n",
                    NamedTextColor.BLACK)
                .append(
                    Component.text("[Change preference]", NamedTextColor.DARK_GREEN)
                        .clickEvent(ClickEvent.runCommand("/mam guild paperwork")))
                .append(Component.text("\n\nReturn to this board to claim.")));
      // Once the hunt is complete, the stored equipment is authoritative. Never advertise
      // another roll when a player revisits the board to collect it.
      Component rewards = rewardSummary(hunt.rank(), hunt.contract(), !hunt.complete());
      if (data.hasPendingGear(id)
          && deliveries.get("gear", hunt.id(), id) == null
          && !hunt.id().toString().equals(player.getPersistentDataContainer()
              .get(guildKey("last-personal-gear"), PersistentDataType.STRING))) {
        rewards = rewards.append(Component.text("\n+ Personal equipment", NamedTextColor.WHITE));
      }
      pages.add(rewards);
    }
    GuildDialogs.show(
        player,
        station.hall().name() + " · " + heading,
        List.of(GuildDialogs.combine(pages)),
        false,
        List.of(GuildDialogs.command("Guild party", "/mam party")));
  }

  private void openLedger(Player player, Station station, BountyRotation.Window window) {
    long until = System.currentTimeMillis() + OFFER_LIFETIME;
    List<Offer> choices =
        window.contracts().stream()
            .map(
                contract ->
                    new Offer(UUID.randomUUID(), station, contract, window.round(), until, null))
            .toList();
    UUID viewer = player.getUniqueId();
    offers.put(viewer, choices);
    List<ActionButton> buttons = new ArrayList<>();
    int available = 0;
    for (Offer choice : choices) {
      Contract contract = choice.contract();
      UUID completed = data.lockedMember(viewer, contract.id(), window.round());
      Component label;
      if (completed == null) {
        if (choices.size() == 1) {
          showContractBrief(player, choice, false);
          return;
        }
        available++;
        label =
            Component.text(contract.name())
                .append(Component.text(" · " + targetLabel(contract), NamedTextColor.GRAY));
      } else {
        String status =
            completed.equals(viewer) ? "Completed this rotation" : "Party member completed";
        label = Component.text(contract.name() + " · " + status, NamedTextColor.GRAY);
      }
      buttons.add(
          GuildDialogs.ledgerChoice(label, "/markandmantle bounty brief " + choice.token()));
    }
    buttons.add(GuildDialogs.command("Guild party", "/mam party"));
    long nextAt = window.round().nextAt();
    String next =
        nextAt < 0
            ? "Automatic rotation disabled"
            : "Next rotation in " + duration(Math.max(0, nextAt - System.currentTimeMillis()));
    Component introduction =
        Component.text("Choose a contract to read its brief.\n")
            .append(Component.text(available + " available · " + next, NamedTextColor.GRAY));
    GuildDialogs.showLedger(
        player,
        station.hall().name() + " · " + station.rank() + "-Rank Ledger",
        introduction,
        buttons);
  }

  private static String targetLabel(Contract contract) {
    return contract.pack() ? "Pack of " + contract.count() : "Single target";
  }

  private Component rewardSummary(Rank rank, Contract contract, boolean showOdds) {
    // Keep the two currencies together and leave room for the longer S-rank item names.
    var prizes = contract.prizes();
    String items = prizes.size() <= 3
        ? contract.payout()
        : prizes.stream().limit(2).map(Prize::label).collect(Collectors.joining(", "))
            + "\n" + prizes.stream().skip(2).map(Prize::label).collect(Collectors.joining(", "));
    Component payment = Component.text("Reward\n", NamedTextColor.GOLD)
        .append(Component.text(items + xpPayout(rank, contract, "\n"), NamedTextColor.WHITE));
    return showOdds ? payment.append(equipmentLoot.preview(rank, contract)) : payment;
  }

  private void showContractBrief(Player player, Offer offer, boolean hasLedger) {
    UUID id = player.getUniqueId();
    Contract contract = data.encounterFor(id, offer.contract());
    Rank rank = offer.station().rank();
    String party =
        contract.minPartySize() == 1
            ? "Solo or party"
            : "Party of at least " + contract.minPartySize();
    var counts =
        contract.members().stream()
            .collect(
                Collectors.groupingBy(
                    GuildData.MemberSpec::mob, LinkedHashMap::new, Collectors.counting()));
    var targets =
        counts.entrySet().stream()
            .map(
                entry ->
                    Component.text(entry.getValue() > 1 ? entry.getValue() + " × " : "")
                        .append(Component.translatable(entry.getKey())))
            .toList();
    Component brief =
        Component.text(
                offer.station().hall().name() + " · " + rank + "-Rank Bounty\n",
                NamedTextColor.GRAY)
            .append(
                Component.text(targetLabel(contract) + " · " + party + "\n\n", NamedTextColor.GRAY))
            .append(
                Component.join(
                        net.kyori.adventure.text.JoinConfiguration.separator(Component.text(", ")),
                        targets)
                    .color(NamedTextColor.WHITE))
            .append(Component.text("\n" + contract.clue(), NamedTextColor.WHITE));
    if (contract.members().stream().anyMatch(m -> m.combat().usesHeavyStrike(rank)))
      brief =
          brief.append(
              Component.text(
                  "\nHeavy Strike can be lethal. Leave the blue ring or get behind solid cover"
                      + " within two seconds.",
                  NamedTextColor.RED));
    if (offer.contract().evokerSlot() >= 0)
      brief =
          brief.append(
              Component.text(
                  "\nOne Evoker can join a party hunt. A Witch takes its place for solo hunters"
                      + " or while the Evoker is assigned.",
                  NamedTextColor.GOLD));
    if (rank == Rank.A
        && !contract.pack()
        && contract.combat().abilities().isEmpty()
        && contract.reinforcementLimit() > 0) {
      brief =
          brief.append(
              Component.text(
                  "\n\nAt half health the target calls for help. Only the marked target counts toward this bounty.",
                  NamedTextColor.GOLD));
    }
    brief = brief.append(Component.text("\n\n")).append(rewardSummary(rank, contract, true));
    if (!id.equals(data.leaderOf(id))
        && data.completion(id, contract.id(), offer.round()) == GuildData.Completion.SOLO) {
      brief =
          brief.append(
              Component.text(
                  "\n\nYour solo clear allows one replay as a party member this rotation.",
                  NamedTextColor.GOLD));
    }
    String unavailable =
        data.huntFor(id) == null
            ? contractEligibility(player, offer, offer.round())
            : "You already have a bounty.";
    if (unavailable == null && data.roster(id).size() < contract.minPartySize()) {
      unavailable = "Requires " + contract.minPartySize() + " party members.";
    }
    if (unavailable == null) {
      brief = brief.append(action("Accept bounty", "accept", offer.token()));
    } else {
      brief = brief.append(Component.text("\n\n" + unavailable, NamedTextColor.RED));
    }
    List<ActionButton> navigation = new ArrayList<>();
    if (hasLedger) navigation.add(GuildDialogs.command("Back to ledger", "/mam bounty board"));
    navigation.add(GuildDialogs.command("Guild party", "/mam party"));
    GuildDialogs.show(player, contract.name(), List.of(brief), false, navigation);
  }

  private static Component action(String text, String operation, UUID token) {
    return action(text, operation, token, NamedTextColor.DARK_GREEN);
  }

  private static Component action(String text, String operation, UUID token, NamedTextColor color) {
    return Component.text("[" + text + "]", color)
        .clickEvent(ClickEvent.runCommand("/markandmantle bounty " + operation + " " + token));
  }

  private boolean bookAction(Player player, String action, String token) {
    UUID id = player.getUniqueId();
    Offer offer =
        offers.getOrDefault(id, List.of()).stream()
            .filter(candidate -> candidate.token().toString().equals(token))
            .findFirst()
            .orElse(null);
    if (offer == null
        || offer.until() < System.currentTimeMillis()
        || !atStation(player, offer.station())) {
      error(player, "Read the lectern again while standing beside it.");
      return true;
    }
    Hunt hunt = data.huntFor(id);
    switch (action) {
      case "brief" -> {
        Station station = offer.station();
        if (!progression.ready(player)) return true;
        if (offer.contract() == null
            || matches(hunt, station)
            || accepting.containsKey(data.leaderOf(id))
            || !progression.eligible(id, station.rank())) {
          open(player, station);
          break;
        }
        var window = rotation(station, id);
        if (!offerStillCurrent(offer, window)) {
          player.sendMessage(Component.text("The ledger has been refreshed.", NamedTextColor.GRAY));
          open(player, station);
        } else {
          showContractBrief(
              player,
              offer,
              window.contracts().size() > 1
                  || data.lockedMember(id, offer.contract().id(), window.round()) != null);
        }
      }
      case "cancel-search" -> {
        // Bind cancellation to the search displayed in this book, never a later search or issued
        // hunt.
        if (offer.pendingSearch() != null
            && hunt == null
            && offer.pendingSearch().equals(accepting.get(id))) {
          finishSearch(id);
          offers.remove(id);
          player.sendMessage(
              Component.text(
                  "Bounty acceptance cancelled. No penalty applied.", NamedTextColor.GRAY));
        } else {
          error(player, "This search is no longer pending. Reopen the lectern.");
        }
      }
      case "accept" -> {
        String unavailable =
            offer.contract() == null ? null : contractEligibility(player, offer, offer.round());
        if (hunt != null || accepting.containsKey(id)) {
          error(player, "You already have a bounty or a search area is being prepared.");
        } else if (offer.contract() == null || offer.pendingSearch() != null) {
          error(player, "Read the lectern again to accept a new bounty.");
        } else if (data.roster(id).size() < offer.contract().minPartySize()) {
          error(
              player,
              "This contract requires at least "
                  + offer.contract().minPartySize()
                  + " party members.");
        } else if (!offerStillCurrent(offer, rotation(offer.station(), id))) {
          error(player, "The board rotated. Read the lectern again.");
        } else if (unavailable != null) {
          error(player, unavailable);
        } else if (player.getWorld().getDifficulty() == Difficulty.PEACEFUL) {
          error(player, "Bounties require Easy difficulty or higher.");
        } else if (freeSlots(player) < 2) {
          error(player, "Free two inventory slots for the book and map.");
        } else {
          accepting.put(id, offer.token());
          pendingStations.put(id, offer.station());
          if (data.roster(id).size() > 1)
            parties.notify(
                id,
                "Preparing the shared "
                    + offer.station().rank()
                    + "-rank bounty. All members must remain online and within 32 blocks of the leader until it is issued.");
          searchTimers.put(
              id,
              getServer()
                  .getScheduler()
                  .runTaskLater(
                      this,
                      () -> {
                        if (offer.token().equals(accepting.get(id))) {
                          finishSearch(id);
                          if (player.isOnline())
                            error(
                                player, "Bounty search timed out. No penalty applied; try again.");
                        }
                      },
                      (Math.max(
                                  10,
                                  Math.min(
                                      1800,
                                      getConfig()
                                          .getInt(
                                              "bounties.structures.search-timeout-seconds", 120)))
                              + 60L)
                          * 20L));
          if (markedSearch(offer.station())) {
            player.sendMessage(
                Component.text(
                    "The guild is searching for your "
                        + offer.station().rank()
                        + "-rank bounty site. Stay inside the green-star boundary (within 6 blocks of this lectern) until your map is ready. Leaving cancels the search without penalty.",
                    NamedTextColor.GREEN));
            drawSearchBoundary(player, offer.station());
          } else
            player.sendMessage(
                Component.text(
                    "The guild is preparing your bounty map… Stay beside the lectern.",
                    NamedTextColor.GRAY));
          boolean remote =
              ThreadLocalRandom.current().nextInt(100) < remoteChance
                  && (!bountyStructures.eligible(offer.station().rank())
                      || getConfig().getBoolean("bounties.structures.allow-remote-search", false));
          if (bountyStructures.eligible(offer.station().rank())) {
            Hall hall = offer.station().hall();
            UUID huntId = UUID.randomUUID();
            Hunt draft =
                new Hunt(
                    huntId,
                    hall.id(),
                    offer.station().rank(),
                    offer.contract(),
                    hall.x(),
                    hall.z(),
                    searchRadius,
                    -1,
                    null,
                    null,
                    null,
                    false,
                    false);
            World world = player.getWorld();
            bountyStructures.select(
                id,
                world,
                draft,
                minDistance,
                maxDistance,
                remoteDistance,
                remote,
                () ->
                    offer.token().equals(accepting.get(id))
                        && player.isOnline()
                        && player.getWorld().equals(world)
                        && atStation(player, offer.station())
                        && data.halls.containsKey(hall.id())
                        && !data.hunts.containsKey(id)
                        && freeSlots(player) >= 2,
                point -> {
                  if (!offer.token().equals(accepting.get(id))) {
                    if (point != null) bountyStructures.discard(huntId);
                    return;
                  }
                  if (!player.isOnline()
                      || !atStation(player, offer.station())
                      || !data.halls.containsKey(hall.id())
                      || freeSlots(player) < 2) {
                    finishSearch(id);
                    bountyStructures.discard(huntId);
                    if (player.isOnline())
                      error(
                          player,
                          "Bounty search cancelled. Stay within the boundary and keep two inventory slots free. No penalty applied.");
                    return;
                  }
                  if (point == null) {
                    locate(player, offer, 0, remote);
                    return;
                  }
                  finishSearch(id);
                  if (!issue(player, offer, point.x(), point.z(), huntId))
                    bountyStructures.discard(huntId);
                });
          } else locate(player, offer, 0, remote);
        }
      }
      case "claim" -> {
        if (matches(hunt, offer.station()) && hunt.complete() && data.hunts.get(id) == hunt) {
          claim(player, hunt);
        } else {
          error(player, "There is no finished bounty to claim at this lectern.");
        }
      }
      case "reissue" -> {
        if (matches(hunt, offer.station()) && !hunt.complete()) {
          reissue(player, offer.station(), hunt);
        } else {
          error(player, "There is no active bounty to reissue at this lectern.");
        }
      }
      case "forfeit" -> {
        if (!data.leaderOf(id).equals(id)) {
          error(player, "Only the party leader can forfeit the shared bounty.");
          break;
        }
        if (!matches(hunt, offer.station()) || hunt.complete()) {
          error(player, "There is no active bounty to forfeit at this lectern.");
          break;
        }
        Offer prompt = Offer.forStatus(offer.station(), null);
        UUID confirmation = prompt.token();
        offers.put(id, List.of(prompt));
        forfeitConfirmations.put(id, hunt.id());
        GuildDialogs.show(
            player,
            "Forfeit bounty",
            List.of(
                Component.text(
                        "Forfeit " + hunt.rank() + "-rank bounty?\n\n", NamedTextColor.DARK_RED)
                    .append(
                        Component.text(
                            "Lose up to "
                                + forfeitXp.get(hunt.rank())
                                + " XP.\nAll ranks locked for "
                                + forfeitLockoutMinutes
                                + " min.\n\n",
                            NamedTextColor.BLACK))
                    .append(
                        action(
                            "Confirm forfeit",
                            "forfeit-confirm",
                            confirmation,
                            NamedTextColor.DARK_RED))
                    .append(action("Cancel", "forfeit-cancel", confirmation))),
            false);
      }
      case "forfeit-cancel" -> {
        if (matches(hunt, offer.station())
            && !hunt.complete()
            && hunt.id().equals(forfeitConfirmations.remove(id))) open(player, offer.station());
        else error(player, "Reopen the lectern to view your bounty.");
      }
      case "forfeit-confirm" -> {
        if (data.leaderOf(id).equals(id)
            && matches(hunt, offer.station())
            && !hunt.complete()
            && hunt.id().equals(forfeitConfirmations.remove(id))) abandon(player);
        else error(player, "Reopen the lectern to confirm forfeiture.");
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  private void locate(Player player, Offer offer, int attempt, boolean remote) {
    UUID owner = player.getUniqueId();
    if (!offer.token().equals(accepting.get(owner))) {
      return;
    }
    if (!player.isOnline() || !atStation(player, offer.station())) {
      finishSearch(owner);
      if (player.isOnline()) {
        error(player, "Stay beside the lectern until your map is ready.");
      }
      return;
    }
    if (attempt >= 12) {
      finishSearch(owner);
      error(player, "The guild could not find a suitable search area. Try accepting again.");
      return;
    }
    Hall hall = offer.station().hall();
    World world = player.getWorld();
    ThreadLocalRandom random = ThreadLocalRandom.current();
    int lower = remote && attempt < 6 ? maxDistance : minDistance;
    int upper = remote && attempt < 6 ? remoteDistance : maxDistance;
    int distance = lower == upper ? lower : random.nextInt(lower, upper + 1);
    double angle = random.nextDouble(Math.PI * 2);
    int x = hall.x() + (int) Math.round(Math.cos(angle) * distance);
    int z = hall.z() + (int) Math.round(Math.sin(angle) * distance);
    if (!searchFits(world, x, z) || nearAnotherHall(world, x, z)) {
      locate(player, offer, attempt + 1, remote);
      return;
    }
    Point column = Encounters.bandColumn(x, z, searchRadius, random);
    var centerChunk = world.getChunkAtAsync(x >> 4, z >> 4);
    var siteChunk = world.getChunkAtAsync(column.x() >> 4, column.z() >> 4);
    java.util.concurrent.CompletableFuture.allOf(centerChunk, siteChunk)
        .whenComplete(
            (unused, failure) -> {
              if (isEnabled()) {
                Bukkit.getScheduler()
                    .runTask(
                        this,
                        () -> {
                          if (!offer.token().equals(accepting.get(owner))) {
                            return;
                          }
                          if (!player.isOnline() || !atStation(player, offer.station())) {
                            finishSearch(owner);
                            if (player.isOnline()) {
                              error(player, "Stay beside the lectern until your map is ready.");
                            }
                            return;
                          }
                          Point site =
                              failure == null && !nearAnotherHall(world, x, z)
                                  ? Encounters.ordinarySite(world, x, z, column)
                                  : null;
                          if (site == null) {
                            locate(player, offer, attempt + 1, remote);
                            return;
                          }
                          finishSearch(owner);
                          issue(player, offer, x, z, UUID.randomUUID(), site);
                        });
              }
            });
  }

  private boolean searchFits(World world, int x, int z) {
    var border = world.getWorldBorder();
    return border.isInside(new Location(world, x - searchRadius, 64, z - searchRadius))
        && border.isInside(new Location(world, x + searchRadius, 64, z + searchRadius));
  }

  private boolean nearAnotherHall(World world, int x, int z) {
    return data.halls.values().stream()
        .anyMatch(
            hall ->
                hall.world().equals(world.getUID())
                    && Encounters.near(
                        new Location(world, x, 64, z),
                        new Point(hall.x(), 0, hall.z()),
                        searchRadius + 35));
  }

  private String cooldownMessage(Player player, Rank rank) {
    long lockout = data.forfeitRemaining(player.getUniqueId(), System.currentTimeMillis());
    if (lockout > 0)
      return "Forfeit lockout: "
          + "%dm %02ds".formatted((lockout + 999) / 60_000, ((lockout + 999) / 1_000) % 60)
          + ".";
    long remaining = data.cooldownRemaining(player.getUniqueId(), rank, System.currentTimeMillis());
    return remaining == 0
        ? null
        : rank
            + "-rank available in "
            + "%dm %02ds".formatted((remaining + 999) / 60_000, ((remaining + 999) / 1_000) % 60)
            + ".";
  }

  private String contractEligibility(Player player, Offer offer, BountyRotation.Round round) {
    UUID id = player.getUniqueId();
    if (parties.changing(id)) return "The guild is recording a party roster change.";
    if (!data.leaderOf(id).equals(id)) return "Only your party leader can accept a bounty.";
    UUID completed = data.lockedMember(id, offer.contract().id(), round);
    if (completed != null) {
      if (data.completion(completed, offer.contract().id(), round) == GuildData.Completion.SOLO)
        return "You already completed "
            + offer.contract().name()
            + " solo this rotation. You can join another leader for one party replay.";
      String who = "You";
      if (!completed.equals(id)) {
        Player member = Bukkit.getPlayer(completed);
        who = GuildAccess.visible(player, member) ? member.getName() : "A party member";
      }
      return who
          + " already completed "
          + offer.contract().name()
          + " with a party this rotation. Choose another contract or wait for the ledger to refresh.";
    }
    Rank rank = offer.station().rank();
    for (UUID member : data.roster(id)) {
      Player p = Bukkit.getPlayer(member);
      if (!GuildAccess.mutual(player, p)
          || !GuildAccess.canTransact(p)
          || !p.getWorld().equals(player.getWorld())
          || p.getLocation().distanceSquared(player.getLocation()) > 32 * 32)
        return "Every party member must be online and within 32 blocks.";
      if (data.hunts.containsKey(member))
        return p.getName() + " already has a bounty or unclaimed reward.";
      try {
        if (!progression.eligible(member, rank))
          return p.getName() + " has not unlocked " + rank + "-rank bounties.";
      } catch (PlayerJournals.Unavailable failure) {
        return p.getName() + ": " + failure.getMessage();
      }
      String cooldown = cooldownMessage(p, rank);
      if (cooldown != null) return (member.equals(id) ? "" : p.getName() + ": ") + cooldown;
    }
    return null;
  }

  static double partyScale(int size, double increment, double cap) {
    if (!Double.isFinite(increment))
      throw new IllegalArgumentException("Party scaling increment must be finite");
    return Math.min(cap, 1 + Math.max(0, size - 1) * increment);
  }

  private Contract scaledContract(Contract contract, Rank rank, int size) {
    if (size <= 1 || !getConfig().getBoolean("bounties.parties.scaling.enabled", true))
      return contract;
    double hp =
        partyScale(
            size,
            Math.clamp(
                getConfig().getDouble("bounties.parties.scaling.health-per-member", 0.5), 0, 1),
            5);
    double damage =
        partyScale(
            size,
            Math.clamp(
                getConfig().getDouble("bounties.parties.scaling.damage-per-member", 0.1), 0, 0.5),
            3);
    return contract.scaled(rank, hp, damage);
  }

  private boolean issue(Player player, Offer offer, int x, int z, UUID huntId) {
    return issue(player, offer, x, z, huntId, null);
  }

  private boolean issue(Player player, Offer offer, int x, int z, UUID huntId, Point ordinarySite) {
    if (player.getWorld().getDifficulty() == Difficulty.PEACEFUL) {
      error(player, "The world changed to Peaceful. Your bounty was not issued.");
      return false;
    }
    if (data.hunts.containsKey(player.getUniqueId()) || freeSlots(player) < 2) {
      error(player, "Free two inventory slots and try accepting again.");
      return false;
    }
    Rank rank = offer.station().rank();
    String unavailable =
        contractEligibility(player, offer, currentRound(offer.station().hall(), rank));
    if (unavailable != null) {
      error(player, unavailable);
      return false;
    }
    var roster = data.roster(player.getUniqueId());
    int size = roster.size();
    if (size < offer.contract().minPartySize()) {
      error(
          player,
          "This contract requires at least " + offer.contract().minPartySize() + " party members.");
      return false;
    }
    MapView map = BountyMap.create(player.getWorld(), x, z);
    // MapInitializeEvent and queued write callbacks can change inventory, party or access.
    // Finish those callbacks before the last eligibility check and the first cooldown.
    try {
      data.flushWrites();
    } catch (IOException failure) {
      reportSaveFailure(player, failure);
      return false;
    }
    var round = currentRound(offer.station().hall(), rank);
    if (!player.isOnline()
        || !atStation(player, offer.station())
        || !player.hasPermission(USE_PERMISSION)
        || !roster.equals(data.roster(player.getUniqueId()))
        || player.getWorld().getDifficulty() == Difficulty.PEACEFUL
        || freeSlots(player) < 2
        || contractEligibility(player, offer, round) != null) {
      error(
          player, "Bounty conditions changed. Keep two slots free and reopen the issuing lectern.");
      return false;
    }
    Hunt hunt =
        new Hunt(
            huntId,
            offer.station().hall().id(),
            offer.station().rank(),
            scaledContract(data.encounterFor(player.getUniqueId(), offer.contract()), rank, size),
            x,
            z,
            searchRadius,
            map.getId(),
            ordinarySite,
            null,
            null,
            false,
            false);
    try {
      data.acceptHunt(
          player.getUniqueId(), hunt, System.currentTimeMillis() + cooldownMillis.get(rank), round);
    } catch (IllegalArgumentException changed) {
      error(player, changed.getMessage());
      return false;
    } catch (IOException error) {
      reportSaveFailure(player, error);
      return false;
    }
    bountyMaps().issued(player.getUniqueId(), hunt);
    mapUpdated(hunt.mapId());
    BountyMap.mark(map, hunt);
    player
        .getInventory()
        .addItem(
            paper(BountyMap.contract(offer.station().hall(), hunt), hunt),
            paper(BountyMap.item(map, hunt), hunt));
    for (UUID member : data.roster(player.getUniqueId())) {
      if (member.equals(player.getUniqueId())) continue;
      Player ally = Bukkit.getPlayer(member);
      if (ally == null) continue;
      if (freeSlots(ally) >= 2)
        ally.getInventory()
            .addItem(
                paper(BountyMap.contract(offer.station().hall(), hunt), hunt),
                paper(BountyMap.item(map, hunt), hunt));
      else
        ally.sendMessage(
            Component.text(
                "Free two inventory slots and use the issuing lectern to obtain your shared bounty paperwork.",
                NamedTextColor.GOLD));
      ally.sendMessage(
          Component.text("Your party accepted " + hunt.contract().name() + ".", rank.color));
    }
    player.sendMessage(
        Component.text(
            "Accepted " + hunt.contract().name() + ". Check your bounty map.", hunt.rank().color));
    Location position = player.getLocation();
    player.playSound(position, Sound.BLOCK_BELL_USE, SoundCategory.PLAYERS, 0.85f, 1.15f);
    player.spawnParticle(Particle.ENCHANT, position.add(0, 1.0, 0), 28, 0.75, 0.45, 0.75, 0.35);
    return true;
  }

  private void reissue(Player player, Station station, Hunt hunt) {
    Hall hall = station.hall();
    boolean needsBook = !holdingPaper(player, hunt, Material.WRITTEN_BOOK);
    MapView map = BountyMap.restore(hunt);
    if (map != null) mapUpdated(hunt.mapId());
    boolean needsMap = map == null || !holdingPaper(player, hunt, Material.FILLED_MAP);
    int slots = (needsBook ? 1 : 0) + (needsMap ? 1 : 0);
    if (slots == 0) {
      error(player, "You already have this bounty's book and map.");
      return;
    }
    if (freeSlots(player) < slots) {
      error(player, "Free " + slots + " inventory slot(s) for the replacement paperwork.");
      return;
    }
    boolean replacing = map == null;
    if (replacing) map = BountyMap.create(player.getWorld(), hunt.x(), hunt.z());
    if (!player.isOnline()
        || !player.hasPermission(USE_PERMISSION)
        || !atStation(player, station)
        || data.huntFor(player.getUniqueId()) != hunt
        || freeSlots(player) < slots) {
      error(player, "Paperwork conditions changed. Reopen the issuing lectern.");
      return;
    }
    if (replacing) {
      UUID owner = data.leaderOf(player.getUniqueId());
      Hunt replacement = hunt.withMap(map.getId());
      try {
        if (!data.replaceHunt(owner, hunt, replacement)) {
          error(player, "Your bounty changed. Reopen the issuing lectern.");
          return;
        }
      } catch (IOException failure) {
        reportSaveFailure(player, failure);
        return;
      }
      hunt = replacement;
      bountyMaps().issued(owner, hunt);
      mapUpdated(hunt.mapId());
      BountyMap.mark(map, hunt);
    }
    if (needsBook) {
      player.getInventory().addItem(paper(BountyMap.contract(hall, hunt), hunt));
    }
    if (needsMap) {
      player.getInventory().addItem(paper(BountyMap.item(map, hunt), hunt));
    }
    player.sendMessage(
        Component.text("Replacement bounty paperwork issued.", NamedTextColor.GREEN));
  }

  private DeliveryJournal.Entry stagePayout(Player player, Hunt hunt) throws IOException {
    UUID owner = player.getUniqueId();
    var reserved = deliveries.get("payout", hunt.id(), owner);
    if (reserved != null && (reserved.seen(player) || progression.recorded(owner, hunt)))
      return reserved;
    List<ItemStack> rewards;
    if (reserved == null) {
      rewards =
          new ArrayList<>(
              hunt.contract().prizes().stream()
                  .map(prize -> new ItemStack(prize.material(), prize.amount()))
                  .toList());
      String legacyGear =
          player
              .getPersistentDataContainer()
              .get(guildKey("last-personal-gear"), PersistentDataType.STRING);
      if (deliveries.get("gear", hunt.id(), owner) == null
          && !hunt.id().toString().equals(legacyGear)) {
        rewards.addAll(deliveries.issuedGear(hunt.id(), owner, data.pendingGear(owner)));
      }
    } else {
      rewards = reserved.items();
    }
    ItemStack[] storage = player.getInventory().getStorageContents();
    ItemStack[] prepared = Arrays.copyOf(storage, storage.length + 1, ItemStack[].class);
    prepared[storage.length] = player.getInventory().getItemInOffHand();
    var paperwork = progression.preparePaper(player, hunt, prepared, paperworkKey);
    if (withRewards(Arrays.copyOf(prepared, storage.length), rewards) == null) return null;
    var entry =
        reserved == null
            ? deliveries.propose(
                player,
                "payout",
                hunt.id(),
                owner,
                rewards,
                xpAmount(hunt.rank(), hunt.contract()),
                paperwork.papers(),
                paperwork.souvenirs(),
                paperwork.bonus())
            : deliveries.proposePapers(
                reserved, player, paperwork.papers(), paperwork.souvenirs(), paperwork.bonus());
    return guildWrites == null ? deliveries.publish(entry) : entry;
  }

  private void claim(Player player, Hunt hunt) {
    UUID owner = player.getUniqueId();
    if (!claiming.add(owner)) {
      player.sendMessage(Component.text("The guild is recording your payout."));
      return;
    }
    continueClaim(player, hunt);
  }

  private void claimFailed(Player player, Exception failure) {
    claiming.remove(player.getUniqueId());
    reportSaveFailure(player, failure);
  }

  private void continueClaim(Player player, Hunt hunt) {
    UUID owner = player.getUniqueId();
    Hunt current = data.hunts.get(owner);
    if (current == null
        || !current.complete()
        || !current.id().equals(hunt.id())
        || !GuildAccess.canTransact(player)) {
      claiming.remove(owner);
      return;
    }
    try {
      var receipt = player.getPersistentDataContainer();
      String payout = hunt.id().toString();
      boolean returned;
      if (payout.equals(receipt.get(payoutKey, PersistentDataType.STRING))) {
        returned = payout.equals(receipt.get(progression.bonusKey(), PersistentDataType.STRING));
      } else {
        var delivery = stagePayout(player, current);
        if (delivery != null && deliveries.get("payout", hunt.id(), owner) != delivery) {
          deliveries.publishLater(
              delivery,
              guildWrites,
              () -> continueClaim(player, hunt),
              failure -> claimFailed(player, failure));
          return;
        }
        if (delivery == null || !deliveries.apply(player, delivery)) {
          claiming.remove(owner);
          error(player, "Make room for the full payout. Your reward is waiting here.");
          return;
        }
        returned = delivery.paperworkBonus();
      }
      progression.recordLater(
          owner,
          current,
          data.hasPartyPayout(owner),
          returned,
          guildWrites,
          completion ->
              data.submit(
                  staged -> {
                    Hunt outstanding = staged.hunts.get(owner);
                    if (outstanding == null
                        || !outstanding.id().equals(hunt.id())
                        || !outstanding.complete())
                      throw new IOException("The bounty changed during turn-in");
                    staged.setHunt(owner, null);
                  },
                  () -> finishClaim(player, current, completion),
                  failure -> claimFailed(player, failure)),
          failure -> claimFailed(player, failure));
    } catch (IOException | RuntimeException failure) {
      claimFailed(player, failure);
    }
  }

  private void finishClaim(Player player, Hunt hunt, GuildProgression.Completion completion) {
    UUID owner = player.getUniqueId();
    claiming.remove(owner);
    mapUpdated(hunt.mapId());
    Point mapSite = hunt.site() == null ? new Point(hunt.x(), 0, hunt.z()) : hunt.site();
    bountyMaps().completed(hunt.mapId(), mapSite);
    BountyMap.complete(hunt.mapId(), mapSite.x(), mapSite.z());
    lootCaches.retireClaims(owner, hunt.id().toString());
    offers.remove(owner);
    if (guildWrites != null && !player.isOnline()) return;
    progression.notify(player, completion);
    player.sendMessage(
        Component.text(
            "Bounty paid. "
                + hunt.contract().payout()
                + xpPayout(hunt.rank(), hunt.contract(), "  "),
            NamedTextColor.GREEN));
    Location position = player.getLocation();
    player.playSound(
        position, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.PLAYERS, 0.85f, 1.2f);
    player.playSound(position, Sound.BLOCK_NOTE_BLOCK_CHIME, SoundCategory.PLAYERS, 0.6f, 1.3f);
    player.spawnParticle(
        Particle.HAPPY_VILLAGER, position.add(0, 1.0, 0), 22, 0.65, 0.5, 0.65, 0.0);
    player.spawnParticle(Particle.END_ROD, position, 10, 0.45, 0.35, 0.45, 0.05);
  }

  // A personal cache is a claim location; the durable reward stays in guild-state.
  boolean gearAvailable(UUID owner, String huntId) {
    Hunt hunt = data.hunts.get(owner);
    return !claiming.contains(owner)
        && hunt != null
        && hunt.complete()
        && hunt.id().toString().equals(huntId)
        && data.hasPendingGear(owner)
        && deliveries.get("gear", hunt.id(), owner) == null
        && deliveries.get("payout", hunt.id(), owner) == null;
  }

  private boolean hasGearReceipt(Player player, String huntId) {
    var receipts = player.getPersistentDataContainer();
    return huntId.equals(receipts.get(guildKey("last-personal-gear"), PersistentDataType.STRING))
        || huntId.equals(receipts.get(payoutKey, PersistentDataType.STRING));
  }

  boolean gearAvailable(Player owner, String huntId) {
    return gearAvailable(owner.getUniqueId(), huntId) && !hasGearReceipt(owner, huntId);
  }

  boolean redeemGear(Player player, UUID owner, String huntId) {
    // Public chests and claim slips bypass the command dispatcher. Respect explicit denials there
    // too.
    if (!GuildAccess.canTransact(player)) {
      error(player, "You cannot claim guild equipment right now.");
      return false;
    }
    Hunt hunt = data.hunts.get(owner);
    if (claiming.contains(owner)
        || hunt == null
        || !hunt.complete()
        || !hunt.id().toString().equals(huntId)
        || deliveries.get("payout", hunt.id(), owner) != null
        || (owner.equals(player.getUniqueId()) && hasGearReceipt(player, huntId))) {
      player.sendMessage(Component.text("This equipment has already been claimed."));
      return true;
    }
    var reserved = deliveries.get("gear", hunt.id(), owner);
    if (reserved != null
        && (!reserved.recipient().equals(player.getUniqueId()) || reserved.seen(player))) {
      player.sendMessage(Component.text("This equipment has already been claimed."));
      return true;
    }
    List<ItemStack> gear = reserved == null ? data.pendingGear(owner) : reserved.items();
    if (gear.isEmpty()) return true;
    try {
      if (reserved == null) {
        if (withRewards(player.getInventory().getStorageContents(), gear) == null) {
          error(player, "Make room for the equipment and try again.");
          return false;
        }
        reserved = deliveries.stage(player, "gear", hunt.id(), owner, gear, 0);
      }
      if (!deliveries.apply(player, reserved)) {
        error(player, "Make room for your saved equipment and try again.");
        return false;
      }
    } catch (IOException | RuntimeException failure) {
      getLogger().log(Level.SEVERE, "Could not deliver bounty equipment", failure);
      error(player, "Equipment delivery could not be saved. Try again.");
      return false;
    }
    if (lootCaches != null) lootCaches.retireClaims(owner, huntId);
    player.sendMessage(Component.text("Bounty equipment claimed.", NamedTextColor.GREEN));
    return true;
  }

  private int xpAmount(Rank rank, Contract contract) {
    return (int) Math.round(turnInXp.get(rank) * contract.xpMultiplier());
  }

  private String xpPayout(Rank rank, Contract contract, String separator) {
    int xp = xpAmount(rank, contract);
    return xp > 0 ? separator + "+" + xp + " XP" : "";
  }

  /** Simulate the entire transfer. Unchanged slots are shared read-only with the input. */
  static ItemStack[] withRewards(ItemStack[] original, List<ItemStack> rewards) {
    ItemStack[] inventory = Arrays.copyOf(original, original.length, ItemStack[].class);
    for (ItemStack reward : rewards) {
      int remaining = reward.getAmount();
      for (int slot = 0; slot < inventory.length && remaining > 0; slot++) {
        ItemStack current = inventory[slot];
        if (current == null || current.getType() != reward.getType()) continue;
        int moved = Math.min(current.getMaxStackSize() - current.getAmount(), remaining);
        if (moved <= 0 || !current.isSimilar(reward)) continue;
        if (current == original[slot]) inventory[slot] = current.clone();
        inventory[slot].setAmount(current.getAmount() + moved);
        remaining -= moved;
      }
      for (int slot = 0; slot < inventory.length && remaining > 0; slot++) {
        if (inventory[slot] == null || inventory[slot].isEmpty()) {
          int moved = Math.min(remaining, reward.getMaxStackSize());
          ItemStack stack = reward.clone();
          stack.setAmount(moved);
          inventory[slot] = stack;
          remaining -= moved;
        }
      }
      if (remaining > 0) {
        return null;
      }
    }
    return inventory;
  }

  private void status(Player player) {
    Station pending = pendingStations.get(data.leaderOf(player.getUniqueId()));
    if (pending != null) {
      player.sendMessage(
          Component.text(
              data.leaderOf(player.getUniqueId()).equals(player.getUniqueId())
                  ? "Preparing your "
                      + pending.rank()
                      + "-rank bounty. Stay within 6 blocks of the issuing lectern until the map is ready."
                  : "Your party leader is preparing a "
                      + pending.rank()
                      + "-rank bounty. Stay nearby until it is issued.",
              NamedTextColor.GREEN));
      return;
    }
    Hunt hunt = data.huntFor(player.getUniqueId());
    if (hunt == null) {
      long lockout = data.forfeitRemaining(player.getUniqueId(), System.currentTimeMillis());
      player.sendMessage(
          Component.text(
              lockout > 0
                  ? cooldownMessage(player, Rank.D)
                  : "You have no active bounty. Visit a guild hall to accept one."));
      return;
    }
    Hall hall = data.halls.get(hunt.hall());
    String objective =
        hall == null
            ? "The issuing hall was removed. Use /markandmantle bounty claim."
            : hunt.complete()
                ? "Return to "
                    + hall.name()
                    + " at X "
                    + hall.x()
                    + ", Z "
                    + hall.z()
                    + " to claim your payout."
                : "Search near X "
                    + hunt.x()
                    + ", Z "
                    + hunt.z()
                    + ". Issued by "
                    + hall.name()
                    + ".";
    player.sendMessage(
        Component.text(
            hunt.rank()
                + "-Rank · "
                + hunt.contract().name()
                + "\n"
                + objective
                + (hunt.contract().pack()
                    ? "\nTargets defeated: " + hunt.defeatedCount() + "/" + hunt.contract().count()
                    : ""),
            hunt.rank().color));
  }

  private void abandon(Player player) {
    UUID id = player.getUniqueId();
    if (!data.leaderOf(id).equals(id) && data.huntFor(id) != null && !data.huntFor(id).complete()) {
      error(player, "Only the party leader may forfeit the shared bounty.");
      return;
    }
    if (accepting.containsKey(id)) {
      finishSearch(id);
      offers.remove(id);
      player.sendMessage(Component.text("Bounty acceptance cancelled.", NamedTextColor.GRAY));
      return;
    }
    Hunt hunt = data.hunts.get(id);
    if (hunt == null) {
      error(player, "You have no active bounty.");
    } else if (hunt.complete()) {
      error(
          player,
          GuildData.REMOVED_HALL.equals(hunt.hall())
              ? "Your bounty is finished. Use /markandmantle bounty claim."
              : "Your bounty is finished. Claim it at the issuing lectern.");
    } else if (forfeit(player, hunt)) {
      BountyMap.retire(hunt.mapId());
      if (data.roster(id).size() > 1)
        parties.notify(
            id, "The party leader forfeited the shared bounty. Rank cooldowns remain in effect.");
      for (UUID targetId : hunt.entities()) {
        Entity entity = Bukkit.getEntity(targetId);
        if (entity != null) {
          entity.remove();
        }
      }
      encounters.cleanFight(id, hunt);
      offers.remove(id);
      forfeitConfirmations.remove(id);
    }
  }

  private boolean forfeit(Player player, Hunt hunt) {
    String previous =
        player.getPersistentDataContainer().get(forfeitKey, PersistentDataType.STRING);
    boolean previouslyPaid = previous != null && previous.startsWith(hunt.id() + ":");
    int penalty =
        previouslyPaid
            ? 0
            : Math.min(player.calculateTotalExperiencePoints(), forfeitXp.get(hunt.rank()));
    DeliveryJournal.Entry delivery;
    try {
      delivery =
          deliveries.stage(
              player,
              "forfeit",
              hunt.id(),
              player.getUniqueId(),
              List.of(),
              -penalty,
              Set.of(Material.WRITTEN_BOOK, Material.FILLED_MAP),
              Map.of(),
              false);
      data.forfeitHunt(
          player.getUniqueId(),
          hunt,
          System.currentTimeMillis() + forfeitLockoutMinutes * 60_000L,
          delivery.id());
    } catch (IOException | RuntimeException failure) {
      reportSaveFailure(player, failure);
      return false;
    }
    try {
      deliveries.apply(player, delivery);
    } catch (IOException | RuntimeException failure) {
      getLogger().log(Level.SEVERE, "Forfeit committed with a pending player save", failure);
    }
    player.sendMessage(
        Component.text(
            "Bounty forfeited. XP penalty: "
                + (-delivery.xp())
                + ". All bounty ranks locked for "
                + forfeitLockoutMinutes
                + " minutes.",
            NamedTextColor.RED));
    return true;
  }

  private void reportSaveFailure(Player player, Exception error) {
    getLogger().log(java.util.logging.Level.SEVERE, "Could not save bounty state", error);
    error(player, "The guild could not save your bounty. Try again in a moment.");
  }

  private ItemStack paper(ItemStack stack, Hunt hunt) {
    ItemMeta meta = stack.getItemMeta();
    meta.getPersistentDataContainer()
        .set(paperworkKey, PersistentDataType.STRING, hunt.id().toString());
    stack.setItemMeta(meta);
    return stack;
  }

  private boolean holdingPaper(Player player, Hunt hunt, Material material) {
    for (ItemStack item : player.getInventory().getContents()) {
      if (item != null
          && item.getType() == material
          && item.hasItemMeta()
          && hunt.id()
              .toString()
              .equals(
                  item.getItemMeta()
                      .getPersistentDataContainer()
                      .get(paperworkKey, PersistentDataType.STRING))
          && (material != Material.FILLED_MAP
              || item.getItemMeta() instanceof MapMeta map
                  && map.hasMapView()
                  && map.getMapView() != null
                  && map.getMapView().getId() == hunt.mapId())) {
        return true;
      }
    }
    return false;
  }

  private BountyRotation.Window rotation(Station station, UUID player) {
    Hall hall = station.hall();
    List<Contract> contracts = data.profiles.get(hall.profile()).get(station.rank());
    return bountyRotation.window(
        hall, station.rank(), player, contracts, System.currentTimeMillis());
  }

  BountyRotation.Round currentRound(Hall hall, Rank rank) {
    return bountyRotation.round(hall.profile(), rank, System.currentTimeMillis());
  }

  private static boolean offerStillCurrent(Offer offer, BountyRotation.Window current) {
    return current.round().equals(offer.round())
        && current.contracts().stream().anyMatch(c -> c.id().equals(offer.contract().id()));
  }

  private static String duration(long millis) {
    long seconds = (millis + 999) / 1000;
    return "%dm %02ds".formatted(seconds / 60, seconds % 60);
  }

  private static boolean matches(Hunt hunt, Station station) {
    return hunt != null && hunt.hall().equals(station.hall().id()) && hunt.rank() == station.rank();
  }

  private boolean atStation(Player player, Station station) {
    return atStation(player.getLocation(), station)
        && boardAccessible(
            player, HallBuilder.block(player.getWorld(), station.hall().lectern(station.rank())));
  }

  private boolean boardAccessible(Player player, Block board) {
    return LwcProtection.access(player, board, false) == null
        && bountyStructures.protection().boardAccess(player, board) == null;
  }

  private boolean atStation(Location location, Station station) {
    if (data.halls.get(station.hall().id()) != station.hall() || !servingHall(station.hall()))
      return false;
    Hall hall = station.hall();
    Point point = hall.lectern(station.rank());
    World world = location.getWorld();
    return world.getUID().equals(hall.world())
        && location.distanceSquared(Encounters.pointLocation(world, point))
            <= STATION_RADIUS * STATION_RADIUS
        && HallBuilder.block(world, point).getType() == Material.LECTERN;
  }

  private static boolean markedSearch(Station station) {
    return station.rank() == Rank.A || station.rank() == Rank.S;
  }

  private void finishSearch(UUID id) {
    if (bountyStructures != null) bountyStructures.hideProgress(id);
    accepting.remove(id);
    pendingStations.remove(id);
    offers.remove(id);
    var timer = searchTimers.remove(id);
    if (timer != null) timer.cancel();
  }

  private void leftSearchBoundary(Player player, Location destination) {
    UUID id = player.getUniqueId();
    Station station = pendingStations.get(id);
    if (station != null && !atStation(destination, station)) {
      finishSearch(id);
      offers.remove(id);
      error(
          player,
          "Bounty search cancelled: you left the issuing lectern's boundary. No penalty applied. Reopen the lectern to try again.");
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void searchMove(PlayerMoveEvent event) {
    if (event.getTo() != null && event.hasChangedPosition())
      leftSearchBoundary(event.getPlayer(), event.getTo());
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void searchTeleport(PlayerTeleportEvent event) {
    if (event.getTo() != null) leftSearchBoundary(event.getPlayer(), event.getTo());
  }

  private void showSearchBoundaries() {
    for (var entry : List.copyOf(pendingStations.entrySet())) {
      Player player = Bukkit.getPlayer(entry.getKey());
      if (player == null || !player.isOnline()) {
        finishSearch(entry.getKey());
        continue;
      }
      if (player.isDead()) {
        finishSearch(entry.getKey());
        offers.remove(entry.getKey());
        continue;
      }
      leftSearchBoundary(player, player.getLocation());
      if (pendingStations.containsKey(entry.getKey()) && markedSearch(entry.getValue()))
        drawSearchBoundary(player, entry.getValue());
    }
  }

  private void drawSearchBoundary(Player player, Station station) {
    Location center =
        Encounters.pointLocation(player.getWorld(), station.hall().lectern(station.rank()));
    double y = player.getLocation().getY();
    double dy = y - center.getY();
    double ring = Math.sqrt(Math.max(0, STATION_RADIUS * STATION_RADIUS - dy * dy));
    // Ring is the exact horizontal cross-section of the existing spherical distance check.
    for (int i = 0; i < 48; i++) {
      double angle = i * Math.PI * 2 / 48;
      player.spawnParticle(
          Particle.HAPPY_VILLAGER,
          center.getX() + ring * Math.cos(angle),
          y + .20,
          center.getZ() + ring * Math.sin(angle),
          1,
          0,
          0,
          0,
          0);
    }
  }

  private static int coordinate(String text) {
    int value = Integer.parseInt(text);
    if (Math.abs((long) value) > 29_999_000) {
      throw new IllegalArgumentException("Coordinate is outside Minecraft's building area.");
    }
    return value;
  }

  private static String displayName(String id) {
    String namedHall =
        switch (HallLayout.forHallId(id)) {
          case RED_MESA -> "Red Mesa Lodge";
          case FROSTLINE -> "Frostline Hall";
          case TIDEGLASS -> "Tideglass Hall";
          case SUNSPIRE -> "Sunspire Hall";
          case WILLOWMERE -> "Willowmere Hall";
          case STONEWATCH -> null;
        };
    if (namedHall != null) {
      return namedHall;
    }
    String value =
        Arrays.stream(id.split("-"))
            .filter(part -> !part.isEmpty())
            .map(part -> Character.toUpperCase(part.charAt(0)) + part.substring(1))
            .collect(Collectors.joining(" "));
    return value + " Guild";
  }

  private static int freeSlots(Player player) {
    return (int)
        Arrays.stream(player.getInventory().getStorageContents())
            .filter(item -> item == null || item.getType().isAir())
            .count();
  }

  private static void error(CommandSender sender, String message) {
    sender.sendMessage(Component.text(message, NamedTextColor.RED));
  }
}
