package com.iruixos.markandmantle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

final class MilestoneItems {
    private MilestoneItems() {}

    static List<ItemStack> read(ConfigurationSection entry) {
        String path = entry.getCurrentPath() + ".items";
        if (entry.contains("items") && !entry.isList("items")) throw new IllegalArgumentException(path + " must be a list");
        var items = new ArrayList<ItemStack>();
        for (Object value : entry.getList("items",List.of())) {
            if (!(value instanceof String text)) throw new IllegalArgumentException(path + " must contain item specifications");
            try {
                items.add(parse(text));
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException(path + " has invalid reward '" + text + "': " + invalid.getMessage(),invalid);
            }
        }
        return List.copyOf(items);
    }

    static ItemStack parse(String text) {
        String[] parts = text.trim().split("\\s+");
        Material material = Material.valueOf(parts[0].toUpperCase(Locale.ROOT));
        if (!material.isItem() || material.isAir()) throw new IllegalArgumentException("Expected an item material");
        boolean hasAmount = parts.length > 1 && !parts[1].contains("=");
        int amount = hasAmount ? Integer.parseInt(parts[1]) : 1;
        if (amount < 1 || amount > material.getMaxStackSize()) throw new IllegalArgumentException("Amount exceeds stack limits");
        ItemStack item = ItemStack.of(material,amount);
        for (int i = hasAmount ? 2 : 1; i < parts.length; i++) {
            String[] option = parts[i].split("=",-1);
            if (option.length != 2) throw new IllegalArgumentException("Expected enchantment=level");
            Enchantment enchant = BountyLoot.enchantmentFor(item,option[0]);
            int level = Integer.parseInt(option[1]);
            if (enchant == null || level < enchant.getStartLevel() || level > enchant.getMaxLevel())
                throw new IllegalArgumentException("Unknown, incompatible or out-of-range enchantment " + parts[i]);
            for (Enchantment applied : item.getEnchantments().keySet()) {
                if (applied.equals(enchant) || applied.conflictsWith(enchant) || enchant.conflictsWith(applied))
                    throw new IllegalArgumentException("Duplicate or conflicting enchantment " + option[0]);
            }
            item.addEnchantment(enchant,level);
        }
        return item;
    }

    static List<Component> preview(List<ItemStack> items) {
        var lines = new ArrayList<Component>();
        for (ItemStack item : items) {
            lines.add(Component.text(item.getAmount() + " × ",NamedTextColor.WHITE)
                    .append(Component.translatable(item.getType().translationKey())));
            item.getEnchantments().entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().getKey().toString()))
                    .forEach(e -> lines.add(Component.text("  ",NamedTextColor.AQUA).append(e.getKey().displayName(e.getValue()))));
        }
        return lines;
    }
}
