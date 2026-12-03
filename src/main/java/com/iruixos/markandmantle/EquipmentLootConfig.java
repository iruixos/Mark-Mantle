package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Rank;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

record EquipmentLootConfig(BountyLoot catalogue, String warning) {
    private static final String FILE = "equipment-loot.yml";
    private static final String SNAPSHOT = "equipment-loot.last-good.yml";

    static EquipmentLootConfig load(MarkAndMantle plugin, RecyclingGear issuer)
            throws IOException, InvalidConfigurationException {
        Path file = plugin.getDataFolder().toPath().resolve(FILE);
        if (Files.notExists(file)) plugin.saveResource(FILE, false);
        var defaults = new YamlConfiguration();
        try (var reader = new InputStreamReader(plugin.getResource(FILE), StandardCharsets.UTF_8)) {
            defaults.load(reader);
        }
        Path snapshot = file.resolveSibling(SNAPSHOT);
        var config = new YamlConfiguration();
        String source;
        boolean migrated;
        BountyLoot catalogue;
        try {
            source = Files.readString(file);
            config.loadFromString(source);
            migrated = migrate(config, defaults);
            catalogue = BountyLoot.load(config, issuer);
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException invalid) {
            return recover(snapshot, defaults, issuer, invalid, plugin.getLogger());
        }
        if (migrated) {
            source = config.saveToString();
            // Windows cannot open a directory for the POSIX publication flush.
            if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) GuildData.saveYaml(config, file);
            else writeConfiguration(file, source);
        }
        try {
            writeConfiguration(snapshot, source);
        } catch (IOException failure) {
            plugin.getLogger().warning("Loaded " + FILE + " but could not update " + SNAPSHOT + ": " + failure);
        }
        return new EquipmentLootConfig(catalogue, null);
    }

    private static EquipmentLootConfig recover(Path snapshot, YamlConfiguration defaults, RecyclingGear issuer,
                                              Exception invalid, Logger log) {
        log.warning("Could not use " + FILE + ": " + invalid.getMessage());
        BountyLoot catalogue = null;
        String source = SNAPSHOT;
        if (!Files.notExists(snapshot)) {
            try {
                var previous = new YamlConfiguration();
                previous.load(snapshot.toFile());
                migrate(previous, defaults);
                catalogue = BountyLoot.load(previous, issuer);
            } catch (IOException | InvalidConfigurationException | IllegalArgumentException rejected) {
                log.warning("Could not use " + SNAPSHOT + ": " + rejected.getMessage());
            }
        }
        if (catalogue == null) {
            catalogue = BountyLoot.load(defaults, issuer);
            source = "the bundled defaults";
        }
        String detail = invalid.getMessage() == null ? invalid.getClass().getSimpleName()
                : invalid.getMessage().lines().findFirst().orElse("Invalid equipment loot");
        if (detail.length() > 200) detail = detail.substring(0, 197) + "...";
        String warning = "Equipment rewards are using " + source + ". " + detail + ". Fix " + FILE
                + " and restart Paper. See the console for details.";
        log.warning(warning);
        return new EquipmentLootConfig(catalogue, warning);
    }

    // Publish only the exact settings we validated. A concurrent edit to the live file must not enter the backup.
    private static void writeConfiguration(Path destination, String source) throws IOException {
        byte[] contents = source.getBytes(StandardCharsets.UTF_8);
        if (Files.isRegularFile(destination) && Arrays.equals(Files.readAllBytes(destination), contents)) return;
        Path temp = Files.createTempFile(destination.getParent(), ".equipment-loot-", ".tmp");
        try {
            Files.write(temp, contents);
            DurableFiles.syncFile(temp);
            Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static boolean migrate(YamlConfiguration config, YamlConfiguration defaults) {
        int titleVersion = config.getInt("default-title-version");
        boolean changed = titleVersion < 2;
        if (changed) {
            BountyLoot.updateDefaultStyle(config, defaults, titleVersion);
            config.set("default-title-version", 2);
        }
        if (!config.contains("default-rank-weights-version")) {
            var a = config.getConfigurationSection("ranks.A");
            if (a != null && a.getKeys(false).equals(Set.of("uncommon", "rare", "epic"))
                    && a.getDouble("uncommon") == 30 && a.getDouble("rare") == 60 && a.getDouble("epic") == 10) {
                GuildData.child(defaults, "ranks.A").getValues(false).forEach(a::set);
            }
            config.set("default-rank-weights-version", 1);
            changed = true;
        }
        for (Rank rank : Rank.values()) {
            String path = "multi-target-ranks." + rank;
            if (!config.contains(path)) {
                var assignments = GuildData.child(defaults, path);
                if (assignments.getKeys(false).stream().anyMatch(id -> !config.isConfigurationSection("pools." + id)))
                    assignments = GuildData.child(config, "ranks." + rank);
                config.createSection(path, assignments.getValues(false));
                changed = true;
            }
            for (String kind : List.of("single-target", "multi-target")) {
                String rule = "equipment-rolls." + kind + "." + rank;
                if (!config.contains(rule)) {
                    BountyLoot.Rolls.read(GuildData.child(defaults, rule)).write(config.createSection(rule));
                    changed = true;
                }
            }
        }
        return changed;
    }
}
