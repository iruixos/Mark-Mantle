package com.iruixos.markandmantle;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Imports the RC12 base prices and the optional RC13 bonus file into the annotated settings. */
final class RecyclingConfigMigration {
    private RecyclingConfigMigration() {}

    static YamlConfiguration read(Path file) throws IOException, InvalidConfigurationException {
        var yaml = new YamlConfiguration();
        yaml.options().parseComments(true);
        try {
            yaml.load(file.toFile());
        } catch (InvalidConfigurationException error) {
            throw new InvalidConfigurationException(file.getFileName() + ": " + error.getMessage(), error);
        }
        return yaml;
    }

    static RecyclingRates merge(MarkAndMantle plugin, Path file, YamlConfiguration base, Path legacy)
            throws IOException, InvalidConfigurationException {
        var merged = new YamlConfiguration();
        merged.options().parseComments(true);
        try (var template = plugin.getResource(RecyclingRates.FILE)) {
            if (template == null) throw new IOException("Missing bundled " + RecyclingRates.FILE);
            merged.load(new InputStreamReader(template, StandardCharsets.UTF_8));
        }
        if (base != null) {
            importSetting(base, "tiers", merged, "tiers", file);
            importSetting(base, "bonuses.epic-netherite", merged, "gear.epic-netherite", file);
            importSetting(base, "bonuses.per-enchantment-level", merged, "enchantments.total-levels.payout", file);
            importSetting(base, "bonuses.max-enchantment-levels", merged, "enchantments.total-levels.cap", file);
        }
        if (!Files.notExists(legacy)) {
            var bonus = read(legacy);
            importSetting(bonus, "gear.materials", merged, "gear.materials", legacy);
            importSetting(bonus, "gear.per-enchantment", merged, "enchantments.distinct.payout", legacy);
            importSetting(bonus, "gear.max-enchantments", merged, "enchantments.distinct.cap", legacy);
            importSetting(bonus, "bonus-loot", merged, "bonus-loot", legacy);
        }

        // Validate the complete economy before either source file is changed.
        var rates = new RecyclingRates(merged);
        if (base != null) archive(file);
        GuildData.saveYaml(merged, file);
        retireBonusFile(plugin, legacy);
        plugin.getLogger().info("Migrated guild recycling settings to " + file.getFileName());
        return rates;
    }

    private static void importSetting(ConfigurationSection source, String oldPath, ConfigurationSection target,
                                      String newPath, Path file) {
        if (!source.contains(oldPath))
            throw new IllegalArgumentException(file.getFileName() + " is missing " + oldPath);
        copySetting(source, oldPath, target, newPath);
    }

    // Replace complete mappings, including deliberately empty ones, while keeping the template's help.
    private static void copySetting(ConfigurationSection source, String from, ConfigurationSection target, String to) {
        var section = source.getConfigurationSection(from);
        if (section == null) {
            target.set(to, source.get(from));
        } else {
            var dest = target.getConfigurationSection(to);
            if (dest == null) dest = target.createSection(to);
            for (String key : dest.getKeys(false)) {
                if (!section.contains(key)) dest.set(key, null);
            }
            for (String key : section.getKeys(false)) copySetting(section, key, dest, key);
        }
        if (target.getComments(to).isEmpty()) target.setComments(to, source.getComments(from));
        if (target.getInlineComments(to).isEmpty()) target.setInlineComments(to, source.getInlineComments(from));
    }

    static void retireBonusFile(MarkAndMantle plugin, Path legacy) {
        if (Files.notExists(legacy)) return;
        try {
            // Also finishes a migration interrupted after publishing the unified file.
            archive(legacy);
            DurableFiles.retire(legacy);
        } catch (IOException failure) {
            plugin.getLogger().warning("Using " + RecyclingRates.FILE + ". Could not archive or retire "
                    + legacy.getFileName() + ". Will retry on startup. " + failure.getMessage());
        }
    }

    private static void archive(Path source) throws IOException {
        if (!Files.isRegularFile(source)) throw new IOException("Expected a settings file at " + source);
        Path folder = DurableFiles.directory(source.resolveSibling("migrations").resolve("recycling"));
        for (int suffix = 0; ; suffix++) {
            String name = source.getFileName() + (suffix == 0 ? "" : "." + suffix) + ".bak";
            Path backup = folder.resolve(name);
            if (Files.notExists(backup)) {
                try {
                    DurableFiles.create(backup, temp -> Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING));
                    return;
                } catch (FileAlreadyExistsException createdConcurrently) {
                    // Reuse an identical backup or preserve the other version as well.
                }
            }
            if (Files.mismatch(source, backup) == -1) return;
        }
    }
}
