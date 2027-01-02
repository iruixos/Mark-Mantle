package com.iruixos.markandmantle;

import static com.iruixos.markandmantle.GuildInventory.PAGE_SIZE;
import static com.iruixos.markandmantle.GuildInventory.icon;
import static com.iruixos.markandmantle.GuildInventory.pages;

import com.iruixos.markandmantle.GuildData.*;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import io.papermc.paper.event.player.PlayerUntrackEntityEvent;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerHideEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.persistence.PersistentDataType;

final class GuildProgression implements Listener {
  enum Paper {
    KEEP,
    RETURN,
    ARCHIVE
  }

  record Quota(int contracts, int targets) {}

  record Milestone(
      String id, String name, long reputation, Rank requiredRank, List<ItemStack> items, int xp) {
    boolean eligible(long points, Rank earned) {
      return points >= reputation && earned.ordinal() >= requiredRank.ordinal();
    }
  }

  record GuildTitle(
      String id,
      String name,
      NamedTextColor color,
      ConfigurationSection rule,
      Milestone milestone) {
    long threshold() {
      return Math.max(rule.getLong("reputation"), milestone == null ? 0 : milestone.reputation);
    }
  }

  record Completion(Rank before, Rank after, long reputation) {}

  private final MarkAndMantle plugin;
  private final GuildData guild;
  private final PlayerJournals journals;
  private final Map<String, Set<String>> catalogues = new TreeMap<>();

  private record LegacyKey(String profile, String rank, String value, boolean name) {}

  private record Identity(String profile, String contract) {}

  private final Map<LegacyKey, Set<String>> legacyIds = new HashMap<>();
  private final Map<UUID, JournalSummary> summaries = new HashMap<>();
  private final EnumMap<Rank, Integer> baseReputation = new EnumMap<>(Rank.class);
  private final double multiTargetMultiplier;
  private final int paperworkBonus;
  private final YamlConfiguration config;
  private final boolean enabled, all;
  private final Rank start;
  private final Paper defaultPaper;
  private final EnumMap<Rank, Quota> quotas = new EnumMap<>(Rank.class);
  private final List<Milestone> milestones = new ArrayList<>();
  private final List<GuildTitle> titles = new ArrayList<>();
  private final Map<String, GuildTitle> titleById = new HashMap<>();
  private final LinkedHashMap<UUID, Player> pendingTitles = new LinkedHashMap<>();
  private final Map<UUID, Player> titleWearers = new HashMap<>();

  private record TitleDisplay(TextDisplay entity, GuildTitle title) {}

  private final Map<UUID, TitleDisplay> displays = new HashMap<>();
  private final NamespacedKey titleKey = MarkAndMantle.guildKey("guild-title-display");
  private final NamespacedKey bonusKey = MarkAndMantle.guildKey("last-paperwork-bonus");

  static GuildProgression load(MarkAndMantle plugin, GuildData guild)
      throws IOException, InvalidConfigurationException {
    String resource = "guild-progression.yml";
    Path directory = plugin.getDataFolder().toPath(), file = directory.resolve(resource);
    if (Files.notExists(file)) plugin.saveResource(resource, false);
    var config = new YamlConfiguration();
    config.load(file.toFile());
    boolean upgraded = false;
    if (!config.isInt(MilestoneTrack.VERSION) || config.getInt(MilestoneTrack.VERSION) != 2) {
      var stock = new YamlConfiguration();
      try (var reader =
          new java.io.InputStreamReader(
              plugin.getResource(resource), java.nio.charset.StandardCharsets.UTF_8)) {
        stock.load(reader);
      }
      upgraded = MilestoneTrack.upgrade(config, stock);
    }
    var progression = new GuildProgression(plugin, guild, directory, config);
    if (upgraded) GuildData.saveYaml(config, file);
    return progression;
  }

  GuildProgression(MarkAndMantle plugin, GuildData guild, Path directory, YamlConfiguration config)
      throws IOException, InvalidConfigurationException {
    this.plugin = plugin;
    this.guild = guild;
    this.config = config;
    guild.profiles.forEach(
        (profile, ranks) -> {
          var ids = new HashSet<String>();
          ranks.forEach(
              (rank, contracts) ->
                  contracts.forEach(
                      contract -> {
                        if (contract.id() == null) return;
                        ids.add(contract.id());
                        String prefix = profile + "/";
                        if (!contract.id().startsWith(prefix)) return;
                        for (String scope : List.of(profile, "")) {
                          for (String board : List.of(rank.name(), "")) {
                            indexLegacy(
                                scope,
                                board,
                                contract.id().substring(prefix.length()),
                                false,
                                contract.id());
                            indexLegacy(scope, board, contract.name(), true, contract.id());
                          }
                        }
                      }));
          catalogues.put(profile, ids);
        });
    enabled = config.getBoolean("enabled", true);
    start = Rank.valueOf(config.getString("starting-rank", "D").toUpperCase(Locale.ROOT));
    String mode = config.getString("requirement-mode", "ALL").toUpperCase(Locale.ROOT);
    if (!List.of("ALL", "ANY").contains(mode))
      throw new IllegalArgumentException("guild-progression requirement-mode must be ALL or ANY");
    all = mode.equals("ALL");
    defaultPaper =
        Paper.valueOf(config.getString("paperwork.default", "KEEP").toUpperCase(Locale.ROOT));
    for (Rank rank : Rank.values()) {
      if (rank == Rank.D) continue;
      String p = "promotions." + rank;
      Rank prior = Rank.values()[rank.ordinal() - 1];
      if (!prior.name().equalsIgnoreCase(config.getString(p + ".required-rank", prior.name())))
        throw new IllegalArgumentException(p + " must require " + prior);
      quotas.put(
          rank,
          new Quota(
              nonnegative(config, p + ".completed-bounties"),
              nonnegative(config, p + ".defeated-targets")));
    }
    Object multiplier = config.get("reputation.multi-target-multiplier", 1.5);
    if (!(multiplier instanceof Number number)
        || !Double.isFinite(number.doubleValue())
        || number.doubleValue() < 0
        || number.doubleValue() > 100) {
      throw new IllegalArgumentException(
          "reputation.multi-target-multiplier must be a number from 0 to 100");
    }
    multiTargetMultiplier = number.doubleValue();
    for (Rank rank : Rank.values())
      baseReputation.put(rank, nonnegative(config, "reputation.by-rank." + rank));
    paperworkBonus = nonnegative(config, "reputation.paperwork-return-bonus");
    var ms = config.getConfigurationSection("milestones");
    if (ms != null)
      for (String id : ms.getKeys(false)) {
        var s = GuildData.child(ms, id);
        if (!id.matches("[a-z0-9_-]+"))
          throw new IllegalArgumentException("Invalid milestone id " + id);
        milestones.add(
            new Milestone(
                id,
                s.getString("name", id),
                nonnegative(s, "reputation"),
                Rank.valueOf(s.getString("required-rank", "D").toUpperCase(Locale.ROOT)),
                MilestoneItems.read(s),
                nonnegative(s, "xp")));
      }
    milestones.sort(Comparator.comparingLong(Milestone::reputation));
    var ts = config.getConfigurationSection("titles.entries");
    if (ts != null)
      for (String id : ts.getKeys(false)) {
        var s = GuildData.child(ts, id);
        var color =
            switch (s.getString("rarity", "COMMON").toUpperCase(Locale.ROOT)) {
              case "COMMON" -> NamedTextColor.WHITE;
              case "UNCOMMON" -> NamedTextColor.YELLOW;
              case "RARE" -> NamedTextColor.AQUA;
              case "EPIC" -> NamedTextColor.LIGHT_PURPLE;
              default -> throw new IllegalArgumentException("Invalid title rarity: " + id);
            };
        if (!id.matches("[a-z0-9_-]+") || id.equals("none"))
          throw new IllegalArgumentException("Invalid title id " + id);
        Milestone required = s.contains("milestone") ? milestone(s.getString("milestone")) : null;
        var title = new GuildTitle(id, s.getString("name", id), color, s, required);
        titles.add(title);
        titleById.put(id, title);
      }
    titles.sort(
        Comparator.comparing(
                (GuildTitle t) -> t.milestone == null && !t.rule.contains("reputation"))
            .thenComparingLong(GuildTitle::threshold));
    var logger =
        plugin == null
            ? java.util.logging.Logger.getLogger(GuildProgression.class.getName())
            : plugin.getLogger();
    journals = new PlayerJournals(directory, this::normalizeHistory, logger::severe);
  }

  private static int nonnegative(ConfigurationSection c, String key) {
    if (!c.isInt(key) || c.getInt(key) < 0)
      throw new IllegalArgumentException(
          (c.getCurrentPath() == null || c.getCurrentPath().isEmpty()
                  ? ""
                  : c.getCurrentPath() + ".")
              + key
              + " must be a nonnegative integer");
    return c.getInt(key);
  }

  Rank earned(UUID id) {
    return Rank.valueOf(journals.get(id).getString("rank", start.name()));
  }

  Rank override(UUID id) {
    String r = journals.get(id).getString("override");
    return r == null ? null : Rank.valueOf(r);
  }

  Rank access(UUID id) {
    Rank a = earned(id), b = override(id);
    return !enabled ? Rank.S : b != null && b.ordinal() > a.ordinal() ? b : a;
  }

  boolean eligible(UUID id, Rank rank) {
    return access(id).ordinal() >= rank.ordinal();
  }

  long count(UUID id, Rank rank) {
    return journals.get(id).getLong("counts." + rank + ".contracts");
  }

  long targets(UUID id, Rank rank) {
    return journals.get(id).getLong("counts." + rank + ".targets");
  }

  long reputation(UUID id) {
    return journals.get(id).getLong("reputation");
  }

  Paper preference(UUID id) {
    return Paper.valueOf(journals.get(id).getString("paperwork", defaultPaper.name()));
  }

  private boolean qualifies(ConfigurationSection state, Rank next) {
    Rank previous = Rank.values()[next.ordinal() - 1];
    Quota q = quotas.get(next);
    String counts = "counts." + previous;
    boolean c = state.getLong(counts + ".contracts") >= q.contracts,
        t = state.getLong(counts + ".targets") >= q.targets;
    return all
        ? c && t
        : (q.contracts == 0 && q.targets == 0) || (q.contracts > 0 && c) || (q.targets > 0 && t);
  }

  String progress(UUID id) {
    Rank rank = earned(id);
    if (rank == Rank.S) return "Highest rank earned.";
    Rank next = Rank.values()[rank.ordinal() + 1];
    Quota q = quotas.get(next);
    return "Next: "
        + next
        + " rank\n"
        + rank
        + " contracts: "
        + count(id, rank)
        + "/"
        + q.contracts
        + "\n"
        + rank
        + " targets: "
        + targets(id, rank)
        + "/"
        + q.targets
        + "\n"
        + (all ? "Both quotas required" : "Either enabled quota required");
  }

  void override(UUID id, Rank rank) throws IOException {
    journals.change(id, state -> state.set("override", rank == null ? null : rank.name()));
  }

  private static String scopedProfile(String contract) {
    if (contract == null) return null;
    int slash = contract.indexOf('/');
    return slash > 0 && slash < contract.length() - 1 ? contract.substring(0, slash) : null;
  }

  private void indexLegacy(String profile, String rank, String value, boolean name, String scoped) {
    legacyIds
        .computeIfAbsent(new LegacyKey(profile, rank, value, name), ignored -> new HashSet<>())
        .add(scoped);
  }

  private Identity identity(String profile, String rank, String raw, String name) {
    String scoped = scopedProfile(raw);
    if (scoped != null
        && (!raw.equals(name) || catalogues.getOrDefault(scoped, Set.of()).contains(raw))) {
      return new Identity("unknown".equals(profile) ? scoped : profile, raw);
    }
    String scope = "unknown".equals(profile) ? "" : profile;
    Set<String> matches =
        raw == null
            ? Set.of()
            : legacyIds.getOrDefault(new LegacyKey(scope, rank, raw, false), Set.of());
    // Some old writers used the display name in the contract field when the ID was absent.
    if (raw == null || raw.equals(name)) {
      var byName = legacyIds.getOrDefault(new LegacyKey(scope, rank, name, true), Set.of());
      if (!byName.isEmpty()) {
        matches = new HashSet<>(matches);
        matches.addAll(byName);
      }
    }
    if (matches.size() == 1) {
      String id = matches.iterator().next();
      return new Identity(scopedProfile(id), id);
    }
    return new Identity(profile, raw == null ? name : raw);
  }

  private Identity identity(ConfigurationSection win) {
    return identity(
        win.getString("profile", "unknown"),
        win.getString("rank", ""),
        win.getString("contract"),
        win.getString("name", "Unknown contract"));
  }

  private void normalizeHistory(YamlConfiguration state) {
    var history = state.getConfigurationSection("history");
    if (history == null) return;
    for (var value : history.getValues(false).values()) {
      if (!(value instanceof ConfigurationSection win)) continue;
      Identity key = identity(win);
      if (!catalogues.getOrDefault(key.profile(), Set.of()).contains(key.contract())) continue;
      win.set("profile", key.profile());
      win.set("contract", key.contract());
    }
  }

  boolean recorded(UUID owner, Hunt hunt) {
    return journals.get(owner).contains("history." + hunt.id());
  }

  long award(Hunt hunt, boolean returned) {
    return Math.round(
            baseReputation.get(hunt.rank()) * (hunt.contract().pack() ? multiTargetMultiplier : 1))
        + (returned ? paperworkBonus : 0);
  }

  Completion record(UUID id, Hunt hunt, boolean party, boolean returned) throws IOException {
    var result = new Completion[1];
    recordLater(id, hunt, party, returned, null, value -> result[0] = value, failure -> {});
    return result[0];
  }

  void recordLater(
      UUID id,
      Hunt hunt,
      boolean party,
      boolean returned,
      GuildWrites writes,
      java.util.function.Consumer<Completion> committed,
      java.util.function.Consumer<Exception> failed)
      throws IOException {
    if (!hunt.complete()) throw new IllegalArgumentException("Cannot credit an incomplete hunt");
    journals.awaitChange(id);
    Rank before = earned(id);
    String entry = "history." + hunt.id();
    if (recorded(id, hunt)) {
      journals.confirm(id);
      committed.accept(new Completion(before, before, 0));
      return;
    }
    long points = award(hunt, returned);
    journals.changeLater(
        id,
        state -> {
          Rank rank = hunt.rank();
          state.set("counts." + rank + ".contracts", Math.incrementExact(count(id, rank)));
          state.set(
              "counts." + rank + ".targets",
              Math.addExact(targets(id, rank), hunt.contract().count()));
          state.set("reputation", Math.addExact(reputation(id), points));
          var win = state.createSection(entry);
          win.set("rank", rank.name());
          Hall hall = guild.halls.get(hunt.hall());
          String scope = scopedProfile(hunt.contract().id());
          var key =
              identity(
                  scope != null ? scope : hall == null ? "unknown" : hall.profile(),
                  rank.name(),
                  hunt.contract().id(),
                  hunt.contract().name());
          win.set("profile", key.profile());
          win.set("contract", key.contract());
          win.set("name", hunt.contract().name());
          win.set("targets", hunt.contract().count());
          win.set("party", party);
          win.set("time", System.currentTimeMillis());
          win.set("map", hunt.mapId());
          win.set("x", hunt.site() == null ? hunt.x() : hunt.site().x());
          win.set("z", hunt.site() == null ? hunt.z() : hunt.site().z());
          win.set("reputation", points);
          Rank promoted = before;
          while (promoted != Rank.S && qualifies(state, Rank.values()[promoted.ordinal() + 1])) {
            promoted = Rank.values()[promoted.ordinal() + 1];
          }
          state.set("rank", promoted.name());
          var summary = new JournalSummary(state);
          for (GuildTitle title : titles) {
            if (unlocked(state, summary, title)) state.set("unlocked." + title.id, true);
          }
        },
        writes,
        () -> {
          summaries.remove(id);
          committed.accept(new Completion(before, earned(id), points));
        },
        failed);
  }

  private static final class ContractWins {
    long count, first = Long.MAX_VALUE, latest = Long.MIN_VALUE;
    String name;

    void add(String displayName, long time) {
      count++;
      if (time < first || name == null) {
        first = time;
        name = displayName;
      }
      latest = Math.max(latest, time);
    }
  }

  private final class JournalSummary {
    final ConfigurationSection source;
    final Map<String, Map<String, ContractWins>> profiles = new TreeMap<>();
    long completed, targets, party, packs;

    JournalSummary(ConfigurationSection state) {
      source = state;
      var history = state.getConfigurationSection("history");
      if (history == null) return;
      for (var value : history.getValues(false).values()) {
        if (!(value instanceof ConfigurationSection win)) continue;
        completed++;
        int n = win.getInt("targets");
        targets += n;
        if (n > 1) packs++;
        if (win.getBoolean("party")) party++;
        Identity key = identity(win);
        profiles
            .computeIfAbsent(key.profile(), unused -> new TreeMap<>())
            .computeIfAbsent(key.contract(), unused -> new ContractWins())
            .add(win.getString("name", key.contract()), win.getLong("time"));
      }
    }

    Set<String> unique(String profile) {
      return profiles.getOrDefault(profile, Map.of()).keySet();
    }
  }

  private JournalSummary summary(UUID id) {
    var state = journals.get(id);
    var summary = summaries.get(id);
    if (summary == null || summary.source != state) {
      summary = new JournalSummary(state);
      summaries.put(id, summary);
    }
    return summary;
  }

  private boolean full(JournalSummary summary, String profile) {
    Set<String> expected = catalogues.getOrDefault(profile, Set.of());
    return !expected.isEmpty() && summary.unique(profile).containsAll(expected);
  }

  private boolean unlocked(UUID id, GuildTitle title) {
    return journals.get(id).getBoolean("unlocked." + title.id)
        || unlocked(journals.get(id), summary(id), title);
  }

  private boolean unlocked(ConfigurationSection state, JournalSummary summary, GuildTitle title) {
    if (state.getBoolean("unlocked." + title.id)) return true;
    if (title.milestone != null
        && !title.milestone.eligible(
            state.getLong("reputation"), Rank.valueOf(state.getString("rank", start.name()))))
      return false;
    var rule = title.rule;
    if (state.getLong("reputation") < rule.getLong("reputation")
        || summary.packs < rule.getLong("multi-target-completions")) return false;
    String profile = rule.getString("profile");
    if (profile != null
        && (summary.unique(profile).size() < rule.getInt("unique-contracts")
            || rule.getBoolean("complete-profile") && !full(summary, profile))) return false;
    return !rule.getBoolean("complete-all-profiles")
        || catalogues.keySet().stream().allMatch(p -> full(summary, p));
  }

  record Paperwork(Set<Material> papers, Map<Material, ItemStack> souvenirs, boolean bonus) {}

  /** Prepare the simulated inventory and receipt together. Never edit a live stack. */
  Paperwork preparePaper(Player player, Hunt hunt, ItemStack[] contents, NamespacedKey paperKey) {
    Paper paper = preference(player.getUniqueId());
    String expected = hunt.id().toString();
    var papers = EnumSet.noneOf(Material.class);
    var souvenirs = new EnumMap<Material, ItemStack>(Material.class);
    for (int i = 0; i < contents.length; i++) {
      ItemStack item = contents[i];
      if (item == null) continue;
      Material type = item.getType();
      if ((type != Material.WRITTEN_BOOK && type != Material.FILLED_MAP) || !item.hasItemMeta())
        continue;
      var meta = item.getItemMeta();
      if (!expected.equals(
          meta.getPersistentDataContainer().get(paperKey, PersistentDataType.STRING))) continue;
      papers.add(type);
      if (paper != Paper.KEEP) {
        contents[i] = null;
        continue;
      }
      meta.getPersistentDataContainer().remove(paperKey);
      meta.displayName(
          Component.text(
              "[" + hunt.rank() + "-Rank] " + hunt.contract().name() + " — Completed",
              hunt.rank().color));
      if (meta instanceof BookMeta bm) {
        var hall = guild.halls.get(hunt.hall());
        bm.addPages(
            Component.text(
                "Completed\n\n"
                    + player.getName()
                    + "\n"
                    + hunt.contract().count()
                    + " targets\n"
                    + (hall == null ? "Guild" : hall.name())
                    + "\n"
                    + java.time.LocalDate.now(java.time.ZoneOffset.UTC)
                    + "\nReputation: +"
                    + award(hunt, false)));
      }
      var souvenir = item.clone();
      souvenir.setItemMeta(meta);
      contents[i] = souvenir;
      souvenirs.put(type, souvenir);
    }
    return new Paperwork(
        papers,
        souvenirs,
        paper == Paper.RETURN
            && papers.contains(Material.WRITTEN_BOOK)
            && papers.contains(Material.FILLED_MAP));
  }

  NamespacedKey bonusKey() {
    return bonusKey;
  }

  String paperLabel(UUID id) {
    return preference(id).name();
  }

  CompletableFuture<Map<Integer, Point>> completedMaps(Executor worker) {
    return CompletableFuture.supplyAsync(
        () -> {
          var maps = new LinkedHashMap<Integer, Point>();
          journals.scan(
              player -> {
                var history = player.getConfigurationSection("history");
                if (history == null) return;
                for (var value : history.getValues(false).values()) {
                  if (value instanceof ConfigurationSection win && win.isInt("map"))
                    maps.putIfAbsent(
                        win.getInt("map"), new Point(win.getInt("x"), 0, win.getInt("z")));
                }
              });
          return maps;
        },
        worker);
  }

  void notify(Player p, Completion c) {
    if (c.reputation > 0)
      p.sendMessage(
          Component.text(
              "Guild reputation +" + c.reputation + " (" + reputation(p.getUniqueId()) + " total)",
              NamedTextColor.GOLD));
    if (c.reputation > 0 || c.before != c.after) {
      long points = reputation(p.getUniqueId());
      var reached =
          milestones.stream()
              .filter(
                  m ->
                      m.eligible(points, c.after)
                          && !m.eligible(points - c.reputation, c.before)
                          && !claimed(p, m))
              .map(Milestone::name)
              .toList();
      if (!reached.isEmpty())
        p.sendMessage(
            Component.text("You reached " + String.join(", ", reached) + ". ", NamedTextColor.GOLD)
                .append(link("Review milestones", "milestones 1")));
    }
    if (c.before == c.after) return;
    p.sendMessage(Component.text("Guild rank advanced to " + c.after + "!", c.after.color));
    if (config.getBoolean("effects.title", true))
      p.showTitle(
          Title.title(
              Component.text("Guild Rank Advanced!", NamedTextColor.GOLD),
              Component.text(c.after + "-Rank Unlocked", c.after.color)));
    if (config.getBoolean("effects.particles", true))
      p.spawnParticle(Particle.HAPPY_VILLAGER, p.getLocation().add(0, 1, 0), 30, 0.6, 0.6, 0.6, 0);
    if (config.getBoolean("effects.sound", true))
      p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
  }

  private static Component link(String text, String cmd) {
    return Component.text("[" + text + "]", NamedTextColor.DARK_GREEN)
        .clickEvent(ClickEvent.runCommand("/mam guild " + cmd));
  }

  boolean ready(Player player) {
    try {
      journals.get(player.getUniqueId());
      return true;
    } catch (PlayerJournals.Unavailable failure) {
      player.sendMessage(Component.text(failure.getMessage(), NamedTextColor.RED));
      return false;
    }
  }

  void menu(Player p) {
    if (!ready(p)) return;
    UUID id = p.getUniqueId();
    Hunt active = guild.huntFor(id);
    var desk = new GuildInventory(p, 27, "Guild Receptionist", () -> ready(p));
    var profile =
        List.of(
            Component.text(
                "Rank: "
                    + earned(id)
                    + (override(id) == null ? "" : " (access " + access(id) + ")"),
                NamedTextColor.GRAY),
            Component.text("Reputation: " + reputation(id), NamedTextColor.GRAY),
            Component.text(
                "Bounty: "
                    + (active == null
                        ? "None"
                        : active.contract().name()
                            + " ("
                            + active.rank()
                            + "-rank, "
                            + (active.complete() ? "ready to claim" : "active")
                            + ")"),
                NamedTextColor.GRAY));
    desk.getInventory()
        .setItem(4, icon(Material.WRITABLE_BOOK, p.getName(), NamedTextColor.GOLD, profile));
    desk.button(
        10,
        icon(Material.EXPERIENCE_BOTTLE, "Milestones and rewards", NamedTextColor.GOLD),
        () -> showMilestones(p, 1));
    desk.button(12, icon(Material.NAME_TAG, "Titles", NamedTextColor.AQUA), () -> showTitles(p, 1));
    desk.button(
        14,
        icon(Material.COMPASS, "Rank progression", NamedTextColor.GREEN),
        () -> openDeskService(p, "progress"));
    desk.button(
        16,
        icon(Material.BOOK, "Journal", NamedTextColor.YELLOW),
        () -> openDeskService(p, "journal"));
    desk.button(
        20,
        icon(Material.PAPER, "Paperwork", NamedTextColor.WHITE),
        () -> openDeskService(p, "paperwork"));
    desk.button(
        24,
        icon(Material.PLAYER_HEAD, "Guild party", NamedTextColor.GREEN),
        () -> {
          p.closeInventory();
          p.performCommand("mam party");
        });
    desk.open(p);
  }

  private void openDeskService(Player p, String service) {
    p.closeInventory();
    command(p, new String[] {service});
  }

  void command(Player p, String[] args) {
    UUID id = p.getUniqueId();
    String op = args.length == 0 ? "menu" : args[0];
    try {
      switch (op) {
        case "menu" -> menu(p);
        case "progress" ->
            GuildDialogs.show(
                p,
                "Guild Rank Progression",
                List.of(
                    Component.text(
                        "Rank: " + earned(id) + "\nAccess: " + access(id) + "\n\n" + progress(id),
                        NamedTextColor.BLACK)),
                true);
        case "paperwork" -> {
          if (args.length == 2) {
            Paper value = Paper.valueOf(args[1].toUpperCase(Locale.ROOT));
            journals.change(id, state -> state.set("paperwork", value.name()));
          }
          GuildDialogs.show(
              p,
              "Paperwork Preferences",
              List.of(
                  Component.text("Current: " + preference(id) + "\n\n", NamedTextColor.BLACK)
                      .append(
                          Component.text(
                              "Keep: retain commemorative items.\nReturn: hand in carried papers. The book and map together earn +"
                                  + paperworkBonus
                                  + " reputation.\nArchive: keep only the journal record.\n\n"))
                      .append(link("Keep souvenirs", "paperwork KEEP"))
                      .append(Component.text("\n"))
                      .append(link("Return both (+" + paperworkBonus + " rep)", "paperwork RETURN"))
                      .append(Component.text("\n"))
                      .append(link("Archive", "paperwork ARCHIVE"))),
              true,
              plugin.canReturnToBoard(p)
                  ? List.of(GuildDialogs.command("Back to bounty board", "/mam bounty board"))
                  : List.of());
        }
        case "milestones" -> showMilestones(p, page(args));
        case "reward" -> {
          if (args.length == 2 || args.length == 3) {
            int returnPage = args.length == 3 ? Math.max(1, Integer.parseInt(args[2])) : 1;
            claimMilestone(p, args[1], plugin.deliveries);
            showMilestones(p, returnPage);
          }
        }
        case "titles" -> showTitles(p, page(args));
        case "title" -> {
          if (args.length == 2) {
            GuildTitle selected = selectTitle(p, args[1]);
            showTitles(p, selected == null ? 1 : titlePage(selected));
          }
        }
        case "journal" -> journal(p, page(args));
        default -> menu(p);
      }
    } catch (IOException | IllegalArgumentException | PlayerJournals.Unavailable e) {
      p.sendMessage(Component.text("Guild: " + e.getMessage(), NamedTextColor.RED));
    }
  }

  private int page(String[] args) {
    return args.length > 1 ? Math.max(1, Integer.parseInt(args[1])) : 1;
  }

  private boolean claimed(Player p, Milestone m) {
    return p.getPersistentDataContainer()
        .has(MarkAndMantle.guildKey("milestone-" + m.id), PersistentDataType.BYTE);
  }

  private Milestone milestone(String id) {
    return milestones.stream()
        .filter(m -> m.id.equals(id))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown milestone " + id));
  }

  private boolean milestoneEligible(UUID id, Milestone m) {
    return m.eligible(reputation(id), earned(id));
  }

  private record RewardView(List<ItemStack> items, int xp, boolean claimed, boolean available) {
    String status() {
      return claimed ? "Claimed" : available ? "Available" : "Locked";
    }

    NamedTextColor color() {
      return claimed ? NamedTextColor.GRAY : available ? NamedTextColor.GREEN : NamedTextColor.RED;
    }
  }

  private RewardView rewardFor(Player p, Milestone m) {
    UUID owner = p.getUniqueId();
    var saved = plugin.deliveries.get("milestone-" + m.id, null, owner);
    return new RewardView(
        saved == null ? m.items : saved.items(),
        saved == null ? m.xp : saved.xp(),
        claimed(p, m),
        saved != null || milestoneEligible(owner, m));
  }

  private List<Component> milestoneRequirements(UUID owner, Milestone m) {
    return List.of(
        Component.text(
            "Reputation: " + m.reputation + " (you: " + reputation(owner) + ")",
            NamedTextColor.GRAY),
        Component.text(
            "Earned rank: " + earned(owner) + " / " + m.requiredRank, NamedTextColor.GRAY));
  }

  private List<GuildTitle> milestoneTitles(Milestone m) {
    if (!config.getBoolean("titles.enabled", true)) return List.of();
    return titles.stream().filter(t -> t.milestone == m).toList();
  }

  private List<Component> titleNames(List<GuildTitle> linked) {
    return linked.stream()
        .<Component>map(t -> Component.text("Title • " + t.name, t.color))
        .toList();
  }

  private void showMilestones(Player p, int page) {
    int total = pages(milestones.size()), current = Math.clamp(page, 1, total);
    var menu = new GuildInventory(p, 54, "Guild Milestones · " + current, () -> ready(p));
    int first = (current - 1) * PAGE_SIZE;
    for (int slot = 0; slot < PAGE_SIZE && first + slot < milestones.size(); slot++) {
      Milestone m = milestones.get(first + slot);
      RewardView reward = rewardFor(p, m);
      var lore = new ArrayList<>(milestoneRequirements(p.getUniqueId(), m));
      int shown = Math.min(3, reward.items.size());
      lore.addAll(MilestoneItems.preview(reward.items.subList(0, shown)));
      if (shown < reward.items.size())
        lore.add(
            Component.text(
                "+" + (reward.items.size() - shown) + " more reward stacks", NamedTextColor.GRAY));
      lore.addAll(titleNames(milestoneTitles(m)));
      lore.add(Component.text("XP: " + reward.xp, NamedTextColor.GREEN));
      lore.add(Component.text(reward.status(), reward.color()));
      lore.add(Component.text("Click to inspect rewards", NamedTextColor.YELLOW));
      Material material =
          reward.items.isEmpty() ? Material.EXPERIENCE_BOTTLE : reward.items.getFirst().getType();
      menu.button(
          slot, icon(material, m.name, reward.color(), lore), () -> showReward(p, m, current, 1));
    }
    if (milestones.isEmpty())
      menu.getInventory()
          .setItem(22, icon(Material.PAPER, "No milestones available", NamedTextColor.GRAY));
    menu.navigation(
        current, total, "Back to Guild", () -> menu(p), next -> showMilestones(p, next));
    menu.button(
        53, icon(Material.NAME_TAG, "Guild titles", NamedTextColor.AQUA), () -> showTitles(p, 1));
    menu.open(p);
  }

  private void showReward(Player p, Milestone m, int milestonePage, int page) {
    RewardView reward = rewardFor(p, m);
    int total = pages(reward.items.size()), current = Math.clamp(page, 1, total);
    var menu = new GuildInventory(p, 54, "Reward · " + m.name, () -> ready(p));
    int first = (current - 1) * PAGE_SIZE;
    for (int slot = 0; slot < PAGE_SIZE && first + slot < reward.items.size(); slot++)
      menu.getInventory().setItem(slot, reward.items.get(first + slot).clone());

    menu.navigation(
        current,
        total,
        "Back to milestones",
        () -> showMilestones(p, milestonePage),
        next -> showReward(p, m, milestonePage, next));
    menu.getInventory()
        .setItem(
            46,
            icon(
                Material.EXPERIENCE_BOTTLE,
                reward.xp + " XP",
                NamedTextColor.GREEN,
                milestoneRequirements(p.getUniqueId(), m)));
    var linked = milestoneTitles(m);
    if (!linked.isEmpty()) {
      menu.button(
          47,
          icon(Material.NAME_TAG, "Guild titles", NamedTextColor.AQUA, titleNames(linked)),
          () -> showTitles(p, titlePage(linked.getFirst())));
    }
    if (reward.available && !reward.claimed) {
      menu.button(
          53,
          icon(Material.LIME_DYE, "Claim reward", NamedTextColor.GREEN),
          () -> {
            claimMilestone(p, m.id, plugin.deliveries);
            showMilestones(p, milestonePage);
          });
    } else {
      menu.getInventory()
          .setItem(
              53,
              icon(
                  Material.GRAY_DYE,
                  reward.status(),
                  reward.color(),
                  milestoneRequirements(p.getUniqueId(), m)));
    }
    menu.open(p);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void guildClick(InventoryClickEvent event) {
    if (!(event.getView().getTopInventory().getHolder(false) instanceof GuildInventory menu))
      return;
    event.setCancelled(true);
    if (event.getClick() != ClickType.LEFT
        || !(event.getWhoClicked() instanceof Player p)
        || !menu.owner.equals(p.getUniqueId())
        || !p.hasPermission(MarkAndMantle.USE_PERMISSION)) return;
    int slot = event.getRawSlot();
    GuildInventory.Action action = menu.action(slot);
    if (action == null) return;
    Bukkit.getScheduler()
        .runTask(
            plugin,
            () -> {
              if (!p.isOnline()
                  || !p.hasPermission(MarkAndMantle.USE_PERMISSION)
                  || p.getOpenInventory().getTopInventory().getHolder(false) != menu
                  || menu.action(slot) != action
                  || !menu.canUse.getAsBoolean()) return;
              try {
                action.run();
              } catch (IOException
                  | IllegalArgumentException
                  | PlayerJournals.Unavailable failure) {
                p.sendMessage(Component.text("Guild: " + failure.getMessage(), NamedTextColor.RED));
              }
            });
  }

  @EventHandler
  public void guildDrag(InventoryDragEvent event) {
    if (event.getView().getTopInventory().getHolder(false) instanceof GuildInventory)
      event.setCancelled(true);
  }

  void claimMilestone(Player p, String id, DeliveryJournal deliveries) throws IOException {
    if (!GuildAccess.canTransact(p))
      throw new IllegalArgumentException("You cannot claim a milestone right now.");
    Milestone m = milestone(id);
    if (claimed(p, m)) throw new IllegalArgumentException("You already claimed " + m.name);
    String kind = "milestone-" + m.id;
    UUID owner = p.getUniqueId();
    var delivery = deliveries.get(kind, null, owner);
    if (delivery == null) {
      if (!milestoneEligible(owner, m))
        throw new IllegalArgumentException(
            "Milestone requires " + m.reputation + " reputation and earned rank " + m.requiredRank);
      if (MarkAndMantle.withRewards(p.getInventory().getStorageContents(), m.items) == null) {
        throw new IllegalArgumentException("Make room for the milestone reward");
      }
      delivery = deliveries.stage(p, kind, null, owner, m.items, m.xp);
    }
    if (!deliveries.apply(p, delivery))
      throw new IllegalArgumentException("Make room for the saved milestone reward");
    p.sendMessage(Component.text("Milestone claimed: " + m.name, NamedTextColor.GOLD));
  }

  private int titlePage(GuildTitle title) {
    for (int i = 0; i < titles.size(); i++) if (titles.get(i) == title) return i / PAGE_SIZE + 1;
    return 1;
  }

  private GuildTitle selectTitle(Player p, String selected) throws IOException {
    UUID id = p.getUniqueId();
    GuildTitle title = titleById.get(selected);
    if (!"none".equals(selected) && (title == null || !unlocked(id, title)))
      throw new IllegalArgumentException("Title not unlocked");
    journals.change(
        id,
        state -> {
          state.set("selected-title", title == null ? null : title.id);
          if (title != null) state.set("unlocked." + title.id, true);
        });
    trackTitle(p);
    return title;
  }

  private List<Component> titleRequirements(UUID id, GuildTitle t) {
    var rules = new ArrayList<String>();
    var r = t.rule;
    if (r.contains("reputation") || t.milestone != null)
      rules.add("Reputation: " + reputation(id) + "/" + t.threshold());
    if (t.milestone != null && t.milestone.requiredRank != Rank.D)
      rules.add("Earned rank: " + earned(id) + " / " + t.milestone.requiredRank);
    var history = summary(id);
    if (r.contains("multi-target-completions"))
      rules.add("Multi-target wins: " + history.packs + "/" + r.getInt("multi-target-completions"));
    String profile = r.getString("profile");
    if (profile != null) {
      rules.add("Profile: " + profile);
      Set<String> seen = history.unique(profile);
      if (r.contains("unique-contracts"))
        rules.add("Unique contracts: " + seen.size() + "/" + r.getInt("unique-contracts"));
      if (r.getBoolean("complete-profile")) {
        var expected = catalogues.getOrDefault(profile, Set.of());
        rules.add(
            "Current collection: "
                + expected.stream().filter(seen::contains).count()
                + "/"
                + expected.size());
      }
    }
    if (r.getBoolean("complete-all-profiles"))
      rules.add(
          "Complete collections: "
              + catalogues.keySet().stream().filter(key -> full(history, key)).count()
              + "/"
              + catalogues.size());
    return rules.stream()
        .<Component>map(text -> Component.text(text, NamedTextColor.GRAY))
        .toList();
  }

  private void showTitles(Player p, int page) {
    UUID id = p.getUniqueId();
    int total = pages(titles.size()), current = Math.clamp(page, 1, total);
    int first = (current - 1) * PAGE_SIZE;
    var menu = new GuildInventory(p, 54, "Guild Titles · " + current, () -> ready(p));
    String equipped = journals.get(id).getString("selected-title");
    for (int slot = 0; slot < PAGE_SIZE && first + slot < titles.size(); slot++) {
      GuildTitle t = titles.get(first + slot);
      boolean selected = t.id.equals(equipped);
      boolean available = unlocked(id, t);
      var lore = new ArrayList<Component>();
      lore.add(Component.text(t.rule.getString("rarity", "COMMON"), t.color));
      lore.addAll(titleRequirements(id, t));
      String status = selected ? "Equipped" : available ? "Click to equip" : "Locked";
      lore.add(
          Component.text(
              status, selected || available ? NamedTextColor.GREEN : NamedTextColor.RED));
      Material material =
          selected ? Material.ENCHANTED_BOOK : available ? Material.NAME_TAG : Material.GRAY_DYE;
      menu.button(
          slot,
          icon(material, t.name, t.color, lore),
          available && !selected
              ? () -> {
                selectTitle(p, t.id);
                showTitles(p, current);
              }
              : null);
    }
    if (titles.isEmpty())
      menu.getInventory()
          .setItem(22, icon(Material.PAPER, "No titles available", NamedTextColor.GRAY));
    menu.navigation(current, total, "Back to Guild", () -> menu(p), next -> showTitles(p, next));
    menu.button(
        52,
        icon(Material.EXPERIENCE_BOTTLE, "Guild milestones", NamedTextColor.GOLD),
        () -> showMilestones(p, 1));
    menu.button(
        53,
        icon(
            Material.BARRIER,
            equipped == null ? "Your title is hidden" : "Hide title",
            NamedTextColor.YELLOW),
        equipped == null
            ? null
            : () -> {
              selectTitle(p, "none");
              showTitles(p, current);
            });
    menu.open(p);
  }

  private void journal(Player p, int page) {
    var entries = journalEntries(p.getUniqueId());
    var chapters = new ArrayList<Component>();
    for (int i = 0; i < entries.size(); i += 4)
      chapters.add(GuildDialogs.combine(entries.subList(i, Math.min(entries.size(), i + 4))));
    GuildDialogs.showAt(p, "Adventurer's Journal", chapters, page, true);
  }

  List<Component> journalEntries(UUID id) {
    var history = summary(id);
    var entries = new ArrayList<Component>();
    entries.add(
        Component.text(
            "Completed: "
                + history.completed
                + "\nTargets: "
                + history.targets
                + "\nParty wins: "
                + history.party
                + "\nSolo wins: "
                + (history.completed - history.party),
            NamedTextColor.BLACK));
    for (Rank rank : Rank.values()) {
      entries.add(
          Component.text(
              rank + "-Rank\nContracts: " + count(id, rank) + "\nTargets: " + targets(id, rank),
              NamedTextColor.BLACK));
    }
    var profiles = new TreeSet<>(catalogues.keySet());
    profiles.addAll(history.profiles.keySet());
    for (String profile : profiles) {
      var wins = history.profiles.getOrDefault(profile, Map.of());
      var ids = catalogues.get(profile);
      String collection =
          ids == null
              ? "Historical contracts"
              : ids.stream().filter(wins::containsKey).count()
                  + "/"
                  + ids.size()
                  + " current contracts";
      long total = wins.values().stream().mapToLong(w -> w.count).sum();
      entries.add(
          Component.text(
              profile + " collection\n" + collection + "\nTotal wins: " + total,
              NamedTextColor.BLACK));
      for (ContractWins win : wins.values()) {
        entries.add(
            Component.text(
                win.name
                    + "\nWins: "
                    + win.count
                    + "\nFirst: "
                    + date(win.first)
                    + "\nLatest: "
                    + date(win.latest),
                NamedTextColor.BLACK));
      }
    }
    return entries;
  }

  private String date(long time) {
    return java.time.Instant.ofEpochMilli(time)
        .atZone(java.time.ZoneOffset.UTC)
        .toLocalDate()
        .toString();
  }

  private void trackTitle(Player player) {
    UUID id = player.getUniqueId();
    if (config.getBoolean("titles.enabled", true)
        && titleById.containsKey(journals.get(id).getString("selected-title"))) {
      titleWearers.put(id, player);
    } else {
      titleWearers.remove(id);
      removeDisplay(id);
    }
  }

  private void removeDisplay(UUID id) {
    var display = displays.remove(id);
    if (display != null) display.entity().remove();
  }

  private void queueTitle(Player player) {
    UUID id = player.getUniqueId();
    journals.join(id);
    if (config.getBoolean("titles.enabled", true)) pendingTitles.put(id, player);
  }

  @EventHandler
  public void join(PlayerJoinEvent event) {
    queueTitle(event.getPlayer());
  }

  @EventHandler
  public void quit(PlayerQuitEvent event) {
    UUID id = event.getPlayer().getUniqueId();
    pendingTitles.remove(id);
    titleWearers.remove(id);
    removeDisplay(id);
    summaries.remove(id);
    journals.quit(id);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void track(PlayerTrackEntityEvent event) {
    if (event.getEntity() instanceof Player owner) {
      var display = displays.get(owner.getUniqueId());
      if (display != null && event.getPlayer() != owner && event.getPlayer().canSee(owner)) {
        event.getPlayer().showEntity(plugin, display.entity());
      }
    }
  }

  private void hideTitle(Player viewer, org.bukkit.entity.Entity entity) {
    if (entity instanceof Player owner) {
      var display = displays.get(owner.getUniqueId());
      if (display != null) viewer.hideEntity(plugin, display.entity());
    }
  }

  @EventHandler
  public void untrack(PlayerUntrackEntityEvent event) {
    hideTitle(event.getPlayer(), event.getEntity());
  }

  @EventHandler
  public void hidden(PlayerHideEntityEvent event) {
    hideTitle(event.getPlayer(), event.getEntity());
  }

  void start() {
    Bukkit.getPluginManager().registerEvents(this, plugin);
    for (World w : Bukkit.getWorlds())
      for (TextDisplay d : w.getEntitiesByClass(TextDisplay.class))
        if (d.getPersistentDataContainer().has(titleKey)) d.remove();
    Bukkit.getOnlinePlayers().forEach(this::queueTitle);
    if (config.getBoolean("titles.enabled", true))
      Bukkit.getScheduler().runTaskTimer(plugin, this::sync, 1, 2);
  }

  private void sync() {
    if (!journals.importing()) {
      for (int i = 0; i < 4 && !pendingTitles.isEmpty(); i++) {
        var next = pendingTitles.pollFirstEntry();
        try {
          trackTitle(next.getValue());
        } catch (PlayerJournals.Unavailable failure) {
          titleWearers.remove(next.getKey());
          removeDisplay(next.getKey());
        }
      }
    }
    for (var wearers = titleWearers.values().iterator(); wearers.hasNext(); ) {
      Player p = wearers.next();
      UUID id = p.getUniqueId();
      GuildTitle title;
      try {
        title = titleById.get(journals.get(id).getString("selected-title"));
        if (title == null
            || !p.hasPermission(MarkAndMantle.USE_PERMISSION)
            || p.isDead()
            || p.isSneaking()
            || p.isInvisible()
            || p.getGameMode() == GameMode.SPECTATOR
            || !unlocked(id, title)) {
          removeDisplay(id);
          continue;
        }
      } catch (PlayerJournals.Unavailable failure) {
        wearers.remove();
        removeDisplay(id);
        continue;
      }
      TitleDisplay current = displays.get(id);
      TextDisplay d = current == null ? null : current.entity();
      Location loc = p.getLocation().add(0, p.getHeight() + 0.05, 0);
      if (d == null || !d.isValid() || !d.getWorld().equals(p.getWorld())) {
        if (d != null) d.remove();
        d =
            p.getWorld()
                .spawn(
                    loc,
                    TextDisplay.class,
                    e -> {
                      e.text(Component.text(title.name, title.color));
                      e.setVisibleByDefault(false);
                      e.setPersistent(false);
                      e.setGravity(false);
                      e.setTeleportDuration(1);
                      e.setBillboard(Display.Billboard.CENTER);
                      e.setSeeThrough(false);
                      e.setShadowed(true);
                      e.setDefaultBackground(false);
                      e.setBackgroundColor(Color.fromARGB(0));
                      e.setViewRange(
                          Math.clamp(config.getInt("titles.display-distance", 32), 8, 64) / 64f);
                      e.getPersistentDataContainer()
                          .set(titleKey, PersistentDataType.BYTE, (byte) 1);
                    });
        displays.put(id, new TitleDisplay(d, title));
        for (Player viewer : p.getTrackedBy()) {
          if (viewer != p && viewer.canSee(p)) viewer.showEntity(plugin, d);
        }
      } else if (current.title() != title) {
        // Avoid decoding a TextDisplay component every two ticks for a stationary title.
        d.text(Component.text(title.name, title.color));
        displays.put(id, new TitleDisplay(d, title));
      }
      if (d.getLocation().distanceSquared(loc) > 0.0004) d.teleport(loc);
    }
  }

  void stop() {
    for (Player player : Bukkit.getOnlinePlayers())
      if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof GuildInventory)
        player.closeInventory();
    journals.close();
    pendingTitles.clear();
    displays.values().forEach(display -> display.entity().remove());
    displays.clear();
    titleWearers.clear();
    summaries.clear();
  }
}
