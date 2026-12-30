package com.iruixos.markandmantle;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** The positive-weight entries in one rank's single-target or pack table. No sample draws. */
final class GearPreview {
  // Allow six pixels per character in the 340px dialog. Keep each number beside its label.
  private static final int LINE_LENGTH = 56;
  private static final Set<String> EQUIPMENT = Set.of(
      "HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS", "SWORD", "AXE", "PICKAXE", "HOE",
      "SHOVEL", "SPEAR", "HORSE_ARMOR");
  private static final Component DOT = Component.text(" · ", NamedTextColor.GRAY);
  private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

  record Entry(Component rarity, String material, double percent) {}

  private final int capacity, smallestPool;
  private final Distribution rarity, material;

  GearPreview(List<List<Entry>> pools) {
    capacity = pools.stream().mapToInt(List::size).sum();
    smallestPool = pools.stream().mapToInt(List::size).min().orElseThrow();
    rarity = distribution(pools, Entry::rarity);
    material = distribution(pools, entry -> materialLabel(entry.material()));
  }

  // Keep display labels as text. An administrator's item lore must not add dialog actions.
  static Component rarityLabel(String id, Component label) {
    String name = PLAIN.serialize(label).replaceAll("\\s+", " ").strip();
    String suffix = " Bounty Loot";
    if (name.endsWith(suffix)) name = name.substring(0, name.length() - suffix.length());
    return Component.text(name.isBlank() ? id : name, label.color());
  }

  private static Component materialLabel(String type) {
    int split = type.indexOf('_');
    // Custom tables can also award non-gear items (e.g. a golden apple).
    if (split < 0 || !EQUIPMENT.contains(type.substring(split + 1)))
      return Component.text(title(type), NamedTextColor.WHITE);
    String family = type.substring(0, split);
    return switch (family) {
      case "DIAMOND" -> Component.text("Diamond", NamedTextColor.AQUA);
      case "NETHERITE" -> Component.text("Netherite", TextColor.color(0xd7b1ff));
      case "GOLDEN" -> Component.text("Gold", NamedTextColor.GOLD);
      case "WOODEN" -> Component.text("Wood", NamedTextColor.WHITE);
      case "COPPER", "IRON", "CHAINMAIL", "STONE", "LEATHER" ->
          Component.text(title(family), NamedTextColor.WHITE);
      default -> Component.text(title(type), NamedTextColor.WHITE);
    };
  }

  private static String title(String type) {
    return type.charAt(0) + type.substring(1).toLowerCase(Locale.ROOT).replace('_', ' ');
  }

  private static Distribution distribution(
      List<List<Entry>> pools, Function<Entry, Component> label) {
    var totals = new LinkedHashMap<Component, Double>();
    boolean mixed = false;
    for (var pool : pools) {
      Component first = label.apply(pool.getFirst());
      for (Entry item : pool) {
        Component key = label.apply(item);
        mixed |= !first.equals(key);
        totals.merge(key, item.percent(), Double::sum);
      }
    }
    var terms = totals.entrySet().stream()
        .map(e -> Component.text(
            (totals.size() == 1 ? "100%" : percent(e.getValue())) + " "
                + PLAIN.serialize(e.getKey()),
            e.getKey().color() == null ? NamedTextColor.WHITE : e.getKey().color()))
        .toList();
    return new Distribution(mixed, List.copyOf(terms));
  }

  private record Distribution(boolean mixed, List<TextComponent> terms) {
    Component line(String label, boolean exclude, boolean canEmpty) {
      // Excluding an item changes the odds inside a mixed pool. Exhausting a pool also
      // redistributes its share over other pools. In either case quote the first draw only.
      boolean changes = terms.size() > 1 && exclude && (mixed || canEmpty);
      String heading = label + (changes ? " on first drop" : " per drop");
      int length = terms.stream().mapToInt(t -> t.content().length() + 3).sum() - 3;
      // Keep a short list together if the heading alone would push its last term over the edge.
      boolean stacked = length <= LINE_LENGTH && heading.length() + 3 + length > LINE_LENGTH;
      var line = Component.text().append(Component.text(
          "\n" + heading + (stacked ? "\n" : "   "), NamedTextColor.GRAY));
      int width = stacked ? 0 : heading.length() + 3;
      for (int i = 0; i < terms.size(); i++) {
        TextComponent term = terms.get(i);
        int chars = term.content().length();
        if (i > 0) {
          if (width + 3 + chars > LINE_LENGTH) {
            line.append(Component.newline());
            width = 0;
          } else {
            line.append(DOT);
            width += 3;
          }
        }
        line.append(term);
        width += chars;
      }
      return line.build();
    }
  }

  Component describe(BountyLoot.Rolls rolls) {
    int limit = rolls.duplicates() ? Integer.MAX_VALUE : capacity;
    int guaranteed = Math.min(limit,
        rolls.guaranteed() + (rolls.chance() == 100 ? rolls.bonus() : 0));
    int maximum = Math.min(limit,
        rolls.guaranteed() + (rolls.chance() > 0 ? rolls.bonus() : 0));
    boolean exclude = !rolls.duplicates() && maximum > 1;
    return Component.text("\n\nGear drops\n", NamedTextColor.GOLD)
        .append(Component.text(guaranteed + " guaranteed", NamedTextColor.GREEN))
        .append(bonus(rolls, guaranteed, maximum))
        .append(rarity.line("Rarity", exclude, maximum > smallestPool))
        .append(material.line("Material", exclude, maximum > smallestPool));
  }

  private static Component bonus(BountyLoot.Rolls rolls, int guaranteed, int maximum) {
    if (guaranteed == maximum) return DOT.append(Component.text("No bonus drops"));
    Component chance = Component.text(percent(rolls.chance()), NamedTextColor.YELLOW);
    if (rolls.bonus() == 1) {
      String extra = switch (guaranteed) {
        case 1 -> "a second";
        case 2 -> "a third";
        default -> "one extra";
      };
      return DOT.append(chance)
          .append(Component.text(" chance of " + extra, NamedTextColor.WHITE));
    }
    Component text = DOT.append(
            Component.text(rolls.bonus() + " bonus rolls at ", NamedTextColor.WHITE))
        .append(chance).append(Component.text(" each", NamedTextColor.WHITE));
    if (maximum < guaranteed + rolls.bonus())
      text = text.append(DOT).append(Component.text(maximum + " max", NamedTextColor.WHITE));
    return text;
  }

  private static String percent(double value) {
    BigDecimal rounded = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    if (rounded.signum() == 0) return "<0.01%";
    if (rounded.intValue() == 100) return ">99.99%";
    return rounded.stripTrailingZeros().toPlainString() + "%";
  }
}
