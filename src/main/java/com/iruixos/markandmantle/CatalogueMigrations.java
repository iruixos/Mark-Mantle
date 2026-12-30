package com.iruixos.markandmantle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Logger;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Records which one-time catalogue updates each profile has already received. */
final class CatalogueMigrations {
  enum Update {
    PACKS("encounter-packs", ".encounters-dev5-"),
    ADVANCED("advanced-encounters", ".encounters-dev9-"),
    CAPTAIN("ravine-captain", ".ravine-captain-dev18-1-"),
    GEAR("a-rank-equipment", ".balance-dev18-"),
    A_COMBAT("a-rank-combat-rc22", null),
    BOUNTY_BALANCE("bounty-balance-1-1-2", null),
    BOUNTY_REWARDS("bounty-rewards-1-1-3", null);

    final String key;
    final String legacyPrefix;

    Update(String key, String legacyPrefix) {
      this.key = key;
      this.legacyPrefix = legacyPrefix;
    }

    boolean appliesTo(String profile) {
      return switch (this) {
        case PACKS, ADVANCED -> ProfileContracts.ORIGINAL_PROFILES.contains(profile);
        case CAPTAIN -> profile.equals("frontier") || profile.equals("frost");
        case GEAR -> !ProfileContracts.DEV23_PROFILES.contains(profile);
        case A_COMBAT, BOUNTY_BALANCE, BOUNTY_REWARDS -> true;
      };
    }
  }

  private final Path file;
  private final YamlConfiguration state = new YamlConfiguration();
  private final EnumMap<Update, Set<String>> completed = new EnumMap<>(Update.class);
  private final List<Path> oldFiles = new ArrayList<>();
  private boolean changed;
  private boolean upgradingRewards;

  CatalogueMigrations(Path folder) throws IOException, InvalidConfigurationException {
    file = folder.resolve("migrations").resolve("catalogues.yml");
    boolean existing = !Files.notExists(file, LinkOption.NOFOLLOW_LINKS);
    if (existing) {
      state.load(file.toFile());
      if (!Integer.valueOf(1).equals(state.get("version"))) {
        throw new InvalidConfigurationException("Unknown catalogue migration version in " + file);
      }
    }
    for (Update update : Update.values()) {
      Set<String> profiles = new TreeSet<>();
      completed.put(update, profiles);
      if (!existing) continue;
      // The original ledger had every marker-based update. Later updates can be absent.
      if (update.legacyPrefix == null && !state.contains(update.key)) continue;
      if (!(state.get(update.key) instanceof List<?> entries)) {
        throw new InvalidConfigurationException(
            "Expected a profile list for " + update.key + " in " + file);
      }
      for (Object entry : entries) {
        if (!(entry instanceof String profile)
            || !profile.matches(ProfileContracts.IDENTIFIER)
            || !update.appliesTo(profile)) {
          throw new InvalidConfigurationException(
              "Invalid profile for " + update.key + " in " + file);
        }
        profiles.add(profile);
      }
    }
    // Disabled profiles can still own markers. Keep their history for when they are enabled again.
    try (var entries = Files.newDirectoryStream(folder, ".*")) {
      for (Path path : entries) importMarker(path);
    }
  }

  private void importMarker(Path path) throws IOException {
    String name = path.getFileName().toString();
    for (Update update : Update.values()) {
      if (update.legacyPrefix == null || !name.startsWith(update.legacyPrefix)) continue;
      String profile = name.substring(update.legacyPrefix.length());
      if (!profile.matches(ProfileContracts.IDENTIFIER) || !update.appliesTo(profile)) return;
      // RC1 treated an existing marker name as completed. Only its empty regular files belong to
      // cleanup.
      if (!Files.notExists(path)) {
        changed |= completed.get(update).add(profile);
        if (isEmptyMarker(path)) oldFiles.add(path);
      }
      return;
    }
  }

  private static boolean isEmptyMarker(Path path) throws IOException {
    try {
      var attributes =
          Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      return attributes.isRegularFile() && attributes.size() == 0;
    } catch (NoSuchFileException gone) {
      return false;
    }
  }

  /**
   * Stage completion in memory. A freshly regenerated stock template still needs its bundled packs.
   */
  boolean schedule(Update update, String profile, boolean freshTemplate) {
    if (!update.appliesTo(profile)) return false;
    boolean added = completed.get(update).add(profile);
    changed |= added;
    if (update == Update.BOUNTY_REWARDS && added && !freshTemplate) upgradingRewards = true;
    return added || freshTemplate;
  }

  void backupLedger(Logger logger) throws IOException {
    if (!upgradingRewards || Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return;
    Path backup = DurableFiles.backup(file, file.resolveSibling("catalogues.yml.pre-1.1.3"));
    logger.info("Backed up the catalogue migration record to migrations/" + backup.getFileName());
  }

  void commit(Logger logger) throws IOException {
    if (changed) {
      state.set("version", 1);
      completed.forEach((update, profiles) -> state.set(update.key, List.copyOf(profiles)));
      DurableFiles.directory(file.getParent());
      GuildData.saveYaml(state, file);
    } else if (!oldFiles.isEmpty()) {
      // The previous startup may have stopped just after publishing the migration record.
      DurableFiles.syncDirectory(file.getParent());
    }
    for (Path marker : oldFiles) {
      try {
        if (isEmptyMarker(marker)) DurableFiles.retire(marker);
      } catch (IOException failure) {
        logger.warning(
            "Catalogue update recorded. Could not remove "
                + marker.getFileName()
                + " on this startup ("
                + failure.getMessage()
                + ")");
      }
    }
  }
}
