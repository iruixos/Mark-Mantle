package org.bukkit.enchantments;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;

/** Test registry built from the installed version's vanilla enchantments and nested item tags. */
public final class Enchantment implements Keyed {
    private final NamespacedKey key;
    private final int max;
    private final Set<String> items, excludes;

    private Enchantment(String row) {
        var fields=row.split("\\t",-1);
        key=NamespacedKey.minecraft(fields[0]); max=Integer.parseInt(fields[1]);
        items=Set.copyOf(List.of(fields[2].split(","))); excludes=Set.copyOf(List.of(fields[3].split(",")));
    }
    private static final Enchantment[] ALL;
    static {
        try (var stream=Enchantment.class.getResourceAsStream("/minecraft-enchantments.tsv")) {
            ALL=new String(stream.readAllBytes(),StandardCharsets.UTF_8).lines().map(Enchantment::new).toArray(Enchantment[]::new);
        } catch (java.io.IOException e) { throw new ExceptionInInitializerError(e); }
    }
    public static Enchantment[] values() { return ALL.clone(); }
    public NamespacedKey getKey() { return key; }
    public boolean canEnchantItem(ItemStack stack) { return items.contains(stack.getType().name().toLowerCase(Locale.ROOT)); }
    public boolean conflictsWith(Enchantment other) { return excludes.contains(other.key.getKey()); }
    public int getStartLevel() { return 1; }
    public int getMaxLevel() { return max; }
    public Component displayName(int level) { return Component.text(key.getKey()+" "+level); }
}
