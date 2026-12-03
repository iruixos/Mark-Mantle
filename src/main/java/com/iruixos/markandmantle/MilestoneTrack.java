package com.iruixos.markandmantle;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.List;
import java.util.Set;

/** Extend recognizable stock tracks once, retaining server-defined rewards and removed entries. */
final class MilestoneTrack {
    static final String VERSION = "milestone-track-version";
    private static final Set<String> OLD_MILESTONES = Set.of("first-steps","seasoned","veteran","champion","legendary");
    private static final Set<String> OLD_TITLES = Set.of("adventurer","vanguard","champion","legendary","frontier-scout",
            "frostwalker","dune-slayer","packbreaker","guild-master");

    private MilestoneTrack() {}

    static boolean upgrade(YamlConfiguration installed, YamlConfiguration stock) {
        if (installed.contains(VERSION)) {
            if (!installed.isInt(VERSION) || installed.getInt(VERSION) < 1 || installed.getInt(VERSION) > 2)
                throw new IllegalArgumentException("Unsupported " + VERSION + " in guild-progression.yml");
            if (installed.getInt(VERSION) == 2) return false;
        }
        var rewards = installed.getConfigurationSection("milestones");
        var titles = installed.getConfigurationSection("titles.entries");
        if (hasStock(rewards, OLD_MILESTONES)) {
            var defaults = GuildData.child(stock,"milestones");
            addEntries(rewards,defaults,OLD_MILESTONES,rewards);
            if (List.of("DIAMOND 4","DIAMOND_SWORD 1").equals(rewards.get("champion.items")))
                rewards.set("champion.items",defaults.getStringList("champion.items"));
            if ("Legendary Hunter".equals(rewards.get("legendary.name")))
                rewards.set("legendary.name",defaults.getString("legendary.name"));
        }
        if (hasStock(titles, OLD_TITLES) && rewards != null) {
            var defaults = GuildData.child(stock,"titles.entries");
            addEntries(titles,defaults,OLD_TITLES,rewards);
            linkOldTitle(titles,rewards,defaults,"vanguard",100);
            linkOldTitle(titles,rewards,defaults,"champion",500);
            linkOldTitle(titles,rewards,defaults,"legendary",1000);
        }
        installed.set(VERSION,2);
        return true;
    }

    private static boolean hasStock(ConfigurationSection section, Set<String> ids) {
        return section != null && ids.stream().anyMatch(section::isConfigurationSection);
    }

    private static void addEntries(ConfigurationSection section, ConfigurationSection stock,
                                   Set<String> oldIds, ConfigurationSection rewards) {
        for (String id : stock.getKeys(false)) {
            if (oldIds.contains(id) || section.contains(id)) continue;
            var entry = GuildData.child(stock,id);
            String milestone = entry.getString("milestone");
            if (milestone == null || rewards.isConfigurationSection(milestone))
                section.createSection(id,entry.getValues(false));
        }
    }

    private static void linkOldTitle(ConfigurationSection titles, ConfigurationSection rewards,
                                     ConfigurationSection stock, String id, int oldReputation) {
        var title = titles.getConfigurationSection(id);
        String milestone = stock.getString(id+".milestone");
        if (!id.equals("legendary") && (rewards.getLong(milestone+".reputation") != oldReputation
                || !"D".equalsIgnoreCase(rewards.getString(milestone+".required-rank","D")))) return;
        if (title != null && !title.contains("milestone") && title.isInt("reputation")
                && title.getInt("reputation") == oldReputation && rewards.isConfigurationSection(milestone)) {
            title.set("reputation",null);
            title.set("milestone",milestone);
        }
    }
}
