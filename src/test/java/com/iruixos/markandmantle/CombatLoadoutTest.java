package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import com.iruixos.markandmantle.GuildData.Rank;
import java.util.List;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class CombatLoadoutTest {
  @Test
  void prePatchSnapshotKeepsItsFormulas() {
    var saved = new YamlConfiguration();
    saved.set("combat.attack-damage", 12);
    var combat = CombatLoadout.read(saved, true);
    assertEquals(9, combat.heavyAttackDamageFor(Rank.S));
    assertEquals(0, combat.heavyAttackDamageFor(Rank.A));
    assertFalse(combat.usesHeavyStrike(Rank.A));
    assertEquals(15, combat.groundSlamDamageFor(Rank.S));
    assertEquals(12, combat.chargeDamageFor(Rank.S));
    assertEquals(12, combat.abilityCooldown());
    assertEquals(18, combat.scaled(Rank.S, 2, 1.2).groundSlamDamageFor(Rank.S), 1e-8);
  }

  @Test
  void partyScalesEachDamageSourceOnceAndPersistsIt() {
    var config = new YamlConfiguration();
    config.set("combat.health", 105);
    config.set("combat.attack-damage", 11);
    config.set("combat.ranged-damage", 7);
    config.set("combat.ground-slam-damage", 16);
    config.set("combat.charge-damage", 13);
    config.set("combat.abilities", List.of("ground-slam", "charge"));
    config.set("combat.ability-cooldown-seconds", 11);
    var issued = CombatLoadout.read(config, false).scaled(Rank.S, 2.5, 1.3);
    var saved = new YamlConfiguration();
    issued.write(saved);
    var restored = CombatLoadout.read(saved, true);
    assertEquals(issued, restored);
    assertFalse(restored.usesHeavyStrike(Rank.S));
    assertEquals(262.5, restored.healthFor(Rank.S));
    assertEquals(14.3, restored.attackDamageFor(Rank.S), 1e-8);
    assertEquals(9.1, restored.rangedDamage(), 1e-8);
    assertEquals(20.8, restored.groundSlamDamageFor(Rank.S), 1e-8);
    assertEquals(16.9, restored.chargeDamageFor(Rank.S), 1e-8);
    assertEquals(11, restored.abilityCooldown());
  }

  @Test
  void heavyStrikePersistsItsOwnCooldownWithoutNamedAbilities() {
    var config = new YamlConfiguration();
    config.set("combat.heavy-attack-damage", 30);
    config.set("combat.ability-cooldown-seconds", 11);
    var issued = CombatLoadout.read(config, false).scaled(Rank.S, 1.5, 1.1);
    var saved = new YamlConfiguration();
    issued.write(saved);
    assertEquals(11, CombatLoadout.read(saved, true).abilityCooldown());
    assertEquals(33, CombatLoadout.read(saved, true).heavyAttackDamageFor(Rank.S));
    assertTrue(issued.usesHeavyStrike(Rank.S));
    config.set("combat.heavy-attack-damage", 0);
    assertFalse(CombatLoadout.read(config, false).usesHeavyStrike(Rank.S));
  }

  @Test
  void specialDamageIsBoundedAndZeroIsAnExplicitOptOut() {
    for (String key : List.of("charge-damage", "ground-slam-damage", "heavy-attack-damage")) {
      var config = new YamlConfiguration();
      for (Object bad : List.of(-1, 1025, Double.NaN, Double.POSITIVE_INFINITY, "lots")) {
        config.set("combat." + key, bad);
        assertThrows(IllegalArgumentException.class, () -> CombatLoadout.read(config, false));
      }
      for (int valid : List.of(0, 1024)) {
        config.set("combat." + key, valid);
        var issued = CombatLoadout.read(config, false).scaled(Rank.S, 2, 3);
        var saved = new YamlConfiguration();
        issued.write(saved);
        assertEquals(valid, saved.getDouble("combat." + key));
      }
    }
  }
}
