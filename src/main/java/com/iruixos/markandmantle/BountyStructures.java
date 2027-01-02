package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hunt;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.random.RandomGenerator;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Campfire;
import org.bukkit.block.Container;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.BoundingBox;

final class BountyStructures implements org.bukkit.event.Listener {
  private RecyclingGear recyclingGear;

  void recyclingGear(RecyclingGear issuer) {
    recyclingGear = issuer;
  }

  // Deliberately excludes logs, leaves, fluids, containers, ore blocks and decorative building
  // materials.
  private static final Set<Material> GROUND =
      Set.of(
          Material.GRASS_BLOCK,
          Material.DIRT,
          Material.COARSE_DIRT,
          Material.ROOTED_DIRT,
          Material.PODZOL,
          Material.MYCELIUM,
          Material.STONE,
          Material.DEEPSLATE,
          Material.ANDESITE,
          Material.DIORITE,
          Material.GRANITE,
          Material.SAND,
          Material.RED_SAND,
          Material.SANDSTONE,
          Material.RED_SANDSTONE,
          Material.GRAVEL,
          Material.SNOW_BLOCK,
          Material.TERRACOTTA,
          Material.CLAY,
          Material.TUFF);
  private static final Set<Material> BADLANDS_STRATA =
      Set.of(
          Material.ORANGE_TERRACOTTA,
          Material.YELLOW_TERRACOTTA,
          Material.BROWN_TERRACOTTA,
          Material.RED_TERRACOTTA,
          Material.WHITE_TERRACOTTA,
          Material.LIGHT_GRAY_TERRACOTTA);
  private static final Set<String> NATURAL =
      Set.of(
          "AIR",
          "CAVE_AIR",
          "VOID_AIR",
          "BEDROCK",
          "WATER",
          "LAVA",
          "SHORT_GRASS",
          "TALL_GRASS",
          "FERN",
          "LARGE_FERN",
          "DEAD_BUSH",
          "SNOW",
          "VINE",
          "GLOW_LICHEN",
          "MOSS_BLOCK",
          "MOSS_CARPET",
          "PALE_MOSS_BLOCK",
          "PALE_MOSS_CARPET",
          "PALE_HANGING_MOSS",
          "ICE",
          "PACKED_ICE",
          "BLUE_ICE",
          "POWDER_SNOW",
          "DRIPSTONE_BLOCK",
          "POINTED_DRIPSTONE",
          "CALCITE",
          "SMOOTH_BASALT",
          "NETHERRACK",
          "SOUL_SAND",
          "SOUL_SOIL",
          "BASALT",
          "BLACKSTONE",
          "END_STONE",
          "BROWN_MUSHROOM",
          "RED_MUSHROOM",
          "BROWN_MUSHROOM_BLOCK",
          "RED_MUSHROOM_BLOCK",
          "MUSHROOM_STEM",
          "SEAGRASS",
          "TALL_SEAGRASS",
          "KELP",
          "KELP_PLANT",
          "SUGAR_CANE",
          "CACTUS",
          "BAMBOO",
          "BAMBOO_SAPLING",
          "HANGING_ROOTS",
          "SPORE_BLOSSOM",
          "CAVE_VINES",
          "CAVE_VINES_PLANT",
          "AZALEA",
          "FLOWERING_AZALEA",
          "BIG_DRIPLEAF",
          "BIG_DRIPLEAF_STEM",
          "SMALL_DRIPLEAF",
          "SCULK",
          "SCULK_VEIN",
          "SCULK_SENSOR",
          "SCULK_CATALYST",
          "SCULK_SHRIEKER",
          "AMETHYST_BLOCK",
          "BUDDING_AMETHYST",
          "SMALL_AMETHYST_BUD",
          "MEDIUM_AMETHYST_BUD",
          "LARGE_AMETHYST_BUD",
          "AMETHYST_CLUSTER",
          "MUD",
          "MUDDY_MANGROVE_ROOTS",
          "MANGROVE_ROOTS",
          "SULFUR",
          "CINNABAR",
          "MAGMA_BLOCK",
          "HANGING_MOSS",
          "BUSH",
          "FIREFLY_BUSH",
          "LEAF_LITTER",
          "WILDFLOWERS",
          "PINK_PETALS",
          "SHORT_DRY_GRASS",
          "TALL_DRY_GRASS",
          "BUBBLE_COLUMN",
          "PUMPKIN",
          "BEE_NEST",
          "COCOA",
          "MELON",
          "SWEET_BERRY_BUSH",
          "CACTUS_FLOWER",
          "LILY_PAD");
  private final MarkAndMantle plugin;
  private final GuildData data;
  private final Path directory;
  private final int buffer;
  private final int budget;
  private final int maxCutFill, maxSites;
  private final int blendWidth, maxGradingBlocks;
  private final int scanBelow, scanAbove;
  private final int searchExpansion;
  private final boolean clearTrees;
  private final boolean canopyCleanup, barrelLoot;
  private final int barrelMin, barrelMax;
  private final List<Supply> supplies;
  private final int supplyWeight;

  private record Supply(Material material, int min, int max, int weight) {}

  private static final org.bukkit.block.BlockFace[] FACES = {
    org.bukkit.block.BlockFace.UP,
    org.bukkit.block.BlockFace.DOWN,
    org.bukkit.block.BlockFace.NORTH,
    org.bukkit.block.BlockFace.SOUTH,
    org.bukkit.block.BlockFace.EAST,
    org.bukkit.block.BlockFace.WEST
  };
  private final StructureProtection protection;
  private final boolean poolEnabled, backgroundEnabled;
  private final int poolInterval;
  private static final int POOL_LIMIT = 64;
  private final LinkedHashSet<PoolSite> pool = new LinkedHashSet<>();
  private final Map<Rank, Map<Point, BlockData>> blueprints = new java.util.EnumMap<>(Rank.class);

  private record PoolSite(UUID world, long seed, Point point) {}

  private final String cleanupMode;
  private final long cleanupDelay;
  private final boolean ruinOnDefeat;
  private final boolean overgrowthEnabled;
  private final boolean generateMissingChunks;
  private final boolean debugConsole, debugOperators;
  private final long growthInterval;
  private final boolean growthCatchUp;
  private final int maxPending;
  private final long searchTimeout, siteTimeout;
  private final double minimumTps;
  private final Set<UUID> preparing = new HashSet<>();
  private final Map<UUID, Survey> surveys = new LinkedHashMap<>();
  private final Map<UUID, SearchProgress> progressBars = new HashMap<>();

  private record SearchProgress(UUID hunt, Player player, BossBar bar) {}

  private void startProgress(Survey survey) {
    if (survey.preview
        || !plugin.getConfig().getBoolean("bounties.structures.show-progress-bar", true)) return;
    Player player = Bukkit.getPlayer(survey.owner);
    if (player == null || !player.isOnline()) return;
    hideProgress(survey.owner);
    BossBar bar =
        BossBar.bossBar(
            Component.text("Structure search | Survey 1/" + survey.candidates.size()),
            0,
            BossBar.Color.BLUE,
            BossBar.Overlay.PROGRESS);
    progressBars.put(survey.owner, new SearchProgress(survey.hunt.id(), player, bar));
    player.showBossBar(bar);
  }

  void hideProgress(UUID owner) {
    SearchProgress progress = progressBars.remove(owner);
    if (progress != null) progress.player().hideBossBar(progress.bar());
  }

  private static final int MAINTENANCE_SITES_PER_PASS = 4;
  private final LinkedHashMap<UUID, StructureRecord> saved = new LinkedHashMap<>();
  private final Map<UUID, EditDeferral> deferred = new HashMap<>();
  private final Map<UUID, Long> retryRestorationAfter = new HashMap<>();
  private int budgetTick = Integer.MIN_VALUE;
  private int remainingBudget;

  private final StructureIndex index = new StructureIndex();
  private final Set<UUID> replay = new HashSet<>();
  private final Map<UUID, Set<UUID>> awaitingFlush = new LinkedHashMap<>();
  private final Set<UUID> flushingWorlds = new HashSet<>();

  StructureProtection protection() {
    return protection;
  }

  BountyStructures(MarkAndMantle plugin, GuildData data) {
    this.plugin = plugin;
    this.data = data;
    directory = plugin.getDataFolder().toPath().resolve("bounty-structures");
    buffer = plugin.getConfig().getInt("bounties.structures.build-buffer", 64);
    budget = plugin.getConfig().getInt("bounties.structures.scan-blocks-per-tick", 12000);
    maxCutFill = plugin.getConfig().getInt("bounties.structures.max-cut-fill", 4);
    blendWidth = plugin.getConfig().getInt("bounties.structures.terrain-blend-width", 4);
    maxGradingBlocks = plugin.getConfig().getInt("bounties.structures.max-grading-blocks", 400);
    if (blendWidth < 2 || blendWidth > 6 || maxGradingBlocks < 0 || maxGradingBlocks > 2000)
      throw new IllegalArgumentException(
          "Structure terrain-blend-width must be 2–6 and max-grading-blocks 0–2000");
    maxSites = plugin.getConfig().getInt("bounties.structures.max-sites", 81);
    scanBelow = plugin.getConfig().getInt("bounties.structures.scan-below-surface", 15);
    scanAbove = plugin.getConfig().getInt("bounties.structures.scan-above-surface", 30);
    searchExpansion = plugin.getConfig().getInt("bounties.structures.search-expansion-blocks", 800);
    clearTrees =
        plugin.getConfig().getBoolean("bounties.structures.clear-natural-vegetation", true);
    canopyCleanup =
        plugin.getConfig().getBoolean("bounties.structures.cleanup-orphaned-canopy", true);
    barrelLoot = plugin.getConfig().getBoolean("bounties.structures.barrel-loot.enabled", true);
    barrelMin = plugin.getConfig().getInt("bounties.structures.barrel-loot.min-stacks", 3);
    barrelMax = plugin.getConfig().getInt("bounties.structures.barrel-loot.max-stacks", 6);
    if (barrelMin < 0 || barrelMax < barrelMin || barrelMax > 27)
      throw new IllegalArgumentException("Barrel loot stack range must be 0–27");
    List<Supply> configured = new ArrayList<>();
    for (String line :
        GuildData.savedList(
            plugin.getConfig(), "bounties.structures.barrel-loot.items", String.class)) {
      String[] parts = line.trim().split("\\s+");
      if (parts.length != 4)
        throw new IllegalArgumentException(
            "Barrel loot item requires MATERIAL MIN MAX WEIGHT: " + line);
      Material material = Material.matchMaterial(parts[0]);
      int min = Integer.parseInt(parts[1]),
          max = Integer.parseInt(parts[2]),
          weight = Integer.parseInt(parts[3]);
      if (material == null
          || !material.isItem()
          || material.isAir()
          || min < 1
          || max < min
          || max > material.getMaxStackSize()
          || weight < 1
          || weight > 10000) throw new IllegalArgumentException("Invalid barrel loot: " + line);
      configured.add(new Supply(material, min, max, weight));
    }
    if (configured.size() > 256 || barrelLoot && barrelMax > 0 && configured.isEmpty())
      throw new IllegalArgumentException("Barrel loot needs 1–256 valid items when enabled");
    supplies = List.copyOf(configured);
    supplyWeight = supplies.stream().mapToInt(Supply::weight).sum();
    if (searchExpansion < 0 || searchExpansion > 4000)
      throw new IllegalArgumentException("Structure search expansion must be 0–4000");
    protection = new StructureProtection(plugin);
    poolEnabled = plugin.getConfig().getBoolean("bounties.structures.site-pool.enabled", true);
    backgroundEnabled =
        plugin.getConfig().getBoolean("bounties.structures.site-pool.background-enabled", false);
    poolInterval = plugin.getConfig().getInt("bounties.structures.site-pool.interval-minutes", 15);
    if (poolInterval < 1 || poolInterval > 1440)
      throw new IllegalArgumentException("Structure pool interval must be 1–1440 minutes");
    if (scanBelow < 15 || scanBelow > 384 || scanAbove < 30 || scanAbove > 384)
      throw new IllegalArgumentException(
          "Structure scan-below-surface must be 15–384 and scan-above-surface must be 30–384");
    if (maxCutFill < 0 || maxCutFill > 8 || maxSites < 9 || maxSites > 150) {
      throw new IllegalArgumentException("Structure max-cut-fill must be 0–8 and max-sites 9–150");
    }
    cleanupMode = plugin.getConfig().getString("bounties.structures.cleanup-mode", "timed");
    int minutes = plugin.getConfig().getInt("bounties.structures.cleanup-delay-minutes", 30);
    cleanupDelay = minutes * 60_000L;
    ruinOnDefeat = plugin.getConfig().getBoolean("bounties.structures.ruin-on-defeat", true);
    overgrowthEnabled =
        plugin.getConfig().getBoolean("bounties.structures.overgrowth.enabled", true);
    generateMissingChunks =
        plugin.getConfig().getBoolean("bounties.structures.generate-missing-chunks", true);
    debugConsole = plugin.getConfig().getBoolean("bounties.structures.debug.console", false);
    debugOperators = plugin.getConfig().getBoolean("bounties.structures.debug.operators", false);
    int growthMinutes =
        plugin.getConfig().getInt("bounties.structures.overgrowth.interval-minutes", 1440);
    if (growthMinutes < 1 || growthMinutes > 10080) {
      throw new IllegalArgumentException("Structure overgrowth interval must be 1–10080 minutes");
    }
    growthInterval = growthMinutes * 60_000L;
    growthCatchUp = plugin.getConfig().getBoolean("bounties.structures.overgrowth.catch-up", true);
    maxPending =
        Math.max(
            1,
            Math.min(64, plugin.getConfig().getInt("bounties.structures.max-pending-searches", 8)));
    searchTimeout =
        Math.max(
                10,
                Math.min(
                    1800,
                    plugin.getConfig().getInt("bounties.structures.search-timeout-seconds", 120)))
            * 1000L;
    siteTimeout =
        Math.max(
                5,
                Math.min(
                    300, plugin.getConfig().getInt("bounties.structures.site-timeout-seconds", 30)))
            * 1000L;
    minimumTps =
        Math.max(
            0, Math.min(20, plugin.getConfig().getDouble("bounties.structures.minimum-tps", 18)));
    if (buffer < 64 || buffer > 128 || budget < 1000 || budget > 50000) {
      throw new IllegalArgumentException(
          "Structure build-buffer must be 64–128 and scan-blocks-per-tick 1000–50000");
    }
    if (!Set.of("timed", "turn-in", "never").contains(cleanupMode)
        || minutes < 1
        || minutes > 1440) {
      throw new IllegalArgumentException(
          "Structure cleanup-mode must be timed, turn-in or never; cleanup delay must be 1–1440 minutes");
    }
  }

  void start() throws IOException {
    try {
      DurableFiles.directory(directory);
      try (var files = Files.list(directory)) {
        Set<String> checked = new HashSet<>();
        for (Path file : files.filter(p -> p.toString().endsWith(".yml")).toList()) {
          UUID world = null;
          try {
            var yaml = new YamlConfiguration();
            yaml.load(file.toFile());
            world = StructureRecord.uuid(yaml.getString("world"), "world");
            String name = file.getFileName().toString();
            UUID id = StructureRecord.uuid(name.substring(0, name.length() - 4), "filename");
            if (!file.equals(file(id)))
              throw new IllegalArgumentException("filename must match canonical hunt ID");
            var site =
                StructureRecord.read(
                    yaml,
                    state -> {
                      if (!checked.contains(state)) {
                        Bukkit.createBlockData(state);
                        checked.add(state);
                      }
                    });
            track(id, site);
            if (!site.previous().isEmpty()) replay.add(id);
          } catch (IOException
              | org.bukkit.configuration.InvalidConfigurationException
              | RuntimeException failure) {
            protection.quarantine(world);
            plugin
                .getLogger()
                .severe(
                    "Preserving unreadable structure record "
                        + file
                        + " ("
                        + failure.getMessage()
                        + "). Structure edits suspended in "
                        + (world == null ? "all worlds" : world));
          }
        }
      }
    } catch (IOException | java.io.UncheckedIOException failure) {
      protection.quarantine(null);
      plugin
          .getLogger()
          .severe(
              "Cannot enumerate "
                  + directory
                  + ": "
                  + failure.getMessage()
                  + ". Structure edits suspended.");
    }
    // Initialize the two immutable relative layouts while the plugin is enabling.
    Point origin = new Point(0, 0, 0);
    blueprints.put(Rank.A, blueprint(origin, Rank.A));
    blueprints.put(Rank.S, blueprint(origin, Rank.S));
    // Paper initializes its block-entity state registry on the first barrel. Use an unplaced
    // barrel here so the first bounty placement does not load that registry during a live tick.
    ((org.bukkit.block.Barrel) Material.BARREL.createBlockData().createBlockState()).getInventory();
    Bukkit.getScheduler().runTaskTimer(plugin, this::cleanup, 20, 20);
    loadPool();
    if (poolEnabled && backgroundEnabled)
      Bukkit.getScheduler().runTaskTimer(plugin, this::background, 1200, poolInterval * 1200L);
    Bukkit.getPluginManager().registerEvents(this, plugin);
    debug(
        "Startup: enabled="
            + plugin.getConfig().getBoolean("bounties.structures.enabled", true)
            + ", buffer="
            + buffer
            + ", generate-missing-chunks="
            + generateMissingChunks
            + ", scan budget="
            + budget
            + ", max-cut-fill="
            + maxCutFill
            + ", max-sites="
            + maxSites
            + ", tracked structures="
            + saved.size());
  }

  private void debug(String message) {
    String line = "[Structure Debug] " + message;
    if (debugConsole) plugin.getLogger().info(line);
    if (debugOperators)
      for (var player : Bukkit.getOnlinePlayers()) {
        if (player.isOp() && player.hasPermission(MarkAndMantle.ADMIN_PERMISSION))
          player.sendMessage(
              net.kyori.adventure.text.Component.text(
                  line, net.kyori.adventure.text.format.NamedTextColor.YELLOW));
      }
  }

  private static String context(Hunt hunt) {
    return hunt.rank()
        + "-rank "
        + hunt.contract().name()
        + " ["
        + hunt.id().toString().substring(0, 8)
        + "]";
  }

  boolean pending(Hunt hunt) {
    return preparing.contains(hunt.id());
  }

  boolean eligible(Rank rank) {
    return (rank == Rank.A || rank == Rank.S)
        && plugin.getConfig().getBoolean("bounties.structures.enabled", true);
  }

  void select(
      UUID owner,
      World world,
      Hunt hunt,
      int min,
      int max,
      int remoteMax,
      boolean remote,
      java.util.function.BooleanSupplier valid,
      java.util.function.Consumer<Point> result) {
    // A real acceptance always preempts an idle validation survey.
    for (Survey s : List.copyOf(surveys.values())) if (s.preview) s.stop();
    select(owner, world, hunt, min, max, remoteMax, remote, valid, result, false);
  }

  private void select(
      UUID owner,
      World world,
      Hunt hunt,
      int min,
      int max,
      int remoteMax,
      boolean remote,
      java.util.function.BooleanSupplier valid,
      java.util.function.Consumer<Point> result,
      boolean preview) {
    if (protection.uncertain(world.getUID())) {
      result.accept(null);
      return;
    }
    var random = java.util.concurrent.ThreadLocalRandom.current();
    int lower = remote ? max : min, upper = remote ? remoteMax : max;
    int preferred =
        Math.max(
            lower,
            Math.min(
                upper,
                plugin.getConfig().getInt("bounties.structures.preferred-max-distance", 800)));
    List<Point> cached = new ArrayList<>();
    if (poolEnabled && !preview) {
      for (PoolSite site : pool)
        if (site.world().equals(world.getUID()) && site.seed() == world.getSeed()) {
          double d =
              Math.hypot(
                  (double) site.point().x() - hunt.x(), (double) site.point().z() - hunt.z());
          if (d >= lower && d <= upper + searchExpansion) cached.add(site.point());
        }
    }
    List<Point> points =
        candidateSites(
            hunt.x(),
            hunt.z(),
            lower,
            preferred,
            upper,
            upper + searchExpansion,
            maxSites,
            cached,
            random);
    if (preview) points = points.subList(0, Math.min(12, points.size()));
    if (points.isEmpty()) {
      result.accept(null);
      return;
    }
    if (surveys.size() >= maxPending) {
      debug(context(hunt) + " FALLBACK: structure survey queue full");
      result.accept(null);
      return;
    }
    debug(
        context(hunt)
            + " structure-first search: "
            + points.size()
            + " candidates across near-first wilderness sectors; preferred distance <= "
            + preferred
            + ", absolute maximum "
            + (upper + searchExpansion));
    preparing.add(hunt.id());
    SearchArea area =
        new SearchArea(hunt.x(), hunt.z(), lower, preferred, upper, upper + searchExpansion);
    Survey survey =
        new Survey(owner, world, hunt, 0, points, area, Set.copyOf(cached), valid, result, preview);
    surveys.put(hunt.id(), survey);
    survey.runTaskTimer(plugin, 1, 1);
    startProgress(survey);
  }

  private Path poolFile() {
    return plugin.getDataFolder().toPath().resolve("validated-structure-sites.yml");
  }

  private void loadPool() {
    if (!poolEnabled || Files.notExists(poolFile())) return;
    var yaml = new YamlConfiguration();
    try {
      yaml.load(poolFile().toFile());
    } catch (IOException | org.bukkit.configuration.InvalidConfigurationException failure) {
      plugin
          .getLogger()
          .warning("Ignoring unreadable wilderness site cache: " + failure.getMessage());
      return;
    }
    var rows = yaml.getList("sites");
    if (rows == null) return;
    // The cache is only a hint. Recover the newest distinct valid sites, never skipping a survey.
    for (Object row : rows.reversed()) {
      if (pool.size() == POOL_LIMIT) break;
      if (!(row instanceof String line)) continue;
      String[] fields = line.split("\\|", 5);
      if (fields.length != 4) continue;
      try {
        var site =
            new PoolSite(
                StructureRecord.uuid(fields[0], "world"),
                Long.parseLong(fields[1]),
                new Point(Integer.parseInt(fields[2]), 0, Integer.parseInt(fields[3])));
        if (!pool.contains(site)) pool.addFirst(site);
      } catch (IllegalArgumentException ignored) {
        // A malformed hint cannot invalidate the remaining sites.
      }
    }
  }

  private void remember(World world, Point point) {
    if (!poolEnabled) return;
    PoolSite site =
        new PoolSite(world.getUID(), world.getSeed(), new Point(point.x(), 0, point.z()));
    pool.addLast(site);
    if (pool.size() > POOL_LIMIT) pool.removeFirst();
    var rows =
        pool.stream()
            .map(p -> p.world() + "|" + p.seed() + "|" + p.point().x() + "|" + p.point().z())
            .toList();
    Path path = poolFile();
    plugin
        .guildWrites()
        .submit(
            () -> {
              var yaml = new YamlConfiguration();
              yaml.set("sites", rows);
              GuildData.saveYaml(yaml, path);
            },
            () -> {},
            error ->
                plugin
                    .getLogger()
                    .warning("Could not save validated structure site: " + error.getMessage()));
  }

  private void background() {
    if (!eligible(Rank.S)
        || !surveys.isEmpty()
        || data.halls.isEmpty()
        || pool.size() >= POOL_LIMIT) return;
    List<GuildData.Hall> halls = new ArrayList<>(data.halls.values());
    java.util.Collections.shuffle(halls);
    for (var hall : halls) {
      World world = Bukkit.getWorld(hall.world());
      var profile = data.profiles.get(hall.profile());
      if (world == null
          || profile == null
          || profile.get(Rank.S) == null
          || profile.get(Rank.S).isEmpty()) continue;
      Hunt draft =
          new Hunt(
              UUID.randomUUID(),
              hall.id(),
              Rank.S,
              profile.get(Rank.S).getFirst(),
              hall.x(),
              hall.z(),
              100,
              -1,
              null,
              null,
              null,
              false,
              false);
      int min = plugin.getConfig().getInt("bounties.min-distance", 300),
          max = plugin.getConfig().getInt("bounties.max-distance", 1200);
      select(
          UUID.randomUUID(),
          world,
          draft,
          min,
          max,
          max,
          false,
          () -> data.halls.containsKey(hall.id()),
          p -> {
            if (p != null) remember(world, p);
          },
          true);
      return;
    }
  }

  void discard(UUID id) {
    StructureRecord site = saved.get(id);
    if (site == null) return;
    if (site.issued() || protection.uncertain(site.world())) return;
    // PENDING was written before placement. Cleanup retries even under the never policy.
    World world = Bukkit.getWorld(site.world());
    if (world != null && restorationSafe(id, site, world)) restoreSite(id, site, world);
  }

  Point spawn(Hunt hunt) {
    StructureRecord site = saved.get(hunt.id());
    return site == null ? null : site.spawn();
  }

  static boolean natural(Block block) {
    Material material = block.getType();
    if (material.isAir() || terrainGround(material) || NATURAL.contains(material.name()))
      return true;
    if (material == Material.SEA_PICKLE)
      return block.getBlockData() instanceof org.bukkit.block.data.Waterlogged pickle
          && pickle.isWaterlogged();
    if (org.bukkit.Tag.LEAVES.isTagged(material))
      return block.getBlockData() instanceof org.bukkit.block.data.type.Leaves leaves
          && !leaves.isPersistent();

    return trunk(material)
        || org.bukkit.Tag.FLOWERS.isTagged(material)
        || material.name().endsWith("_ORE")
        || material.name().endsWith("_SAPLING")
        || material.name().endsWith("_CORAL")
        || material.name().endsWith("_CORAL_BLOCK")
        || material.name().endsWith("_CORAL_FAN")
        || material.name().endsWith("_CORAL_WALL_FAN");
  }

  private static boolean clear(Material material) {
    return material.isAir()
        || material == Material.SHORT_GRASS
        || material == Material.FERN
        || material == Material.SNOW;
  }

  // Rotate through widely separated bearings even if the survey deadline cuts a band short.
  private static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));

  static List<Point> candidateSites(
      int x,
      int z,
      int lower,
      int preferred,
      int upper,
      int expanded,
      int maxSites,
      List<Point> cached,
      RandomGenerator random) {
    int[] edges = {lower, preferred, upper, expanded};
    int[] quotas = {maxSites * 45 / 100, maxSites * 35 / 100, 0};
    quotas[2] = maxSites - quotas[0] - quotas[1];
    // Give the nearest band with room any attempts assigned to a zero-width band.
    int firstBand = 0;
    while (firstBand < 2 && edges[firstBand] == edges[firstBand + 1]) firstBand++;
    for (int i = 0; i < quotas.length; i++) {
      if (i != firstBand && edges[i] == edges[i + 1]) {
        quotas[firstBand] += quotas[i];
        quotas[i] = 0;
      }
    }
    var chosen = new LinkedHashSet<Point>();
    for (int phase = 0; phase < quotas.length; phase++) {
      if (quotas[phase] == 0) continue;
      int from = edges[phase], to = edges[phase + 1], target = chosen.size() + quotas[phase];
      cached.stream()
          .filter(
              p -> {
                double d = Math.hypot((double) p.x() - x, (double) p.z() - z);
                return d >= from && d <= to && !chosen.contains(p);
              })
          .distinct()
          .sorted(
              java.util.Comparator.comparingDouble(
                  p -> Math.hypot((double) p.x() - x, (double) p.z() - z)))
          .limit(Math.min(3, quotas[phase]))
          .forEachOrdered(chosen::add);

      double start = random.nextDouble(2 * Math.PI);
      for (int i = 0; chosen.size() < target && i < quotas[phase] * 8; i++) {
        double angle = start + i * GOLDEN_ANGLE;
        double radius = from == to ? from : random.nextDouble(from, to);
        int dx = (int) Math.round(Math.cos(angle) * radius);
        int dz = (int) Math.round(Math.sin(angle) * radius);
        double distance = Math.hypot(dx, dz);
        if (distance >= from && distance <= to) chosen.add(new Point(x + dx, 0, z + dz));
      }
      if (from == to) {
        for (int[] axis : new int[][] {{1, 0}, {0, 1}, {-1, 0}, {0, -1}}) {
          if (chosen.size() == target) break;
          chosen.add(new Point(x + from * axis[0], 0, z + from * axis[1]));
        }
      }
    }
    return List.copyOf(chosen);
  }

  record SearchArea(int x, int z, int lower, int preferred, int upper, int expanded) {
    int band(Point p) {
      double distance = Math.hypot((double) p.x() - x, (double) p.z() - z);
      if (distance < lower || distance > expanded) return -1;
      if (distance <= preferred) return 0;
      return distance <= upper ? 1 : 2;
    }
  }

  @FunctionalInterface
  interface SurfaceHeight {
    int at(int x, int z);
  }

  private static final int UNKNOWN_GROUND = Integer.MIN_VALUE;

  // Sample the footprint and its apron inside the already ticketed survey window.
  static Point choosePad(
      Point seed, Rank rank, SearchArea area, int apron, int loadedReach, SurfaceHeight height) {
    int reach = rank == Rank.A ? 5 : 4;
    int edge = reach + apron;
    int shift = Math.min(8, loadedReach - edge);
    if (shift < 1) return seed;
    int[] samples = {-edge, -reach, 0, reach, edge};
    int[] offsets = {0, -shift, shift, -shift / 2, shift / 2};
    Point best = seed;
    int spread = padSpread(seed, samples, height);
    int band = area.band(seed);
    for (int dx : offsets)
      for (int dz : offsets) {
        if (spread == 0) return best;
        if (dx == 0 && dz == 0) continue;
        Point option = new Point(seed.x() + dx, 0, seed.z() + dz);
        if (area.band(option) != band) continue;
        int other = padSpread(option, samples, height);
        if (other < spread) {
          best = option;
          spread = other;
        }
      }
    return best;
  }

  private static int padSpread(Point p, int[] samples, SurfaceHeight height) {
    int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
    for (int dx : samples)
      for (int dz : samples) {
        int y = height.at(p.x() + dx, p.z() + dz);
        if (y == UNKNOWN_GROUND) return Integer.MAX_VALUE;
        low = Math.min(low, y);
        high = Math.max(high, y);
      }
    return high - low;
  }

  private static boolean centerHazard(Material type) {
    return type == Material.WATER
        || type == Material.LAVA
        || type == Material.BUBBLE_COLUMN
        || type == Material.ICE
        || type == Material.POWDER_SNOW;
  }

  private final class Survey extends BukkitRunnable {
    private final UUID owner;
    private final World world;
    private final Hunt hunt;
    private final int attempt;
    private final List<Point> candidates;
    private final java.util.function.BooleanSupplier valid;
    private final java.util.function.Consumer<Point> result;
    private final boolean preview;
    private CompletableFuture<java.util.Optional<Point>> recordedPlacement;
    private final SearchArea area;
    private final Set<Point> cachedSites;
    private int centerX, centerZ;
    private final int extent;
    private int chunkX;
    private int chunkZ;
    private CompletableFuture<Chunk> loading;
    private CompletableFuture<Chunk> centerProbe;
    private boolean centerChecked, boundsChecked, padChecked;
    private final Set<Long> readyChunks = new HashSet<>();
    private final List<Chunk> tickets = new ArrayList<>();
    private boolean invalidated;
    private int x;
    private int z;
    private int y;
    private int columnEnd;
    private boolean columnReady, scanComplete;
    private long wildlifeWait;
    private BoundingBox occupancyBounds;
    private boolean scanning;
    private boolean footprint = true;
    private Point surface;
    private StructureRecord plannedSite;
    private Path preparedFile;
    private boolean preparingFile;
    private boolean started;
    private long lastReport, startedAt, scannedBlocks;
    private long deadline = System.currentTimeMillis() + searchTimeout;
    private int requestedChunks, loadedChunks, unloadedRequests, missingRequests;

    private void updateProgress(String state) {
      SearchProgress display = progressBars.get(owner);
      if (display == null || !display.hunt().equals(hunt.id())) return;
      int width = extent * 2 + 1;
      double fraction =
          scanning
              ? Math.clamp(
                  ((long) (x - (centerX - extent)) * width + z - (centerZ - extent))
                      / (double) ((long) width * width),
                  0,
                  1)
              : 0;
      if (scanComplete) fraction = 0.99;
      // Account for completed candidate surveys and actual safety-buffer scanning.
      float value = (float) ((attempt + Math.min(fraction, 0.99)) / candidates.size());
      Component title =
          Component.text(
              "Structure search | Survey "
                  + (attempt + 1)
                  + "/"
                  + candidates.size()
                  + " | "
                  + state);
      if (!display.bar().name().equals(title)) display.bar().name(title);
      if (value > display.bar().progress()) display.bar().progress(value);
    }

    private void report(String message) {
      debug(siteMessage(message));
    }

    private String siteMessage(String message) {
      return context(hunt)
          + " site "
          + (attempt + 1)
          + "/"
          + candidates.size()
          + " ("
          + centerX
          + ","
          + centerZ
          + "): "
          + message;
    }

    private String counters() {
      return "chunks ready="
          + loadedChunks
          + "/"
          + requestedChunks
          + ", initially unloaded="
          + unloadedRequests
          + ", ungenerated="
          + missingRequests
          + ", blocks checked="
          + scannedBlocks
          + ", survey time="
          + (started ? System.currentTimeMillis() - startedAt : 0)
          + "ms";
    }

    private void holdChunk(Chunk chunk) {
      if (readyChunks.add(Chunk.getChunkKey(chunk.getX(), chunk.getZ()))
          && chunk.addPluginChunkTicket(plugin)) {
        tickets.add(chunk);
      }
    }

    Survey(
        UUID owner,
        World world,
        Hunt hunt,
        int attempt,
        List<Point> candidates,
        SearchArea area,
        Set<Point> cachedSites,
        java.util.function.BooleanSupplier valid,
        java.util.function.Consumer<Point> result,
        boolean preview) {
      this.owner = owner;
      this.world = world;
      this.hunt = hunt;
      this.attempt = attempt;
      this.candidates = candidates;
      this.valid = valid;
      this.result = result;
      this.preview = preview;
      this.area = area;
      this.cachedSites = cachedSites;
      extent = 5 + blendWidth + buffer;
      setCenter(candidates.get(attempt));
    }

    private void setCenter(Point point) {
      centerX = point.x();
      centerZ = point.z();
      int footprintReach = canopyCleanup && clearTrees ? 20 : 13;
      chunkX = (centerX - footprintReach) >> 4;
      chunkZ = (centerZ - footprintReach) >> 4;
      x = centerX - extent;
      z = centerZ - extent;
      y = world.getMinHeight();
    }

    @Override
    public void run() {
      try {
        step();
      } catch (SiteRejected failure) {
        retry(failure.getMessage());
      } catch (RuntimeException failure) {
        plugin
            .getLogger()
            .log(java.util.logging.Level.WARNING, "Bounty structure survey error", failure);
        if (surveys.get(hunt.id()) == this) retry("survey error: " + failure.getMessage());
      }
    }

    private void step() {
      if (Bukkit.getWorld(world.getUID()) != world || !valid.getAsBoolean()) {
        report("CANCELLED: world unavailable or contract no longer active");
        stop();
        result.accept(null);
        return;
      }
      if (invalidated) {
        retry("block changed during survey");
        return;
      }
      // Serialize surveys so their plugin chunk tickets cannot interfere.
      long now = System.currentTimeMillis();
      if (now >= deadline) {
        report("FALLBACK: overall search deadline reached");
        stop();
        result.accept(null);
        return;
      }
      if (surveys.isEmpty() || surveys.values().iterator().next() != this) {
        updateProgress("Queued");
        return;
      }
      if (started && now - startedAt >= siteTimeout) {
        retry("site timeout");
        return;
      }
      if (Bukkit.getTPS()[0] < minimumTps) {
        updateProgress("Paused: low TPS");
        return;
      }
      updateProgress(
          scanComplete
              ? "Final checks"
              : scanning
                  ? "Scanning terrain"
                  : footprint ? "Checking footprint" : "Loading safety buffer");
      if (!started) {
        started = true;
        startedAt = lastReport = now;
        report("starting footprint survey");
      } else if (now - lastReport >= 10000) {
        lastReport = now;
        report(
            (scanning
                    ? "scanning safety buffer"
                    : footprint ? "loading footprint" : "loading buffer chunks")
                + " ("
                + (now - startedAt) / 1000
                + "s; "
                + counters()
                + ")"
                + (loading == null ? "" : "; waiting for chunk " + chunkX + "," + chunkZ));
      }
      if (!boundsChecked) {
        if (!world
                .getWorldBorder()
                .isInside(new org.bukkit.Location(world, centerX - extent, 64, centerZ - extent))
            || !world
                .getWorldBorder()
                .isInside(new org.bukkit.Location(world, centerX + extent, 64, centerZ + extent))) {
          retry("safety buffer crosses world border");
          return;
        }
        if (guildOverlap()) {
          retry("guild infrastructure inside safety buffer");
          return;
        }
        String protectedRegion = protection.region(world, centerX, centerZ, extent);
        if (protectedRegion != null) {
          retry(protectedRegion);
          return;
        }
        recordedPlacement = protection.recordedPlacement(world, centerX, centerZ, extent);
        boundsChecked = true;
      }
      if (!centerChecked) {
        int px = centerX >> 4, pz = centerZ >> 4;
        if (centerProbe == null) {
          requestedChunks++;
          if (!world.isChunkLoaded(px, pz)) unloadedRequests++;
          if ((debugConsole || debugOperators) && !world.isChunkGenerated(px, pz))
            missingRequests++;
          centerProbe = world.getChunkAtAsync(px, pz, generateMissingChunks && !preview);
          return;
        }
        if (!centerProbe.isDone()) return;
        Chunk chunk = centerProbe.join();
        if (chunk == null) {
          retry("center chunk unavailable");
          return;
        }
        loadedChunks++;
        holdChunk(chunk);
        int top = world.getHighestBlockYAt(centerX, centerZ, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Material material = world.getBlockAt(centerX, top, centerZ).getType();
        if (centerHazard(material)) {
          // In open water, avoid loading a footprint. At a shoreline, let the pad selector try dry
          // land.
          boolean shore = false;
          for (int dx : new int[] {0, 15})
            for (int dz : new int[] {0, 15}) {
              int sx = (px << 4) + dx, sz = (pz << 4) + dz;
              int y = world.getHighestBlockYAt(sx, sz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
              if (terrainGround(world.getBlockAt(sx, y, sz).getType())) shore = true;
            }
          if (!shore || cachedSites.contains(candidates.get(attempt))) {
            retry(
                "early water/ice/hazard probe: "
                    + material
                    + " at "
                    + centerX
                    + ","
                    + top
                    + ","
                    + centerZ);
            return;
          }
        }
        centerChecked = true;
      }
      // Only the history for the final pad can veto placement. Avoid scanning a known protected
      // buffer.
      if (!footprint && rejectRecordedPlacement()) return;
      if (!scanning) {
        int reach = footprint ? (canopyCleanup && clearTrees ? 20 : 13) : extent;
        int lastChunkX = (centerX + reach) >> 4;
        int lastChunkZ = (centerZ + reach) >> 4;
        int completed = 0;
        while (chunkX <= lastChunkX) {
          if (chunkZ > lastChunkZ) {
            chunkZ = (centerZ - reach) >> 4;
            chunkX++;
            continue;
          }
          if (readyChunks.contains(Chunk.getChunkKey(chunkX, chunkZ))) {
            chunkZ++;
            continue;
          }
          if (loading == null) {
            requestedChunks++;
            boolean loaded = world.isChunkLoaded(chunkX, chunkZ);
            if (!loaded) unloadedRequests++;
            if ((debugConsole || debugOperators) && !world.isChunkGenerated(chunkX, chunkZ))
              missingRequests++;
            loading = world.getChunkAtAsync(chunkX, chunkZ, generateMissingChunks && !preview);
            if (!loaded) return; // Start at most one cold request per tick.
          }
          if (!loading.isDone()) return;
          if (loading.isCompletedExceptionally()) {
            retry(
                "chunk load failed at "
                    + chunkX
                    + ","
                    + chunkZ
                    + ": "
                    + loading.handle((result, failure) -> String.valueOf(failure)).join());
            return;
          }
          Chunk chunk = loading.join();
          if (chunk == null) {
            retry(
                "missing terrain at chunk "
                    + chunkX
                    + ","
                    + chunkZ
                    + " (generation="
                    + generateMissingChunks
                    + ")");
            return;
          }
          loadedChunks++;
          holdChunk(chunk);
          loading = null;
          chunkZ++;
          if (++completed == 8) return;
        }
        if (footprint) {
          if (!padChecked) {
            padChecked = true;
            Point seed = candidates.get(attempt);
            if (!cachedSites.contains(seed)) {
              Point pad =
                  choosePad(
                      seed,
                      hunt.rank(),
                      area,
                      blendWidth,
                      reach,
                      (sx, sz) -> {
                        int y =
                            world.getHighestBlockYAt(sx, sz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                        return terrainGround(world.getBlockAt(sx, y, sz).getType())
                            ? y
                            : UNKNOWN_GROUND;
                      });
              if (!pad.equals(seed)) {
                report("moving footprint to flatter sampled ground at " + pad.x() + "," + pad.z());
                setCenter(pad);
                boundsChecked = false;
                return; // Recheck claims and acquire any additional footprint chunks at the new
                // centre.
              }
            }
          }
          Grade grade = grade(world, centerX, centerZ, hunt.rank(), false);
          surface = grade.center();
          occupancyBounds = grade.footprint();
          report(
              "footprint accepted at Y="
                  + surface.y()
                  + "; cuts="
                  + grade.cuts()
                  + ", fills="
                  + grade.fills()
                  + "; loading "
                  + buffer
                  + "-block safety buffer");
          footprint = false;
          chunkX = (centerX - extent) >> 4;
          chunkZ = (centerZ - extent) >> 4;
          return;
        }
        scanning = true;
        report(
            "buffer chunks ready; scanning local surface band (-"
                + scanBelow
                + "/+"
                + scanAbove
                + " blocks; "
                + counters()
                + ")");
      }
      if (scanComplete) {
        finishPlacement();
        return;
      }
      int allowance = scanBudget();
      for (int scanned = 0; scanned < allowance; scanned++) {
        // All Y levels in this column share a ticket. Recheck on each new column and tick.
        if ((scanned == 0 || !columnReady) && !world.isChunkLoaded(x >> 4, z >> 4)) {
          retry("buffer chunk unloaded at " + x + "," + z);
          return;
        }
        if (!columnReady) {
          int top = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
          int ground = top;
          // Follow the ground beneath tall tree canopies rather than anchoring the lower scan edge
          // to the trunk top.
          Block highest = world.getBlockAt(x, top, z);
          Material topType = highest.getType();
          if (trunk(topType) || mushroom(topType) || vegetation(highest)) {
            while (ground > Math.max(world.getMinHeight(), top - 40)) {
              Block block = world.getBlockAt(x, ground, z);
              Material type = block.getType();
              if (!trunk(type) && !mushroom(type) && !vegetation(block)) break;
              ground--;
            }
          }
          y = Math.max(world.getMinHeight(), ground - scanBelow);
          columnEnd = Math.min(world.getMaxHeight() - 1, top + scanAbove);
          columnReady = true;
        }
        scannedBlocks++;
        Block scannedBlock = world.getBlockAt(x, y, z);
        if (!natural(scannedBlock)) {
          retry(
              "non-natural block at "
                  + x
                  + ","
                  + y
                  + ","
                  + z
                  + " ("
                  + scannedBlock.getType()
                  + ")");
          return;
        }
        y++;
        if (y > columnEnd) {
          columnReady = false;
          z++;
          if (z > centerZ + extent) {
            z = centerZ - extent;
            x++;
            if (x > centerX + extent) {
              scanComplete = true;
              return;
            }
          }
        }
      }
    }

    private boolean guildOverlap() {
      var box =
          new BoundingBox(
              centerX - extent,
              world.getMinHeight(),
              centerZ - extent,
              centerX + extent + 1,
              world.getMaxHeight(),
              centerZ + extent + 1);
      return intersects(world, box)
          || data.halls.values().stream()
              .anyMatch(
                  h ->
                      h.world().equals(world.getUID())
                          && Math.hypot(h.x() - centerX, h.z() - centerZ) <= extent + 50);
    }

    private boolean rejectRecordedPlacement() {
      var placement = recordedPlacement.getNow(java.util.Optional.empty());
      if (placement.isEmpty()) return false;
      Point p = placement.get();
      retry(
          "previous block placement at candidate site (CoreProtect at "
              + p.x()
              + ","
              + p.y()
              + ","
              + p.z()
              + ")");
      return true;
    }

    private void finishPlacement() {
      if (preparingFile) return;
      var occupants = world.getNearbyEntities(occupancyBounds);
      if (!occupants.isEmpty()) {
        if (!occupants.stream().allMatch(BountyStructures::wildlife)) {
          retry("footprint occupied");
          return;
        }
        long now = System.currentTimeMillis();
        if (wildlifeWait == 0) {
          wildlifeWait = now;
          report("waiting for wildlife to leave footprint (up to 10s)");
        }
        if (now - wildlifeWait >= 10000) retry("wildlife remained in footprint");
        return;
      }
      if (rejectRecordedPlacement()) return;
      if (guildOverlap()) {
        retry("guild infrastructure inside safety buffer");
        return;
      }
      String region = protection.region(world, centerX, centerZ, extent);
      if (region != null) {
        retry(region);
        return;
      }
      Grade checked = grade(world, centerX, centerZ, hunt.rank(), !preview);
      if (!surface.equals(checked.center())) {
        retry("site changed before placement");
        return;
      }
      // Natural leaf-distance/decay updates can occur while the buffer chunks load.
      // A fresh grading pass is authoritative, while player placements invalidate the survey.
      var edits = checked.edits();
      var before = checked.before();
      if (!unchanged(world, before)) {
        retry("site changed during final grading");
        return;
      }
      if (!world.getNearbyEntities(checked.footprint()).isEmpty()) {
        retry("final footprint occupied");
        return;
      }
      if (preview) {
        report("VALIDATED idle site; no blocks changed");
        stop();
        result.accept(surface);
        return;
      }
      if (preparedFile == null) {
        plannedSite = placementRecord(world, surface, edits, before);
        prepareRecord(plannedSite);
        return;
      }
      var generated = plannedSite.generated();
      boolean samePlan =
          edits.size() == generated.size()
              && edits.entrySet().stream()
                  .allMatch(e -> e.getValue().getAsString().equals(generated.get(e.getKey())));
      if (!samePlan || !before.equals(plannedSite.before())) {
        retry("site changed during journal preparation");
        return;
      }
      boolean placed = place(world, hunt, surface, edits, plannedSite, preparedFile, extent);
      if (placed)
        report(
            "PLACED at "
                + surface.x()
                + ","
                + surface.y()
                + ","
                + surface.z()
                + " ("
                + edits.size()
                + " blocks; "
                + counters()
                + ")");
      else report("FALLBACK: placement or restoration-record write failed; see console warning");
      Point selected = placed ? surface : null;
      stop();
      try {
        result.accept(selected);
      } finally {
        Hunt issued = data.hunts.get(owner);
        if (placed && issued != null && issued.id().equals(hunt.id())) markIssued(hunt.id());
      }
    }

    private void prepareRecord(StructureRecord site) {
      preparingFile = true;
      Path destination = file(hunt.id());
      var prepared = new java.util.concurrent.atomic.AtomicReference<Path>();
      plugin
          .guildWrites()
          .submit(
              () ->
                  prepared.set(
                      DurableFiles.prepare(destination, temp -> site.yaml().save(temp.toFile()))),
              () -> {
                preparingFile = false;
                preparedFile = prepared.get();
                if (surveys.get(hunt.id()) != this) discardPreparedFile();
              },
              failure -> {
                preparingFile = false;
                if (surveys.get(hunt.id()) != this) return;
                plugin
                    .getLogger()
                    .warning("Could not prepare bounty structure journal: " + failure.getMessage());
                stop();
                result.accept(null);
              });
    }

    private void discardPreparedFile() {
      if (preparedFile == null) return;
      try {
        Files.deleteIfExists(preparedFile);
      } catch (IOException failure) {
        plugin.getLogger().warning("Could not remove prepared structure journal " + preparedFile);
      }
      preparedFile = null;
    }

    private void retry(String reason) {
      String rejection = siteMessage("REJECTED: " + reason + " (" + counters() + ")");
      plugin.logSurveyRejection(rejection);
      debug(rejection);
      boolean exhausted = attempt + 1 >= candidates.size();
      boolean more = !exhausted && System.currentTimeMillis() < deadline;
      stop(more);
      if (more) {
        Survey next =
            new Survey(
                owner,
                world,
                hunt,
                attempt + 1,
                candidates,
                area,
                cachedSites,
                valid,
                result,
                preview);
        next.deadline = deadline;
        preparing.add(hunt.id());
        surveys.put(hunt.id(), next);
        next.runTaskTimer(plugin, 1, 1);
        next.updateProgress("Queued");
      } else {
        String reasonForFallback =
            exhausted
                ? "all " + candidates.size() + " sites rejected"
                : "overall search deadline reached after "
                    + (attempt + 1)
                    + "/"
                    + candidates.size()
                    + " sites";
        debug(context(hunt) + " FALLBACK: " + reasonForFallback + "; ordinary spawning enabled");
        result.accept(null);
      }
    }

    private void stop() {
      stop(false);
    }

    private void stop(boolean keepProgress) {
      discardPreparedFile();
      SearchProgress progress = progressBars.get(owner);
      if (!keepProgress && progress != null && progress.hunt().equals(hunt.id()))
        hideProgress(owner);
      preparing.remove(hunt.id());
      surveys.remove(hunt.id());
      tickets.forEach(chunk -> chunk.removePluginChunkTicket(plugin));
      cancel();
    }
  }

  private int scanBudget() {
    int tick = plugin.getServer().getCurrentTick();
    if (tick != budgetTick) {
      budgetTick = tick;
      remainingBudget = budget;
    }
    int available = remainingBudget;
    remainingBudget = 0;
    return available;
  }

  void shutdown() {
    for (Survey survey : List.copyOf(surveys.values())) survey.stop();
    for (UUID owner : List.copyOf(progressBars.keySet())) hideProgress(owner);
  }

  boolean isGeneratedBlock(Block block) {
    UUID world = block.getWorld().getUID();
    if (protection.uncertain(world)) return true;
    Point point = new Point(block.getX(), block.getY(), block.getZ());
    for (UUID id : index.at(world, point.x(), point.z())) {
      if (saved.get(id).before().containsKey(point)) return true;
    }
    return false;
  }

  boolean intersects(World world, BoundingBox box) {
    return protection.uncertain(world.getUID()) || index.intersects(world.getUID(), box);
  }

  private final Map<org.bukkit.event.Cancellable, Map<UUID, Set<Point>>> provisional =
      new java.util.IdentityHashMap<>();

  private static List<Block> placedBlocks(org.bukkit.event.block.BlockPlaceEvent event) {
    return event instanceof org.bukkit.event.block.BlockMultiPlaceEvent multi
        ? multi.getReplacedBlockStates().stream().map(BlockState::getBlock).toList()
        : List.of(event.getBlock());
  }

  @org.bukkit.event.EventHandler(
      priority = org.bukkit.event.EventPriority.HIGHEST,
      ignoreCancelled = true)
  public void preservePlacement(org.bukkit.event.block.BlockPlaceEvent event) {
    reserve(event, placedBlocks(event));
  }

  @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
  public void build(org.bukkit.event.block.BlockPlaceEvent event) {
    finishEdit(event, !event.isCancelled() && event.canBuild(), placedBlocks(event));
  }

  @org.bukkit.event.EventHandler(
      priority = org.bukkit.event.EventPriority.HIGHEST,
      ignoreCancelled = true)
  public void preserveBreak(org.bukkit.event.block.BlockBreakEvent event) {
    reserve(event, List.of(event.getBlock()));
  }

  @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
  public void broken(org.bukkit.event.block.BlockBreakEvent event) {
    finishEdit(event, !event.isCancelled(), List.of(event.getBlock()));
  }

  @org.bukkit.event.EventHandler(
      priority = org.bukkit.event.EventPriority.HIGHEST,
      ignoreCancelled = true)
  public void preserveBucketEmpty(org.bukkit.event.player.PlayerBucketEmptyEvent event) {
    reserve(event, List.of(event.getBlock()));
  }

  @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
  public void emptied(org.bukkit.event.player.PlayerBucketEmptyEvent event) {
    finishEdit(event, !event.isCancelled(), List.of(event.getBlock()));
  }

  @org.bukkit.event.EventHandler(
      priority = org.bukkit.event.EventPriority.HIGHEST,
      ignoreCancelled = true)
  public void preserveBucketFill(org.bukkit.event.player.PlayerBucketFillEvent event) {
    reserve(event, List.of(event.getBlock()));
  }

  @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
  public void filled(org.bukkit.event.player.PlayerBucketFillEvent event) {
    finishEdit(event, !event.isCancelled(), List.of(event.getBlock()));
  }

  private void reserve(org.bukkit.event.Cancellable event, List<Block> blocks) {
    if (saved.isEmpty()) return;
    Map<UUID, Set<Point>> touched = new HashMap<>();
    for (Block block : blocks) {
      Point p = point(block);
      for (UUID id : index.at(block.getWorld().getUID(), p.x(), p.z())) {
        StructureRecord site = saved.get(id);
        if (!site.playerEdits().isEmpty()) continue;
        if (site.before().containsKey(p)
            || Math.abs(p.x() - site.spawn().x()) <= 12
                && Math.abs(p.z() - site.spawn().z()) <= 12
                && Math.abs(p.y() - site.spawn().y()) <= 12)
          touched.computeIfAbsent(id, k -> new HashSet<>()).add(p);
      }
    }
    if (touched.isEmpty()) return;
    provisional.put(event, touched);
    try {
      for (UUID id : touched.keySet()) write(id, saved.get(id));
    } catch (IOException failure) {
      event.setCancelled(true);
      plugin
          .getLogger()
          .warning(
              "Player edit blocked because its preservation record could not be saved: "
                  + failure.getMessage());
    }
  }

  private void finishEdit(
      org.bukkit.event.Cancellable event, boolean accepted, List<Block> blocks) {
    if (accepted) blocks.forEach(this::invalidate);
    var touched = provisional.remove(event);
    if (touched == null) return;
    touched.forEach(
        (id, points) -> {
          StructureRecord site = saved.get(id);
          var edits = new HashSet<>(site.playerEdits());
          edits.addAll(points);
          if (accepted) saved.put(id, site.edited(edits)); // The reservation is already on disk.
          else
            try {
              write(id, site);
            } catch (IOException failure) {
              saved.put(id, site.edited(edits));
              plugin
                  .getLogger()
                  .warning(
                      "Retaining ambiguous edit marker for " + id + ": " + failure.getMessage());
            }
        });
  }

  @org.bukkit.event.EventHandler(
      priority = org.bukkit.event.EventPriority.MONITOR,
      ignoreCancelled = true)
  public void entityChange(org.bukkit.event.entity.EntityChangeBlockEvent event) {
    invalidate(event.getBlock());
  }

  @org.bukkit.event.EventHandler(
      priority = org.bukkit.event.EventPriority.MONITOR,
      ignoreCancelled = true)
  public void pistonExtend(org.bukkit.event.block.BlockPistonExtendEvent event) {
    invalidate(event.getBlock());
    event.getBlocks().forEach(block -> invalidate(block.getRelative(event.getDirection())));
  }

  @org.bukkit.event.EventHandler(
      priority = org.bukkit.event.EventPriority.MONITOR,
      ignoreCancelled = true)
  public void pistonRetract(org.bukkit.event.block.BlockPistonRetractEvent event) {
    invalidate(event.getBlock());
    event.getBlocks().forEach(this::invalidate);
  }

  private void invalidate(Block block) {
    for (Survey survey : surveys.values()) {
      if (survey.started
          && survey.world.equals(block.getWorld())
          && Math.abs(block.getX() - survey.centerX) <= survey.extent
          && Math.abs(block.getZ() - survey.centerZ) <= survey.extent) {
        survey.invalidated = true;
      }
    }
  }

  private static final class SiteRejected extends RuntimeException {
    SiteRejected(String reason) {
      // Expected while trying alternative elevations. Only the rejection reason is reported.
      super(reason, null, false, false);
    }
  }

  private static String at(Block block) {
    return block.getType() + " at " + block.getX() + "," + block.getY() + "," + block.getZ();
  }

  private record Grade(
      Point center,
      Map<Point, BlockData> edits,
      Map<Point, String> before,
      int cuts,
      int fills,
      BoundingBox footprint) {}

  private static boolean wildlife(org.bukkit.entity.Entity entity) {
    return entity instanceof org.bukkit.entity.Animals animal
        && animal.customName() == null
        && !animal.isLeashed()
        && !animal.isInsideVehicle()
        && animal.getPassengers().isEmpty()
        && (!(animal instanceof org.bukkit.entity.Tameable tameable) || !tameable.isTamed());
  }

  private static final Set<String> VEGETATION =
      Set.of(
          "PALE_HANGING_MOSS",
          "HANGING_MOSS",
          "BUSH",
          "FIREFLY_BUSH",
          "LEAF_LITTER",
          "PALE_MOSS_CARPET",
          "COCOA",
          "MELON",
          "PUMPKIN",
          "SWEET_BERRY_BUSH",
          "CACTUS_FLOWER",
          "CACTUS",
          "AZALEA",
          "FLOWERING_AZALEA",
          "CAVE_VINES",
          "CAVE_VINES_PLANT",
          "HANGING_ROOTS",
          "SPORE_BLOSSOM",
          "BIG_DRIPLEAF",
          "BIG_DRIPLEAF_STEM",
          "SMALL_DRIPLEAF",
          "WILDFLOWERS",
          "PINK_PETALS",
          "SHORT_DRY_GRASS",
          "TALL_DRY_GRASS",
          "BROWN_MUSHROOM",
          "RED_MUSHROOM");

  private static boolean vegetation(Block block) {
    Material type = block.getType();
    if (terrainGround(type)) return false;
    return clear(type)
        || type == Material.TALL_GRASS
        || type == Material.LARGE_FERN
        || type == Material.DEAD_BUSH
        || type == Material.MOSS_CARPET
        || type == Material.VINE
        || type == Material.BAMBOO
        || type == Material.BAMBOO_SAPLING
        || VEGETATION.contains(type.name())
        || org.bukkit.Tag.FLOWERS.isTagged(type)
        || (block.getBlockData() instanceof org.bukkit.block.data.type.Leaves leaves
            && !leaves.isPersistent());
  }

  private static boolean terrainGround(Material type) {
    // A clay layer can cross horizontal or underground biome boundaries.
    return GROUND.contains(type) || BADLANDS_STRATA.contains(type);
  }

  private static boolean ground(Block block) {
    Material type = block.getType();
    return terrainGround(type)
        || type.name().endsWith("_ORE")
        || type == Material.CALCITE
        || type == Material.MUD
        || type == Material.MOSS_BLOCK
        || type == Material.PALE_MOSS_BLOCK;
  }

  private static boolean cuttable(Block block) {
    Material type = block.getType();
    return terrainGround(type)
        || vegetation(block)
        || Set.of(Material.PALE_MOSS_BLOCK, Material.MOSS_BLOCK, Material.MUD, Material.CALCITE)
            .contains(type);
  }

  private static boolean trunk(Material type) {
    String name = type.name();
    return name.endsWith("_LOG") && !name.startsWith("STRIPPED_");
  }

  private static boolean mushroom(Material type) {
    return type == Material.MUSHROOM_STEM
        || type == Material.RED_MUSHROOM_BLOCK
        || type == Material.BROWN_MUSHROOM_BLOCK;
  }

  private static Point point(Block block) {
    return new Point(block.getX(), block.getY(), block.getZ());
  }

  private void planTree(World world, Block start, int cx, int cz, Set<Point> clearing) {
    if (clearing.contains(point(start))) return;
    boolean fungus = mushroom(start.getType());
    Material kind = start.getType();
    var queue = new java.util.ArrayDeque<Point>();
    Set<Point> visited = new HashSet<>();
    Set<Point> component = new HashSet<>();
    boolean canopy = false, rooted = false, stem = false;
    queue.add(point(start));
    while (!queue.isEmpty()) {
      Point p = queue.removeFirst();
      if (!visited.add(p)) continue;
      if (p.y() < world.getMinHeight() || p.y() >= world.getMaxHeight()) continue;
      if (!world.isChunkLoaded(p.x() >> 4, p.z() >> 4))
        throw new SiteRejected("tree extends into unloaded terrain");
      Block b = HallBuilder.block(world, p);
      if (!(fungus ? mushroom(b.getType()) : b.getType() == kind)) continue;
      if (Math.abs(p.x() - cx) > 12
          || Math.abs(p.z() - cz) > 12
          || Math.abs(p.y() - start.getY()) > 40
          || component.size() >= 512)
        throw new SiteRejected("tree or mushroom exceeds bounded clearing area at " + at(b));
      component.add(p);
      if (ground(b.getRelative(org.bukkit.block.BlockFace.DOWN))) rooted = true;
      if (fungus) {
        stem |= b.getType() == Material.MUSHROOM_STEM;
        canopy |= b.getType() != Material.MUSHROOM_STEM;
      }
      for (int dx = -1; dx <= 1; dx++)
        for (int dy = -1; dy <= 1; dy++)
          for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dy == 0 && dz == 0) continue;
            int xx = p.x() + dx, yy = p.y() + dy, zz = p.z() + dz;
            if (yy < world.getMinHeight()
                || yy >= world.getMaxHeight()
                || !world.isChunkLoaded(xx >> 4, zz >> 4)) continue;
            Block neighbor = world.getBlockAt(xx, yy, zz);
            if (neighbor.getType() == Material.BEE_NEST || neighbor.getType() == Material.BEEHIVE)
              throw new SiteRejected("tree supports a protected bee nest or hive: " + at(neighbor));
            if (!fungus && neighbor.getType() == Material.COCOA) clearing.add(point(neighbor));
            if (!fungus
                && neighbor.getBlockData() instanceof org.bukkit.block.data.type.Leaves leaves
                && !leaves.isPersistent()) canopy = true;
            if (fungus ? mushroom(neighbor.getType()) : neighbor.getType() == kind)
              queue.add(new Point(xx, yy, zz));
          }
    }
    if (!rooted || !canopy || fungus && !stem)
      throw new SiteRejected(
          "ambiguous tree/mushroom (no natural root and canopy evidence): " + at(start));
    clearing.addAll(component);
  }

  private boolean removable(World world, Block block, int cx, int cz, Set<Point> clearing) {
    if (vegetation(block) || clearing.contains(point(block))) return true;
    if (clearTrees && (trunk(block.getType()) || mushroom(block.getType()))) {
      planTree(world, block, cx, cz, clearing);
      return true;
    }
    return false;
  }

  private static Point adjacent(Point p, org.bukkit.block.BlockFace face) {
    return new Point(p.x() + face.getModX(), p.y() + face.getModY(), p.z() + face.getModZ());
  }

  private static boolean canopyBounds(World world, Point p, int cx, int cz) {
    return Math.abs(p.x() - cx) <= 19
        && Math.abs(p.z() - cz) <= 19
        && p.y() >= world.getMinHeight()
        && p.y() < world.getMaxHeight()
        && world.isChunkLoaded(p.x() >> 4, p.z() >> 4);
  }

  private record LeafStep(Point point, int distance) {}

  // Follow leaf paths rather than clearing a rectangular volume above a structure.
  private Set<Point> leafReach(
      World world, Set<Point> sources, int cx, int cz, int distance, boolean includePersistent) {
    Set<Point> leaves = new HashSet<>();
    var queue = new java.util.ArrayDeque<LeafStep>();
    for (Point p : sources) queue.add(new LeafStep(p, 0));
    while (!queue.isEmpty()) {
      LeafStep step = queue.removeFirst();
      if (step.distance() >= distance) continue;
      for (var face : FACES) {
        Point next = adjacent(step.point(), face);
        if (!canopyBounds(world, next, cx, cz) || leaves.contains(next)) continue;
        if (HallBuilder.block(world, next).getBlockData()
                instanceof org.bukkit.block.data.type.Leaves data
            && (includePersistent || !data.isPersistent())) {
          if (leaves.size() >= 8192)
            throw new SiteRejected("canopy exceeds bounded cleanup budget");
          leaves.add(next);
          queue.add(new LeafStep(next, step.distance() + 1));
        }
      }
    }
    return leaves;
  }

  private Set<Point> orphanBranch(
      World world, Point start, int cx, int cz, Set<Point> cleared, Set<Material> kinds) {
    Set<Point> branch = new HashSet<>();
    var queue = new java.util.ArrayDeque<Point>();
    queue.add(start);
    while (!queue.isEmpty()) {
      Point p = queue.removeFirst();
      if (cleared.contains(p) || !branch.add(p)) continue;
      if (!canopyBounds(world, p, cx, cz) || branch.size() > 512) return Set.of();
      Block b = HallBuilder.block(world, p);
      if (!kinds.contains(b.getType())) return Set.of();
      if (ground(b.getRelative(org.bukkit.block.BlockFace.DOWN))
          && !cleared.contains(adjacent(p, org.bukkit.block.BlockFace.DOWN))) return Set.of();
      for (int dx = -1; dx <= 1; dx++)
        for (int dy = -1; dy <= 1; dy++)
          for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dy == 0 && dz == 0) continue;
            Point n = new Point(p.x() + dx, p.y() + dy, p.z() + dz);
            if (!canopyBounds(world, n, cx, cz)) return Set.of();
            if (cleared.contains(n)) continue;
            Block neighbor = HallBuilder.block(world, n);
            if (neighbor.getType() == Material.BEE_NEST || neighbor.getType() == Material.BEEHIVE)
              return Set.of();
            if (neighbor.getBlockData() instanceof org.bukkit.block.data.type.Leaves l
                && l.isPersistent()) return Set.of();
            if (org.bukkit.Tag.LOGS.isTagged(neighbor.getType())) {
              if (!kinds.contains(neighbor.getType())) return Set.of();
              if (!branch.contains(n)) queue.add(n);
            }
          }
    }
    return branch;
  }

  private void planOrphanCanopy(
      World world, int cx, int cz, Set<Point> clearing, Map<Point, BlockData> edits) {
    if (!canopyCleanup || !clearTrees) return;
    Set<Point> logs = new HashSet<>();
    Set<Material> kinds = new HashSet<>();
    for (Point p : clearing)
      if (trunk(HallBuilder.block(world, p).getType())) {
        logs.add(p);
        kinds.add(HallBuilder.block(world, p).getType());
      }
    if (logs.isEmpty()) return;
    Set<Point> associated = leafReach(world, logs, cx, cz, 6, false);
    Set<Point> branches = new HashSet<>();
    Set<Point> examined = new HashSet<>();
    for (Point leaf : associated)
      for (var face : FACES) {
        Point n = adjacent(leaf, face);
        if (canopyBounds(world, n, cx, cz)
            && !clearing.contains(n)
            && examined.add(n)
            && kinds.contains(HallBuilder.block(world, n).getType())) {
          Set<Point> branch = orphanBranch(world, n, cx, cz, clearing, kinds);
          branches.addAll(branch);
          examined.addAll(branch);
        }
      }
    clearing.addAll(branches);
    logs.addAll(branches);
    associated = leafReach(world, logs, cx, cz, 6, false);
    Set<Point> network = leafReach(world, associated, cx, cz, 6, true);
    network.addAll(associated);
    Set<Point> supported = new HashSet<>();
    var queue = new java.util.ArrayDeque<LeafStep>();
    for (Point p : network) {
      if (clearing.contains(p) || edits.containsKey(p) && edits.get(p).getMaterial().isAir())
        continue;
      boolean support =
          HallBuilder.block(world, p).getBlockData() instanceof org.bukkit.block.data.type.Leaves l
              && l.isPersistent();
      for (var face : FACES) {
        Point n = adjacent(p, face);
        if (!canopyBounds(world, n, cx, cz)) {
          support = true;
          break;
        }
        if (!clearing.contains(n)
            && org.bukkit.Tag.LOGS.isTagged(HallBuilder.block(world, n).getType())) {
          support = true;
          break;
        }
        if (!clearing.contains(n)
            && Set.of(Material.BEE_NEST, Material.BEEHIVE)
                .contains(HallBuilder.block(world, n).getType())) {
          support = true;
          break;
        }
      }
      if (support && supported.add(p)) queue.add(new LeafStep(p, 1));
    }
    while (!queue.isEmpty()) {
      LeafStep step = queue.removeFirst();
      if (step.distance() >= 6) continue;
      for (var face : FACES) {
        Point n = adjacent(step.point(), face);
        if (network.contains(n)
            && !clearing.contains(n)
            && !(edits.containsKey(n) && edits.get(n).getMaterial().isAir())
            && supported.add(n)) queue.add(new LeafStep(n, step.distance() + 1));
      }
    }
    for (Point p : associated) if (!supported.contains(p)) clearing.add(p);
    // Remove snow and dangling attachments only when their original support is being removed.
    var attached = new java.util.ArrayDeque<Point>(clearing);
    while (!attached.isEmpty()) {
      Point removed = attached.removeFirst();
      for (var face : FACES) {
        Point n = adjacent(removed, face);
        if (!canopyBounds(world, n, cx, cz) || clearing.contains(n)) continue;
        Block block = HallBuilder.block(world, n);
        Material type = block.getType();
        boolean orphan = false;
        if (type == Material.SNOW || type == Material.SNOW_BLOCK)
          orphan = clearing.contains(adjacent(n, org.bukkit.block.BlockFace.DOWN));
        else if (type == Material.VINE
            && block.getBlockData() instanceof org.bukkit.block.data.MultipleFacing vine) {
          Point above = adjacent(n, org.bukkit.block.BlockFace.UP);
          boolean other =
              canopyBounds(world, above, cx, cz)
                  && !clearing.contains(above)
                  && HallBuilder.block(world, above).getType() == Material.VINE;
          for (var side : vine.getFaces()) {
            Point support = adjacent(n, side);
            if (canopyBounds(world, support, cx, cz)
                && !clearing.contains(support)
                && HallBuilder.block(world, support).getType().isSolid()) other = true;
          }
          orphan = !other;
        } else if (Set.of(
                "PALE_HANGING_MOSS",
                "HANGING_MOSS",
                "CAVE_VINES",
                "CAVE_VINES_PLANT",
                "HANGING_ROOTS")
            .contains(type.name()))
          orphan = clearing.contains(adjacent(n, org.bukkit.block.BlockFace.UP));
        if (orphan) {
          if (clearing.size() >= 8192)
            throw new SiteRejected("canopy attachments exceed bounded cleanup budget");
          clearing.add(n);
          attached.add(n);
        }
      }
    }
  }

  private static Material fillMaterial(Material top) {
    if (top == Material.TERRACOTTA || BADLANDS_STRATA.contains(top)) return top;
    return switch (top) {
      case SAND -> Material.SANDSTONE;
      case RED_SAND -> Material.RED_SANDSTONE;
      case STONE, DEEPSLATE, ANDESITE, DIORITE, GRANITE, TUFF, MUD, CALCITE -> top;
      default -> Material.DIRT;
    };
  }

  private static boolean naturalCap(Material top) {
    return Set.of(
            Material.GRASS_BLOCK,
            Material.MYCELIUM,
            Material.PODZOL,
            Material.COARSE_DIRT,
            Material.SAND,
            Material.RED_SAND,
            Material.SNOW_BLOCK,
            Material.DIRT,
            Material.STONE,
            Material.ANDESITE,
            Material.DIORITE,
            Material.GRANITE,
            Material.DEEPSLATE,
            Material.TUFF,
            Material.MOSS_BLOCK,
            Material.PALE_MOSS_BLOCK,
            Material.MUD,
            Material.CALCITE)
        .contains(top);
  }

  private int apronSurface(World world, int x, int z) {
    if (!world.isChunkLoaded(x >> 4, z >> 4)) throw new SiteRejected("landscape chunk not loaded");
    int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
    while (y > world.getMinHeight()) {
      Block block = world.getBlockAt(x, y, z);
      if (!vegetation(block) && !trunk(block.getType()) && !mushroom(block.getType())) break;
      y--;
    }
    return y;
  }

  private int[] blend(
      World world,
      int cx,
      int cz,
      int reach,
      int base,
      Map<Point, BlockData> edits,
      Set<Point> clearing) {
    Map<Point, Integer> planned = new HashMap<>();
    for (int x = cx - reach; x <= cx + reach; x++)
      for (int z = cz - reach; z <= cz + reach; z++) planned.put(new Point(x, 0, z), base);
    int cuts = 0, fills = 0;
    for (int ring = 1; ring <= blendWidth; ring++) {
      int edge = reach + ring;
      for (int dx = -edge; dx <= edge; dx++)
        for (int dz = -edge; dz <= edge; dz++) {
          if (Math.max(Math.abs(dx), Math.abs(dz)) != edge) continue;
          int x = cx + dx, z = cz + dz;
          int parentX = cx + Math.max(-edge + 1, Math.min(edge - 1, dx));
          int parentZ = cz + Math.max(-edge + 1, Math.min(edge - 1, dz));
          int inner = planned.get(new Point(parentX, 0, parentZ));
          int original = apronSurface(world, x, z);
          int target = Math.max(inner - 1, Math.min(inner + 1, original));
          if (ring == blendWidth && target != original)
            throw new SiteRejected("terrain blend cannot meet natural slope at " + x + "," + z);
          planned.put(new Point(x, 0, z), target);
          if (target == original) continue;
          if (Math.abs(target - original) > maxCutFill)
            throw new SiteRejected("landscape blend exceeds max cut/fill at " + x + "," + z);
          Block originalTop = world.getBlockAt(x, original, z);
          if (!ground(originalTop) || !world.getWorldBorder().isInside(originalTop.getLocation()))
            throw new SiteRejected("landscape blend obstructed: " + at(originalTop));
          Material top = originalTop.getType();
          if (target > original) {
            for (int y = original + 1; y <= target; y++) {
              Block b = world.getBlockAt(x, y, z);
              if (!removable(world, b, cx, cz, clearing))
                throw new SiteRejected("landscape fill obstructed: " + at(b));
              edits.put(
                  point(b),
                  (y == target && naturalCap(top) ? top : fillMaterial(top)).createBlockData());
              fills++;
            }
          } else {
            if (!ground(world.getBlockAt(x, target, z)))
              throw new SiteRejected("landscape cut exposes unsupported ground at " + x + "," + z);
            for (int y = target + 1; y <= original; y++) {
              Block b = world.getBlockAt(x, y, z);
              if (!cuttable(b) && !removable(world, b, cx, cz, clearing))
                throw new SiteRejected("landscape cut obstructed: " + at(b));
              edits.put(point(b), Material.AIR.createBlockData());
              cuts++;
            }
            Block cap = world.getBlockAt(x, target, z);
            if (naturalCap(top) && terrainGround(cap.getType()) && cap.getType() != top)
              edits.put(point(cap), top.createBlockData());
          }
          // Do not undermine a tree or leave a hanging vegetation block at the old surface.
          for (int y = original + 1;
              y <= Math.min(world.getMaxHeight() - 1, Math.max(original, target) + 2);
              y++) {
            Block b = world.getBlockAt(x, y, z);
            if (!removable(world, b, cx, cz, clearing))
              throw new SiteRejected("landscape clearance obstructed: " + at(b));
            if (y > target && !b.getType().isAir())
              edits.put(point(b), Material.AIR.createBlockData());
          }
          if (!world
              .getNearbyEntities(
                  new BoundingBox(
                      x,
                      Math.min(original, target),
                      z,
                      x + 1,
                      Math.max(original, target) + 3,
                      z + 1))
              .isEmpty())
            throw new SiteRejected("landscape blend occupied by entity at " + x + "," + z);
        }
    }
    return new int[] {cuts, fills};
  }

  private Grade grade(World world, int cx, int cz, Rank rank, boolean captureBlocks) {
    int reach = rank == Rank.A ? 5 : 4;
    int clearance = rank == Rank.A ? 3 : 8;
    Map<Point, Integer> heights = new LinkedHashMap<>();
    List<Integer> levels = new ArrayList<>();
    Set<Point> clearing = new HashSet<>();
    for (int x = cx - reach; x <= cx + reach; x++)
      for (int z = cz - reach; z <= cz + reach; z++) {
        if (!world.isChunkLoaded(x >> 4, z >> 4))
          throw new SiteRejected("footprint chunk unloaded at " + x + "," + z);
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        while (y > world.getMinHeight()
            && removable(world, world.getBlockAt(x, y, z), cx, cz, clearing)) y--;
        Block block = world.getBlockAt(x, y, z);
        if (!ground(block)) throw new SiteRejected("unsuitable surface material: " + at(block));
        heights.put(new Point(x, 0, z), y);
        levels.add(y);
      }
    levels.sort(Integer::compareTo);
    int low = levels.getFirst(), high = levels.getLast();
    if (high - low > 2 * maxCutFill)
      throw new SiteRejected(
          "terrain too steep: Y=" + low + ".." + high + " (max cut/fill=" + maxCutFill + ")");
    List<Integer> bases = new ArrayList<>();
    for (int candidate = high - maxCutFill; candidate <= low + maxCutFill; candidate++) {
      bases.add(candidate);
    }
    bases.sort(
        java.util.Comparator.comparingLong(
            candidate -> {
              long cost = 0;
              for (int level : levels)
                cost += level > candidate ? level - candidate : 2L * (candidate - level);
              return cost;
            }));
    String firstFailure = null, lastFailure = null;
    for (int base : bases) {
      try {
        return gradeAtBase(
            world,
            cx,
            cz,
            rank,
            reach,
            clearance,
            heights,
            low,
            high,
            base,
            new HashSet<>(clearing),
            captureBlocks);
      } catch (SiteRejected failure) {
        if (firstFailure == null) firstFailure = failure.getMessage();
        lastFailure = failure.getMessage();
      }
    }
    throw new SiteRejected(
        "no suitable foundation elevation ("
            + bases.size()
            + " tried): "
            + firstFailure
            + (java.util.Objects.equals(firstFailure, lastFailure)
                ? ""
                : "; last: " + lastFailure));
  }

  private Grade gradeAtBase(
      World world,
      int cx,
      int cz,
      Rank rank,
      int reach,
      int clearance,
      Map<Point, Integer> heights,
      int low,
      int high,
      int base,
      Set<Point> clearing,
      boolean captureBlocks) {
    int floor = base + 1;
    if (base <= world.getMinHeight() || floor + clearance >= world.getMaxHeight())
      throw new SiteRejected("insufficient vertical world height at Y=" + base);
    Point center = new Point(cx, floor, cz);
    var footprint =
        new BoundingBox(
            cx - reach,
            Math.min(low, base),
            cz - reach,
            cx + reach + 1,
            Math.max(high, floor + clearance) + 1,
            cz + reach + 1);
    var entities = world.getNearbyEntities(footprint);
    for (var entity : entities) {
      if (!wildlife(entity))
        throw new SiteRejected(
            "footprint occupied by entity "
                + entity.getType()
                + " at "
                + at(entity.getLocation().getBlock()));
    }
    Map<Point, BlockData> edits = new LinkedHashMap<>();
    int cuts = 0, fills = 0;
    for (var column : heights.entrySet()) {
      int x = column.getKey().x(), z = column.getKey().z(), top = column.getValue();
      Material topMaterial = world.getBlockAt(x, top, z).getType();
      if (top > base && !ground(world.getBlockAt(x, base, z)))
        throw new SiteRejected(
            "cut would expose unsupported ground: " + at(world.getBlockAt(x, base, z)));
      for (int y = top + 1; y <= base; y++) {
        Block block = world.getBlockAt(x, y, z);
        if (!removable(world, block, cx, cz, clearing))
          throw new SiteRejected("fill obstructed: " + at(block));
        edits.put(
            new Point(x, y, z),
            (y == base && naturalCap(topMaterial) ? topMaterial : fillMaterial(topMaterial))
                .createBlockData());
        fills++;
      }
      for (int y = floor; y <= Math.max(top, floor + clearance); y++) {
        Block block = world.getBlockAt(x, y, z);
        if (!world.getWorldBorder().isInside(block.getLocation()))
          throw new SiteRejected("footprint outside world border: " + at(block));
        if (!(y <= top && cuttable(block)) && !removable(world, block, cx, cz, clearing))
          throw new SiteRejected("grading or clearance obstructed: " + at(block));
        if (!block.getType().isAir()) {
          edits.put(new Point(x, y, z), Material.AIR.createBlockData());
          if (y <= top) cuts++;
        }
      }
      if (top > base && naturalCap(topMaterial)) {
        Block cap = world.getBlockAt(x, base, z);
        if (terrainGround(cap.getType()) && cap.getType() != topMaterial)
          edits.put(point(cap), topMaterial.createBlockData());
      }
    }
    int[] landscape = blend(world, cx, cz, reach, base, edits, clearing);
    cuts += landscape[0];
    fills += landscape[1];
    if (cuts + fills > maxGradingBlocks)
      throw new SiteRejected(
          "terrain grading too extensive: cuts="
              + cuts
              + ", fills="
              + fills
              + ", maximum="
              + maxGradingBlocks);
    planOrphanCanopy(world, cx, cz, clearing, edits);
    // Restore every removed trunk/cap from the same restoration record, including protruding
    // branches.
    for (Point p : clearing) edits.putIfAbsent(p, Material.AIR.createBlockData());
    if (!clearing.isEmpty()) {
      int minX = Integer.MAX_VALUE,
          minY = Integer.MAX_VALUE,
          minZ = Integer.MAX_VALUE,
          maxX = Integer.MIN_VALUE,
          maxY = Integer.MIN_VALUE,
          maxZ = Integer.MIN_VALUE;
      for (Point p : clearing) {
        Block b = HallBuilder.block(world, p);
        if (!world.getWorldBorder().isInside(b.getLocation()))
          throw new SiteRejected("tree clearance outside world border: " + at(b));
        minX = Math.min(minX, p.x());
        minY = Math.min(minY, p.y());
        minZ = Math.min(minZ, p.z());
        maxX = Math.max(maxX, p.x());
        maxY = Math.max(maxY, p.y());
        maxZ = Math.max(maxZ, p.z());
      }
      for (var entity :
          world.getNearbyEntities(
              new BoundingBox(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1))) {
        var box = entity.getBoundingBox();
        if (clearing.stream()
            .anyMatch(
                p ->
                    box.overlaps(
                        new BoundingBox(p.x(), p.y(), p.z(), p.x() + 1, p.y() + 1, p.z() + 1))))
          throw new SiteRejected("tree clearance occupied by " + entity.getType());
      }
    }
    if (!captureBlocks) return new Grade(center, Map.of(), Map.of(), cuts, fills, footprint);
    var layout = blueprints.computeIfAbsent(rank, r -> blueprint(new Point(0, 0, 0), r));
    layout.forEach(
        (offset, state) ->
            edits.put(new Point(cx + offset.x(), floor + offset.y(), cz + offset.z()), state));
    Map<Point, String> before = new LinkedHashMap<>();
    edits
        .keySet()
        .forEach(
            point ->
                before.put(point, HallBuilder.block(world, point).getBlockData().getAsString()));
    return new Grade(center, edits, before, cuts, fills, footprint);
  }

  private static boolean unchanged(World world, Map<Point, String> before) {
    return before.entrySet().stream()
        .allMatch(
            entry ->
                HallBuilder.block(world, entry.getKey())
                    .getBlockData()
                    .getAsString()
                    .equals(entry.getValue()));
  }

  private Map<Integer, StructureRecord.Stock> rollBarrel() {
    Map<Integer, StructureRecord.Stock> contents = new HashMap<>();
    if (!barrelLoot || barrelMax == 0) return contents;
    var rng = java.util.concurrent.ThreadLocalRandom.current();
    List<Integer> slots = new ArrayList<>();
    for (int i = 0; i < 27; i++) slots.add(i);
    java.util.Collections.shuffle(slots, rng);
    int count = rng.nextInt(barrelMin, barrelMax + 1);
    for (int i = 0; i < count; i++) {
      int roll = rng.nextInt(supplyWeight);
      for (Supply supply : supplies) {
        roll -= supply.weight();
        if (roll < 0) {
          contents.put(
              slots.get(i),
              new StructureRecord.Stock(
                  supply.material(), rng.nextInt(supply.min(), supply.max() + 1)));
          break;
        }
      }
    }
    return contents;
  }

  private StructureRecord placementRecord(
      World world, Point spawn, Map<Point, BlockData> edits, Map<Point, String> before) {
    Map<Point, String> generated = new LinkedHashMap<>();
    Map<Point, Map<Integer, StructureRecord.Stock>> stock = new LinkedHashMap<>();
    edits.forEach(
        (p, block) -> {
          generated.put(p, block.getAsString());
          if (block.getMaterial() == Material.BARREL) stock.put(p, rollBarrel());
        });
    return new StructureRecord(
        world.getUID(), spawn, before, generated, 0, 0, 0, Set.of(), false, Map.of(), stock, 0);
  }

  private boolean place(
      World world,
      Hunt hunt,
      Point spawn,
      Map<Point, BlockData> edits,
      StructureRecord site,
      Path prepared,
      int radius) {
    try {
      DurableFiles.commitPrepared(prepared, file(hunt.id()));
      track(hunt.id(), site);
      String changed = protection.region(world, spawn.x(), spawn.z(), radius);
      if (changed != null) return defer(hunt.id(), changed);
      for (var entry : edits.entrySet())
        HallBuilder.block(world, entry.getKey()).setBlockData(entry.getValue(), false);
      for (var entry : site.stock().entrySet()) {
        var barrel =
            (org.bukkit.block.Barrel) HallBuilder.block(world, entry.getKey()).getState(false);
        var inventory = barrel.getInventory();
        if (!inventory.isEmpty())
          throw new IllegalStateException("generated barrel already contains items");
        entry
            .getValue()
            .forEach(
                (slot, item) ->
                    inventory.setItem(slot, stockItem(hunt.id(), entry.getKey(), slot, item)));
      }
      if (!unchanged(world, site.generated()))
        throw new IllegalStateException("placed blocks failed verification");
      return true;
    } catch (IOException | RuntimeException failure) {
      plugin
          .getLogger()
          .warning(
              "Bounty structure placement interrupted for "
                  + hunt.id()
                  + ": "
                  + failure.getMessage());
      return false;
    }
  }

  private Path file(UUID id) {
    return directory.resolve(id + ".yml");
  }

  private void track(UUID id, StructureRecord site) {
    var old = saved.put(id, site);
    if (old == null || old.before() != site.before())
      index.add(id, site.world(), site.spawn(), site.before().keySet());
  }

  private void write(UUID id, StructureRecord site) throws IOException {
    Set<Point> edits = new HashSet<>(site.playerEdits());
    for (var reservations : provisional.values())
      edits.addAll(reservations.getOrDefault(id, Set.of()));
    (edits.equals(site.playerEdits()) ? site : site.edited(edits)).write(file(id));
  }

  private void persist(UUID id, StructureRecord site) throws IOException {
    write(id, site);
    track(id, site);
  }

  private void markIssued(UUID id) {
    var site = saved.get(id);
    if (site == null || site.issued()) return;
    try {
      persist(id, site.status(true, 0));
    } catch (IOException failure) {
      defer(id, "could not acknowledge issued structure: " + failure.getMessage());
    }
  }

  void defeated(Hunt hunt) {
    StructureRecord site = saved.get(hunt.id());
    if (site == null || site.expires() != 0 || protection.uncertain(site.world())) return;
    if (!site.issued()) {
      markIssued(hunt.id());
      site = saved.get(hunt.id());
      if (!site.issued()) return;
    }
    World world = Bukkit.getWorld(site.world());
    Map<Point, String> generated = new LinkedHashMap<>(site.generated());
    if (world != null && ruinOnDefeat && site.playerEdits().isEmpty()) {
      boolean tower = hunt.rank() == Rank.S;
      Set<Point> breaches = Set.of();
      if (tower) {
        String brick = Material.STONE_BRICKS.createBlockData().getAsString();
        var masonry =
            generated.entrySet().stream()
                .filter(entry -> brick.equals(entry.getValue()))
                .map(Map.Entry::getKey)
                .toList();
        breaches = TowerDamage.breaches(hunt.id(), site.spawn(), masonry);
      }
      String air = Material.AIR.createBlockData().getAsString();
      for (var entry : generated.entrySet()) {
        Point p = entry.getKey();
        boolean damage =
            tower
                ? breaches.contains(p)
                : Math.floorMod(p.x() * 31 + p.y() * 17 + p.z() * 13, 4) == 0;
        if (!damage || !world.isChunkLoaded(p.x() >> 4, p.z() >> 4)) continue;
        Block block = HallBuilder.block(world, p);
        if (p.y() >= site.spawn().y()
            && !block.isEmpty()
            && !(block.getState() instanceof org.bukkit.block.TileState)
            && block.getBlockData().getAsString().equals(entry.getValue()))
          entry.setValue(air);
      }
    }
    long expires = cleanupMode.equals("timed") ? System.currentTimeMillis() + cleanupDelay : -1;
    var replacement =
        site.transition(
            site.before(), generated, expires, 0, System.currentTimeMillis() + growthInterval);
    try {
      persist(hunt.id(), replacement);
    } catch (IOException failure) {
      plugin.getLogger().warning("Could not journal structure defeat: " + failure.getMessage());
      return;
    }
    if (!replacement.previous().isEmpty()) replay.add(hunt.id());
    if (world != null && ruinOnDefeat && !replacement.previous().isEmpty()) {
      for (int offset : new int[] {-2, 0, 2}) {
        var effect = Encounters.pointLocation(world, site.spawn()).add(offset, 2, 0);
        Bukkit.getScheduler()
            .runTaskLater(
                plugin,
                () -> {
                  world.spawnParticle(org.bukkit.Particle.EXPLOSION_EMITTER, effect, 1);
                  world.playSound(effect, org.bukkit.Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 0.8f);
                },
                (offset + 2) * 3L);
      }
    }
  }

  private void cleanup() {
    if (saved.isEmpty()) return;
    flushRestorations();
    Map<UUID, Hunt> active = new HashMap<>();
    for (Hunt hunt : data.hunts.values()) active.put(hunt.id(), hunt);
    // Rotate before invoking world or storage callbacks. A waiting site keeps its place in the next
    // round.
    int count = Math.min(saved.size(), MAINTENANCE_SITES_PER_PASS);
    for (int i = 0; i < count && !saved.isEmpty(); i++) {
      var next = saved.firstEntry();
      UUID id = next.getKey();
      StructureRecord site = next.getValue();
      saved.putLast(id, site);
      if (protection.uncertain(site.world())
          || awaitingFlush.getOrDefault(site.world(), Set.of()).contains(id)
          || retryRestorationAfter.getOrDefault(id, 0L) > System.currentTimeMillis()) continue;
      try {
        maintain(id, site, active.get(id));
      } catch (IOException | RuntimeException failure) {
        defer(id, "structure maintenance failed: " + failure.getMessage());
      }
    }
  }

  private void maintain(UUID id, StructureRecord site, Hunt hunt) throws IOException {
    DurableFiles.checkWritable();
    if (hunt != null && !site.issued()) {
      persist(
          id,
          site.status(
              true, 0)); // Recover interruption between guild issue and its acknowledgement.
      site = saved.get(id);
    }
    if (hunt != null && hunt.complete() && site.expires() == 0) {
      defeated(hunt);
      return;
    }
    World world = Bukkit.getWorld(site.world());
    if (world == null) return;
    boolean restore =
        site.restoringSince() != 0
            || !site.issued()
            || site.expires() == -2
            || !cleanupMode.equals("never")
                && (site.expires() > 0
                    ? site.expires() <= System.currentTimeMillis()
                    : hunt == null);
    if (restore) {
      if (restorationSafe(id, site, world)) restoreSite(id, site, world);
      return;
    }
    if (replay.contains(id)) {
      if (site.playerEdits().isEmpty() && loaded(world, id) && allowed(id, site, world))
        resume(id, site, world);
      return;
    }
    if (cleanupMode.equals("never")
        && overgrowthEnabled
        && site.playerEdits().isEmpty()
        && (hunt == null || site.expires() != 0)) reclaim(id, site);
  }

  private boolean loaded(World world, UUID id) {
    return index.area(id).blocks().keySet().stream()
        .allMatch(key -> world.isChunkLoaded((int) (long) key, (int) (key >> 32)));
  }

  private boolean allowed(UUID id, StructureRecord site, World world) {
    int radius = Math.max(5, index.area(id).radius() + 1);
    String region = protection.region(world, site.spawn().x(), site.spawn().z(), radius);
    return region == null || defer(id, region);
  }

  private void resume(UUID id, StructureRecord site, World world) {
    List<Point> pending = new ArrayList<>();
    for (var entry : site.previous().entrySet()) {
      Point p = entry.getKey();
      Block block = HallBuilder.block(world, p);
      String current = block.getBlockData().getAsString();
      if (site.generated().get(p).equals(current)) continue;
      if (!entry.getValue().contains(current)
          || block.getState() instanceof org.bukkit.block.TileState) {
        defer(id, "unrecognised transition source at " + p);
        return;
      }
      if (!world.getNearbyEntities(BoundingBox.of(block)).isEmpty()) {
        defer(id, "transition area occupied");
        return;
      }
      pending.add(p);
    }
    if (!allowed(id, site, world)) return;
    for (Point p : pending) {
      Block target = HallBuilder.block(world, p);
      target.setBlockData(Bukkit.createBlockData(site.generated().get(p)), false);
      if (!target.getBlockData().getAsString().equals(site.generated().get(p))) {
        defer(id, "transition verification failed at " + p);
        return;
      }
    }
    replay.remove(id);
    deferred.remove(id);
  }

  private boolean defer(UUID id, String reason) {
    var deferral = deferred.computeIfAbsent(id, ignored -> new EditDeferral());
    if (deferral.shouldAnnounce(reason, System.nanoTime()))
      plugin.getLogger().info("Bounty structure " + id + " restoration deferred: " + reason);
    retryRestorationAfter.put(id, System.currentTimeMillis() + 5000);
    return false;
  }

  void inspect(org.bukkit.command.CommandSender sender, int page) {
    var entries = saved.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();
    int pages = Math.max(1, (entries.size() + 9) / 10);
    if (page < 1 || page > pages) throw new IllegalArgumentException("Invalid page");
    sender.sendMessage(
        net.kyori.adventure.text.Component.text(
            "Tracked bounty structures: " + entries.size() + " (page " + page + "/" + pages + ")"));
    for (var entry : entries.subList((page - 1) * 10, Math.min(page * 10, entries.size()))) {
      StructureRecord site = entry.getValue();
      World world = Bukkit.getWorld(site.world());
      var deferral = deferred.get(entry.getKey());
      String state = site.playerEdits().isEmpty() ? "tracked" : "player edits recorded";
      if (deferral != null) state = deferral.description();
      sender.sendMessage(
          net.kyori.adventure.text.Component.text(
              entry.getKey()
                  + " | "
                  + (world == null ? site.world() : world.getName())
                  + " "
                  + site.spawn().x()
                  + ","
                  + site.spawn().y()
                  + ","
                  + site.spawn().z()
                  + " | "
                  + state));
    }
  }

  private boolean restorationSafe(UUID id, StructureRecord site, World world) {
    if (!site.playerEdits().isEmpty())
      return defer(id, "player edits recorded; requires administrator review");
    if (!loaded(world, id)) return false;
    var bounds = index.area(id).bounds().clone().expand(1, 1, 1, 1, 2, 1);
    if (!world
        .getNearbyEntities(
            bounds,
            entity ->
                entity instanceof org.bukkit.entity.LivingEntity
                    || entity instanceof org.bukkit.entity.Vehicle
                    || entity instanceof org.bukkit.entity.Item)
        .isEmpty()) return defer(id, "site occupied by a player, mob, vehicle or dropped item");
    if (!allowed(id, site, world)) return false;
    for (Point point : site.before().keySet()) {
      Block block = HallBuilder.block(world, point);
      if (!site.recognises(point, block.getBlockData().getAsString()))
        return defer(id, "unrecognised terrain at " + point);
      BlockState state = block.getState(false);
      if (state instanceof Container container) {
        if (container.customName() != null
            || container.isLocked()
            || !container.getPersistentDataContainer().isEmpty()
            || container instanceof org.bukkit.loot.Lootable loot && loot.getLootTable() != null
            || !container.getInventory().getViewers().isEmpty())
          return defer(id, "container open or customised at " + point);
        if (!container.getInventory().isEmpty()
            && (site.issued()
                || !matchesStock(id, point, container.getInventory(), site.stock().get(point))))
          return defer(id, "container contains items outside unissued generated stock at " + point);
      } else if (state instanceof TileState tile) {
        // Campfire slots are stored outside Bukkit's Container interface.
        if (!(tile instanceof Campfire fire) || !tile.getPersistentDataContainer().isEmpty())
          return defer(id, "block entity contains unrecognised data at " + point);
        for (int slot = 0; slot < fire.getSize(); slot++) {
          var item = fire.getItem(slot);
          if ((item != null && !item.isEmpty()) || fire.isCookingDisabled(slot))
            return defer(id, "campfire is in use or customised at " + point);
        }
      }
    }
    return true;
  }

  private org.bukkit.inventory.ItemStack stockItem(
      UUID hunt, Point barrel, int slot, StructureRecord.Stock stock) {
    var item = new org.bukkit.inventory.ItemStack(stock.type(), stock.count());
    if (recyclingGear == null || !RecyclingGear.fixedEquipment(stock.type())) return item;
    return recyclingGear.fixed(item, "supply/" + hunt + "/" + barrel + "/" + slot);
  }

  private boolean matchesStock(
      UUID hunt,
      Point barrel,
      org.bukkit.inventory.Inventory inventory,
      Map<Integer, StructureRecord.Stock> slots) {
    if (slots == null) return false;
    for (int i = 0; i < inventory.getSize(); i++) {
      var actual = inventory.getItem(i);
      var expected = slots.get(i);
      if (expected == null) {
        if (actual != null && !actual.isEmpty()) return false;
      } else if (actual == null
          || actual.getType() != expected.type()
          || actual.getAmount() != expected.count()
          || actual.hasItemMeta() && !actual.equals(stockItem(hunt, barrel, i, expected)))
        return false;
    }
    return true;
  }

  private void restoreSite(UUID id, StructureRecord site, World world) {
    try {
      DurableFiles.checkWritable();
      if (site.restoringSince() == 0) {
        site = site.status(site.issued(), System.currentTimeMillis());
        persist(id, site);
      }
      if (!allowed(id, site, world)) return;
      for (var entry : site.before().entrySet()) {
        Block target = HallBuilder.block(world, entry.getKey());
        if (target.getBlockData().getAsString().equals(entry.getValue())) continue;
        if (target.getState(false) instanceof Container container) container.getInventory().clear();
        target.setBlockData(Bukkit.createBlockData(entry.getValue()), false);
      }
      if (!unchanged(world, site.before())) {
        defer(id, "restoration verification failed");
        return;
      }
      awaitingFlush.computeIfAbsent(site.world(), k -> new HashSet<>()).add(id);
    } catch (IOException | RuntimeException error) {
      defer(id, "restoration interrupted; record retained: " + error.getMessage());
    }
  }

  private void flushRestorations() {
    // Keep this batch indexed and its journals authoritative while Paper drains its region writers.
    // Further restorations in the same world join the next batch.
    for (var batch : awaitingFlush.entrySet()) {
      UUID worldId = batch.getKey();
      if (flushingWorlds.contains(worldId)) continue;
      World world = Bukkit.getWorld(worldId);
      Set<UUID> ids = Set.copyOf(batch.getValue());
      if (world == null || protection.uncertain(worldId)) {
        awaitingFlush.remove(worldId);
        return;
      }
      flushingWorlds.add(worldId);
      plugin
          .hallWork()
          .submit(
              world,
              () -> Bukkit.getWorld(worldId) == world && !protection.uncertain(worldId),
              work -> {
                HallWorldSave.flush(world, work);
                work.step(() -> finishRestorations(world, worldId, ids));
              },
              failure ->
                  ids.forEach(
                      id -> defer(id, "chunk writer flush failed: " + failure.getMessage())),
              () -> {
                flushingWorlds.remove(worldId);
                var waiting = awaitingFlush.get(worldId);
                waiting.removeAll(ids);
                if (waiting.isEmpty()) awaitingFlush.remove(worldId);
              });
      return;
    }
  }

  private void finishRestorations(World world, UUID worldId, Set<UUID> ids) {
    if (Bukkit.getWorld(worldId) != world || protection.uncertain(worldId)) return;
    for (UUID id : ids) {
      StructureRecord site = saved.get(id);
      try {
        if (site == null
            || !site.playerEdits().isEmpty()
            || !loaded(world, id)
            || !unchanged(world, site.before())) {
          defer(id, "terrain changed during chunk writer flush");
          continue;
        }
        DurableFiles.retire(file(id));
        saved.remove(id);
        index.remove(id);
        replay.remove(id);
        deferred.remove(id);
        retryRestorationAfter.remove(id);
        remember(world, site.spawn());
      } catch (IOException | RuntimeException failure) {
        defer(id, "could not verify or release restored site: " + failure.getMessage());
      }
    }
  }

  private void reclaim(UUID id, StructureRecord site) {
    long now = System.currentTimeMillis();
    if (site.growthStage() >= 3 || site.nextGrowth() > now) return;
    if (site.nextGrowth() == 0) {
      try {
        persist(
            id,
            site.transition(
                site.before(),
                site.generated(),
                site.expires(),
                site.growthStage(),
                now + growthInterval));
      } catch (IOException failure) {
        plugin.getLogger().warning("Could not schedule ruin overgrowth: " + failure.getMessage());
      }
      return;
    }
    World world = Bukkit.getWorld(site.world());
    if (world == null || !loaded(world, id) || !allowed(id, site, world)) return;
    int stage = site.growthStage() + 1;
    Map<Point, String> before = new LinkedHashMap<>(site.before());
    Map<Point, String> generated = new LinkedHashMap<>(site.generated());
    Map<Point, BlockData> changes = new LinkedHashMap<>();
    for (var entry : site.generated().entrySet()) {
      Point point = entry.getKey();
      Block block = HallBuilder.block(world, point);
      if (!block.getBlockData().getAsString().equals(entry.getValue())) continue;
      int choice = Math.floorMod(point.x() * 31 + point.y() * 17 + point.z() * 13 + stage * 7, 11);
      if (block.getType() == Material.STONE_BRICKS && choice < 3) {
        changes.put(point, Material.MOSSY_STONE_BRICKS.createBlockData());
      }
      if (!block.getType().isOccluding()) continue;
      if (choice < 3) {
        Block above = block.getRelative(org.bukkit.block.BlockFace.UP);
        Material cover =
            stage == 1
                ? Material.MOSS_CARPET
                : choice == 0 ? Material.MOSS_BLOCK : Material.MOSS_CARPET;
        addGrowth(site, above, cover.createBlockData(), changes);
      }
      if (stage >= 2 && choice < 4) {
        for (var face :
            List.of(
                org.bukkit.block.BlockFace.NORTH,
                org.bukkit.block.BlockFace.SOUTH,
                org.bukkit.block.BlockFace.WEST,
                org.bukkit.block.BlockFace.EAST)) {
          var vine = (org.bukkit.block.data.MultipleFacing) Material.VINE.createBlockData();
          vine.setFace(face.getOppositeFace(), true);
          if (addGrowth(site, block.getRelative(face), vine, changes)) break;
        }
      }
      if (stage == 3 && choice == 4) {
        addGrowth(
            site,
            block.getRelative(org.bukkit.block.BlockFace.DOWN),
            Material.COBWEB.createBlockData(),
            changes);
      }
      if (choice < 5 && point.y() == site.spawn().y()) {
        for (var face :
            List.of(
                org.bukkit.block.BlockFace.NORTH,
                org.bukkit.block.BlockFace.SOUTH,
                org.bukkit.block.BlockFace.WEST,
                org.bukkit.block.BlockFace.EAST)) {
          Block adjacent = block.getRelative(face);
          if (GROUND.contains(adjacent.getRelative(org.bukkit.block.BlockFace.DOWN).getType())
              && addGrowth(
                  site,
                  adjacent,
                  (choice % 2 == 0 ? Material.SHORT_GRASS : Material.FERN).createBlockData(),
                  changes)) break;
        }
      }
    }
    changes.forEach(
        (point, block) -> {
          before.putIfAbsent(point, HallBuilder.block(world, point).getBlockData().getAsString());
          generated.put(point, block.getAsString());
        });
    var replacement =
        site.transition(
            before,
            generated,
            site.expires(),
            stage,
            (growthCatchUp ? site.nextGrowth() : now) + growthInterval);
    try {
      persist(id, replacement);
      replay.add(id);
      resume(id, replacement, world);
    } catch (IOException failure) {
      plugin.getLogger().warning("Could not record ruin overgrowth: " + failure.getMessage());
    }
  }

  private static boolean addGrowth(
      StructureRecord site, Block target, BlockData growth, Map<Point, BlockData> changes) {
    if (!target.getWorld().isChunkLoaded(target.getX() >> 4, target.getZ() >> 4)
        || Math.abs(target.getX() - site.spawn().x()) > 5
        || Math.abs(target.getZ() - site.spawn().z()) > 5
        || target.getY() < site.spawn().y()
        || target.getY() > site.spawn().y() + 8
        || !target.isEmpty()
        || !growth.isSupported(target)
        || !target
            .getWorld()
            .getNearbyEntities(
                BoundingBox.of(target),
                entity ->
                    entity instanceof org.bukkit.entity.LivingEntity
                        || entity instanceof org.bukkit.entity.Vehicle)
            .isEmpty()) return false;
    Point point = new Point(target.getX(), target.getY(), target.getZ());
    if (site.generated().containsKey(point) || changes.containsKey(point)) return false;
    changes.put(point, growth);
    return true;
  }

  static Map<Point, BlockData> blueprint(Point center, Rank rank) {
    Map<Point, BlockData> edits = new LinkedHashMap<>();
    if (rank == Rank.A) {
      for (int side : new int[] {-1, 1}) {
        int tent = side * 3;
        for (int z = -3; z <= 0; z++) {
          for (int x = -1; x <= 1; x++) {
            put(edits, center, tent + x, 2 - Math.abs(x), z, Material.WHITE_WOOL);
          }
          put(edits, center, tent - 1, 0, z, Material.GREEN_WOOL);
          put(edits, center, tent + 1, 0, z, Material.GREEN_WOOL);
        }
        put(edits, center, tent, 0, -4, Material.BARREL);
        put(edits, center, side * 2, 0, 3, Material.SPRUCE_LOG);
      }
      var campfire = Material.CAMPFIRE.createBlockData();
      ((Lightable) campfire).setLit(false);
      edits.put(new Point(center.x(), center.y(), center.z() + 3), campfire);
    } else {
      for (int y = 0; y <= 7; y++) {
        for (int x = -3; x <= 3; x++) {
          for (int z = -3; z <= 3; z++) {
            boolean edge = Math.abs(x) == 3 || Math.abs(z) == 3;
            if (edge
                && !(x == 0 && z == 3 && y < 3)
                && !(y == 4 && (z == 0 || x == 0 && z == 3))
                && !(y == 7 && (x + z) % 2 != 0)) {
              put(edits, center, x, y, z, Material.STONE_BRICKS);
            }
            if (y == 6) put(edits, center, x, y, z, Material.STONE_BRICKS);
          }
        }
      }
      put(edits, center, -2, 0, -2, Material.BARREL);
      put(edits, center, 2, 0, -2, Material.BOOKSHELF);
      var lantern = (org.bukkit.block.data.type.Lantern) Material.LANTERN.createBlockData();
      lantern.setHanging(true);
      for (int x : new int[] {-2, 2})
        edits.put(new Point(center.x() + x, center.y() + 5, center.z()), lantern);
      // A ladder inside the rear wall gives access to the roof.
      var ladder = (org.bukkit.block.data.Directional) Material.LADDER.createBlockData();
      ladder.setFacing(org.bukkit.block.BlockFace.SOUTH);
      for (int y = 0; y <= 6; y++)
        edits.put(new Point(center.x(), center.y() + y, center.z() - 2), ladder);
    }
    return edits;
  }

  private static void put(
      Map<Point, BlockData> edits, Point center, int x, int y, int z, Material material) {
    edits.put(
        new Point(center.x() + x, center.y() + y, center.z() + z), material.createBlockData());
  }
}
