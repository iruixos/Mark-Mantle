package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import com.iruixos.markandmantle.BountyLoot.Rolls;
import com.iruixos.markandmantle.GearPreview.Entry;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class GearPreviewTest {
  private static final Entry RARE = new Entry(Component.text("Rare"), "DIAMOND_HELMET", 60);
  private static final Entry EPIC = new Entry(Component.text("Epic"), "NETHERITE_AXE", 40);

  private static String plain(Component text) {
    return PlainTextComponentSerializer.plainText().serialize(text);
  }

  @Test
  void changingOddsReferToTheFirstDraw() {
    var mixed = new GearPreview(List.of(List.of(RARE, EPIC)));
    assertEquals(
        "\n\nGear drops\n2 guaranteed · No bonus drops\nRarity on first drop   60% Rare · 40% Epic"
            + "\nMaterial on first drop   60% Diamond · 40% Netherite",
        plain(mixed.describe(new Rolls(2, 1, 50, false))));
    var small = new GearPreview(List.of(List.of(RARE), List.of(EPIC)));
    String limited = plain(small.describe(new Rolls(1, 2, 12.5, false)));
    assertTrue(limited.contains("1 guaranteed · 2 bonus rolls at 12.5% each · 2 max"), limited);
    assertTrue(limited.contains("Rarity on first drop"), limited);
    String repeated = plain(small.describe(new Rolls(1, 2, 12.5, true)));
    assertTrue(repeated.contains("Rarity per drop"), repeated);
    assertFalse(repeated.contains("max"), repeated);
  }

  @Test
  void certaintyAndCapacityBoundPromises() {
    var table = new GearPreview(List.of(List.of(RARE, EPIC)));
    assertTrue(plain(table.describe(new Rolls(4, 0, 0, false))).contains("2 guaranteed"));
    assertTrue(plain(table.describe(new Rolls(1, 2, 100, true))).contains("3 guaranteed"));
    assertTrue(plain(table.describe(new Rolls(1, 1, 0, true))).contains("1 guaranteed · No bonus drops"));
    assertTrue(plain(table.describe(new Rolls(3, 1, 50, true))).contains("50% chance of one extra"));
  }

  @Test
  void differentPoolsCanShareARarityAndVerySmallChancesStayVisible() {
    Component rarity = Component.text("Relic", NamedTextColor.RED);
    var table = new GearPreview(List.of(
        List.of(new Entry(rarity, "DIAMOND_BOOTS", 99.999)),
        List.of(new Entry(rarity, "NETHERITE_BOOTS", 0.001))));
    String preview = plain(table.describe(new Rolls(1, 1, 0.001, true)));
    assertTrue(preview.contains("<0.01% chance of a second"), preview);
    assertTrue(preview.contains("100% Relic"), preview);
    assertTrue(preview.contains(">99.99% Diamond · <0.01% Netherite"), preview);
  }

  @Test
  void itemLabelsCannotChangeTheDialogActions() {
    Component lore = Component.text("Guild\nRelic", NamedTextColor.AQUA)
        .clickEvent(ClickEvent.runCommand("/mam bounty claim"));
    Component label = GearPreview.rarityLabel("special", lore);
    assertEquals("Guild Relic", plain(label));
    assertEquals(NamedTextColor.AQUA, label.color());
    assertNull(label.clickEvent());
    assertEquals("special", plain(GearPreview.rarityLabel("special", Component.empty())));
  }
}
