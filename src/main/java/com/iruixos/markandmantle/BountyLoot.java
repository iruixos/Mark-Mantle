package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Rank;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

final class BountyLoot {
  private final Map<Rank, DropTable> ranks;
  private final Map<Rank, DropTable> multiRanks;
  private final Map<Rank, Rolls> singleRolls, multiRolls;

  private final RecyclingGear issuer;
  // Plain names collapse old colours and punctuation. Preserve catalogue order and all collisions.
  private final Map<String, List<Gear>> byName = new HashMap<>();

  record Rolls(int guaranteed, int bonus, double chance, boolean duplicates) {
    static Rolls read(ConfigurationSection s) {
      int g = s.getInt("guaranteed");
      if (!s.isInt("guaranteed") || g < 1 || g > 27)
        throw invalid(s.getCurrentPath() + ".guaranteed", "expected a whole number from 1 to 27");
      if (s.contains("bonus") && !s.isConfigurationSection("bonus"))
        throw invalid(s.getCurrentPath() + ".bonus", "expected a section");
      int b = s.getInt("bonus.rolls", 0);
      if ((s.contains("bonus.rolls") && !s.isInt("bonus.rolls")) || b < 0 || b > 27 - g)
        throw invalid(
            s.getCurrentPath() + ".bonus.rolls", "expected a whole number from 0 to " + (27 - g));
      if (s.contains("allow-duplicates") && !s.isBoolean("allow-duplicates"))
        throw invalid(s.getCurrentPath() + ".allow-duplicates", "expected true or false");
      return new Rolls(
          g,
          b,
          BountyLoot.chance(
              s.get("bonus.chance-percent", 0), s.getCurrentPath() + ".bonus.chance-percent"),
          s.getBoolean("allow-duplicates", false));
    }

    void write(ConfigurationSection s) {
      s.set("guaranteed", guaranteed);
      s.set("bonus.rolls", bonus);
      s.set("bonus.chance-percent", chance);
      s.set("allow-duplicates", duplicates);
    }

    int count(RandomGenerator r) {
      int n = guaranteed;
      for (int i = 0; i < bonus; i++) if (r.nextDouble(100) < chance) n++;
      return n;
    }
  }

  private record Weighted<T>(double chance, T value) {}

  private record Table<T>(List<Weighted<T>> entries, double total) {
    T roll(RandomGenerator random) {
      double roll = random.nextDouble(total);
      for (Weighted<T> entry : entries) {
        if (roll < entry.chance()) {
          return entry.value();
        }
        roll -= entry.chance();
      }
      return entries.getLast().value();
    }
  }

  private record DropTable(Table<Table<Gear>> pools, GearPreview preview) {
    static DropTable of(Table<Table<Gear>> pools) {
      List<List<GearPreview.Entry>> probabilities = new ArrayList<>();
      for (var pool : pools.entries()) {
        var items = new ArrayList<GearPreview.Entry>();
        for (var entry : pool.value().entries()) {
          Gear gear = entry.value();
          double percent = 100 * pool.chance() / pools.total()
              * entry.chance() / pool.value().total();
          items.add(new GearPreview.Entry(gear.rarity(), gear.template().getType().name(), percent));
        }
        probabilities.add(items);
      }
      return new DropTable(pools, new GearPreview(probabilities));
    }
  }

  private record Range(int min, int max) {
    int roll(RandomGenerator random) {
      return random.nextInt(min, max + 1);
    }
  }

  private record Option(Enchantment enchantment, Range levels) {
    boolean conflictsWith(Option other) {
      return enchantment.conflictsWith(other.enchantment)
          || other.enchantment.conflictsWith(enchantment);
    }
  }

  private record Gear(
      String cataloguePath,
      Component rarity,
      RecyclingGear.Tier tier,
      ItemStack template,
      Range count,
      List<Option> options) {
    ItemStack roll(RandomGenerator random) {
      ItemStack item = template.clone();
      int wanted = count.roll(random);
      if (wanted > 0) {
        List<Option> shuffled = new ArrayList<>(options);
        Collections.shuffle(shuffled, random);
        List<Option> selected = new ArrayList<>(wanted);
        select(shuffled, selected, 0, wanted);
        for (Option option : selected) {
          item.addEnchantment(option.enchantment(), option.levels().roll(random));
        }
      }
      return item;
    }
  }

  private BountyLoot(
      Map<Rank, DropTable> ranks,
      Map<Rank, DropTable> multiRanks,
      Map<Rank, Rolls> singleRolls,
      Map<Rank, Rolls> multiRolls,
      RecyclingGear issuer,
      List<Gear> catalogue) {
    this.issuer = issuer;
    if (issuer != null) {
      for (Gear gear : catalogue) {
        String name = label(gear.template().getItemMeta().displayName());
        byName.computeIfAbsent(name, ignored -> new ArrayList<>()).add(gear);
      }
    }
    this.ranks = Map.copyOf(ranks);
    this.multiRanks = Map.copyOf(multiRanks);
    this.singleRolls = Map.copyOf(singleRolls);
    this.multiRolls = Map.copyOf(multiRolls);
  }

  private DropTable tableFor(Rank rank, GuildData.Contract contract) {
    return (contract.pack() ? multiRanks : ranks).get(rank);
  }

  private Rolls rollsFor(Rank rank, GuildData.Contract contract) {
    if (contract.equipmentRolls() != null) return contract.equipmentRolls();
    return (contract.pack() ? multiRolls : singleRolls).get(rank);
  }

  Component preview(Rank rank, GuildData.Contract contract) {
    return tableFor(rank, contract).preview().describe(rollsFor(rank, contract));
  }

  List<ItemStack> roll(Rank rank, GuildData.Contract contract, RandomGenerator random) {
    var table = tableFor(rank, contract).pools();
    Rolls rules = rollsFor(rank, contract);
    int count = rules.count(random);
    var result = new ArrayList<ItemStack>(count);
    Set<String> used = count > 1 && !rules.duplicates() ? new HashSet<>() : null;
    for (int i = 0; i < count; i++) {
      // No filtering or weight recomputation is needed until an entry has been excluded.
      Gear gear =
          used == null || used.isEmpty()
              ? table.roll(random).roll(random)
              : rollRemaining(table, used, random);
      if (gear == null) break;
      if (used != null) used.add(gear.cataloguePath());
      ItemStack item = gear.roll(random);
      if (issuer != null) issuer.issue(item, gear.tier(), java.util.UUID.randomUUID());
      result.add(item);
    }
    return List.copyOf(result);
  }

  // Retain the configured pool weights, then draw from the remaining items in that pool.
  private static Gear rollRemaining(
      Table<Table<Gear>> table, Set<String> used, RandomGenerator random) {
    var eligible =
        table.entries().stream()
            .filter(
                e ->
                    e.value().entries().stream()
                        .anyMatch(g -> !used.contains(g.value().cataloguePath())))
            .toList();
    if (eligible.isEmpty()) return null; // A small custom catalogue can run out of unique items.
    var pool =
        new Table<>(eligible, eligible.stream().mapToDouble(Weighted::chance).sum()).roll(random);
    var items =
        pool.entries().stream().filter(e -> !used.contains(e.value().cataloguePath())).toList();
    return new Table<>(items, items.stream().mapToDouble(Weighted::chance).sum()).roll(random);
  }

  static void updateDefaultStyle(
      ConfigurationSection installed, ConfigurationSection bundled, int version) {
    ConfigurationSection defaults = bundled.getConfigurationSection("pools");
    for (String pool : defaults.getKeys(false)) {
      String poolPath = "pools." + pool + ".items";
      ConfigurationSection items = bundled.getConfigurationSection(poolPath);
      for (String id : items.getKeys(false)) {
        String path = poolPath + "." + id;
        ConfigurationSection current = installed.getConfigurationSection(path);
        ConfigurationSection template = bundled.getConfigurationSection(path);
        if (current != null
            && java.util.Objects.equals(
                current.getString("material"), template.getString("material"))
            && java.util.Objects.equals(
                current.getString("rarity"), template.getString("rarity"))) {
          String rank = template.getString("rarity");
          String oldTitle = current.getString("title", "");
          String newTitle = template.getString("title");
          if (version == 0 && oldTitle.isBlank()
              || oldTitle.equals(previousColour(newTitle, rank))) {
            current.set("title", newTitle);
          }
        }
      }
    }
    for (String rank : List.of("common", "uncommon", "rare", "epic")) {
      String path = "rarities." + rank + ".label";
      String updated = bundled.getString(path);
      if (previousColour(updated, rank).equals(installed.getString(path))) {
        installed.set(path, updated);
      }
    }
  }

  private static String previousColour(String text, String rarity) {
    return switch (rarity) {
      case "common" -> text.replaceFirst("^<white>", "<gray>");
      case "uncommon" -> text.replaceFirst("^<yellow>", "<green>");
      case "rare" -> text.replaceFirst("^<aqua>", "<blue>");
      default -> text;
    };
  }

  static BountyLoot load(ConfigurationSection config) {
    return load(config, null);
  }

  static BountyLoot load(ConfigurationSection config, RecyclingGear issuer) {
    MiniMessage mini = MiniMessage.miniMessage();
    ConfigurationSection rarityConfig = GuildData.child(config, "rarities");
    Map<String, Component> rarities = new HashMap<>();
    for (String id : rarityConfig.getKeys(false)) {
      var section = GuildData.child(rarityConfig, id);
      Component label = mini.deserialize(GuildData.required(section, "label"));
      rarities.put(id, label);
    }

    Map<String, Table<Gear>> pools = new HashMap<>();
    List<Gear> catalogue = new ArrayList<>();
    ConfigurationSection poolConfig = GuildData.child(config, "pools");
    for (String id : poolConfig.getKeys(false)) {
      List<Weighted<Gear>> entries = new ArrayList<>();
      ConfigurationSection items = GuildData.child(GuildData.child(poolConfig, id), "items");
      for (String itemId : items.getKeys(false)) {
        ConfigurationSection item = GuildData.child(items, itemId);
        Gear gear = readGear(item, mini, rarities, rarityConfig);
        catalogue.add(gear);
        entries.add(
            new Weighted<>(chance(item.get("chance"), item.getCurrentPath() + ".chance"), gear));
      }
      pools.put(id, table(entries, items.getCurrentPath()));
    }

    var ranks = readRanks(GuildData.child(config, "ranks"), pools);
    var multi = readRanks(GuildData.child(config, "multi-target-ranks"), pools);
    return new BountyLoot(
        ranks,
        multi,
        readRolls(config, "equipment-rolls.single-target"),
        readRolls(config, "equipment-rolls.multi-target"),
        issuer,
        catalogue);
  }

  private static Map<Rank, Rolls> readRolls(ConfigurationSection config, String path) {
    var result = new EnumMap<Rank, Rolls>(Rank.class);
    for (Rank rank : Rank.values())
      result.put(rank, Rolls.read(GuildData.child(config, path + "." + rank)));
    return result;
  }

  private static Map<Rank, DropTable> readRanks(
      ConfigurationSection rankConfig, Map<String, Table<Gear>> pools) {
    Map<Rank, DropTable> ranks = new EnumMap<>(Rank.class);
    for (Rank rank : Rank.values()) {
      ConfigurationSection assignments = GuildData.child(rankConfig, rank.name());
      List<Weighted<Table<Gear>>> entries = new ArrayList<>();
      for (String id : assignments.getKeys(false)) {
        String path = assignments.getCurrentPath() + "." + id;
        Table<Gear> pool = pools.get(id);
        if (pool == null) {
          throw invalid(path, "unknown gear pool");
        }
        entries.add(new Weighted<>(chance(assignments.get(id), path), pool));
      }
      ranks.put(rank, DropTable.of(table(entries, assignments.getCurrentPath())));
    }
    return ranks;
  }

  static Enchantment enchantmentFor(ItemStack item, String id) {
    NamespacedKey key = NamespacedKey.fromString(id.toLowerCase(Locale.ROOT));
    Enchantment enchant =
        key == null
            ? null
            : RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(key);
    return enchant != null && enchant.canEnchantItem(item) ? enchant : null;
  }

  private static Gear readGear(
      ConfigurationSection entry,
      MiniMessage mini,
      Map<String, Component> rarities,
      ConfigurationSection rarityConfig) {
    String path = entry.getCurrentPath();
    Material material = Material.matchMaterial(GuildData.required(entry, "material"));
    if (material == null || !material.isItem() || material.isAir()) {
      throw invalid(path + ".material", "expected an item material");
    }
    String rarityId = GuildData.required(entry, "rarity");
    Component rarity = rarities.get(rarityId);
    if (rarity == null) {
      throw invalid(path + ".rarity", "unknown rarity");
    }

    ItemStack item = ItemStack.of(material);
    var rarityTag = Placeholder.component("rarity", rarity);
    String title = entry.getString("title", "");
    if (!title.isBlank()) {
      item.editMeta(
          meta ->
              meta.displayName(
                  mini.deserialize(title, rarityTag)
                      .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)));
    }
    List<Component> lore = new ArrayList<>();
    for (String line : GuildData.savedList(entry, "lore", String.class)) {
      lore.add(
          mini.deserialize(line, rarityTag)
              .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
    }
    if (!lore.isEmpty()) {
      item.lore(lore);
    }

    List<Option> options = new ArrayList<>();
    if (entry.contains("enchantments")) {
      ConfigurationSection enchants = GuildData.child(entry, "enchantments");
      for (String id : enchants.getKeys(false)) {
        String optionPath = enchants.getCurrentPath() + "." + id;
        Enchantment enchantment = enchantmentFor(item, id);
        if (enchantment == null) {
          throw invalid(optionPath, "enchantment is unknown or incompatible with " + material);
        }
        if (options.stream().anyMatch(option -> option.enchantment().equals(enchantment))) {
          throw invalid(optionPath, "duplicate enchantment");
        }
        options.add(
            new Option(
                enchantment,
                range(
                    enchants.get(id),
                    optionPath,
                    enchantment.getStartLevel(),
                    enchantment.getMaxLevel())));
      }
    }
    Range count =
        range(
            entry.get("enchantment-count", options.size()),
            path + ".enchantment-count",
            0,
            options.size());
    if (!select(options, new ArrayList<>(), 0, count.max())) {
      throw invalid(
          path + ".enchantment-count", "the maximum exceeds the number of compatible enchantments");
    }
    var tier = RecyclingGear.Tier.defaultFor(rarityId);
    String configured = rarityConfig.getString(rarityId + ".recycling-tier");
    if (configured != null) {
      try {
        tier = RecyclingGear.Tier.valueOf(configured.toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException bad) {
        throw invalid(
            "rarities." + rarityId + ".recycling-tier", "expected common, uncommon, rare or epic");
      }
    }
    return new Gear(
        path, GearPreview.rarityLabel(rarityId, rarity), tier, item, count, List.copyOf(options));
  }

  private static String label(Component text) {
    if (text == null) return "";
    return PlainTextComponentSerializer.plainText()
        .serialize(text)
        .replace('’', '\'')
        .strip()
        .toLowerCase(Locale.ROOT);
  }

  // Older catalogue titles were coloured or explicitly non-italic. A survival anvil supplies plain
  // text.
  private static boolean styledTitle(Component text) {
    return text.color() != null
        || text.decoration(TextDecoration.ITALIC) == TextDecoration.State.FALSE
        || text.children().stream().anyMatch(BountyLoot::styledTitle);
  }

  private RecyclingGear.Tier legacyTier(ItemStack item) {
    var meta = item.getItemMeta();
    String name = label(meta.displayName());
    if (name.isEmpty()) return null;
    var lines = meta.lore();
    var lore = lines == null ? List.<String>of() : lines.stream().map(BountyLoot::label).toList();
    RecyclingGear.Tier prefix = null;
    for (var tier : RecyclingGear.Tier.values()) {
      String rank = tier.name().toLowerCase(Locale.ROOT);
      if (name.startsWith("[" + rank + "] ") && name.length() > rank.length() + 3) prefix = tier;
    }
    var candidates = byName.getOrDefault(name, List.of());
    for (var gear : candidates) {
      var template = gear.template();
      if (template.getType() != item.getType()) continue;
      var expected = template.lore();
      if (expected != null
          && !expected.isEmpty()
          && lore.containsAll(expected.stream().map(BountyLoot::label).toList()))
        return gear.tier();
      if (prefix != null
          && (lore.contains(prefix.name().toLowerCase(Locale.ROOT) + " bounty loot")
              || lore.isEmpty() && styledTitle(meta.displayName()))) return gear.tier();
    }
    // Retired catalogue entries still carry the old rarity title and the corresponding guild lore.
    if (candidates.isEmpty()
        && prefix != null
        && lore.contains(prefix.name().toLowerCase(Locale.ROOT) + " bounty loot")
        && RecyclingGear.fixedEquipment(item.getType())) return prefix;
    return null;
  }

  ItemStack forDeposit(ItemStack item) {
    if (item == null || item.isEmpty() || item.getAmount() != 1) return null;
    if (issuer.stamped(item)) return issuer.identify(item) == null ? null : item.clone();
    var tier = legacyTier(item);
    if (tier == null) return null;
    var copy = item.clone();
    issuer.issue(copy, tier, java.util.UUID.randomUUID());
    return copy;
  }

  // Reward records also identify unnamed gear and provide a repeatable serial on crash recovery.
  ItemStack authenticateSaved(
      ItemStack item, java.util.UUID hunt, java.util.UUID owner, int position) {
    if (issuer == null || issuer.stamped(item)) return item;
    ItemStack copy = item.clone();
    var tier = legacyTier(item);
    if (tier == null) {
      var title = item.getItemMeta().displayName();
      var lore = item.lore();
      tier =
          byName.getOrDefault(label(title), List.of()).stream()
              .filter(
                  gear ->
                      gear.template().getType() == item.getType()
                          && java.util.Objects.equals(
                              gear.template().getItemMeta().displayName(), title)
                          && java.util.Objects.equals(gear.template().lore(), lore))
              .map(Gear::tier)
              .min(java.util.Comparator.naturalOrder())
              .orElse(RecyclingGear.Tier.COMMON);
    }
    var id =
        java.util.UUID.nameUUIDFromBytes(
            ("legacy-gear/" + hunt + "/" + owner + "/" + position)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    issuer.issue(copy, tier, id);
    return copy;
  }

  private static boolean select(
      List<Option> options, List<Option> selected, int start, int remaining) {
    if (remaining == 0) {
      return true;
    }
    for (int i = start; i <= options.size() - remaining; i++) {
      Option option = options.get(i);
      if (selected.stream().anyMatch(option::conflictsWith)) {
        continue;
      }
      selected.add(option);
      if (select(options, selected, i + 1, remaining - 1)) {
        return true;
      }
      selected.removeLast();
    }
    return false;
  }

  private static Range range(Object value, String path, int lower, int upper) {
    List<?> pair = value instanceof List<?> list ? list : List.of(value, value);
    if (pair.size() == 2
        && pair.getFirst() instanceof Number min
        && pair.getLast() instanceof Number max) {
      int low = min.intValue();
      int high = max.intValue();
      if (min.doubleValue() == low
          && max.doubleValue() == high
          && lower <= low
          && low <= high
          && high <= upper) {
        return new Range(low, high);
      }
    }
    throw invalid(path, "expected a whole number or [min, max] within " + lower + "–" + upper);
  }

  private static double chance(Object value, String path) {
    if (value instanceof Number number
        && number.doubleValue() >= 0
        && number.doubleValue() <= 100) {
      return number.doubleValue();
    }
    throw invalid(path, "expected a percentage from 0 to 100");
  }

  private static <T> Table<T> table(List<Weighted<T>> entries, String path) {
    double total = entries.stream().mapToDouble(Weighted::chance).sum();
    if (Math.abs(total - 100) > 0.000001) {
      throw invalid(path, "chances must add up to 100% (found " + total + "%)");
    }
    return new Table<>(entries.stream().filter(entry -> entry.chance() > 0).toList(), total);
  }

  private static IllegalArgumentException invalid(String path, String message) {
    return new IllegalArgumentException("equipment-loot.yml " + path + ": " + message);
  }
}
