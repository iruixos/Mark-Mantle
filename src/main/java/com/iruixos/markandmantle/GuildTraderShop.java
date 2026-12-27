package com.iruixos.markandmantle;

import static com.iruixos.markandmantle.GuildInventory.icon;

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

final class GuildTraderShop {
  private static final String FILE = "guild-trader.yml";
  private static final int BUY_SLOT = 15;
  private static final int FIRST_PRICE_SLOT = 18;
  private static final int PRICE_SLOTS_PER_PAGE = 36;

  record Ware(ItemStack goods, EmeraldPrice price) {}

  private final List<Ware> wares;

  private final CurrencyExchange exchange;

  GuildTraderShop(List<Ware> wares, CurrencyExchange exchange) {
    this.wares = List.copyOf(wares);
    this.exchange = exchange;
  }

  static GuildTraderShop load(MarkAndMantle plugin) {
    var wares = new ArrayList<Ware>();
    var exchange = CurrencyExchange.DISABLED;
    try {
      var path = plugin.getDataFolder().toPath().resolve(FILE);
      if (Files.notExists(path)) plugin.saveResource(FILE, false);
      var yaml = new YamlConfiguration();
      yaml.load(path.toFile());
      var stock = yaml.getConfigurationSection("wares");
      if (stock == null)
        throw new IllegalArgumentException("wares must be a mapping of item IDs to offers");
      try {
        exchange = CurrencyExchange.read(yaml.get(CurrencyExchange.KEY));
      } catch (IllegalArgumentException invalid) {
        plugin.getLogger().warning(FILE + " exchange disabled: " + invalid.getMessage());
      }
      for (String id : stock.getKeys(false)) {
        try {
          var offer = stock.getConfigurationSection(id);
          if (offer == null || !offer.isString("item"))
            throw new IllegalArgumentException("expected an item specification");
          var goods = MilestoneItems.parse(offer.getString("item"));
          var price = EmeraldPrice.read(offer.get("price"));
          exchange.checkWare(goods, price);
          wares.add(new Ware(goods, price));
        } catch (IllegalArgumentException invalid) {
          plugin
              .getLogger()
              .warning(FILE + " wares." + id + " was skipped: " + invalid.getMessage());
        }
      }
    } catch (IOException | InvalidConfigurationException | IllegalArgumentException invalid) {
      plugin
          .getLogger()
          .log(
              Level.SEVERE, "Could not load " + FILE + ". The Guild Trader has no wares.", invalid);
    }
    return new GuildTraderShop(wares, exchange);
  }

  // Run Bukkit item and enchantment checks on the server thread before publishing anything.
  static GuildTraderShop validated(TraderFile.Shop shop) {
    var wares = new ArrayList<Ware>();
    shop.offers()
        .forEach(
            (id, offer) -> {
              try {
                var goods = MilestoneItems.parse(offer.item());
                shop.exchange().checkWare(goods, offer.price());
                wares.add(new Ware(goods, offer.price()));
              } catch (IllegalArgumentException bad) {
                throw new IllegalArgumentException(
                    "Invalid offer in " + id + ": " + bad.getMessage());
              }
            });
    return new GuildTraderShop(wares, shop.exchange());
  }

  void open(Player player, WanderingTrader trader, BooleanSupplier canUse) {
    if (!exchange.enabled()) {
      browse(player, trader, canUse, 1);
      return;
    }
    var menu = new GuildInventory(player, 27, "Guild Trader", canUse);
    menu.button(
        11,
        icon(
            Material.CHEST,
            "Browse wares",
            NamedTextColor.GOLD,
            List.of(Component.text(wares.size() + " offers", NamedTextColor.GRAY))),
        () -> browse(player, trader, canUse, 1));
    for (boolean sell : List.of(true, false)) {
      var quote = quote(sell, false);
      menu.button(
          sell ? 13 : 15,
          icon(
              quote.goods.getType(),
              direction(sell),
              NamedTextColor.AQUA,
              List.of(Component.text(describe(quote), NamedTextColor.WHITE))),
          () -> exchangeMenu(player, trader, canUse, sell));
    }
    menu.open(player);
  }

  private static String direction(boolean sell) {
    return sell ? "Diamonds → Emeralds" : "Emeralds → Diamonds";
  }

  private Ware quote(boolean sell, boolean blocks) {
    var rate = sell ? exchange.sell() : exchange.buy();
    int cost = sell ? rate.diamonds() : rate.emeralds();
    var price =
        sell
            ? new EmeraldPrice(0, 0, blocks ? 0 : cost, blocks ? cost : 0)
            : new EmeraldPrice(blocks ? 0 : cost, blocks ? cost : 0);
    Material material =
        sell
            ? (blocks ? Material.EMERALD_BLOCK : Material.EMERALD)
            : (blocks ? Material.DIAMOND_BLOCK : Material.DIAMOND);
    return new Ware(ItemStack.of(material, sell ? rate.emeralds() : rate.diamonds()), price);
  }

  private static String describe(Ware quote) {
    String unit = quote.goods.getType().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    return quote.price.display() + " → " + EmeraldPrice.count(quote.goods.getAmount(), unit);
  }

  private void exchangeMenu(
      Player player, WanderingTrader trader, BooleanSupplier canUse, boolean sell) {
    var menu = new GuildInventory(player, 27, direction(sell), canUse);
    for (boolean blocks : List.of(false, true)) {
      var quote = quote(sell, blocks);
      var item =
          icon(
              quote.goods.getType(),
              describe(quote),
              NamedTextColor.GREEN,
              List.of(
                  Component.text(
                      blocks ? "Nine trades in blocks" : "Single trade", NamedTextColor.GRAY),
                  Component.text("Click to review", NamedTextColor.YELLOW)));
      item.setAmount(quote.goods.getAmount());
      menu.button(
          blocks ? 14 : 12,
          item,
          () ->
              confirm(
                  player,
                  trader,
                  canUse,
                  quote,
                  true,
                  () -> exchangeMenu(player, trader, canUse, sell)));
    }
    menu.button(
        18, icon(Material.ARROW, "Back", NamedTextColor.GREEN), () -> open(player, trader, canUse));
    menu.open(player);
  }

  void browse(Player player, WanderingTrader trader, BooleanSupplier canUse, int page) {
    int pages = GuildInventory.pages(wares.size());
    int size = pages > 1 ? 54 : Math.max(9, Math.ceilDiv(wares.size(), 9) * 9);
    if (exchange.enabled() && pages == 1) size += 9;
    var menu = new GuildInventory(player, size, "Guild Trader · Wares", canUse);
    int first = (page - 1) * GuildInventory.PAGE_SIZE;
    for (int i = first; i < Math.min(wares.size(), first + GuildInventory.PAGE_SIZE); i++) {
      var ware = wares.get(i);
      var preview = ware.goods.clone();
      preview.editMeta(meta -> meta.lore(priceLore(ware.price)));
      menu.button(
          i - first,
          preview,
          () ->
              confirm(
                  player, trader, canUse, ware, false, () -> browse(player, trader, canUse, page)));
    }
    if (wares.isEmpty())
      menu.getInventory()
          .setItem(4, icon(Material.BARRIER, "No wares available", NamedTextColor.GRAY));
    GuildInventory.Action back =
        exchange.enabled() ? () -> open(player, trader, canUse) : player::closeInventory;
    if (pages > 1)
      menu.navigation(
          page,
          pages,
          exchange.enabled() ? "Back" : "Close",
          back,
          next -> browse(player, trader, canUse, next));
    else if (exchange.enabled())
      menu.button(size - 9, icon(Material.ARROW, "Back", NamedTextColor.GREEN), back);
    menu.open(player);
  }

  private static List<Component> priceLore(EmeraldPrice price) {
    var lines = new ArrayList<Component>(2);
    if (price.total() > 0) {
      String green = new EmeraldPrice(price.emeralds(), price.blocks()).display();
      lines.add(
          Component.text("Price: " + green, NamedTextColor.GREEN)
              .decoration(TextDecoration.ITALIC, false));
    }
    if (price.diamondTotal() > 0) {
      String blue = new EmeraldPrice(0, 0, price.diamonds(), price.diamondBlocks()).display();
      lines.add(
          Component.text((lines.isEmpty() ? "Price: " : "+ ") + blue, NamedTextColor.AQUA)
              .decoration(TextDecoration.ITALIC, false));
    }
    return lines;
  }

  private void confirm(
      Player player,
      WanderingTrader trader,
      BooleanSupplier canUse,
      Ware ware,
      boolean conversion,
      Runnable back) {
    EmeraldPrice price = ware.price;
    var priceSlots = new ArrayList<ItemStack>();
    addCurrencyStacks(priceSlots, Material.EMERALD_BLOCK, price.blocks(), "emerald block");
    if (price.emeralds() > 0 && !priceSlots.isEmpty() && priceSlots.size() % 9 == 0) {
      // Wrap the last block and the first loose emerald together, even at a page boundary.
      priceSlots.add(priceSlots.size() - 1, null);
    }
    addCurrencyStacks(priceSlots, Material.EMERALD, price.emeralds(), "emerald");
    addCurrencyStacks(priceSlots, Material.DIAMOND_BLOCK, price.diamondBlocks(), "diamond block");
    addCurrencyStacks(priceSlots, Material.DIAMOND, price.diamonds(), "diamond");
    int rows = Math.ceilDiv(Math.min(priceSlots.size(), PRICE_SLOTS_PER_PAGE), 9);
    var menu =
        new GuildInventory(
            player,
            FIRST_PRICE_SLOT + rows * 9,
            conversion
                ? "Confirm exchange"
                : price.total() > 0 && price.diamondTotal() > 0
                    ? "Confirm purchase"
                    : "Confirm · " + price.totals(),
            canUse);
    menu.getInventory().setItem(4, ware.goods.clone());
    showPrice(menu, priceSlots, 0);
    menu.button(
        11,
        icon(Material.RED_DYE, "Cancel", NamedTextColor.RED),
        () -> {
          // A plugin can veto reopening the wares and leave an already settled quote on screen.
          if (menu.action(BUY_SLOT) != null) {
            menu.button(BUY_SLOT, null, null);
            trader
                .getWorld()
                .playSound(
                    trader, Sound.ENTITY_WANDERING_TRADER_NO, SoundCategory.NEUTRAL, .9f, 1f);
          }
          back.run();
        });
    var accept =
        conversion
            ? icon(Material.LIME_DYE, "Exchange " + describe(ware), NamedTextColor.GREEN)
            : icon(Material.LIME_DYE, "Buy bundle", NamedTextColor.GREEN, priceLore(price));
    menu.button(
        BUY_SLOT,
        accept,
        () -> {
          switch (EmeraldPayments.purchase(player.getInventory(), price, ware.goods)) {
            case PURCHASED -> {
              // Consume this confirmation before returning to the list, even if opening it is
              // cancelled.
              menu.button(BUY_SLOT, null, null);
              player.sendMessage(
                  Component.text(
                          (conversion ? "Received " : "Purchased ")
                              + ware.goods.getAmount()
                              + " × ",
                          NamedTextColor.GREEN)
                      .append(Component.translatable(ware.goods.getType().translationKey()))
                      .append(Component.text(" for " + price.display() + ".")));
              celebratePurchase(trader);
              back.run();
            }
            case INSUFFICIENT_FUNDS ->
                player.sendMessage(
                    Component.text(
                        "You need "
                            + price.totals()
                            + ". Each block counts as nine of its own currency.",
                        NamedTextColor.RED));
            case NO_ROOM ->
                player.sendMessage(
                    Component.text("Make room for the items and any change.", NamedTextColor.RED));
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
    var visible =
        priceSlots.subList(first, Math.min(first + PRICE_SLOTS_PER_PAGE, priceSlots.size()));
    for (int slot = FIRST_PRICE_SLOT; slot < inventory.getSize(); slot++) inventory.clear(slot);
    int slot = FIRST_PRICE_SLOT + Math.max(0, (9 - visible.size()) / 2);
    for (ItemStack stack : visible) inventory.setItem(slot++, stack);

    int pages = Math.ceilDiv(priceSlots.size(), PRICE_SLOTS_PER_PAGE);
    if (pages == 1) return;
    inventory.setItem(
        13, icon(Material.BOOK, "Price page " + (page + 1) + " of " + pages, NamedTextColor.WHITE));
    if (page > 0)
      menu.button(
          0,
          icon(Material.ARROW, "Previous price page", NamedTextColor.YELLOW),
          () -> showPrice(menu, priceSlots, page - 1));
    else menu.button(0, null, null);
    if (page + 1 < pages)
      menu.button(
          8,
          icon(Material.ARROW, "Next price page", NamedTextColor.YELLOW),
          () -> showPrice(menu, priceSlots, page + 1));
    else menu.button(8, null, null);
  }

  private static void addCurrencyStacks(
      List<ItemStack> stacks, Material material, int amount, String unit) {
    int limit = material.getMaxStackSize();
    if (amount >= limit)
      stacks.addAll(Collections.nCopies(amount / limit, currency(material, limit, unit)));
    int remainder = amount % limit;
    if (remainder > 0) stacks.add(currency(material, remainder, unit));
  }

  private static ItemStack currency(Material material, int amount, String unit) {
    var color =
        material == Material.DIAMOND || material == Material.DIAMOND_BLOCK
            ? NamedTextColor.AQUA
            : NamedTextColor.GREEN;
    var item = icon(material, EmeraldPrice.count(amount, unit), color);
    item.setAmount(amount);
    return item;
  }
}
