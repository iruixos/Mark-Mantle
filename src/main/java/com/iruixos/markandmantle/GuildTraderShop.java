package com.iruixos.markandmantle;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.inventory.ItemStack;

import static com.iruixos.markandmantle.GuildInventory.icon;

final class GuildTraderShop {
    private static final String FILE = "guild-trader.yml";
    private static final int BUY_SLOT = 15;
    private static final int FIRST_PRICE_SLOT = 18;
    private static final int PRICE_SLOTS_PER_PAGE = 36;
    record Ware(ItemStack goods, EmeraldPrice price) {}
    private final List<Ware> wares;

    GuildTraderShop(List<Ware> wares) { this.wares = List.copyOf(wares); }

    static GuildTraderShop load(MarkAndMantle plugin) {
        var wares = new ArrayList<Ware>();
        try {
            var path = plugin.getDataFolder().toPath().resolve(FILE);
            if (Files.notExists(path)) plugin.saveResource(FILE, false);
            var yaml = new YamlConfiguration();
            yaml.load(path.toFile());
            var stock = yaml.getConfigurationSection("wares");
            if (stock == null) throw new IllegalArgumentException("wares must be a mapping of item IDs to offers");
            for (String id : stock.getKeys(false)) {
                try {
                    var offer = stock.getConfigurationSection(id);
                    if (offer == null || !offer.isString("item"))
                        throw new IllegalArgumentException("expected an item specification");
                    var goods = MilestoneItems.parse(offer.getString("item"));
                    wares.add(new Ware(goods, EmeraldPrice.read(offer.get("price"))));
                } catch (IllegalArgumentException invalid) {
                    plugin.getLogger().warning(FILE + " wares." + id + " was skipped: " + invalid.getMessage());
                }
            }
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException invalid) {
            plugin.getLogger().log(Level.SEVERE, "Could not load " + FILE + ". The Guild Trader has no wares.", invalid);
        }
        return new GuildTraderShop(wares);
    }

    void browse(Player player, WanderingTrader trader, BooleanSupplier canUse, int page) {
        int pages = GuildInventory.pages(wares.size());
        int size = pages > 1 ? 54 : Math.max(9, Math.ceilDiv(wares.size(), 9) * 9);
        var menu = new GuildInventory(player, size, "Guild Trader · Wares", canUse);
        int first = (page - 1) * GuildInventory.PAGE_SIZE;
        for (int i = first; i < Math.min(wares.size(), first + GuildInventory.PAGE_SIZE); i++) {
            var ware = wares.get(i);
            var preview = ware.goods.clone();
            preview.editMeta(meta -> meta.lore(List.of(Component.text("Price: " + ware.price.display(), NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false))));
            menu.button(i - first, preview, () -> confirm(player, trader, canUse, page, ware));
        }
        if (wares.isEmpty()) menu.getInventory().setItem(4, icon(Material.BARRIER, "No wares available", NamedTextColor.GRAY));
        if (pages > 1) menu.navigation(page, pages, "Close", player::closeInventory, next -> browse(player, trader, canUse, next));
        menu.open(player);
    }

    private void confirm(Player player, WanderingTrader trader, BooleanSupplier canUse, int page, Ware ware) {
        EmeraldPrice price = ware.price;
        var priceSlots = new ArrayList<ItemStack>();
        addCurrencyStacks(priceSlots, Material.EMERALD_BLOCK, price.blocks(), "emerald block");
        if (price.emeralds() > 0 && !priceSlots.isEmpty() && priceSlots.size() % 9 == 0) {
            // Wrap the last block and the first loose emerald together, even at a page boundary.
            priceSlots.add(priceSlots.size() - 1, null);
        }
        addCurrencyStacks(priceSlots, Material.EMERALD, price.emeralds(), "emerald");
        int rows = Math.ceilDiv(Math.min(priceSlots.size(), PRICE_SLOTS_PER_PAGE), 9);
        var menu = new GuildInventory(player, FIRST_PRICE_SLOT + rows * 9,
                "Confirm · " + EmeraldPrice.count(price.total(), "emerald"), canUse);
        menu.getInventory().setItem(4, ware.goods.clone());
        showPrice(menu, priceSlots, 0);
        menu.button(11, icon(Material.RED_DYE, "Cancel", NamedTextColor.RED), () -> {
            // A plugin can veto reopening the wares and leave an already settled quote on screen.
            if (menu.action(BUY_SLOT) != null) {
                menu.button(BUY_SLOT, null, null);
                trader.getWorld().playSound(trader, Sound.ENTITY_WANDERING_TRADER_NO, SoundCategory.NEUTRAL, .9f, 1f);
            }
            browse(player, trader, canUse, page);
        });
        menu.button(BUY_SLOT, icon(Material.LIME_DYE, "Buy for " + price.display(), NamedTextColor.GREEN), () -> {
            switch (EmeraldPayments.purchase(player.getInventory(), price, ware.goods)) {
                case PURCHASED -> {
                    // Consume this confirmation before returning to the list, even if opening it is cancelled.
                    menu.button(BUY_SLOT, null, null);
                    player.sendMessage(Component.text("Purchased " + ware.goods.getAmount() + " × ", NamedTextColor.GREEN)
                            .append(Component.translatable(ware.goods.getType().translationKey()))
                            .append(Component.text(" for " + price.display() + ".")));
                    celebratePurchase(trader);
                    browse(player, trader, canUse, page);
                }
                case INSUFFICIENT_FUNDS -> player.sendMessage(Component.text("You need "
                        + EmeraldPrice.count(price.total(), "emerald") + ". Each emerald block counts as nine.", NamedTextColor.RED));
                case NO_ROOM -> player.sendMessage(Component.text("Make room for your purchase and any emerald change.",
                        NamedTextColor.RED));
            }
        });
        menu.open(player);
    }

    private static void celebratePurchase(WanderingTrader trader) {
        var world = trader.getWorld();
        world.playSound(trader, Sound.ENTITY_WANDERING_TRADER_YES, SoundCategory.NEUTRAL, .9f, 1f);
        world.playSound(trader, Sound.ENTITY_PLAYER_LEVELUP, SoundCategory.NEUTRAL, .35f, 1.25f);
        world.spawnParticle(Particle.HAPPY_VILLAGER, trader.getEyeLocation(), 8, .3, .18, .3, 0);
    }

    private static void showPrice(GuildInventory menu, List<ItemStack> priceSlots, int page) {
        var inventory = menu.getInventory();
        int first = page * PRICE_SLOTS_PER_PAGE;
        var visible = priceSlots.subList(first, Math.min(first + PRICE_SLOTS_PER_PAGE, priceSlots.size()));
        for (int slot = FIRST_PRICE_SLOT; slot < inventory.getSize(); slot++) inventory.clear(slot);
        int slot = FIRST_PRICE_SLOT + Math.max(0, (9 - visible.size()) / 2);
        for (ItemStack stack : visible) inventory.setItem(slot++, stack);

        int pages = Math.ceilDiv(priceSlots.size(), PRICE_SLOTS_PER_PAGE);
        if (pages == 1) return;
        inventory.setItem(13, icon(Material.BOOK, "Price page " + (page + 1) + " of " + pages, NamedTextColor.WHITE));
        if (page > 0)
            menu.button(0, icon(Material.ARROW, "Previous price page", NamedTextColor.YELLOW), () -> showPrice(menu, priceSlots, page - 1));
        else menu.button(0, null, null);
        if (page + 1 < pages)
            menu.button(8, icon(Material.ARROW, "Next price page", NamedTextColor.YELLOW), () -> showPrice(menu, priceSlots, page + 1));
        else menu.button(8, null, null);
    }

    private static void addCurrencyStacks(List<ItemStack> stacks, Material material, int amount, String unit) {
        int limit = material.getMaxStackSize();
        if (amount >= limit) stacks.addAll(Collections.nCopies(amount / limit, currency(material, limit, unit)));
        int remainder = amount % limit;
        if (remainder > 0) stacks.add(currency(material, remainder, unit));
    }

    private static ItemStack currency(Material material, int amount, String unit) {
        var item = icon(material, EmeraldPrice.count(amount, unit), NamedTextColor.GREEN);
        item.setAmount(amount);
        return item;
    }
}
