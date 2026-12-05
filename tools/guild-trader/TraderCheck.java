package com.iruixos.markandmantle;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.logging.Logger;
import io.papermc.paper.plugin.entrypoint.LaunchEntryPointHandler;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityEquipment;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.CraftRegistry;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.inventory.*;
import org.bukkit.craftbukkit.persistence.*;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.bukkit.craftbukkit.scheduler.CraftScheduler;
import static org.mockito.Mockito.*;
import static com.iruixos.markandmantle.EmeraldPayments.Result.*;

/** Uses Paper's actual inventories, item metadata, currency stacks, YAML and inventory events. */
public class TraderCheck {
    private final CraftServer server = mock(CraftServer.class);
    private final MarkAndMantle plugin = mock(MarkAndMantle.class);
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final WanderingTrader shopTrader = mock(WanderingTrader.class);
    private final Queue<Runnable> ticks = new ArrayDeque<>();
    private final Path stockFile = Path.of("guild-trader.yml");
    private Inventory top;
    private GuildProgression menus;
    private GuildData guild;
    private PlayerInventory inventory;

    static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
    static ItemStack stack(Material mat, int amount) { return ItemStack.of(mat, amount); }
    static String text(Component value) { return PlainTextComponentSerializer.plainText().serialize(value); }
    static CraftInventoryPlayer inventory() {
        return new CraftInventoryPlayer(new net.minecraft.world.entity.player.Inventory(mock(ServerPlayer.class), new EntityEquipment()));
    }
    static int units(PlayerInventory inventory, Material material) {
        return Arrays.stream(inventory.getContents()).filter(Objects::nonNull).filter(s -> s.getType() == material)
                .mapToInt(ItemStack::getAmount).sum();
    }

    TraderCheck() throws Exception {
        var logger = Logger.getLogger("TraderCheck");
        when(server.getLogger()).thenReturn(logger);
        when(server.getItemFactory()).thenReturn(CraftItemFactory.instance());
        Bukkit.setServer(server);
        doAnswer(call -> new Tag<Material>() {
            public boolean isTagged(Material value) { return value.name().endsWith("_CARPET"); }
            public Set<Material> getValues() { return Set.of(); }
            public NamespacedKey getKey() { return call.getArgument(1); }
        }).when(server).getTag(anyString(), any(), any());
        when(plugin.getLogger()).thenReturn(logger);
        when(plugin.getDataFolder()).thenReturn(new File("."));
        doAnswer(call -> {
            String name = call.getArgument(0);
            try (var resource = TraderCheck.class.getResourceAsStream("/" + name)) {
                Files.copy(Objects.requireNonNull(resource), Path.of(name));
            }
            return null;
        }).when(plugin).saveResource(anyString(), eq(false));
        var scheduler = mock(CraftScheduler.class);
        when(server.getScheduler()).thenReturn(scheduler);
        doAnswer(call -> { ticks.add(call.getArgument(1)); return null; }).when(scheduler).runTask(eq(plugin), any(Runnable.class));
        when(server.createInventory(any(), anyInt(), any(Component.class))).thenAnswer(call ->
                new CraftInventoryCustom(call.getArgument(0), (int)call.getArgument(1), (Component)call.getArgument(2)));
        guild = new GuildData(Path.of("guild.yml"), Map.of("frontier", Map.of(), "coast", Map.of()));
        var config = new YamlConfiguration();
        try (var reader = new InputStreamReader(TraderCheck.class.getResourceAsStream("/guild-progression.yml"))) { config.load(reader); }
        config.set("milestones", null);
        config.set("titles", null);
        menus = new GuildProgression(plugin, guild, Path.of("players"), config);
        inventory = inventory();
        top = new CraftInventoryCustom(null, 9, Component.empty());
        var view = mock(InventoryView.class);
        when(view.getTopInventory()).thenAnswer(call -> top);
        when(view.getPlayer()).thenReturn(player);
        when(player.getOpenInventory()).thenReturn(view);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.hasPermission("bountyguild.use")).thenReturn(true);
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(shopTrader.getWorld()).thenReturn(world);
        when(shopTrader.getEyeLocation()).thenReturn(new Location(world, 12.5, 65.7, -7.5));
        when(player.getInventory()).thenReturn(inventory);
        allowOpeningMenus();
        doAnswer(call -> { top = new CraftInventoryCustom(null, 9, Component.empty()); return null; }).when(player).closeInventory();
    }

    void click(int slot, ClickType type) {
        var event = new InventoryClickEvent(player.getOpenInventory(), InventoryType.SlotType.CONTAINER, slot, type, InventoryAction.NOTHING);
        menus.guildClick(event);
        check(event.isCancelled(), "read-only slot " + slot);
    }
    void tick() { while (!ticks.isEmpty()) ticks.remove().run(); }
    void click(int slot) { click(slot, ClickType.LEFT); tick(); }

    void cancelledConfirmation() {
        try {
            var method = GuildProgression.class.getMethod("guildClick", InventoryClickEvent.class);
            var handler = method.getAnnotation(org.bukkit.event.EventHandler.class);
            var listener = new org.bukkit.plugin.RegisteredListener(menus,
                    (ignored, event) -> menus.guildClick((InventoryClickEvent)event),
                    handler.priority(), plugin, handler.ignoreCancelled());
            var denied = new InventoryClickEvent(player.getOpenInventory(), InventoryType.SlotType.CONTAINER,
                    15, ClickType.LEFT, InventoryAction.NOTHING);
            denied.setCancelled(true);
            listener.callEvent(denied);
            check(ticks.isEmpty() && handler.priority() == org.bukkit.event.EventPriority.HIGHEST,
                    "cancelled confirmation scheduled a guild action");
        } catch (ReflectiveOperationException | org.bukkit.event.EventException failure) {
            throw new AssertionError(failure);
        }
    }

    private void allowOpeningMenus() {
        doAnswer(call -> { top = call.getArgument(0); return player.getOpenInventory(); })
                .when(player).openInventory(any(Inventory.class));
    }

    void payments() {
        ItemStack sponge = stack(Material.SPONGE, 1);
        var wallet = inventory();
        wallet.setHelmet(stack(Material.IRON_HELMET, 1));
        for (int price = 1; price <= 42; price++) for (int blocks = 0; blocks <= 5; blocks++) for (int loose = 0; loose <= 12; loose++) {
            wallet.setStorageContents(new ItemStack[36]);
            wallet.setItemInOffHand(blocks == 0 ? null : stack(Material.EMERALD_BLOCK, blocks));
            if (loose > 0) wallet.setItem(0, stack(Material.EMERALD, loose));
            boolean afford = 9 * blocks + loose >= price;
            var result = EmeraldPayments.purchase(wallet, new EmeraldPrice(price, 0), sponge);
            check(result == (afford ? PURCHASED : INSUFFICIENT_FUNDS), "payment result");
            int balance = 9 * units(wallet, Material.EMERALD_BLOCK) + units(wallet, Material.EMERALD);
            check(balance == 9 * blocks + loose - (afford ? price : 0), "exact tender/change");
            check(units(wallet, Material.SPONGE) == (afford ? 1 : 0), "goods count");
        }
        check(wallet.getHelmet().getType() == Material.IRON_HELMET, "armor preserved");
        wallet = inventory();
        for (int i = 0; i < 36; i++) wallet.setItem(i, stack(Material.EMERALD_BLOCK, 64));
        wallet.setItemInOffHand(stack(Material.EMERALD_BLOCK, 63));
        check(EmeraldPayments.purchase(wallet, new EmeraldPrice(21_312, 0), sponge) == INSUFFICIENT_FUNDS, "cap minus nine");
        wallet.setItemInOffHand(stack(Material.EMERALD_BLOCK, 64));
        check(EmeraldPayments.purchase(wallet, new EmeraldPrice(21_312, 0), sponge) == PURCHASED
                && units(wallet, Material.EMERALD_BLOCK) == 0 && units(wallet, Material.SPONGE) == 1, "maximum using offhand");
        for (int i = 0; i < 36; i++) wallet.setItem(i, stack(Material.STONE, 64));
        wallet.setItemInOffHand(stack(Material.EMERALD_BLOCK, 2));
        ItemStack[] before = wallet.getContents();
        check(EmeraldPayments.purchase(wallet, new EmeraldPrice(1, 0), sponge) == NO_ROOM
                && Arrays.equals(before, wallet.getContents()), "full with nowhere for goods and change");
        wallet.setItem(0, stack(Material.EMERALD, 9));
        check(EmeraldPayments.purchase(wallet, new EmeraldPrice(0, 1), sponge) == PURCHASED
                && units(wallet, Material.EMERALD_BLOCK) == 2, "alternative tender frees a slot");
        wallet.setItem(0, stack(Material.EMERALD, 1));
        wallet.setItemInOffHand(stack(Material.EMERALD_BLOCK, 1));
        check(EmeraldPayments.purchase(wallet, new EmeraldPrice(5, 0), sponge) == PURCHASED
                && units(wallet, Material.EMERALD) == 5 && units(wallet, Material.SPONGE) == 1, "full with exact change space");
        var interrupted = spy(inventory());
        interrupted.setItemInOffHand(stack(Material.EMERALD_BLOCK, 3));
        doThrow(new IllegalStateException("interrupted write")).doCallRealMethod().when(interrupted).setItemInOffHand(null);
        try {
            EmeraldPayments.purchase(interrupted, new EmeraldPrice(27, 0), sponge);
            throw new AssertionError("expected an interrupted purchase");
        } catch (IllegalStateException expected) {
            check(expected.getMessage().equals("interrupted write") && units(interrupted, Material.SPONGE) == 0
                    && units(interrupted, Material.EMERALD_BLOCK) == 3, "failed inventory write rolls back the purchase");
        }
    }

    void shop() throws Exception {
        var shop = GuildTraderShop.load(plugin);
        shop.browse(player, shopTrader, () -> true, 1);
        var defaults = YamlConfiguration.loadConfiguration(stockFile.toFile()).getConfigurationSection("wares");
        var offerIds = List.copyOf(defaults.getKeys(false));
        check(offerIds.size() == 36 && top.getSize() == 36, "four rows of default wares");
        int offerSlot = 0;
        for (String id : offerIds) {
            var offer = defaults.getConfigurationSection(id);
            var goods = MilestoneItems.parse(offer.getString("item"));
            var price = EmeraldPrice.read(offer.get("price"));
            var shown = top.getItem(offerSlot++);
            check(shown != null && shown.getType() == goods.getType() && shown.getAmount() == goods.getAmount()
                    && text(shown.lore().getFirst()).equals("Price: " + price.display()), "advertised bundle " + id);
        }
        var membranes = top.getItem(20);
        check(offerIds.get(20).equals("phantom-membrane") && membranes.getType() == Material.PHANTOM_MEMBRANE
                && membranes.getAmount() == 4 && text(membranes.lore().getFirst()).equals("Price: 16 emeralds"),
                "default phantom membrane offer");
        var eye = top.getItem(22);
        check(offerIds.get(22).equals("eye-of-ender") && eye.getType() == Material.ENDER_EYE
                && eye.getAmount() == 1 && text(eye.lore().getFirst()).equals("Price: 2 emerald blocks"),
                "default eye of ender offer");
        click(33);
        check(top.getItem(4).getType() == Material.HEAVY_CORE, "default heavy core");
        priceStack(21, Material.EMERALD_BLOCK, 64);
        priceStack(22, Material.EMERALD_BLOCK, 32);
        clearInvocations(world);
        click(15);
        verifyNoInteractions(world); // Insufficient funds.
        inventory.setItem(0, stack(Material.EMERALD_BLOCK, 64));
        inventory.setItem(1, stack(Material.EMERALD_BLOCK, 32));
        doReturn(player.getOpenInventory()).when(player).openInventory(any(Inventory.class));
        click(11, ClickType.LEFT); click(15, ClickType.LEFT); click(11, ClickType.LEFT); tick();
        check(top.getItem(15) == null && units(inventory, Material.EMERALD_BLOCK) == 96 && units(inventory, Material.HEAVY_CORE) == 0,
                "cancel consumes a funded quote even when returning to the wares is vetoed");
        inventory.setStorageContents(new ItemStack[36]);
        allowOpeningMenus();
        click(11);
        verify(world).playSound(shopTrader, Sound.ENTITY_WANDERING_TRADER_NO, SoundCategory.NEUTRAL, .9f, 1f);
        verifyNoMoreInteractions(world);
        click(23);
        check(top.getItem(4).getType() == Material.NAUTILUS_SHELL && top.getItem(13) == null
                && top.getItem(11).getType() == Material.RED_DYE && top.getItem(15).getType() == Material.LIME_DYE,
                "confirmation layout");
        priceStack(21, Material.EMERALD_BLOCK, 2);
        priceStack(22, Material.EMERALD, 3);
        click(11);
        check(top.getItem(0).getType() == Material.SEA_PICKLE && units(inventory, Material.NAUTILUS_SHELL) == 0, "cancel");
        inventory.setItemInOffHand(stack(Material.EMERALD_BLOCK, 1));
        click(4);
        clearInvocations(world);
        for (int i = 0; i < 36; i++) inventory.setItem(i, stack(Material.STONE, 64));
        click(15);
        check(units(inventory, Material.EMERALD_BLOCK) == 1, "full inventory kept the payment");
        inventory.setStorageContents(new ItemStack[36]);
        click(15, ClickType.SHIFT_LEFT); click(15, ClickType.NUMBER_KEY); tick();
        check(units(inventory, Material.GOLDEN_CARROT) == 0, "unsupported clicks");
        verifyNoInteractions(world);
        cancelledConfirmation();
        click(15, ClickType.LEFT); click(15, ClickType.LEFT); tick();
        check(units(inventory, Material.GOLDEN_CARROT) == 8 && units(inventory, Material.EMERALD) == 3
                && !inventory.getItem(0).hasItemMeta(), "single clean bundle, change, duplicate confirmation");
        verify(world).playSound(shopTrader, Sound.ENTITY_WANDERING_TRADER_YES, SoundCategory.NEUTRAL, .9f, 1f);
        verify(world).playSound(shopTrader, Sound.ENTITY_PLAYER_LEVELUP, SoundCategory.NEUTRAL, .35f, 1.25f);
        verify(world).spawnParticle(Particle.HAPPY_VILLAGER, new Location(world, 12.5, 65.7, -7.5), 8, .3, .18, .3, 0);
        verifyNoMoreInteractions(world);
        inventory.setItem(1, stack(Material.EMERALD, 20));
        click(4);
        Inventory confirm = top;
        // An external listener can veto returning to the wares. The queued clicks still refer to this view.
        doReturn(player.getOpenInventory()).when(player).openInventory(any(Inventory.class));
        clearInvocations(world);
        click(15, ClickType.LEFT); click(15, ClickType.LEFT); click(11, ClickType.LEFT); tick();
        check(top == confirm && units(inventory, Material.GOLDEN_CARROT) == 16 && top.getItem(15) == null, "consumed confirmation");
        verify(world, never()).playSound(eq(shopTrader), eq(Sound.ENTITY_WANDERING_TRADER_NO), any(SoundCategory.class), anyFloat(), anyFloat());
        allowOpeningMenus();
        var custom = new StringBuilder("wares:\n");
        for (int i = 0; i < 46; i++) custom.append("  ware-").append(i).append(": {item: 'BREAD 3', price: 21312}\n");
        custom.append("  over: {item: 'SPONGE', price: 21313}\n  free: {item: 'SPONGE', price: 0}\n");
        custom.append("  invalid: {item: 'SPONGE', price: {blocks: -1, emeralds: 19}}\n");
        custom.append("  decimal: {item: 'SPONGE', price: 1.5}\n  typo: {item: 'SPONGE', price: {block: 1}}\n");
        Files.writeString(stockFile, custom);
        shop = GuildTraderShop.load(plugin);
        check(Files.readString(stockFile).contentEquals(custom), "operator file preserved");
        shop.browse(player, shopTrader, () -> true, 1);
        click(50);
        check(top.getItem(0).getType() == Material.BREAD && top.getItem(1) == null, "last page and rejected offers");
        click(0);
        check(top.getSize() == 54 && text(((CraftInventoryCustom)top).title()).equals("Confirm · 21,312 emeralds"),
                "maximum loose price");
        int displayed = 0;
        for (int page = 1; page <= 10; page++) {
            check(text(top.getItem(13).getItemMeta().displayName()).equals("Price page " + page + " of 10"), "price page number");
            int count = page < 10 ? 36 : 9;
            for (int slot = 18; slot < 18 + count; slot++) {
                priceStack(slot, Material.EMERALD, 64);
                displayed += top.getItem(slot).getAmount();
            }
            for (int slot = 18 + count; slot < top.getSize(); slot++) check(top.getItem(slot) == null, "stale price stack");
            if (page < 10) click(8);
        }
        check(displayed == 21_312 && top.getItem(8) == null, "last price page");
        click(0);
        check(top.getItem(53) != null, "previous price page");
        click(15);
        check(units(inventory, Material.BREAD) == 0, "unaffordable purchase");
        click(11); click(48);
        check(top.getItem(44).getType() == Material.BREAD, "cancel returns to originating page");
        var usable = new AtomicBoolean(true);
        shop.browse(player, shopTrader, usable::get, 1); click(0); usable.set(false);
        clearInvocations(world);
        var before = inventory.getContents(); click(15); click(11);
        check(Arrays.equals(before, inventory.getContents()), "expired menu");
        verifyNoInteractions(world);
    }

    private void priceStack(int slot, Material material, int amount) {
        var shown = top.getItem(slot);
        String unit = material == Material.EMERALD_BLOCK ? "emerald block" : "emerald";
        check(shown != null && shown.getType() == material && shown.getAmount() == amount
                && text(shown.getItemMeta().displayName()).equals(EmeraldPrice.count(amount, unit))
                && ((GuildInventory)top.getHolder(false)).action(slot) == null, "price stack at slot " + slot);
    }

    private void openPrice(int blocks, int emeralds) {
        var goods = stack(Material.HEAVY_CORE, 2);
        var ware = new GuildTraderShop.Ware(goods, new EmeraldPrice(emeralds, blocks));
        new GuildTraderShop(List.of(ware)).browse(player, shopTrader, () -> true, 1);
        click(0);
        check(goods.equals(top.getItem(4)) && ((GuildInventory)top.getHolder(false)).action(4) == null,
                "read-only purchase bundle at top center");
    }

    void priceLayouts() {
        openPrice(64, 0);
        priceStack(22, Material.EMERALD_BLOCK, 64);
        check(top.getSize() == 27 && top.getItem(21) == null && top.getItem(23) == null, "one exact stack");
        openPrice(65, 0);
        priceStack(21, Material.EMERALD_BLOCK, 64);
        priceStack(22, Material.EMERALD_BLOCK, 1);
        openPrice(96, 0);
        priceStack(21, Material.EMERALD_BLOCK, 64);
        priceStack(22, Material.EMERALD_BLOCK, 32);
        openPrice(96, 5);
        priceStack(21, Material.EMERALD_BLOCK, 64);
        priceStack(22, Material.EMERALD_BLOCK, 32);
        priceStack(23, Material.EMERALD, 5);
        openPrice(128, 65);
        priceStack(20, Material.EMERALD_BLOCK, 64);
        priceStack(21, Material.EMERALD_BLOCK, 64);
        priceStack(22, Material.EMERALD, 64);
        priceStack(23, Material.EMERALD, 1);

        openPrice(9 * 64, 1);
        check(top.getSize() == 36 && top.getItem(26) == null, "room for a second price row");
        priceStack(27, Material.EMERALD_BLOCK, 64);
        priceStack(28, Material.EMERALD, 1);
        openPrice(36 * 64, 1);
        check(top.getSize() == 54 && top.getItem(0) == null, "first mixed price page");
        for (int slot = 18; slot < 53; slot++) priceStack(slot, Material.EMERALD_BLOCK, 64);
        click(8);
        priceStack(21, Material.EMERALD_BLOCK, 64);
        priceStack(22, Material.EMERALD, 1);
        check(top.getItem(8) == null && top.getItem(53) == null, "last mixed price page");

        for (int slot = 0; slot < 36; slot++) inventory.setItem(slot, stack(Material.EMERALD_BLOCK, 64));
        inventory.setItemInOffHand(stack(Material.EMERALD_BLOCK, 1));
        click(22);
        check(units(inventory, Material.HEAVY_CORE) == 0, "price stack cannot buy");
        click(15, ClickType.LEFT); click(15, ClickType.LEFT); tick();
        check(units(inventory, Material.HEAVY_CORE) == 2 && units(inventory, Material.EMERALD) == 8
                && units(inventory, Material.EMERALD_BLOCK) == 0, "one purchase at the full price from the last page");
    }

    void halls() throws Exception {
        var hall = new GuildData.Hall("old-hall", "Old hall", "frontier", UUID.randomUUID(), 11, 64, -15,
                HallBuilder.Facing.WEST, HallLayout.STONEWATCH);
        guild.addHall(hall);
        guild = new GuildData(Path.of("guild.yml"), guild.profiles);
        hall = guild.halls.get(hall.id());
        var home = hall.at(hall.layout().trader);
        when(server.getWorld(hall.world())).thenReturn(world);
        var chunk = mock(Chunk.class);
        var loaded = new AtomicBoolean(true);
        when(chunk.isEntitiesLoaded()).thenReturn(true);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenAnswer(call -> loaded.get());
        when(world.getChunkAt(anyInt(), anyInt())).thenReturn(chunk);
        var floor = mock(Block.class); var air = mock(Block.class); var blocked = mock(Block.class);
        var floorData = mock(BlockData.class);
        when(floorData.isFaceSturdy(BlockFace.UP, BlockSupport.CENTER)).thenReturn(true);
        when(floor.getBlockData()).thenReturn(floorData);
        when(air.getRelative(BlockFace.DOWN)).thenReturn(floor); when(air.getRelative(BlockFace.UP)).thenReturn(air);
        when(blocked.getRelative(BlockFace.DOWN)).thenReturn(floor); when(blocked.getRelative(BlockFace.UP)).thenReturn(air);
        when(blocked.getType()).thenReturn(Material.OAK_PLANKS);
        when(air.isPassable()).thenReturn(true);
        var obstruction = new AtomicReference<GuildData.Point>();
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer(call ->
                new GuildData.Point(call.getArgument(0), call.getArgument(1), call.getArgument(2)).equals(obstruction.get()) ? blocked : air);
        var spawned = new ArrayList<WanderingTrader>();
        doAnswer(call -> {
            Location at = call.getArgument(0);
            WanderingTrader npc = mock(WanderingTrader.class);
            var valid = new AtomicBoolean(true);
            when(npc.getPersistentDataContainer()).thenReturn(new CraftPersistentDataContainer(new CraftPersistentDataTypeRegistry()));
            when(npc.getWorld()).thenReturn(world); when(npc.getLocation()).thenReturn(at);
            when(npc.isValid()).thenAnswer(ignored -> valid.get());
            doAnswer(ignored -> {valid.set(false); return null;}).when(npc).remove();
            call.<Consumer<WanderingTrader>>getArgument(2).accept(npc);
            spawned.add(npc);
            return npc;
        }).when(world).spawn(any(Location.class), eq(WanderingTrader.class), org.mockito.ArgumentMatchers.<Consumer<WanderingTrader>>any());
        var shop = GuildTraderShop.load(plugin);
        var traders = new GuildTraders(guild, h -> true, shop);
        traders.refresh(); traders.refresh();
        check(spawned.size() == 1, "one trader in reloaded hall");
        var npc = spawned.getFirst();
        verify(npc).setAI(false); verify(npc).setInvulnerable(true); verify(npc).setPersistent(false);
        verify(npc).customName(Component.text("Guild Trader", net.kyori.adventure.text.format.NamedTextColor.GOLD));
        check(npc.getLocation().getBlockX() == home.x() && npc.getLocation().getBlockZ() == home.z(), "designated post");
        var near = npc.getLocation();
        when(player.getLocation()).thenReturn(near);
        player.closeInventory();
        var offhand = new PlayerInteractEntityEvent(player, npc, EquipmentSlot.OFF_HAND);
        traders.interact(offhand);
        check(offhand.isCancelled() && top.getHolder() == null, "offhand suppresses vanilla");
        var interaction = new PlayerInteractEntityEvent(player, npc, EquipmentSlot.HAND);
        traders.interact(interaction);
        check(interaction.isCancelled() && top.getHolder() instanceof GuildInventory, "chest opens from trader");
        click(0); click(11);
        verify(world).playSound(npc, Sound.ENTITY_WANDERING_TRADER_NO, SoundCategory.NEUTRAL, .9f, 1f);
        click(0);
        when(player.getLocation()).thenReturn(near.clone().add(20, 0, 0));
        click(15);
        check(top.getHolder() == null, "walking away expires purchase");
        var natural = mock(WanderingTrader.class);
        when(natural.getPersistentDataContainer()).thenReturn(new CraftPersistentDataContainer(new CraftPersistentDataTypeRegistry()));
        var naturalClick = new PlayerInteractEntityEvent(player, natural);
        traders.interact(naturalClick); check(!naturalClick.isCancelled(), "ordinary wandering trader");
        obstruction.set(home); traders.refresh(); traders.refresh();
        check(!npc.isValid() && spawned.size() == 2 && spawned.getLast().getLocation().distanceSquared(near) >= 1, "safe fallback");
        loaded.set(false); traders.refresh(); traders.refresh();
        check(!spawned.getLast().isValid() && spawned.size() == 2, "unloaded hall");
        loaded.set(true); traders.refresh(); traders.stop();
        check(spawned.size() == 3 && !spawned.getLast().isValid(), "reload and disable");
        var next = new GuildTraders(guild, h -> true, shop);
        next.refresh();
        guild.halls.clear(); next.refresh();
        check(spawned.size() == 4 && !spawned.getLast().isValid(), "restart and hall removal");
        var freshHall = new GuildData.Hall("new-hall", "New hall", "coast", hall.world(), 80, 64, 80, HallBuilder.Facing.SOUTH, HallLayout.TIDEGLASS);
        guild.addHall(freshHall); next.ensure(freshHall); next.refresh();
        check(spawned.size() == 5 && spawned.getLast().isValid(), "newly placed hall");
        for (var layout : List.of(HallLayout.TIDEGLASS, HallLayout.FROSTLINE, HallLayout.RED_MESA, HallLayout.SUNSPIRE)) {
            for (var facing : HallBuilder.Facing.values()) {
                var moved = new GuildData.Hall("moved-" + layout.id + "-" + facing, layout.id, "frontier", hall.world(),
                        128, 64, 160, facing, layout);
                guild.addHall(moved);
                next.ensure(moved);
                var expected = moved.at(layout.trader);
                var at = spawned.getLast().getLocation();
                check(Encounters.point(at).equals(expected), "relocated trader in " + layout.id + "/" + facing);
                if (layout == HallLayout.RED_MESA) {
                    var door = Encounters.pointLocation(world, moved.at(new GuildData.Point(-2, 1, 16)));
                    checkFacesDoor(at, door);
                    verify(spawned.getLast()).setBodyYaw(at.getYaw());
                    obstruction.set(expected);
                    next.ensure(moved);
                    var alternate = spawned.getLast().getLocation();
                    check(!Encounters.point(alternate).equals(expected), "remodeled window post");
                    checkFacesDoor(alternate, door);
                    verify(spawned.getLast()).setBodyYaw(alternate.getYaw());
                    obstruction.set(null);
                }
            }
        }
        redMesaDuplicates(hall.world(), loaded, shop);
    }

    private WanderingTrader resident(List<WanderingTrader> residents, Location at, String hallId) {
        var npc = mock(WanderingTrader.class);
        var tags = new CraftPersistentDataContainer(new CraftPersistentDataTypeRegistry());
        if (hallId != null) tags.set(MarkAndMantle.guildKey("guild-trader"), PersistentDataType.STRING, hallId);
        when(npc.getPersistentDataContainer()).thenReturn(tags);
        when(npc.getUniqueId()).thenReturn(UUID.randomUUID());
        when(npc.getWorld()).thenReturn(world);
        when(npc.getLocation()).thenReturn(at);
        when(npc.isValid()).thenAnswer(call -> residents.contains(npc));
        when(npc.getBoundingBox()).thenReturn(new BoundingBox(at.getX() - .3, at.getY(), at.getZ() - .3,
                at.getX() + .3, at.getY() + 1.95, at.getZ() + .3));
        doAnswer(call -> { residents.remove(npc); return null; }).when(npc).remove();
        residents.add(npc);
        return npc;
    }

    private void redMesaDuplicates(UUID worldId, AtomicBoolean loaded, GuildTraderShop shop) throws Exception {
        var data = new GuildData(Path.of("trader-duplicates.yml"), guild.profiles);
        var hall = new GuildData.Hall("mesa", "Red Mesa", "frontier", worldId, 27, 64, 32,
                HallBuilder.Facing.SOUTH, HallLayout.RED_MESA);
        data.addHall(hall);
        var point = hall.at(hall.layout().trader);
        var home = new Location(world, point.x() + .5, point.y(), point.z() + .5);
        var acrossEdge = home.clone().add(1, 0, 0);
        check((home.getBlockX() >> 4) != (acrossEdge.getBlockX() >> 4), "fallback across chunk edge");
        var residents = new ArrayList<WanderingTrader>();
        var natural = resident(residents, home.clone().add(0, 0, 2), null);
        var foreign = resident(residents, home.clone().add(2, 0, 0), "other-hall");
        var traders = new GuildTraders(data, h -> true, shop);
        var spawns = new AtomicInteger();
        var rejectNext = new AtomicBoolean(false);
        doAnswer(call -> {
            BoundingBox bounds = call.getArgument(0);
            Predicate<? super Entity> filter = call.getArgument(1);
            return residents.stream().filter(WanderingTrader::isValid)
                    .filter(npc -> bounds.overlaps(npc.getBoundingBox()) && filter.test(npc)).toList();
        }).when(world).getNearbyEntities(any(BoundingBox.class), any());
        doAnswer(call -> {
            var npc = resident(residents, call.getArgument(0), null);
            call.<Consumer<WanderingTrader>>getArgument(2).accept(npc);
            if (spawns.incrementAndGet() == 1) traders.ensure(hall); // Synchronous spawn listener.
            if (rejectNext.getAndSet(false)) when(npc.isValid()).thenReturn(false);
            return npc;
        }).when(world).spawn(any(Location.class), eq(WanderingTrader.class), org.mockito.ArgumentMatchers.<Consumer<WanderingTrader>>any());

        traders.refresh();
        check(spawns.get() == 1 && residents.size() == 3, "one spawn even with a re-entrant refresh");
        var keeper = residents.getLast();
        when(player.getLocation()).thenReturn(keeper.getLocation());
        player.closeInventory();
        traders.interact(new PlayerInteractEntityEvent(player, keeper, EquipmentSlot.HAND));
        check(top.getHolder(false) instanceof GuildInventory, "open the tracked trader's shop");
        var menu = (GuildInventory) top.getHolder(false);
        resident(residents, acrossEdge, hall.id());
        resident(residents, home.clone().add(0, 0, 1), hall.id());
        traders.refresh();
        traders.refresh();
        check(residents.equals(List.of(natural, foreign, keeper)) && menu.canUse.getAsBoolean(),
                "healthy tracked trader and open shop survive both orphans");

        loaded.set(false);
        traders.refresh();
        check(residents.equals(List.of(natural, foreign)), "unload retires only this hall's trader");
        loaded.set(true);
        resident(residents, home, hall.id());
        resident(residents, acrossEdge, hall.id());
        traders.refresh();
        traders.refresh();
        check(residents.size() == 3 && residents.containsAll(List.of(natural, foreign)), "only one hall trader after reload with two orphans");
        var restored = residents.stream().filter(npc -> npc != natural && npc != foreign).findFirst().orElseThrow();
        when(restored.isValid()).thenReturn(false); // Paper can stop tracking a live entity.
        traders.refresh();
        check(!residents.contains(restored) && residents.size() == 3, "tracking loss removes the old handle before replacement");
        traders.stop();
        check(residents.equals(List.of(natural, foreign)), "stop preserves ordinary and other-hall traders");
        rejectNext.set(true);
        traders.refresh();
        check(residents.equals(List.of(natural, foreign)), "initially invalid spawn leaves no orphan");
        traders.refresh();
        traders.refresh();
        check(residents.size() == 3 && residents.containsAll(List.of(natural, foreign)), "retry after invalid spawn keeps exactly one");
    }

    private static void checkFacesDoor(Location at, Location door) {
        var towardsDoor = door.toVector().subtract(at.toVector()).setY(0).normalize();
        check(at.getDirection().dot(towardsDoor) > .999999, "trader faces the meeting-room entrance");
    }

    public static void main(String[] args) {
        var out = new PrintStream(new FileOutputStream(FileDescriptor.out), true);
        try {
            SharedConstants.tryDetectVersion();
            LaunchEntryPointHandler.INSTANCE.populateProviderStorage();
            Bootstrap.bootStrap();
            CraftRegistry.setMinecraftRegistry(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
            BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
                    .forEach(DataComponentInitializers.PendingComponents::apply);
            var test = new TraderCheck();
            test.payments(); out.println("PASS 3,276 tender combinations, full inventories, change, equipment and 21,312 emerald ceiling");
            test.shop(); out.println("PASS native chest prices, cancel, confirm, repeat clicks, pagination, YAML validation and stale quotes");
            out.println("PASS trader approval, purchase jingle and particles, cancellation voice, duplicate clicks and failed payments");
            test.priceLayouts(); out.println("PASS top-center bundle, 96-block and mixed stack displays, row and page boundaries and full-price purchase");
            test.halls(); out.println("PASS hall traders, remodeled posts, chunk unload, restart, Red Mesa duplicate reconciliation and invalid spawns");
        } catch (Throwable failure) {
            failure.printStackTrace(new PrintStream(new FileOutputStream(FileDescriptor.err), true));
            System.exit(1);
        }
    }
}
