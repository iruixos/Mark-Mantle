package org.bukkit.enchantments;

import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;

/** Test classpath only. Implements the vanilla enchantments used in stock combat gear. */
public enum Enchantment implements Keyed {
    POWER("power"), SHARPNESS("sharpness"), PROTECTION("protection"),
    FEATHER_FALLING("feather_falling"), QUICK_CHARGE("quick_charge");

    private final NamespacedKey key;

    Enchantment(String id) { key = NamespacedKey.minecraft(id); }

    public NamespacedKey getKey() { return key; }
    public boolean canEnchantItem(ItemStack item) {
        Material material = item.getType();
        return switch (this) {
            case POWER -> material == Material.BOW;
            case SHARPNESS -> material.name().endsWith("_SWORD") || material.name().endsWith("_AXE");
            case PROTECTION -> material.name().endsWith("_CHESTPLATE");
            case FEATHER_FALLING -> material.name().endsWith("_BOOTS");
            case QUICK_CHARGE -> material == Material.CROSSBOW;
        };
    }
    public int getStartLevel() { return 1; }
    public int getMaxLevel() { return 5; }
}
