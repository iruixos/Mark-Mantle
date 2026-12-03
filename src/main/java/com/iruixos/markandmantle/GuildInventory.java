package com.iruixos.markandmantle;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** A read-only guild chest. Only slots with an explicit action can change player state. */
final class GuildInventory implements InventoryHolder {
    static final int PAGE_SIZE = 45;

    @FunctionalInterface
    interface Action {
        void run() throws IOException;
    }

    final UUID owner;
    final BooleanSupplier canUse;
    private final Inventory inventory;
    private final Action[] actions;

    GuildInventory(Player player, int size, String title, BooleanSupplier canUse) {
        owner = player.getUniqueId();
        this.canUse = canUse;
        inventory = Bukkit.createInventory(this, size, Component.text(title, NamedTextColor.GOLD));
        actions = new Action[size];
    }

    @Override public Inventory getInventory() { return inventory; }

    void open(Player player) { player.openInventory(inventory); }

    void button(int slot, ItemStack icon, Action action) {
        inventory.setItem(slot, icon);
        actions[slot] = action;
    }

    Action action(int slot) {
        return slot >= 0 && slot < actions.length ? actions[slot] : null;
    }

    static int pages(int count) { return count == 0 ? 1 : 1 + (count - 1) / PAGE_SIZE; }

    static ItemStack icon(Material material, String name, NamedTextColor color, List<? extends Component> lore) {
        var item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
            meta.lore(lore.stream().map(line -> line.decoration(TextDecoration.ITALIC, false)).toList());
        });
        return item;
    }

    static ItemStack icon(Material material, String name, NamedTextColor color) {
        return icon(material, name, color, List.of());
    }

    void navigation(int page, int total, String backLabel, Action back, IntConsumer turnPage) {
        button(45, icon(Material.ARROW, backLabel, NamedTextColor.GREEN), back);
        if (page > 1)
            button(48, icon(Material.ARROW, "Previous page", NamedTextColor.YELLOW), () -> turnPage.accept(page - 1));
        inventory.setItem(49, icon(Material.BOOK, "Page " + page + " of " + total, NamedTextColor.WHITE));
        if (page < total)
            button(50, icon(Material.ARROW, "Next page", NamedTextColor.YELLOW), () -> turnPage.accept(page + 1));
    }
}
