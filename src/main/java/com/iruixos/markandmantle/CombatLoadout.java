package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Rank;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

record CombatLoadout(
    Double health,
    Double attackDamage,
    Double rangedDamage,
    Double heavyAttackDamage,
    Double groundSlamDamage,
    Double chargeDamage,
    Map<Slot, Gear> equipment,
    java.util.List<Ability> abilities,
    int abilityCooldown,
    double rangedMultiplier) {
  enum Ability {
    CHARGE,
    GROUND_SLAM,
    SPLASH_POTION,
    SHIELD,
    HEAL,
    REINFORCEMENTS
  }

  CombatLoadout(
      Double health,
      Double attackDamage,
      Double rangedDamage,
      Double heavyAttackDamage,
      Map<Slot, Gear> equipment) {
    this(
        health,
        attackDamage,
        rangedDamage,
        heavyAttackDamage,
        null,
        null,
        equipment,
        java.util.List.of(),
        12,
        1);
  }

  CombatLoadout scaled(Rank rank, double hp, double damage) {
    return new CombatLoadout(
        Math.min(1024, healthFor(rank) * hp),
        Math.min(1024, attackDamageFor(rank) * damage),
        scale(rangedDamage, damage),
        Math.min(1024, heavyAttackDamageFor(rank) * damage),
        scale(groundSlamDamage, damage),
        scale(chargeDamage, damage),
        equipment,
        abilities,
        abilityCooldown,
        rangedMultiplier * damage);
  }

  private static Double scale(Double base, double multiplier) {
    return base == null ? null : Math.min(1024, base * multiplier);
  }

  // Keep missing fields compatible with issued hunts and operator-defined loadouts.
  static final double DEFAULT_HEAVY_DAMAGE = 9;
  private static final CombatLoadout INHERITED =
      new CombatLoadout(null, null, null, null, Map.of());

  private static Map<Slot, Gear> fullArmour(String tier) {
    Map<Slot, Gear> gear = new EnumMap<>(Slot.class);
    for (Slot slot : java.util.List.of(Slot.HELMET, Slot.CHESTPLATE, Slot.LEGGINGS, Slot.BOOTS)) {
      gear.put(slot, armour(tier, slot.name()));
    }
    gear.put(Slot.OFF_HAND, Gear.EMPTY);
    return gear;
  }

  static CombatLoadout ironReinforcement() {
    Map<Slot, Gear> gear = fullArmour("IRON");
    gear.put(Slot.MAIN_HAND, new Gear(Material.IRON_SWORD, Map.of()));
    return new CombatLoadout(24.0, 3.5, null, null, Map.copyOf(gear));
  }

  // Resolve new A-rank defaults before issuing the contract. Older snapshots still use
  // the original defaults for any slots or stats that were omitted when they were issued.
  CombatLoadout withARankDefaults(EntityType mob) {
    Map<Slot, Gear> gear = new EnumMap<>(Slot.class);
    if (naturalKit(mob)) {
      for (Slot slot : Slot.values()) gear.put(slot, Gear.EMPTY);
    } else {
      gear.putAll(fullArmour("DIAMOND"));
      gear.put(
          Slot.CHESTPLATE,
          new Gear(Material.DIAMOND_CHESTPLATE, Map.of(Enchantment.PROTECTION, 1)));
      gear.put(
          Slot.BOOTS, new Gear(Material.DIAMOND_BOOTS, Map.of(Enchantment.FEATHER_FALLING, 1)));
      Gear weapon =
          switch (mob) {
            case PILLAGER -> new Gear(Material.CROSSBOW, Map.of(Enchantment.QUICK_CHARGE, 1));
            case SKELETON, STRAY, BOGGED, PARCHED ->
                new Gear(Material.BOW, Map.of(Enchantment.POWER, 2));
            case FROSTBITE -> new Gear(Material.ICE_BALL, Map.of());
            case PIGLIN_BRUTE -> new Gear(Material.GOLDEN_AXE, Map.of(Enchantment.SHARPNESS, 1));
            case VINDICATOR -> new Gear(Material.DIAMOND_AXE, Map.of(Enchantment.SHARPNESS, 1));
            default -> new Gear(Material.DIAMOND_SWORD, Map.of(Enchantment.SHARPNESS, 1));
          };
      gear.put(Slot.MAIN_HAND, weapon);
    }
    gear.putAll(equipment);
    return new CombatLoadout(
        health == null ? 69.0 : health,
        attackDamage == null ? 8.5 : attackDamage,
        rangedDamage,
        heavyAttackDamage,
        groundSlamDamage,
        chargeDamage,
        Map.copyOf(gear),
        abilities,
        abilityCooldown,
        rangedMultiplier);
  }

  enum Slot {
    HELMET(EquipmentSlot.HEAD),
    CHESTPLATE(EquipmentSlot.CHEST),
    LEGGINGS(EquipmentSlot.LEGS),
    BOOTS(EquipmentSlot.FEET),
    MAIN_HAND(EquipmentSlot.HAND),
    OFF_HAND(EquipmentSlot.OFF_HAND);

    final EquipmentSlot bukkitSlot;

    Slot(EquipmentSlot bukkitSlot) {
      this.bukkitSlot = bukkitSlot;
    }

    String configKey() {
      return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }

  private record Gear(
      Material material,
      Map<Enchantment, Integer> enchantments,
      Map<String, Integer> savedEnchantments) {
    Gear(Material material, Map<Enchantment, Integer> enchantments) {
      this(material, enchantments, savedKeys(enchantments));
    }

    private static Map<String, Integer> savedKeys(Map<Enchantment, Integer> enchantments) {
      var keys = new LinkedHashMap<String, Integer>();
      enchantments.forEach((enchantment, level) -> keys.put(enchantment.key().asString(), level));
      return java.util.Collections.unmodifiableMap(keys);
    }

    private static final Gear EMPTY = new Gear(Material.AIR, Map.of());

    ItemStack createItem() {
      if (material.isAir()) {
        return null;
      }
      ItemStack item = new ItemStack(material);
      item.addEnchantments(enchantments);
      return item;
    }

    static Gear read(ConfigurationSection section) {
      String materialName = section.getString("material");
      Material material = materialName == null ? null : Material.matchMaterial(materialName);
      if (material == null || (!material.isItem() && material != Material.AIR)) {
        throw invalid(section, "material must be a Minecraft item or AIR");
      }
      ConfigurationSection configured = optionalSection(section, "enchantments");
      if (configured == null || configured.getKeys(false).isEmpty()) {
        return new Gear(material, Map.of());
      }
      if (material.isAir()) {
        throw invalid(section, "AIR cannot have enchantments");
      }
      ItemStack item = new ItemStack(material);
      var registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
      Map<Enchantment, Integer> enchantments = new LinkedHashMap<>();
      for (String id : configured.getKeys(false)) {
        NamespacedKey key = NamespacedKey.fromString(id.toLowerCase(Locale.ROOT));
        Enchantment enchantment = key == null ? null : registry.get(key);
        int level = configured.isInt(id) ? configured.getInt(id) : 0;
        if (enchantment == null
            || !enchantment.canEnchantItem(item)
            || level < enchantment.getStartLevel()
            || level > enchantment.getMaxLevel()) {
          throw invalid(configured, "invalid enchantment or level for " + material + " at " + id);
        }
        enchantments.put(enchantment, level);
      }
      return new Gear(material, Map.copyOf(enchantments));
    }

    void write(ConfigurationSection section) {
      section.set("material", material.name());
      if (!enchantments.isEmpty()) {
        ConfigurationSection configured = section.createSection("enchantments");
        savedEnchantments.forEach(configured::set);
      }
    }
  }

  static CombatLoadout read(ConfigurationSection contract, boolean issued) {
    ConfigurationSection section = optionalSection(contract, "combat");
    if (section == null) {
      return INHERITED;
    }
    Double health = section.contains("health") ? section.getDouble("health") : null;
    if (health != null && (!Double.isFinite(health) || health < 1 || health > 1024)) {
      throw invalid(section, "health must be between 1 and 1024 HP");
    }
    Double attackDamage = readDamage(section, "attack-damage");
    Double rangedDamage = readDamage(section, "ranged-damage");
    Double heavyAttackDamage = readDamage(section, "heavy-attack-damage");
    Map<Slot, Gear> equipment = new EnumMap<>(Slot.class);
    ConfigurationSection configured = optionalSection(section, "equipment");
    if (configured != null) {
      for (String key : configured.getKeys(false)) {
        Slot slot;
        try {
          slot = Slot.valueOf(key.toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException error) {
          throw invalid(configured, "unknown equipment slot " + key);
        }
        equipment.put(slot, Gear.read(GuildData.child(configured, key)));
      }
    }
    var abilities = new java.util.ArrayList<Ability>();
    for (String value : GuildData.savedList(section, "abilities", String.class)) {
      Ability ability = Ability.valueOf(value.toUpperCase(Locale.ROOT).replace('-', '_'));
      if (!abilities.contains(ability)) abilities.add(ability);
    }
    int cooldown = section.getInt("ability-cooldown-seconds", 12);
    if ((section.contains("ability-cooldown-seconds") && !section.isInt("ability-cooldown-seconds"))
        || cooldown < 5
        || cooldown > 120)
      throw new IllegalArgumentException(
          section.getCurrentPath()
              + ".ability-cooldown-seconds must be a whole number from 5 to 120");
    // Issued snapshots include the party damage scale, capped at 3x during issue.
    int limit = issued ? 15 : 5;
    Object multiplier = section.get("ranged-multiplier", 1);
    if (!(multiplier instanceof Number number)
        || !Double.isFinite(number.doubleValue())
        || number.doubleValue() < 1
        || number.doubleValue() > limit)
      throw new IllegalArgumentException(
          section.getCurrentPath() + ".ranged-multiplier must be a number from 1 to " + limit);
    double rangedMultiplier = number.doubleValue();
    return new CombatLoadout(
        health,
        attackDamage,
        rangedDamage,
        heavyAttackDamage,
        readDamage(section, "ground-slam-damage"),
        readDamage(section, "charge-damage"),
        Map.copyOf(equipment),
        java.util.List.copyOf(abilities),
        cooldown,
        rangedMultiplier);
  }

  void write(ConfigurationSection contract) {
    ConfigurationSection section = contract.createSection("combat");
    section.set("health", health);
    section.set("attack-damage", attackDamage);
    section.set("ranged-damage", rangedDamage);
    section.set("heavy-attack-damage", heavyAttackDamage);
    section.set("ground-slam-damage", groundSlamDamage);
    section.set("charge-damage", chargeDamage);
    if (!abilities.isEmpty()) {
      section.set("abilities", abilities.stream().map(Enum::name).toList());
    }
    if (!abilities.isEmpty() || abilityCooldown != 12)
      section.set("ability-cooldown-seconds", abilityCooldown);
    if (rangedMultiplier != 1) section.set("ranged-multiplier", rangedMultiplier);
    if (!equipment.isEmpty()) {
      ConfigurationSection configured = section.createSection("equipment");
      for (Slot slot : Slot.values()) {
        Gear gear = equipment.get(slot);
        if (gear != null) {
          gear.write(configured.createSection(slot.configKey()));
        }
      }
    }
  }

  double healthFor(Rank rank) {
    return health == null ? rank.health() : health;
  }

  double attackDamageFor(Rank rank) {
    return attackDamage == null ? rank.attack() : attackDamage;
  }

  boolean usesHeavyStrike(Rank rank) {
    return abilities.isEmpty() && heavyAttackDamageFor(rank) > 0;
  }

  double heavyAttackDamageFor(Rank rank) {
    return rank == Rank.S
        ? (heavyAttackDamage == null ? DEFAULT_HEAVY_DAMAGE : heavyAttackDamage)
        : 0;
  }

  double groundSlamDamageFor(Rank rank) {
    return groundSlamDamage == null ? attackDamageFor(rank) * 1.25 : groundSlamDamage;
  }

  double chargeDamageFor(Rank rank) {
    return chargeDamage == null ? attackDamageFor(rank) : chargeDamage;
  }

  private static Double readDamage(ConfigurationSection section, String key) {
    if (!section.contains(key)) {
      return null;
    }
    Object configured = section.get(key);
    if (configured instanceof Number value) {
      double damage = value.doubleValue();
      if (Double.isFinite(damage) && damage >= 0 && damage <= 1024) {
        return damage;
      }
    }
    throw invalid(section, key + " must be a number between 0 and 1024 HP");
  }

  void equip(EntityEquipment target, Rank rank, EntityType mob) {
    Slot[] slots = Slot.values();
    Map<Slot, Gear> fallback =
        equipment.size() < slots.length ? defaults(rank, mob).equipment : Map.of();
    for (Slot slot : slots) {
      Gear gear = equipment.getOrDefault(slot, fallback.get(slot));
      target.setItem(slot.bukkitSlot, gear.createItem());
      target.setDropChance(slot.bukkitSlot, 0);
    }
  }

  static CombatLoadout defaults(Rank rank, EntityType mob) {
    String armour =
        switch (rank) {
          case D -> "LEATHER";
          case C -> "CHAINMAIL";
          case B, A -> "IRON";
          case S -> "DIAMOND";
        };
    Map<Slot, Gear> equipment = new EnumMap<>(Slot.class);
    if (naturalKit(mob)) {
      for (Slot slot : Slot.values()) equipment.put(slot, Gear.EMPTY);
      return new CombatLoadout(rank.health(), rank.attack(), null, null, Map.copyOf(equipment));
    }
    equipment.put(Slot.HELMET, armour(armour, "HELMET"));
    equipment.put(Slot.CHESTPLATE, armour(armour, "CHESTPLATE"));
    equipment.put(
        Slot.LEGGINGS,
        rank.ordinal() >= Rank.B.ordinal() ? armour(armour, "LEGGINGS") : Gear.EMPTY);
    equipment.put(
        Slot.BOOTS, rank.ordinal() >= Rank.A.ordinal() ? armour(armour, "BOOTS") : Gear.EMPTY);
    equipment.put(Slot.MAIN_HAND, defaultWeapon(rank, mob));
    equipment.put(Slot.OFF_HAND, Gear.EMPTY);
    return new CombatLoadout(
        rank.health(),
        rank.attack(),
        null,
        rank == Rank.S ? DEFAULT_HEAVY_DAMAGE : null,
        Map.copyOf(equipment));
  }

  private static Gear armour(String tier, String piece) {
    return new Gear(Material.valueOf(tier + "_" + piece), Map.of());
  }

  private static boolean naturalKit(EntityType mob) {
    return mob == EntityType.WOLF || mob == EntityType.WITCH || mob == EntityType.EVOKER;
  }

  private static Gear defaultWeapon(Rank rank, EntityType mob) {
    if (mob == EntityType.PILLAGER) return new Gear(Material.CROSSBOW, Map.of());
    if (mob == EntityType.FROSTBITE) return new Gear(Material.ICE_BALL, Map.of());
    if (mob == EntityType.PIGLIN_BRUTE) return new Gear(Material.GOLDEN_AXE, Map.of());
    if (mob == EntityType.SKELETON
        || mob == EntityType.STRAY
        || mob == EntityType.BOGGED
        || mob == EntityType.PARCHED) {
      int power =
          switch (rank) {
            case D -> 0;
            case C, A -> 1;
            case B -> 2;
            case S -> 3;
          };
      return new Gear(Material.BOW, power == 0 ? Map.of() : Map.of(Enchantment.POWER, power));
    }
    Material weapon =
        switch (rank) {
          case D -> Material.WOODEN_SWORD;
          case C -> Material.STONE_SWORD;
          case B -> Material.IRON_SWORD;
          case A -> mob == EntityType.VINDICATOR ? Material.IRON_AXE : Material.IRON_SWORD;
          case S -> Material.DIAMOND_SWORD;
        };
    return new Gear(weapon, Map.of());
  }

  private static ConfigurationSection optionalSection(ConfigurationSection parent, String key) {
    return parent.contains(key) ? GuildData.child(parent, key) : null;
  }

  private static IllegalArgumentException invalid(ConfigurationSection section, String reason) {
    return new IllegalArgumentException(section.getCurrentPath() + " " + reason);
  }
}
