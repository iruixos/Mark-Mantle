package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.*;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.PlainMessageDialogBody;
import io.papermc.paper.registry.data.dialog.type.MultiActionType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Lectern;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.inventory.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static com.iruixos.markandmantle.FixtureServer.*;

public final class LedgerCheck {
    private final BoardWorld world = new BoardWorld();
    private final MarkAndMantle plugin = new MarkAndMantle();
    private final Hall hall = new Hall("home", "Test Hall", "frontier", BoardWorld.ID, 0, 64, 0,
            HallBuilder.Facing.NORTH, HallLayout.STONEWATCH);
    private final Map<Rank,List<Contract>> catalogue = new EnumMap<>(Rank.class);
    private final GuildData data;
    private final GuildProgression progression;
    private final Hunter leader = new Hunter("Rowan"), ally = new Hunter("Robin");
    private BountyRotation rotation;

    private static YamlConfiguration bundled(String name) throws Exception {
        try (var in = new InputStreamReader(LedgerCheck.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8)) {
            var yaml = new YamlConfiguration();
            yaml.load(in);
            return yaml;
        }
    }

    // Preserve the packaged rank, item, rarity and roll weights. Fake only Bukkit's item factories
    // and omit enchantments/cosmetics, which are not needed until a hunter earns an item.
    private static BountyLoot gear() throws Exception {
        var source = bundled("equipment-loot.yml");
        var itemType = Material.class.getDeclaredField("itemType");
        itemType.setAccessible(true);
        var pools = source.getConfigurationSection("pools");
        for (String pool : pools.getKeys(false)) {
            var items = pools.getConfigurationSection(pool + ".items");
            for (String id : items.getKeys(false)) {
                var entry = items.getConfigurationSection(id);
                for (var key : List.of("title", "lore", "enchantments", "enchantment-count")) entry.set(key, null);
                var type = Material.valueOf(entry.getString("material"));
                itemType.set(type, (java.util.function.Supplier<?>) () -> stub(ItemType.class, (method, args) ->
                        method.equals("createItemStack") ? new ItemStack() {
                            public Material getType() { return type; }
                            public ItemStack clone() { throw new AssertionError("Browsing rolled a reward"); }
                        } : unexpected(method)));
            }
        }
        var loot = BountyLoot.load(source);
        String[][] rarities = {
            {"90% Common · 10% Uncommon", "70% Common · 30% Uncommon"},
            {"65% Common · 35% Uncommon", "35% Common · 60% Uncommon · 5% Rare"},
            {"20% Common · 60% Uncommon · 20% Rare", "55% Uncommon · 45% Rare"},
            {"15% Uncommon · 70% Rare · 15% Epic", "65% Rare · 35% Epic"},
            {"65% Rare · 35% Epic", "100% Epic"}
        };
        String[] packs = {"1 guaranteed · 10% chance of a second", "1 guaranteed · 25% chance of a second",
                "1 guaranteed · 50% chance of a second", "2 guaranteed · No bonus drops",
                "2 guaranteed · 50% chance of a third"};
        for (Rank rank : Rank.values()) {
            for (boolean pack : List.of(false, true)) {
                Contract c = contract("Test", 1, pack, 1);
                String preview = plain(loot.preview(rank, c));
                String count = pack ? packs[rank.ordinal()] : "1 guaranteed · No bonus drops";
                check(preview.startsWith("\n\nGear drops\n" + count + "\nRarity per drop   "
                        + rarities[rank.ordinal()][pack ? 1 : 0] + "\n"), preview);
                if (rank == Rank.S) check(preview.endsWith("Material per drop   " + (pack
                        ? "75% Diamond · 25% Netherite" : "94.75% Diamond · 5.25% Netherite")), preview);
                if (rank == Rank.A && pack) check(preview.endsWith("Material per drop   100% Diamond"), preview);
                if (rank == Rank.D && pack) check(preview.contains("Material on first drop"), preview);
                check(preview.lines().allMatch(line -> line.length() <= 56), preview);
            }
        }
        var c = contract("Custom", 1, true, 1);
        var custom = new Contract(c.name(), c.clue(), c.mob(), c.prizes(), c.combat(), c.id(), c.companions(),
                2, 1, new BountyLoot.Rolls(3, 2, 12.5, true), 2, false);
        String override = plain(loot.preview(Rank.S, custom));
        check(override.contains("3 guaranteed · 2 bonus rolls at 12.5% each"), override);
        // The rare pool has zero weight here. A custom item is 10% of the 75% pool.
        source.set("multi-target-ranks.S.rare", 0);
        source.set("rarities.relic.label", "<red>Relic");
        source.set("rarities.relic.recycling-tier", "common");
        source.set("pools.epic.items.diamond-helmet.rarity", "relic");
        String mixed = plain(BountyLoot.load(source).preview(Rank.S, c));
        check(mixed.contains("Rarity on first drop   7.5% Relic · 92.5% Epic")
                && mixed.contains("Material per drop   75% Diamond · 25% Netherite"), mixed);
        System.out.println("PASS all ten single and pack gear previews, pool and item weights, contract override and no draws");
        System.out.println("PASS custom rarity independent of recycling tier, zero weights and changing odds without replacement");
        return loot;
    }

    LedgerCheck() throws Exception {
        var config = bundled("config.yml");
        plugin.getConfig().setDefaults(config);
        plugin.getConfig().set("bounties.structures.barrel-loot.items", List.of("EMERALD 1 1 1"));
        config.set("bounty-rotation.enabled", false);
        config.save("config.yml");
        for (Rank rank : Rank.values()) {
            var rows = new ArrayList<Contract>();
            for (int i = 0; i < 5; i++) rows.add(contract(rank + " contract " + i, i, i == 1, i == 2 ? 2 : 1));
            catalogue.put(rank, rows);
            world.block(hall.lectern(rank)).setType(Material.LECTERN);
        }
        data = new GuildData(Path.of("state.yml"), Map.of(hall.profile(), catalogue));
        data.halls.put(hall.id(), hall);
        var settings = bundled("guild-progression.yml");
        settings.set("milestones", null);
        settings.set("titles.entries", null);
        progression = new GuildProgression(plugin, data, Path.of("progress"), settings);
        field("data").set(plugin, data);
        field("equipmentLoot").set(plugin, gear());
        field("parties").set(plugin, new Parties(plugin, data, map("accepting")::containsKey));
        field("progression").set(plugin, progression);
        field("bountyStructures").set(plugin, new BountyStructures(plugin, data));
        field("minDistance").setInt(plugin, 500);
        field("maxDistance").setInt(plugin, 550);
        field("searchRadius").setInt(plugin, 30);
        field("forfeitLockoutMinutes").setInt(plugin, 15);
        for (Rank rank : Rank.values()) {
            this.<Rank,Integer>map("turnInXp").put(rank, config.getInt("bounties.turn-in-xp." + rank));
            this.<Rank,Integer>map("forfeitXp").put(rank, config.getInt("bounties.forfeit.xp-penalty." + rank));
        }
        loadRotation();
        var index = MarkAndMantle.class.getDeclaredMethod("indexStations", Hall.class);
        index.setAccessible(true);
        // Expansion and restart recovery reconstruct the plan separately from the saved hall.
        // The station must bind to the actual registration even when given an equal record.
        Hall drawing = hall.expanded();
        check(drawing.equals(hall) && drawing != hall, "expected an independent expansion plan");
        index.invoke(plugin, drawing);
        world.chunkLoad = new CompletableFuture<>(); // Keep a real D-rank search pending until its owner cancels.
    }

    private void loadRotation() throws Exception {
        rotation = new BountyRotation(plugin);
        field("bountyRotation").set(plugin, rotation);
    }
    private static java.lang.reflect.Field field(String name) throws Exception {
        var f = MarkAndMantle.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    @SuppressWarnings("unchecked")
    private <K,V> Map<K,V> map(String name) throws Exception { return (Map<K,V>) field(name).get(plugin); }

    private static Contract contract(String name, int index, boolean pack, int minimum) {
        var loadout = new CombatLoadout(null, null, null, null, Map.of());
        var backup = new MemberSpec("Lookout", EntityType.SKELETON, loadout);
        return new Contract(name, "Follow trail " + index + " to the ridge.", EntityType.ZOMBIE,
                List.of(new Prize(Material.EMERALD, index + 1)), loadout, "frontier/c" + index,
                pack ? List.of(backup, backup) : List.of(), pack ? 2 : 1, minimum);
    }

    private static String plain(Component text) { return PlainTextComponentSerializer.plainText().serialize(text); }
    private static String command(ActionButton button) {
        var click = ((DialogAction.StaticAction) button.action()).value();
        check(click.action() == ClickEvent.Action.RUN_COMMAND, "wrong click action");
        return ((ClickEvent.Payload.Text) click.payload()).value();
    }

    private final class Hunter {
        final UUID id = UUID.randomUUID();
        final List<String> messages = new ArrayList<>();
        final Player player;
        boolean permitted = true;
        int slots = 36;
        Location at;
        RecordedDialog view;

        Hunter(String name) {
            var inventory = stub(PlayerInventory.class, (m, args) -> switch (m) {
                case "getStorageContents", "getContents" -> new ItemStack[slots];
                default -> unexpected(m);
            });
            var tags = BoardWorld.tags();
            player = stub(Player.class, (m, args) -> switch (m) {
                case "getUniqueId" -> id;
                case "getName" -> name;
                case "isOnline", "canSee" -> true;
                case "getGameMode" -> org.bukkit.GameMode.SURVIVAL;
                case "isDead" -> false;
                case "hasPermission" -> permitted && args[0].equals("markandmantle.use");
                case "getWorld" -> world.world;
                case "getLocation" -> at.clone();
                case "getInventory" -> inventory;
                case "getPersistentDataContainer" -> tags;
                case "showDialog" -> { view = (RecordedDialog) args[0]; yield null; }
                case "sendMessage" -> { messages.add(plain((Component) args[0])); yield null; }
                default -> unexpected(m);
            });
            world.players.add(player);
        }

        void open(Rank rank) {
            var point = hall.lectern(rank);
            at = Encounters.pointLocation(world.world, point);
            var event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, null, world.block(point), BlockFace.UP, EquipmentSlot.HAND);
            view = null;
            plugin.lectern(event);
            check(view != null, "lectern did not open for " + rank);
        }
        void run(String cmd) {
            String[] words = cmd.substring(1).split(" ");
            plugin.onCommand(player, null, words[0], Arrays.copyOfRange(words, 1, words.length));
        }
        String title() { return plain(view.base().title()); }
        String body() {
            return view.base().body().stream().map(p -> plain(((PlainMessageDialogBody) p).contents()))
                    .collect(java.util.stream.Collectors.joining("\n"));
        }
        List<ActionButton> buttons() { return ((MultiActionType) view.type()).actions(); }
        List<String> labels() { return buttons().stream().map(b -> plain(b.label())).toList(); }
        ActionButton button(String label) { return buttons().stream().filter(b -> plain(b.label()).equals(label)).findFirst().orElseThrow(); }
        void click(String label) { run(command(button(label))); }
        void lastMessage(String fragment) { check(messages.getLast().contains(fragment), messages.toString()); }
    }

    private void expandedLecterns() {
        leader.open(Rank.D);
        String brief = command(leader.button("D contract 0 · Single target"));
        leader.run(brief);
        check(leader.title().equals("D contract 0"), "expanded lectern brief");
        leader.click("Back to ledger");
        check(leader.title().contains("Ledger"), "return to expanded lectern");

        // A replacement can reuse the same ID, site and layout. An outstanding command
        // for the previous registration must still fail, even when the record is equal.
        String old = command(leader.button("D contract 0 · Single target"));
        data.halls.put(hall.id(), hall.expanded());
        try {
            leader.view = null;
            leader.run(old);
            leader.lastMessage("lectern again");
            check(leader.view == null, "a replaced hall accepted the previous offer");
        } finally {
            data.halls.put(hall.id(), hall);
        }
        System.out.println("PASS expanded lectern opens, navigates and rejects offers after same-site replacement");
    }

    private void browse() throws Exception {
        leader.open(Rank.D);
        List<String> first = leader.labels();
        check(first.size() == 6 && first.contains("Guild party") && !first.contains("Accept bounty"), first.toString());
        check(((MultiActionType) leader.view.type()).columns() == 1, "ledger columns");
        check(leader.body().contains("5 available") && leader.body().contains("rotation disabled"), leader.body());
        for (Contract c : catalogue.get(Rank.D)) {
            String label = c.name() + (c.pack() ? " · Pack of 3" : " · Single target");
            var button = leader.button(label);
            check(button.width() == 280 && plain(button.tooltip()).equals(label), label);
            leader.run(command(button));
            check(leader.title().equals(c.name()) && leader.body().contains(c.clue()), "incorrect brief for " + label);
            check(leader.body().contains(c.payout()) && leader.body().contains(c.pack() ? "+70 XP" : "+35 XP"), leader.body());
            check(leader.body().contains((c.pack() ? "+70 XP" : "+35 XP") + "\n\nGear drops\n1 guaranteed · "
                    + (c.pack() ? "10% chance of a second" : "No bonus drops")), leader.body());
            check(leader.body().contains("entity.minecraft.zombie") && (!c.pack() || leader.body().contains("2 × entity.minecraft.skeleton")), leader.body());
            check(leader.labels().contains("Accept bounty") == (c.minPartySize() == 1), "party minimum");
            check(leader.body().contains(c.minPartySize() == 1 ? "Solo or party" : "Party of at least 2"), leader.body());
            check(map("accepting").isEmpty() && data.hunts.isEmpty(), "browsing started a hunt");
            leader.click("Back to ledger");
            check(leader.labels().equals(first), "back to ledger changed offers");
        }
        String selection = command(leader.button(first.getFirst()));
        ally.open(Rank.D);
        var original = ally.view;
        ally.run(selection);
        check(ally.view == original, "another hunter used an offer");
        ally.lastMessage("lectern again");
        var nearby = leader.at.clone();
        leader.at.add(12, 0, 0);
        leader.run(selection);
        leader.lastMessage("lectern again");
        leader.at = nearby;
        leader.permitted = false;
        leader.run(selection);
        leader.lastMessage("permission");
        leader.permitted = true;
        rotation.refresh(hall.profile(), List.of(Rank.D));
        leader.run(selection);
        check(leader.title().contains("Ledger"), "rotation opened a stale brief");
        leader.lastMessage("refreshed");

        data.setParty(leader.id, Set.of(leader.id, ally.id));
        leader.click("D contract 2 · Single target");
        check(leader.labels().contains("Accept bounty"), "eligible pair blocked");
        ally.open(Rank.D);
        ally.click("D contract 2 · Single target");
        check(ally.body().contains("Only your party leader") && !ally.labels().contains("Accept bounty"), "member could accept");
        data.setParty(leader.id, Set.of(leader.id));

        progression.override(leader.id, Rank.S);
        leader.open(Rank.S);
        check(!leader.title().contains("Ledger") && leader.body().contains("S-Rank Bounty")
                && !leader.labels().contains("Back to ledger"), "single offer should open its brief");
        leader.open(Rank.A);
        String solo = leader.labels().stream().filter(s -> s.endsWith("Single target")).findFirst().orElseThrow();
        leader.click(solo);
        check(leader.body().contains("At half health"), "A-rank clue");
        leader.click("Back to ledger");
        String aOffer = command(leader.button(solo));
        progression.override(leader.id, null);
        leader.run(aOffer);
        check(leader.body().contains("A-Rank Locked"), "lost rank still offered a contract");
        System.out.println("PASS physical lecterns, full board, localized targets, fixed items and XP, party eligibility, access, rotation and single-offer shortcut");
    }

    private void returnVisits() throws Exception {
        leader.open(Rank.D);
        leader.click("D contract 0 · Single target");
        String accept = command(leader.button("Accept bounty"));
        leader.slots = 1;
        leader.run(accept);
        leader.lastMessage("Free two inventory slots");
        leader.slots = 36;
        rotation.refresh(hall.profile(), List.of(Rank.D));
        leader.run(accept);
        leader.lastMessage("board rotated");
        leader.open(Rank.D);
        String inspect = command(leader.button("D contract 0 · Single target"));
        leader.run(inspect);
        leader.click("Accept bounty");
        check(map("accepting").containsKey(leader.id), "accept did not start the search");
        leader.run(inspect);
        check(leader.labels().contains("Cancel search") && !leader.labels().contains("Accept bounty"), "pending search");
        leader.open(Rank.D);
        leader.click("Cancel search");
        check(map("accepting").isEmpty() && data.hunts.isEmpty(), "search not cancelled");

        leader.open(Rank.D);
        inspect = command(leader.button("D contract 1 · Pack of 3"));
        Contract old = contract("Previously issued pack", 8, true, 1);
        Hunt hunt = hunt(old, false);
        data.hunts.put(leader.id, hunt);
        leader.run(inspect);
        check(leader.body().contains(old.name()) && leader.body().contains("Defeated 0/3")
                && leader.body().contains("1 guaranteed · 10% chance of a second"), leader.body());
        check(leader.labels().containsAll(List.of("Replace book or map", "Forfeit bounty"))
                && !leader.labels().contains("Accept bounty"), "active actions");
        progression.override(leader.id, Rank.S);
        leader.open(Rank.S);
        check(leader.body().contains("already have a bounty") && !leader.labels().contains("Accept bounty"), "another board offered a second hunt");
        leader.open(Rank.D);
        leader.click("Forfeit bounty");
        check(leader.title().equals("Forfeit bounty") && leader.body().contains("15 XP")
                && leader.body().contains("15 min") && data.hunts.get(leader.id) == hunt, "forfeit cost and confirmation");
        leader.click("Cancel");
        check(leader.body().contains(old.name()) && data.hunts.get(leader.id) == hunt, "cancel forfeit");
        leader.click("Forfeit bounty");
        data.hunts.put(leader.id, hunt(old, false));
        leader.click("Confirm forfeit");
        leader.lastMessage("confirm forfeiture");
        check(data.hunts.containsKey(leader.id), "old confirmation abandoned a replacement hunt");
        data.hunts.put(leader.id, hunt(old, true));
        leader.open(Rank.D);
        check(leader.body().contains(old.name()) && leader.body().contains(old.payout()) && leader.body().contains("+70 XP")
                && !leader.body().contains("Gear drops")
                && leader.labels().containsAll(List.of("Claim reward", "Change preference")) && !leader.labels().contains("Forfeit bounty"), "completed reward");
        String claim = command(leader.button("Claim reward"));
        data.hunts.remove(leader.id);
        leader.run(claim);
        leader.lastMessage("no finished bounty");
        System.out.println("PASS explicit acceptance, stale acceptance, pending cancellation, active saved pack, independent forfeit confirmation and finished turn-in");
    }

    private Hunt hunt(Contract contract, boolean complete) {
        return new Hunt(UUID.randomUUID(), hall.id(), Rank.D, contract, 20, 0, 12, 5, null, null, null, complete, false);
    }

    private void completionLockouts() throws Exception {
        Contract pack = catalogue.get(Rank.D).get(1);
        String label = pack.name() + " · Pack of 3";
        BountyRotation.Round round = plugin.currentRound(hall, Rank.D);
        leader.open(Rank.D);
        leader.click(label);
        String oldAccept = command(leader.button("Accept bounty"));
        Hunt solo = hunt(pack, false);
        long cooldown = System.currentTimeMillis() + 120_000;
        data.acceptHunt(leader.id, solo, cooldown, round);
        data.completeSolo(leader.id, solo.finish(), List.of(), round);
        check(data.completion(leader.id, pack.id(), round) == Completion.SOLO, "lock missing before reward claim");
        data.setHunt(leader.id, null);
        leader.run(oldAccept);
        leader.lastMessage("one party replay");
        check(map("accepting").isEmpty(), "old Accept started another search");
        leader.open(Rank.D);
        check(leader.body().contains("4 available") && leader.labels().contains(pack.name() + " · Completed this rotation"),
                "solo completion missing from ledger");
        leader.click(pack.name() + " · Completed this rotation");
        check(!leader.labels().contains("Accept bounty") && leader.body().contains("one party replay"), "locked brief allowed solo");
        leader.click("Back to ledger");
        leader.click("D contract 0 · Single target");
        check(leader.body().contains("D-rank available in"), "completion removed ordinary cooldown");
        ally.open(Rank.D);
        check(ally.body().contains("5 available"), "one hunter locked another hunter");
        data.setParty(leader.id, Set.of(leader.id, ally.id));
        leader.open(Rank.D);
        leader.click(pack.name() + " · Completed this rotation");
        check(!leader.labels().contains("Accept bounty"), "solo finisher could lead the replay");
        data.setParty(leader.id, Set.of(leader.id));
        data.setParty(ally.id, Set.of(ally.id, leader.id));
        ally.open(Rank.D);
        ally.click(label);
        check(ally.body().contains("D-rank available in") && !ally.labels().contains("Accept bounty"),
                "guest exception bypassed the ordinary cooldown");
        data.resetCooldown(leader.id, null);
        var restarted = new GuildData(Path.of("state.yml"), Map.of(hall.profile(), catalogue));
        check(restarted.completion(leader.id, pack.id(), new BountyRotation(plugin).round(hall.profile(), Rank.D, System.currentTimeMillis()))
                == Completion.SOLO, "solo clear lost on reset or restart");
        leader.open(Rank.D);
        leader.click(label);
        check(leader.body().contains("one replay as a party member"), "guest replay not explained");
        ally.open(Rank.D);
        ally.click(label);
        ally.click("Accept bounty");
        check(map("accepting").containsKey(ally.id), "eligible leader could not start a guest replay");
        ally.open(Rank.D);
        ally.click("Cancel search");
        check(data.completion(leader.id, pack.id(), round) == Completion.SOLO, "cancelled search used guest replay");
        Hunt forfeited = hunt(pack, false);
        data.acceptHunt(ally.id, forfeited, cooldown, round);
        data.forfeitHunt(ally.id, forfeited, cooldown, UUID.randomUUID());
        data.resetCooldown(ally.id, null);
        data.resetCooldown(leader.id, Rank.D);
        check(data.lockedMember(ally.id, pack.id(), round) == null && data.completion(leader.id, pack.id(), round) == Completion.SOLO,
                "forfeit used the guest replay");
        Hunt shared = hunt(pack, false);
        data.acceptHunt(ally.id, shared, cooldown, round);
        data.completeParty(ally.id, shared.finish(), Set.of(leader.id), Map.of(), round);
        check(data.hunts.get(ally.id) == null && data.hunts.get(leader.id).complete(), "party reward eligibility changed");
        data.setHunt(leader.id, null);
        data.setParty(ally.id, Set.of(ally.id));
        for (Hunter hunter : List.of(leader, ally)) {
            data.resetCooldown(hunter.id, Rank.D);
            hunter.open(Rank.D);
            hunter.click(pack.name() + " · Completed this rotation");
            check(hunter.body().contains("with a party this rotation") && !hunter.labels().contains("Accept bounty"),
                    "party completion did not lock the full roster");
        }
        Hunter friend = new Hunter("Ash");
        friend.open(Rank.D);
        data.setParty(friend.id, Set.of(friend.id, leader.id));
        friend.open(Rank.D);
        friend.click(pack.name() + " · Party member completed");
        check(friend.body().contains("Rowan already completed") && !friend.labels().contains("Accept bounty"),
                "changing leaders granted a second party replay");
        try {
            data.acceptHunt(friend.id, hunt(pack, false), cooldown, round);
            throw new AssertionError("locked guest received an issued contract");
        } catch (IllegalArgumentException expected) {
            check(data.hunts.isEmpty() && data.cooldownRemaining(friend.id, Rank.D, System.currentTimeMillis()) == 0,
                    "denied issuance started a hunt or cooldown");
        }
        rotation.refresh(hall.profile(), List.of(Rank.C));
        check(data.lockedMember(friend.id, pack.id(), plugin.currentRound(hall, Rank.D)) != null,
                "unrelated rank refresh cleared the lock");
        rotation.refresh(hall.profile(), List.of(Rank.D));
        friend.open(Rank.D);
        check(friend.body().contains("5 available"), "manual refresh retained a party lock");
        friend.click(label);
        check(friend.labels().contains("Accept bounty"), "returning contract remained locked");
        data.setParty(friend.id, Set.of(friend.id));
        System.out.println("PASS solo clear, independent cooldown, one guest replay, full roster lock, stale accept, restart and manual refresh");
    }

    private void singleOfferAndLateClaim() throws Exception {
        var board = rotation.window(hall, Rank.S, leader.id, catalogue.get(Rank.S), System.currentTimeMillis());
        Contract contract = board.contracts().getFirst();
        Hunt active = new Hunt(UUID.randomUUID(), hall.id(), Rank.S, contract, 20, 0, 12, 5, null, null, null, false, false);
        data.acceptHunt(leader.id, active, 0, board.round());
        data.completeSolo(leader.id, active.finish(), List.of(), board.round());
        leader.open(Rank.S);
        check(leader.labels().contains("Claim reward"), "completion lock hid an unclaimed payout");
        data.setHunt(leader.id, null);
        leader.open(Rank.S);
        check(leader.title().contains("Ledger") && leader.body().contains("0 available"), "sole locked contract skipped the ledger");
        leader.click(contract.name() + " · Completed this rotation");
        check(leader.labels().contains("Back to ledger") && !leader.labels().contains("Accept bounty"), "sole locked brief");
        data.acceptHunt(ally.id, active, 0, board.round());
        data.completeSolo(ally.id, active.finish(), List.of(), board.round());
        rotation.refresh(hall.profile(), List.of(Rank.S));
        data.setHunt(ally.id, null);
        check(data.completion(ally.id, contract.id(), plugin.currentRound(hall, Rank.S)) == null,
                "claiming after a refresh renewed the completion lock");
        boolean offeredAgain = false;
        for (int i = 0; i < catalogue.get(Rank.S).size(); i++) {
            var next = rotation.window(hall, Rank.S, leader.id, catalogue.get(Rank.S), System.currentTimeMillis());
            if (next.contracts().getFirst().id().equals(contract.id())) {
                check(data.lockedMember(leader.id, contract.id(), next.round()) == null, "returning offer stayed locked");
                offeredAgain = true;
                break;
            }
            rotation.refresh(hall.profile(), List.of(Rank.S));
        }
        check(offeredAgain, "contract did not return to the single-offer rotation");
    }

    private void largeBoard() throws Exception {
        var rows = new ArrayList<Contract>();
        for (int i = 0; i < 25; i++) rows.add(contract(i < 2 ? "Two tracks" : "Contract " + i, i, false, 1));
        catalogue.put(Rank.D, rows);
        var config = YamlConfiguration.loadConfiguration(Path.of("config.yml").toFile());
        config.set("bounty-rotation.available-contracts.D", 25);
        config.set("bounty-rotation.enabled", true);
        config.set("bounty-rotation.mode", "PER_PLAYER");
        config.save("config.yml");
        loadRotation();
        leader.open(Rank.D);
        check(leader.labels().size() == 26 && leader.body().contains("25 available · Next rotation in"), "custom board size");
        var choices = leader.buttons().stream().filter(b -> plain(b.label()).equals("Two tracks · Single target")).toList();
        check(choices.size() == 2, "duplicate display names missing");
        var clues = new HashSet<String>();
        for (var choice : choices) {
            leader.run(command(choice));
            clues.add(leader.body());
        }
        check(clues.size() == 2, "same-name buttons selected the same contract");
        long now = System.currentTimeMillis();
        var round = rotation.round(hall.profile(), Rank.D, now);
        var issued = hunt(rows.getFirst(), false);
        data.acceptHunt(leader.id, issued, round.nextAt() + 300_000, round);
        data.completeSolo(leader.id, issued.finish(), List.of(), round);
        data.setHunt(leader.id, null);
        leader.open(Rank.D);
        check(leader.body().contains("24 available") && leader.labels().contains("Two tracks · Completed this rotation")
                && leader.labels().contains("Two tracks · Single target"), "duplicate display names shared a lock");
        for (int index : List.of(0, 2, 3)) {
            var entry = rows.get(index);
            String legacyId = index == 3 ? "c3" : null;
            var legacy = new Contract(entry.name(), entry.clue(), entry.mob(), entry.prizes(), entry.combat(), legacyId,
                    entry.companions(), entry.xpMultiplier(), entry.minPartySize());
            var active = hunt(legacy, false);
            data.setHunt(ally.id, active);
            data.completeSolo(ally.id, active.finish(), List.of(), round);
            check((data.completion(ally.id, entry.id(), round) == Completion.SOLO) == (index != 0),
                    "ambiguous name, unique name or local ID in legacy hunt " + index);
            data.setHunt(ally.id, null);
        }
        check(data.completion(leader.id, issued.contract().id(), rotation.round(hall.profile(), Rank.D, round.nextAt() - 1)) == Completion.SOLO
                && data.completion(leader.id, issued.contract().id(), rotation.round(hall.profile(), Rank.D, round.nextAt())) == null,
                "scheduled refresh boundary");
        check(data.completion(leader.id, issued.contract().id(), rotation.round(hall.profile(), Rank.C, now)) == null
                && data.completion(leader.id, issued.contract().id(), rotation.round("badlands", Rank.D, now)) == null,
                "other board shared a lock");
        check(data.cooldownRemaining(leader.id, Rank.D, round.nextAt()) == 300_000, "rotation changed the rank cooldown");
        Hall secondHall = new Hall("second", "Second Hall", hall.profile(), hall.world(), 500, 64, 500,
                HallBuilder.Facing.WEST, HallLayout.STONEWATCH);
        for (BountyRotation.Mode mode : BountyRotation.Mode.values()) {
            config.set("bounty-rotation.mode", mode.name());
            config.save("config.yml");
            var otherBoard = new BountyRotation(plugin).window(secondHall, Rank.D, ally.id, rows, now);
            check(data.completion(leader.id, issued.contract().id(), otherBoard.round()) == Completion.SOLO,
                    "visiting another hall or viewing a different leader's offers bypassed the completion for " + mode);
        }
        config.set("bounty-rotation.persist-rotation", false);
        config.save("config.yml");
        var session = new BountyRotation(plugin);
        var fresh = new BountyRotation(plugin);
        check(!session.round(hall.profile(),Rank.D,now).equals(fresh.round(hall.profile(),Rank.D,now)),
                "fresh session board reused old rotation identity");
        System.out.println("PASS 25 configured offers in one dialog and distinct briefs for same-name contracts");
    }

    private void hallEvents() {
        var inside = world.block(hall.lectern(Rank.D));
        var lectern = (Lectern) inside.getState();
        var stored = new PlayerTakeLecternBookEvent(leader.player, (LecternInventory) lectern.getInventory(), lectern);
        plugin.takeBook(stored);
        check(stored.isCancelled(), "taking a guild ledger book");
        var virtual = new PlayerTakeLecternBookEvent(leader.player, stub(LecternInventory.class, (m,a) -> unexpected(m)), null);
        plugin.takeBook(virtual);
        check(!virtual.isCancelled(), "taking a book from a virtual lectern");

        var protection = new HallProtection(false, inv -> false);
        protection.index(hall, false);
        var outside = world.block(hall.at(new Point(80, 1, 80)));
        var fire = world.new Cell(world.data(Material.FIRE));
        var intoHall = new BlockSpreadEvent(inside, outside, fire.snapshot(hall.lectern(Rank.D)));
        var fromHall = new BlockSpreadEvent(outside, inside, fire.snapshot(hall.at(new Point(80, 1, 80))));
        protection.spread(intoHall);
        protection.spread(fromHall);
        check(intoHall.isCancelled() && !fromHall.isCancelled(), "fire spread at the hall boundary");
        System.out.println("PASS book protection at placed and virtual lecterns, and fire spread into and outside a hall");
    }

    private void changedMapConditions() throws Exception {
        leader.open(Rank.D);
        var choices = this.<UUID,List<?>>map("offers").get(leader.id);
        var contract = choices.getFirst().getClass().getDeclaredMethod("contract");
        contract.setAccessible(true);
        Object choice = null;
        for (var offer : choices) if (((Contract)contract.invoke(offer)).minPartySize()==1) { choice=offer; break; }
        check(choice!=null,"missing solo offer");
        var issue = MarkAndMantle.class.getDeclaredMethod("issue",Player.class,choice.getClass(),int.class,int.class,UUID.class);
        issue.setAccessible(true);
        this.<Rank,Long>map("cooldownMillis").put(Rank.D,60000L);
        world.mapInitialized = () -> leader.slots=1;
        check(Boolean.FALSE.equals(issue.invoke(plugin,leader.player,choice,120,120,UUID.randomUUID())),
                "issued paperwork into a full inventory after map event");
        check(leader.slots==1,"map event never fired "+leader.messages);
        leader.slots=36;
        world.mapInitialized = () -> {};
        check(data.hunts.isEmpty() && data.cooldownRemaining(leader.id,Rank.D,System.currentTimeMillis())==0,
                "cancelled map issue committed a bounty or cooldown");
        System.out.println("PASS a map listener filling the player's inventory leaves no hunt or rank cooldown");
    }

    private void adminLookup() {
        var admin = stub(Player.class, (m, args) -> switch(m) {
            case "hasPermission" -> args[0].equals("markandmantle.admin");
            case "isOnline", "canSee" -> true;
            case "sendMessage" -> {leader.messages.add(plain((Component)args[0]));yield null;}
            default -> unexpected(m);
        });
        var offline = UUID.randomUUID();
        var active = hunt(catalogue.get(Rank.D).getFirst(), false);
        data.hunts.put(offline, active);
        // BoardWorld deliberately rejects uncached profiles and enumerating the player directory.
        String[] words={"bounty","inspect",""};
        check(plugin.onTabComplete(leader.player,null,"mam",words).isEmpty(),"non-admin inspect completions");
        var choices = plugin.onTabComplete(admin,null,"mam",words);
        check(choices.contains("Rowan") && choices.contains(offline.toString()),"active UUID or online name missing");
        data.hunts.remove(offline);
        for (String target:List.of("Rowan",offline.toString(),"Unknown")) {
            plugin.onCommand(admin,null,"mam",new String[]{"bountycooldown","reset",target,"D"});
            leader.lastMessage(target.equals("Unknown") ? "Unknown player" : "no bounty cooldown");
        }
        System.out.println("PASS cached player lookup, offline hunt UUIDs and permission-filtered completions without directory scans");
    }

    public static void main(String[] args) throws Exception {
        var check = new LedgerCheck();
        check.expandedLecterns();
        check.adminLookup();
        check.changedMapConditions();
        check.hallEvents();
        check.browse();
        check.returnVisits();
        check.completionLockouts();
        check.singleOfferAndLateClaim();
        check.largeBoard();
    }
}
