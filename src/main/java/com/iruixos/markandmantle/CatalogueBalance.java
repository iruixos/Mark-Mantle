package com.iruixos.markandmantle;

import java.util.List;
import java.util.Objects;
import org.bukkit.configuration.ConfigurationSection;

/** One-time, three-way comparison of installed contracts against the two published catalogues. */
final class CatalogueBalance {
  private CatalogueBalance() {}

  // Reconstruct only the fields that can change. This also gives the older RC22 migration
  // its original destination, even on a direct upgrade to 1.1.2.
  static ConfigurationSection previous(ConfigurationSection baseline, String profile) {
    var entries = GuildData.child(baseline, "profiles." + profile);
    for (String id : entries.getKeys(false)) {
      var entry = GuildData.child(entries, id);
      if (entry.contains("combat")) continue;
      var combat = entry.createSection("combat");
      var loadout = GuildData.child(baseline, "loadouts." + entry.getString("loadout"));
      ProfileContracts.copy(loadout, combat);
      if (combat.isString("kit")) {
        var kit = GuildData.child(baseline, "equipment." + combat.getString("kit"));
        ProfileContracts.copy(kit, combat.createSection("equipment"));
        combat.set("kit", null);
      }
    }
    return entries;
  }

  static boolean upgrade(
      ConfigurationSection installed, ConfigurationSection before, ConfigurationSection after) {
    boolean changed = false;
    for (String id : before.getKeys(false)) {
      var entry = installed.getConfigurationSection(id);
      var next = after.getConfigurationSection(id);
      var old = GuildData.child(before, id);
      if (entry == null || next == null) continue;
      String rank = old.getString("rank");
      if (!rank.equals(entry.get("rank")) && !List.of(rank).equals(entry.get("rank"))) continue;
      if (!matches(entry, old, "mob") || entry.contains("companions") != old.contains("companions"))
        continue;
      changed |= upgradeMember(entry, old, next);
      if (!old.contains("companions")) continue;
      var group = GuildData.child(entry, "companions");
      var original = GuildData.child(old, "companions");
      var replacement = GuildData.child(next, "companions");
      // Splitting a counted stack is atomic. Never restore a removed escort, change a custom
      // count or attach a stock weapon to a renamed or repurposed group.
      if (!original.getKeys(false).equals(replacement.getKeys(false))) {
        if (ProfileContracts.sameSettings(group, original)) {
          ProfileContracts.copy(replacement, entry.createSection("companions"));
          changed = true;
        }
      } else {
        for (String key : original.getKeys(false)) {
          var member = group.getConfigurationSection(key);
          if (member != null)
            changed |= upgradeMember(
                member, GuildData.child(original, key), GuildData.child(replacement, key));
        }
      }
    }
    return changed;
  }

  // Treat an ordered payout as one setting. Even a single edited quantity, omitted prize
  // or extra item means the administrator owns the whole list. Never infer a new bounty by rank.
  static boolean upgradeRewards(
      ConfigurationSection installed, ConfigurationSection before, ConfigurationSection after) {
    boolean changed = false;
    for (String id : after.getKeys(false)) {
      var next = GuildData.child(after, id);
      String rank = next.getString("rank");
      if (!"A".equals(rank) && !"S".equals(rank)) continue;
      var entry = installed.getConfigurationSection(id);
      if (entry == null || !matches(entry, next, "mob")) continue;
      if (!rank.equals(entry.get("rank")) && !List.of(rank).equals(entry.get("rank"))) continue;
      int targets = targetCount(next);
      if (targetCount(entry) != targets) continue;
      Object old = before.get(rank + "-" + targets);
      if (!(old instanceof List<?>) || !old.equals(entry.get("rewards"))) continue;
      entry.set("rewards", next.getStringList("rewards"));
      changed = true;
    }
    return changed;
  }

  private static int targetCount(ConfigurationSection contract) {
    int count = 1;
    var companions = contract.getConfigurationSection("companions");
    if (companions != null)
      for (String id : companions.getKeys(false))
        count += companions.getInt(id + ".count", 1);
    return count;
  }

  private static boolean upgradeMember(
      ConfigurationSection entry, ConfigurationSection old, ConfigurationSection next) {
    if (!matches(entry, old, "mob") || !entry.isConfigurationSection("combat")) return false;
    boolean changed = change(entry, old, next, "combat.health");
    // A weapon and its wielder are a unit. Preserve a custom or deleted hand even when
    // the new default would otherwise turn a swordsman into a shooter or spellcaster.
    String kit = "combat.equipment";
    boolean speciesChange = !matches(next, old, "mob");
    boolean freeHands =
        List.of("WITCH", "EVOKER", "WOLF").contains(next.getString("mob"));
    if (speciesChange && !matches(entry, old, freeHands ? kit : kit + ".main-hand")) return changed;
    changed |= change(entry, old, next, "mob");
    if (old.contains("name")) changed |= change(entry, old, next, "name");
    for (String stat : List.of("attack-damage", "ranged-damage"))
      changed |= change(entry, old, next, "combat." + stat);
    if (speciesChange) {
      String path = freeHands ? kit : kit + ".main-hand";
      if (!matches(next, old, path)) {
        var gear = next.getConfigurationSection(path);
        if (gear == null) entry.set(path, null);
        else ProfileContracts.copy(gear, entry.createSection(path));
        changed = true;
      }
    }
    // Replacing a custom strike with an ability list would silently disable its damage.
    if (matches(entry, old, "combat.abilities")
        && matches(entry, old, "combat.heavy-attack-damage")) {
      for (String key :
          List.of(
              "abilities", "heavy-attack-damage", "ground-slam-damage", "charge-damage",
              "ability-cooldown-seconds"))
        changed |= change(entry, old, next, "combat." + key);
      // New clues can mention exact roles and counts. An edited escort list may no longer fit.
      if (old.contains("clue") && matches(entry, old, "companions"))
        changed |= change(entry, old, next, "clue");
    }
    return changed;
  }

  private static boolean change(
      ConfigurationSection entry, ConfigurationSection old, ConfigurationSection next, String path) {
    if (matches(old, next, path) || !matches(entry, old, path)) return false;
    entry.set(path, next.get(path));
    return true;
  }

  private static boolean matches(ConfigurationSection a, ConfigurationSection b, String key) {
    Object left = a.get(key);
    Object right = b.get(key);
    if (left instanceof ConfigurationSection l && right instanceof ConfigurationSection r)
      return ProfileContracts.sameSettings(l, r);
    if (left instanceof Number l && right instanceof Number r)
      return l.doubleValue() == r.doubleValue();
    return Objects.equals(left, right);
  }
}
