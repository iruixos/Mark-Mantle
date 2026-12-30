package com.iruixos.markandmantle;

import com.iruixos.markandmantle.CatalogueMigrations.Update;
import com.iruixos.markandmantle.GuildData.Contract;
import com.iruixos.markandmantle.GuildData.Rank;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Profile files are authoritative once created; legacy files are never overwritten. */
final class ProfileContracts {
  static final Set<String> ORIGINAL_PROFILES = Set.of("frontier", "badlands", "frost");
  static final List<String> DEV23_PROFILES = List.of("savannah", "coast", "mangrove-swamp");
  static final String IDENTIFIER = "[a-z0-9][a-z0-9_-]{0,63}";

  static Map<String, Map<Rank, List<Contract>>> load(MarkAndMantle plugin)
      throws IOException, InvalidConfigurationException {
    Path folder = plugin.getDataFolder().toPath();
    YamlConfiguration installedConfig = read(folder.resolve("config.yml"));
    ConfigurationSection profiles = GuildData.child(installedConfig, "profiles");
    if (profiles.getKeys(false).isEmpty())
      throw new IllegalArgumentException("Define at least one profile in config.yml");
    String revision = "profile-registry-version";
    if (installedConfig.contains(revision) && !installedConfig.isInt(revision))
      throw new IllegalArgumentException(revision + " must be an integer");
    boolean upgradeRegistry = installedConfig.getInt(revision) < 23;
    if (upgradeRegistry) {
      for (String id : DEV23_PROFILES) {
        if (!profiles.contains(id)) profiles.createSection(id);
      }
      installedConfig.set(revision, 23);
    }
    ConfigurationSection oldHud = installedConfig.getConfigurationSection("development-hud");
    boolean removeHud = oldHud != null && oldHud.contains("diagnostics");
    if (removeHud) {
      oldHud.set("diagnostics", null);
      if (oldHud.getKeys(false).isEmpty()) installedConfig.set("development-hud", null);
    }
    Map<String, Map<Rank, List<Contract>>> result = new LinkedHashMap<>();
    Map<Path, YamlConfiguration> pending = new LinkedHashMap<>();
    Map<Path, Path> renames = new LinkedHashMap<>();
    Map<Path, YamlConfiguration> encounterUpdates = new LinkedHashMap<>();
    CatalogueMigrations migrations = new CatalogueMigrations(folder);
    YamlConfiguration encounters = bundled(plugin, "encounter-defaults.yml");
    YamlConfiguration advanced = bundled(plugin, "encounter-dev9.yml");
    YamlConfiguration previousBalance = null;
    YamlConfiguration previousRoster = null;
    YamlConfiguration previousRewards = null;
    Map<Path, String> backupSuffixes = new LinkedHashMap<>();
    YamlConfiguration legacy = null;
    YamlConfiguration legacyDefaults = null;
    for (String profile : profiles.getKeys(false)) {
      validateId(profile, "profile");
      ConfigurationSection settings = GuildData.child(profiles, profile);
      Path path = folder.resolve("contracts-" + profile + ".yml");
      Path former = folder.resolve("config-" + profile + ".yml");
      boolean stock = ORIGINAL_PROFILES.contains(profile) || DEV23_PROFILES.contains(profile);
      String templateProfile = stock ? profile : "starter-template";
      String templateName = "contracts-" + templateProfile + ".yml";
      YamlConfiguration template = null;
      YamlConfiguration catalogue;
      if (Files.exists(path)) {
        catalogue = read(path);
        if (Files.exists(former)) {
          plugin
              .getLogger()
              .warning(
                  "Both "
                      + former.getFileName()
                      + " and "
                      + path.getFileName()
                      + " exist. Using "
                      + path.getFileName()
                      + "; the old file is retained for manual review.");
        }
      } else if (Files.exists(former)) {
        // Preserve the complete existing file (including comments and custom entries).
        catalogue = read(former);
        renames.put(former, path);
      } else {
        boolean hasLegacyLists = false;
        for (Rank rank : Rank.values()) hasLegacyLists |= settings.contains(rank.name());
        // Before dev.23 a legacy list under one of the new IDs belonged to a custom profile.
        if (hasLegacyLists && !ORIGINAL_PROFILES.contains(profile)) {
          templateProfile = "starter-template";
          templateName = "contracts-starter-template.yml";
        }
        template = bundled(plugin, templateName);
        if (hasLegacyLists && Files.exists(folder.resolve("contracts.yml"))) {
          if (legacy == null) legacy = read(folder.resolve("contracts.yml"));
          if (legacyDefaults == null) legacyDefaults = bundled(plugin, "legacy-contracts.yml");
          catalogue = migrate(profile, settings, legacy, legacyDefaults, template);
        } else {
          if (hasLegacyLists)
            throw new IllegalArgumentException(
                "Missing contracts.yml for legacy profile " + profile);
          catalogue = template;
        }
        pending.put(path, catalogue);
      }
      boolean freshTemplate = catalogue == template;
      boolean packsChanged =
          migrations.schedule(Update.PACKS, profile, freshTemplate)
              && addMissing(catalogue, GuildData.child(encounters, profile));
      boolean advancedChanged =
          migrations.schedule(Update.ADVANCED, profile, freshTemplate)
              && addMissing(catalogue, GuildData.child(advanced, profile));
      // Change the stock species first so a direct upgrade from dev.17 also matches the new gear
      // template.
      boolean captainChanged =
          migrations.schedule(Update.CAPTAIN, profile, freshTemplate)
              && upgradeRavineCaptain(catalogue);
      boolean gearChanged = false;
      boolean balanceChanged = false;
      boolean updateGear = migrations.schedule(Update.GEAR, profile, freshTemplate);
      boolean updateBalance = migrations.schedule(Update.A_COMBAT, profile, freshTemplate);
      boolean updateRoster = migrations.schedule(Update.BOUNTY_BALANCE, profile, freshTemplate);
      boolean updateRewards = migrations.schedule(Update.BOUNTY_REWARDS, profile, freshTemplate);
      boolean rosterChanged = false;
      boolean rewardsChanged = false;
      ConfigurationSection prior = null;
      if (!freshTemplate && (updateBalance || updateRoster)) {
        if (previousRoster == null)
          previousRoster = bundled(plugin, "migrations/1.1.1.yml");
        prior = CatalogueBalance.previous(previousRoster, templateProfile);
      }
      if (!freshTemplate && (updateGear || updateBalance)) {
        if (previousBalance == null)
          previousBalance = bundled(plugin, "migrations/rc21-a-rank.yml");
        var previous = GuildData.child(previousBalance, "profiles." + templateProfile);
        var previousKits = GuildData.child(previousBalance, "kits");
        if (updateGear) gearChanged = upgradeSingleTargetGear(catalogue, previous, previousKits);
        if (updateBalance) {
          balanceChanged = upgradeARank(catalogue, previous, previousKits, prior);
        }
      }
      if (!freshTemplate && (updateRoster || updateRewards)) {
        if (template == null) template = bundled(plugin, templateName);
        if (ORIGINAL_PROFILES.contains(profile)) {
          addMissing(template, GuildData.child(encounters, profile));
          addMissing(template, GuildData.child(advanced, profile));
        }
        if (updateRoster) rosterChanged = CatalogueBalance.upgrade(catalogue, prior, template);
        if (updateRewards) {
          if (previousRewards == null)
            previousRewards = bundled(plugin, "migrations/1.1.2-rewards.yml");
          rewardsChanged = CatalogueBalance.upgradeRewards(catalogue, previousRewards, template);
        }
      }
      if (!pending.containsKey(path)
          && (packsChanged || advancedChanged || captainChanged || gearChanged || balanceChanged
              || rosterChanged || rewardsChanged)) {
        encounterUpdates.put(path, catalogue);
        if (captainChanged) backupSuffixes.put(path, ".pre-dev18.1");
        else if (gearChanged) backupSuffixes.put(path, ".pre-dev18");
        else if (advancedChanged) backupSuffixes.put(path, ".pre-dev9");
        else if (!packsChanged && balanceChanged) backupSuffixes.put(path, ".pre-rc22");
        else if (!packsChanged && rosterChanged) backupSuffixes.put(path, ".pre-1.1.2");
        else if (!packsChanged && rewardsChanged) backupSuffixes.put(path, ".pre-1.1.3");
      }
      try {
        result.put(profile, parse(profile, catalogue));
      } catch (IllegalArgumentException error) {
        throw new IllegalArgumentException(path.getFileName() + ": " + error.getMessage(), error);
      }
    }
    // Validate all catalogues before renaming or creating any files. Never replace an existing
    // destination.
    for (var entry : renames.entrySet()) {
      Files.move(entry.getKey(), entry.getValue());
      DurableFiles.syncDirectory(folder);
      plugin
          .getLogger()
          .info(
              "Renamed " + entry.getKey().getFileName() + " to " + entry.getValue().getFileName());
    }
    // Secure every original before replacing the first catalogue. If a backup cannot be
    // written, all reward lists are still intact. An interrupted update can reuse matching copies.
    migrations.backupLedger(plugin.getLogger());
    Map<Path, Path> backups = new LinkedHashMap<>();
    for (Path path : encounterUpdates.keySet()) {
      String suffix = backupSuffixes.getOrDefault(path, ".pre-dev5");
      backups.put(path, DurableFiles.backup(path, path.resolveSibling(path.getFileName() + suffix)));
    }
    for (var entry : pending.entrySet()) {
      DurableFiles.create(entry.getKey(), temp -> entry.getValue().save(temp.toFile()));
      plugin.getLogger().info("Created " + entry.getKey().getFileName());
    }
    for (var entry : encounterUpdates.entrySet()) {
      Path path = entry.getKey();
      Path backup = backups.get(path);
      GuildData.saveYaml(entry.getValue(), path);
      plugin
          .getLogger()
          .info("Updated " + path.getFileName() + ". Backup: " + backup.getFileName());
    }
    boolean migrated = false;
    for (String profile : profiles.getKeys(false)) {
      ConfigurationSection settings = GuildData.child(profiles, profile);
      for (Rank rank : Rank.values()) {
        if (settings.isList(rank.name())) {
          settings.set(rank.name(), null);
          migrated = true;
        }
      }
    }
    if (migrated) {
      DurableFiles.backup(folder.resolve("config.yml"), folder.resolve("config.yml.pre-dev46"));
      installedConfig.setComments(
          "profiles",
          List.of(
              "Each profile has a separate contracts-<profile>.yml.",
              "Add a lowercase profile ID here and restart to generate a starter catalogue."));
    }
    boolean updatedComments = updateComments(installedConfig, "profiles");
    for (String profile : profiles.getKeys(false))
      updatedComments |= updateComments(profiles, profile);
    if (upgradeRegistry || migrated || updatedComments || removeHud) {
      Path config = folder.resolve("config.yml");
      if (!migrated) DurableFiles.backup(config, folder.resolve("config.yml.pre-1.1.3"));
      GuildData.saveYaml(installedConfig, config);
    }
    migrations.commit(plugin.getLogger());
    if (migrated)
      plugin
          .getLogger()
          .info(
              "Migrated legacy profile lists; original config.yml and contracts.yml retained as backups.");
    return result;
  }

  private static boolean addMissing(
      ConfigurationSection catalogue, ConfigurationSection additions) {
    boolean changed = false;
    for (String id : additions.getKeys(false)) {
      if (catalogue.contains(id)) continue;
      copy(GuildData.child(additions, id), catalogue.createSection(id));
      changed = true;
    }
    return changed;
  }

  static boolean upgradeRavineCaptain(ConfigurationSection catalogue) {
    ConfigurationSection captain = catalogue.getConfigurationSection("ravine-captain");
    if (captain == null
        || captain.contains("companions")
        || !"VINDICATOR".equals(captain.getString("mob"))) return false;
    Object rank = captain.get("rank");
    if (!"A".equals(rank) && !List.of("A").equals(rank)) return false;
    captain.set("mob", "HUSK");
    return true;
  }

  private static boolean upgradeSingleTargetGear(
      ConfigurationSection catalogue,
      ConfigurationSection template,
      ConfigurationSection previousKits) {
    boolean changed = false;
    for (String id : template.getKeys(false)) {
      ConfigurationSection stock = template.getConfigurationSection(id);
      ConfigurationSection entry = catalogue.getConfigurationSection(id);
      if (stock == null
          || !stock.isString("kit")
          || stock.contains("companions")
          || entry == null
          || entry.contains("companions")) continue;
      Object rank = entry.get("rank");
      if (!("A".equals(rank) || List.of("A").equals(rank))
          || !stock.getString("mob").equals(entry.getString("mob"))) continue;

      String equipment = "combat.equipment.";
      ConfigurationSection stockKit = GuildData.child(previousKits, stock.getString("kit"));
      ConfigurationSection chest = entry.getConfigurationSection(equipment + "chestplate");
      if ("DIAMOND_CHESTPLATE".equals(stockKit.getString("chestplate.material"))
          && chest != null
          && chest.getValues(false).equals(Map.of("material", "IRON_CHESTPLATE"))) {
        chest.set("material", "DIAMOND_CHESTPLATE");
        changed = true;
      }
      ConfigurationSection hand = entry.getConfigurationSection(equipment + "main-hand");
      if (stockKit.getInt("main-hand.enchantments.minecraft:power") == 2
          && hand != null
          && "BOW".equals(hand.getString("material"))
          && hand.getKeys(false).equals(Set.of("material", "enchantments"))) {
        ConfigurationSection enchants = hand.getConfigurationSection("enchantments");
        if (enchants != null && enchants.getValues(false).equals(Map.of("minecraft:power", 1))) {
          enchants.set("minecraft:power", 2);
          changed = true;
        }
      }
    }
    return changed;
  }

  private static boolean upgradeARank(
      ConfigurationSection catalogue,
      ConfigurationSection previous,
      ConfigurationSection previousKits,
      ConfigurationSection published) {
    boolean changed = false;
    for (String id : previous.getKeys(false)) {
      ConfigurationSection entry = catalogue.getConfigurationSection(id);
      ConfigurationSection updated = published.getConfigurationSection(id);
      ConfigurationSection old = GuildData.child(previous, id);
      if (entry == null
          || updated == null
          || !"A".equals(updated.get("rank"))
          || !("A".equals(entry.get("rank")) || List.of("A").equals(entry.get("rank")))
          || !old.getString("mob").equals(entry.getString("mob"))
          || entry.contains("companions") != old.contains("companions")) continue;
      changed |= upgradeMember(entry, old, previousKits, updated);
      ConfigurationSection group = old.getConfigurationSection("companions");
      if (group == null) continue;
      for (String key : group.getKeys(false)) {
        String path = "companions." + key;
        var member = entry.getConfigurationSection(path);
        var newMember = updated.getConfigurationSection(path);
        var oldMember = GuildData.child(group, key);
        if (member != null
            && newMember != null
            && oldMember.getString("mob").equals(member.getString("mob"))) {
          changed |= upgradeMember(member, oldMember, previousKits, newMember);
        }
      }
    }
    return changed;
  }

  private static boolean upgradeMember(
      ConfigurationSection entry,
      ConfigurationSection old,
      ConfigurationSection previousKits,
      ConfigurationSection updated) {
    boolean changed = false;
    for (String stat : List.of("health", "attack-damage", "ranged-damage")) {
      String path = "combat." + stat;
      if (entry.get(path) instanceof Number installed
          && old.get(stat) instanceof Number original
          && updated.get(path) instanceof Number replacement
          && installed.doubleValue() == original.doubleValue()
          && original.doubleValue() != replacement.doubleValue()) {
        entry.set(path, replacement);
        changed = true;
      }
    }
    if (!old.isString("kit")) return changed;
    var oldKit = GuildData.child(previousKits, old.getString("kit"));
    for (String slot : oldKit.getKeys(false)) {
      String path = "combat.equipment." + slot;
      var currentGear = entry.getConfigurationSection(path);
      var oldGear = GuildData.child(oldKit, slot);
      var newGear = updated.getConfigurationSection(path);
      if (currentGear != null
          && newGear != null
          && sameSettings(currentGear, oldGear)
          && !sameSettings(newGear, oldGear)) {
        currentGear.set("material", newGear.getString("material"));
        var enchantments = newGear.getConfigurationSection("enchantments");
        if (enchantments != null) {
          for (String key : enchantments.getKeys(false)) {
            currentGear.set("enchantments." + key, enchantments.get(key));
          }
        }
        changed = true;
      }
    }
    return changed;
  }

  static boolean sameSettings(ConfigurationSection left, ConfigurationSection right) {
    if (!left.getKeys(false).equals(right.getKeys(false))) return false;
    for (String key : left.getKeys(false)) {
      if (left.get(key) instanceof ConfigurationSection child) {
        var other = right.getConfigurationSection(key);
        if (other == null || !sameSettings(child, other)) return false;
      } else if (!left.get(key).equals(right.get(key))) return false;
    }
    return true;
  }

  private static boolean updateComments(ConfigurationSection section, String path) {
    List<String> original = section.getComments(path);
    List<String> updated =
        original.stream()
            .map(
                line ->
                    line == null
                        ? null
                        : line.replace("config-<profile>.yml", "contracts-<profile>.yml"))
            .toList();
    if (original.equals(updated)) return false;
    section.setComments(path, updated);
    return true;
  }

  private static YamlConfiguration migrate(
      String profile,
      ConfigurationSection settings,
      YamlConfiguration legacy,
      YamlConfiguration legacyDefaults,
      YamlConfiguration template) {
    YamlConfiguration output = new YamlConfiguration();
    output
        .options()
        .setHeader(
            List.of(
                "Migrated bounty catalogue for " + profile + ".",
                "The original contracts.yml is retained as a backup. Edit this file for future changes.",
                "Each top-level key is a stable contract ID; rank can be a single rank or a list."));
    Map<String, EnumSet<Rank>> assigned = new LinkedHashMap<>();
    for (Rank rank : Rank.values()) {
      if (!settings.isList(rank.name()))
        throw new IllegalArgumentException("Missing legacy rank list " + profile + "." + rank);
      // Preserve numeric legacy YAML keys. Bukkit silently drops non-scalar list entries.
      var ids = settings.getStringList(rank.name());
      if (ids.size() != settings.getList(rank.name()).size()) {
        throw new IllegalArgumentException("Invalid legacy contract ID in " + profile + "." + rank);
      }
      for (String id : ids) {
        validateContractId(id);
        assigned.computeIfAbsent(id, unused -> EnumSet.noneOf(Rank.class)).add(rank);
      }
    }
    for (var entry : assigned.entrySet()) {
      String id = entry.getKey();
      ConfigurationSection source = GuildData.child(legacy, id);
      ConfigurationSection target = output.createSection(id);
      copy(source, target);
      var ranks = entry.getValue().stream().map(Rank::name).toList();
      target.set("rank", ranks.size() == 1 ? ranks.getFirst() : ranks);
    }
    // Add new built-in entries without restoring old defaults deliberately removed by admins.
    // Custom legacy profiles receive generic starter entries up to ten per rank.
    Map<Rank, Integer> counts = new EnumMap<>(Rank.class);
    for (var ranks : assigned.values()) for (Rank rank : ranks) counts.merge(rank, 1, Integer::sum);
    for (String id : template.getKeys(false)) {
      if (ORIGINAL_PROFILES.contains(profile) && legacyDefaults.contains(id)) continue;
      ConfigurationSection source = GuildData.child(template, id);
      Rank rank = Rank.valueOf(GuildData.required(source, "rank"));
      if (!ORIGINAL_PROFILES.contains(profile) && counts.getOrDefault(rank, 0) >= 10) continue;
      String unique = id;
      for (int suffix = 2; output.contains(unique); suffix++) unique = id + "-" + suffix;
      copy(source, output.createSection(unique));
      counts.merge(rank, 1, Integer::sum);
    }
    return output;
  }

  private static Map<Rank, List<Contract>> parse(String profile, YamlConfiguration yaml) {
    Map<Rank, List<Contract>> pool = new EnumMap<>(Rank.class);
    for (Rank rank : Rank.values()) pool.put(rank, new ArrayList<>());
    for (String id : yaml.getKeys(false)) {
      validateContractId(id);
      ConfigurationSection section = GuildData.child(yaml, id);
      try {
        List<String> labels =
            section.isList("rank")
                ? GuildData.savedList(section, "rank", String.class)
                : List.of(GuildData.required(section, "rank"));
        if (labels.isEmpty()) throw new IllegalArgumentException("rank list is empty");
        EnumSet<Rank> ranks = EnumSet.noneOf(Rank.class);
        for (String label : labels) ranks.add(Rank.valueOf(label));
        for (Rank rank : ranks)
          pool.get(rank).add(Contract.read(section, profile + "/" + id, rank));
      } catch (IllegalArgumentException error) {
        throw new IllegalArgumentException("Contract " + id + ": " + error.getMessage(), error);
      }
    }
    for (Rank rank : Rank.values()) {
      if (pool.get(rank).isEmpty())
        throw new IllegalArgumentException("Profile " + profile + " is missing rank " + rank);
      pool.put(rank, List.copyOf(pool.get(rank)));
    }
    return Map.copyOf(pool);
  }

  private static void validateId(String id, String kind) {
    if (!id.matches(IDENTIFIER))
      throw new IllegalArgumentException(
          "Invalid "
              + kind
              + " ID: "
              + id
              + " (use lowercase letters, digits, hyphens or underscores; max 64 characters)");
  }

  private static void validateContractId(String id) {
    // Legacy IDs were arbitrary YAML keys. Preserve them unless ambiguous in a scoped ID/YAML path.
    if (id.isBlank()
        || id.indexOf('.') >= 0
        || id.indexOf('/') >= 0
        || id.chars().anyMatch(Character::isISOControl)) {
      throw new IllegalArgumentException("Invalid contract ID: " + id);
    }
  }

  private static YamlConfiguration read(Path path)
      throws IOException, InvalidConfigurationException {
    YamlConfiguration yaml = new YamlConfiguration();
    yaml.options().parseComments(true);
    yaml.load(path.toFile());
    return yaml;
  }

  private static YamlConfiguration bundled(MarkAndMantle plugin, String name)
      throws IOException, InvalidConfigurationException {
    YamlConfiguration yaml = new YamlConfiguration();
    yaml.options().parseComments(true);
    try (var input = plugin.getResource(name)) {
      if (input == null) throw new IOException("Missing bundled resource " + name);
      try (var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
        yaml.load(reader);
      }
    }
    return yaml;
  }

  static void copy(ConfigurationSection source, ConfigurationSection target) {
    for (String key : source.getKeys(false)) {
      ConfigurationSection child = source.getConfigurationSection(key);
      if (child != null) copy(child, target.createSection(key));
      else target.set(key, source.get(key));
      target.setComments(key, source.getComments(key));
      target.setInlineComments(key, source.getInlineComments(key));
    }
  }
}
