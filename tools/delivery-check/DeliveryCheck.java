package com.iruixos.markandmantle;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Set;
import org.bukkit.configuration.file.YamlConfiguration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import org.bukkit.Material;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.configuration.serialization.SerializableAs;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;

public final class DeliveryCheck {
    static BountyRotation.Round round(GuildData.Hunt hunt) {
        return new BountyRotation.Round("frontier:" + hunt.rank(), 1, -1, 42);
    }
    @SerializableAs("GuildDeliveryFixture")
    public static final class Stack extends ItemStack {
        private final Material material;
        private int count;
        private static boolean failSerialization;
        private final UUID paper;
        Stack(Material material, int count) { this(material,count,null); }
        Stack(Material material, int count, UUID paper) { this.material = material; this.count = count; this.paper = paper; }
        public boolean hasItemMeta() { return paper != null; }
        public org.bukkit.inventory.meta.ItemMeta getItemMeta() {
            var tags = proxy(PersistentDataContainer.class,(name,args) ->
                    MarkAndMantle.guildKey("paperwork").equals(args[0]) ? paper.toString() : null);
            return proxy(org.bukkit.inventory.meta.ItemMeta.class,(name,args) -> tags);
        }
        public Material getType() { return material; }
        public int getAmount() { return count; }
        public void setAmount(int amount) { count = amount; }
        public int getMaxStackSize() { return 64; }
        public boolean isSimilar(ItemStack other) { return other instanceof Stack s && material == s.material; }
        public boolean isEmpty() { return material == Material.AIR || count == 0; }
        public Stack clone() { return new Stack(material, count, paper); }
        public Map<String,Object> serialize() {
            if (failSerialization) throw new IllegalStateException("injected item serialization failure");
            return paper == null ? Map.of("material", material.name(), "count", count) :
                    Map.of("material", material.name(), "count", count, "paper", paper.toString());
        }
        public static Stack deserialize(Map<String,Object> values) {
            return new Stack(Material.valueOf((String) values.get("material")), (int) values.get("count"),
                    values.containsKey("paper") ? UUID.fromString((String)values.get("paper")) : null);
        }
    }
    private static <T> T proxy(Class<T> type, BiFunction<String,Object[],Object> action) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (self, method, args) -> action.apply(method.getName(), args)));
    }
    static final class Account {
        private final UUID id;
        private final Path files;
        UUID id() { return id; }
        Account(Path files) { this(files, UUID.randomUUID()); }
        Account(Path files, UUID id) { this.files = files; this.id = id; }
        private final Map<Object,Object> tags = new HashMap<>();
        private ItemStack[] slots = { new Stack(Material.STONE,64) };
        private int xp;
        private ItemStack offhand = new Stack(Material.AIR,0);
        private boolean failSave;
        final List<net.kyori.adventure.text.Component> messages = new java.util.ArrayList<>();
        void save() {
            if (failSave) throw new IllegalStateException("injected player save failure");
            var state = new YamlConfiguration();
            state.set("items",Arrays.asList(slots));
            state.set("offhand",offhand);
            state.set("xp",xp);
            state.set("receipts",tags.keySet().stream().map(Object::toString).toList());
            Path primary = files.resolve(id+".dat");
            Path staged = files.resolve(id+".tmp");
            try {
                state.save(staged.toFile());
                if (Files.exists(primary)) Files.move(primary,files.resolve(id+".dat_old"),StandardCopyOption.REPLACE_EXISTING);
                Files.move(staged,primary);
            } catch (IOException failure) { throw new IllegalStateException(failure); }
        }
        void load() throws Exception {
            var state = new YamlConfiguration();
            state.load(files.resolve(id+".dat").toFile());
            slots = state.getList("items").toArray(ItemStack[]::new);
            offhand = state.getItemStack("offhand",new Stack(Material.AIR,0));
            xp = state.getInt("xp");
            tags.clear();
            for (String key : state.getStringList("receipts")) tags.put(org.bukkit.NamespacedKey.fromString(key),(byte)1);
        }
        private final PersistentDataContainer pdc = proxy(PersistentDataContainer.class, (name,args) -> switch(name) {
            case "has" -> tags.containsKey(args[0]);
            case "set" -> tags.put(args[0],args[2]);
            case "remove" -> tags.remove(args[0]);
            case "get" -> tags.get(args[0]);
            default -> throw new AssertionError(name);
        });
        private final PlayerInventory inventory = proxy(PlayerInventory.class, (name,args) -> switch(name) {
            case "getStorageContents" -> slots.clone();
            case "setStorageContents" -> slots = ((ItemStack[])args[0]).clone();
            case "getItemInOffHand" -> offhand;
            case "setItemInOffHand" -> offhand = args[0]==null ? new Stack(Material.AIR,0) : (ItemStack)args[0];
            default -> throw new AssertionError(name);
        });
        final Player player = proxy(Player.class,(name,args) -> switch(name) {
            case "isOnline" -> true;
            case "hasPermission" -> MarkAndMantle.USE_PERMISSION.equals(args[0]);
            case "isDead" -> false;
            case "getGameMode" -> org.bukkit.GameMode.SURVIVAL;
            case "getPersistentDataContainer" -> pdc;
            case "getInventory" -> inventory;
            case "getUniqueId" -> id();
            case "saveData" -> { save(); yield null; }
            case "sendMessage" -> { if(args[0] instanceof net.kyori.adventure.text.Component message) messages.add(message); yield null; }
            case "setLevel","setExp" -> null;
            case "getExp" -> 0f;
            case "getLevel" -> 0;
            case "getTotalExperience","calculateTotalExperiencePoints" -> xp;
            case "giveExp" -> xp += (int) args[0];
            case "setExperienceLevelAndProgress","setTotalExperience" -> xp = (int) args[0];
            default -> throw new AssertionError(name);
        });
    }
    private static void require(boolean ok,String detail) { if (!ok) throw new AssertionError(detail); }

    private static GuildData.Hunt solo() {
        var contract = new GuildData.Contract("Test","Target",org.bukkit.entity.EntityType.HUSK,
                List.of(new GuildData.Prize(Material.EMERALD,1)),new CombatLoadout(null,null,null,null,Map.of()),
                "frontier/test",List.of(),1,1);
        return new GuildData.Hunt(UUID.randomUUID(),"hall",GuildData.Rank.A,contract,0,0,80,0,null,null,null,false,false);
    }

    private static void registryValidation(Path dir) throws Exception {
        var profiles = Map.<String,Map<GuildData.Rank,List<GuildData.Contract>>>of("frontier", Map.of());
        Path file = dir.resolve("malformed-registry.yml");
        var data = new GuildData(file, profiles);
        data.addHall(new GuildData.Hall("west", "West Hall", "frontier", UUID.randomUUID(), 0, 68, -32,
                HallBuilder.Facing.SOUTH, HallLayout.STONEWATCH));
        String valid = Files.readString(file);
        var fields = Map.ofEntries(Map.entry("halls", List.of()), Map.entry("hunts", "unreadable"),
                Map.entry("solo-gear", false), Map.entry("party-gear", 42), Map.entry("cooldowns", false),
                Map.entry("parties", List.of()), Map.entry("forfeit-lockouts", false),
                Map.entry("halls.west.x", "unknown"), Map.entry("halls.west.floor", 68.5),
                Map.entry("forfeited-deliveries", "unknown"), Map.entry("retired-maps", List.of(1, "unknown")));
        for (var field : fields.entrySet()) {
            var yaml = new YamlConfiguration();
            yaml.loadFromString(valid);
            yaml.set(field.getKey(), field.getValue());
            String malformed = yaml.saveToString();
            Files.writeString(file, malformed);
            try {
                new GuildData(file, profiles);
                throw new AssertionError("Accepted malformed registry field " + field.getKey());
            } catch (IllegalArgumentException expected) {
                require(expected.getMessage().contains(field.getKey()), "missing field name " + expected);
                require(Files.readString(file).equals(malformed), "rewrote unreadable registry");
            }
        }
        Files.writeString(file, "");
        try {
            new GuildData(file, profiles);
            throw new AssertionError("Accepted empty existing registry");
        } catch (IllegalArgumentException expected) {
            require(Files.size(file) == 0, "rewrote empty registry");
        }
        var legacy = new YamlConfiguration();
        legacy.loadFromString(valid);
        legacy.set("retired-maps", null);
        legacy.set("solo-gear", null);
        legacy.set("halls.west.layout", null);
        legacy.save(file.toFile());
        require(new GuildData(file, profiles).halls.get("west").x() == 0, "valid legacy hall or zero coordinate lost");
        System.out.println("PASS malformed guild registry sections, fields and mixed lists preserved, zero coordinates and omitted legacy fields reload");

        Path receipts = dir.resolve("malformed-receipt");
        var account = new Account(Files.createDirectory(dir.resolve("receipt-players")));
        var journal = new DeliveryJournal(receipts, () -> account.files);
        var entry = journal.stage(account.player, "payout", UUID.randomUUID(), account.id, List.of(), 1);
        Path receipt = receipts.resolve(entry.id() + ".yml");
        String validReceipt = Files.readString(receipt);
        for (String field : List.of("papers", "souvenirs", "sequence", "paperwork-bonus")) {
            var yaml = new YamlConfiguration();
            yaml.loadFromString(validReceipt);
            yaml.set(field, field.equals("paperwork-bonus") ? "invalid" : false);
            String malformed = yaml.saveToString();
            Files.writeString(receipt, malformed);
            try {
                new DeliveryJournal(receipts, () -> account.files);
                throw new AssertionError("Accepted malformed reward receipt " + field);
            } catch (IOException expected) {
                require(Files.readString(receipt).equals(malformed), "rewrote unreadable receipt");
            }
        }
        Files.writeString(receipt, validReceipt);
        require(new DeliveryJournal(receipts, () -> account.files).pending(account.id).size() == 1, "valid receipt lost");
        System.out.println("PASS malformed reward paperwork and souvenirs preserved, repaired receipt reloads");
    }

    private static void completion(Path dir) throws Exception {
        // The Paper API resolves material properties through the running server; supply emerald's registry entries here.
        var itemType = Material.class.getDeclaredField("itemType");
        itemType.setAccessible(true);
        itemType.set(Material.EMERALD,(java.util.function.Supplier<?>)() ->
                proxy(org.bukkit.inventory.ItemType.class,(m,a) -> switch(m) {
                    case "createItemStack" -> new Stack(Material.EMERALD,(int)a[0]);
                    case "getMaxStackSize" -> 64;
                    default -> throw new AssertionError(m);
                }));
        var blockType = Material.class.getDeclaredField("blockType");
        blockType.setAccessible(true);
        blockType.set(Material.EMERALD,(java.util.function.Supplier<?>)() -> null);
        var profiles = Map.<String,Map<GuildData.Rank,List<GuildData.Contract>>>of("frontier",Map.of());
        Path file = dir.resolve("completions.yml");
        var data = new GuildData(file,profiles);
        var owner = UUID.randomUUID();
        data.addHall(new GuildData.Hall("hall","Hall","frontier",UUID.randomUUID(),0,64,0,
                HallBuilder.Facing.NORTH,HallLayout.STONEWATCH));
        var hunt = solo();
        data.setHunt(owner,hunt);
        data.completeSolo(owner,hunt.finish(),List.of(new Stack(Material.EMERALD,4)),round(hunt));
        data = new GuildData(file,profiles);
        require(data.hunts.get(owner).complete() && data.pendingGear(owner).getFirst().getAmount()==4
                && !data.hasPartyPayout(owner),"solo completion and roll reloaded together");
        try {
            data.completeSolo(owner,hunt.finish(),List.of(),round(hunt));
            throw new AssertionError("Repeated completion changed gear");
        } catch (IllegalStateException expected) { /* The saved roll wins. */ }
        data.setHunt(owner,null);
        require(new GuildData(file,profiles).pendingGear(owner).isEmpty(),"turn-in clears solo entitlement");
        var ally = UUID.randomUUID();
        data.setParty(owner,java.util.Set.of(owner,ally));
        data.setHunt(owner,hunt);
        data.completeParty(owner,hunt.finish(),java.util.Set.of(owner,ally),
                Map.of(owner,List.of(),ally,List.of(new Stack(Material.EMERALD,2))),round(hunt));
        data = new GuildData(file,profiles);
        require(data.hasPartyPayout(owner) && data.pendingGear(owner).isEmpty()
                && data.pendingGear(ally).getFirst().getAmount()==2,"independent party and zero-roll payouts");
    }

    private interface Mutation { void run() throws Exception; }

    private static void failedSave(Mutation mutation, Path file) throws Exception {
        byte[] before = Files.readAllBytes(file);
        Stack.failSerialization = true;
        try {
            mutation.run();
            throw new AssertionError("expected unchecked serialization failure");
        } catch (RuntimeException expected) {
            require(Arrays.equals(before,Files.readAllBytes(file)),"failed operation replaced guild state");
        } finally {
            Stack.failSerialization = false;
        }
    }

    private static void backgroundRegistry(Path root) throws Exception {
        var file = root.resolve("registry.yml");
        var data = new GuildData(file, Map.of());
        UUID leader = UUID.randomUUID(), ally = UUID.randomUUID(), other = UUID.randomUUID();
        var roster = Set.of(leader, ally);
        data.save();
        var outcomes = new java.util.ArrayList<String>();
        try (var writes = new GuildWrites(java.util.logging.Logger.getAnonymousLogger())) {
            data.backgroundWrites(writes);
            data.submit(draft -> draft.setParty(leader, roster), () -> outcomes.add("roster"),
                    failure -> { throw new AssertionError(failure); });
            data.submit(draft -> {
                draft.setParty(leader, Set.of());
                throw new IOException("injected mutation failure");
            }, () -> { throw new AssertionError("invalid mutation published"); }, e -> outcomes.add("rejected"));
            data.submit(draft -> {
                require(draft.roster(leader).equals(roster), "failed mutation leaked into next draft");
                draft.setParty(leader, Set.of(leader, ally, other));
            }, () -> outcomes.add("joined"), e -> { throw new AssertionError(e); });
            data.pumpWrites();
            require(data.roster(leader).size() == 1 && outcomes.equals(List.of("rejected")),
                    "foreground saw speculative roster");
            data.flushWrites();
            require(outcomes.equals(List.of("rejected", "roster", "joined")), "missing completion callback");
            require(new GuildData(file, Map.of()).roster(ally).size() == 3, "committed roster lost on restart");

            Files.move(root, root.resolveSibling("registry-offline"));
            try {
                data.submit(draft -> draft.setParty(leader, Set.of()), () -> { throw new AssertionError("write succeeded"); },
                        e -> outcomes.add("disk failure"));
                data.flushWrites();
                require(data.roster(ally).size() == 3 && outcomes.getLast().equals("disk failure"),
                        "failed disk write leaked speculative state");
            } finally { Files.move(root.resolveSibling("registry-offline"), root); }
            data.submit(draft -> draft.setParty(leader, Set.of()), () -> outcomes.add("retried"),
                    e -> { throw new AssertionError(e); });
            // A legacy synchronous publisher must preserve changes submitted before it.
            data.setParty(other, Set.of(other, leader));
            var reopened = new GuildData(file, Map.of());
            require(outcomes.getLast().equals("retried") && reopened.roster(ally).size() == 1 &&
                    reopened.roster(other).equals(Set.of(other, leader)), "synchronous save lost queued mutation");
        }
    }

    private static void rollback(Path file) throws Exception {
        var profiles = Map.<String,Map<GuildData.Rank,List<GuildData.Contract>>>of("frontier",Map.of());
        var data = new GuildData(file,profiles);
        var leader=UUID.randomUUID();
        var ally=UUID.randomUUID();
        var gearOwner=UUID.randomUUID();
        data.addHall(new GuildData.Hall("hall","Hall","frontier",UUID.randomUUID(),0,64,0,
                HallBuilder.Facing.NORTH,HallLayout.STONEWATCH));
        var gear=solo();
        data.setHunt(gearOwner,gear);
        data.completeSolo(gearOwner,gear.finish(),List.of(new Stack(Material.EMERALD,1)),round(gear));
        var party=Set.of(leader,ally);
        failedSave(() -> data.setParty(leader,party),file);
        data.setHunt(UUID.randomUUID(),null);
        require(new GuildData(file,profiles).roster(leader).size()==1,"failed roster change persisted on later save");
        data.setParty(leader,party);
        long until = System.currentTimeMillis()+1_000_000;
        var hunt = solo();
        failedSave(() -> data.acceptHunt(leader,hunt,until,round(hunt)),file);
        data.setHunt(UUID.randomUUID(),null);
        var reopened = new GuildData(file,profiles);
        require(reopened.hunts.get(leader)==null && party.stream().allMatch(id -> reopened.cooldownRemaining(id,hunt.rank(),0)==0),
                "failed acceptance persisted a hunt or party cooldown");
        data.acceptHunt(leader,hunt,until,round(hunt));
        failedSave(() -> data.completeParty(leader,hunt.finish(),party,Map.of(),round(hunt)),file);
        require(party.stream().allMatch(id -> data.completion(id,hunt.contract().id(),round(hunt)) == null)
                && !data.hunts.get(leader).complete(), "failed party completion locked a hunter");
        var soloOwner = UUID.randomUUID();
        var soloHunt = solo();
        data.setHunt(soloOwner,soloHunt);
        failedSave(() -> data.completeSolo(soloOwner,soloHunt.finish(),List.of(),round(soloHunt)),file);
        require(data.completion(soloOwner,soloHunt.contract().id(),round(soloHunt)) == null
                && !data.hunts.get(soloOwner).complete(), "failed solo completion locked a hunter");
        data.forfeitHunt(leader,hunt,until,UUID.randomUUID());
        failedSave(() -> data.resetCooldown(leader,null),file);
        failedSave(() -> data.resetCooldown(ally,hunt.rank()),file);
        data.setHunt(UUID.randomUUID(),null);
        var finalState = new GuildData(file,profiles);
        require(finalState.forfeitRemaining(leader,0)==until && party.stream().allMatch(id ->
                finalState.cooldownRemaining(id,hunt.rank(),0)==until),"failed reset persisted on later save");
    }

    private static void set(MarkAndMantle plugin, String field, Object value) throws Exception {
        var f = MarkAndMantle.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(plugin,value);
    }

    private static YamlConfiguration settings() {
        var config = new YamlConfiguration();
        for (var rank : GuildData.Rank.values()) {
            config.set("reputation.by-rank."+rank,5);
            config.set("promotions."+rank+".completed-bounties",999);
            config.set("promotions."+rank+".defeated-targets",999);
        }
        config.set("reputation.paperwork-return-bonus",2);
        config.set("paperwork.default","RETURN");
        return config;
    }

    private static void paperwork(Path dir) throws Exception {
        GuildData guild = new GuildData(dir.resolve("guild.yml"),Map.of());
        var account = new Account(dir);
        var plugin = new MarkAndMantle();
        var career = new GuildProgression(plugin,guild,dir,settings());
        set(plugin,"progression",career);
        set(plugin,"data",guild);
        set(plugin,"paperworkKey",MarkAndMantle.guildKey("paperwork"));
        var stage = MarkAndMantle.class.getDeclaredMethod("stagePayout",Player.class,GuildData.Hunt.class);
        stage.setAccessible(true);
        var xp = MarkAndMantle.class.getDeclaredField("turnInXp");
        xp.setAccessible(true);
        @SuppressWarnings("unchecked") var rates = (Map<GuildData.Rank,Integer>)xp.get(plugin);
        rates.put(GuildData.Rank.A,17);
        Path journalPath = dir.resolve("journal");
        plugin.deliveries = new DeliveryJournal(journalPath, () -> dir);
        // On one retry carry another hunt's map. On the other, return the matching pair and
        // interrupt again after the receipt, when both originals have left the inventory.
        for (boolean matching : List.of(false,true)) {
            var hunt = solo().finish();
            account.slots = new ItemStack[]{new Stack(Material.WRITTEN_BOOK,1,hunt.id()),null};
            account.offhand = new Stack(Material.FILLED_MAP,1,hunt.id());
            var staged = (DeliveryJournal.Entry)stage.invoke(plugin,account.player,hunt);
            require(staged.paperworkBonus(),"matching pair omitted from initial reservation");
            account.failSave = true;
            try {
                plugin.deliveries.apply(account.player,staged);
                throw new AssertionError("expected player save failure");
            } catch (IOException expected) {
                require(!staged.seen(account.player) && account.slots[0].getType()==Material.WRITTEN_BOOK,
                        "unconsumed paperwork/receipt rollback");
            }
            account.failSave = false;
            if (!matching) account.offhand = new Stack(Material.FILLED_MAP,1,UUID.randomUUID());
            plugin.deliveries = new DeliveryJournal(journalPath, () -> dir);
            var retried = (DeliveryJournal.Entry)stage.invoke(plugin,account.player,hunt);
            require(retried.paperworkBonus()==matching && retried.xp()==17,"stale bonus or changed XP on unseen retry");
            require(plugin.deliveries.apply(account.player,retried),"retry did not pay");
            require(matching == (account.offhand.getType()==Material.AIR),"wrong map consumed on retry");
            account.load();
            plugin.deliveries = new DeliveryJournal(journalPath, () -> dir);
            var acknowledged = (DeliveryJournal.Entry)stage.invoke(plugin,account.player,hunt);
            require(acknowledged.seen(account.player) && acknowledged.paperworkBonus()==matching,"receipted terms changed");
            require(plugin.deliveries.apply(account.player,acknowledged),"receipted retry rejected");
            require(career.record(account.id,hunt,false,acknowledged.paperworkBonus()).reputation()==(matching?7:5),
                    "wrong committed reputation");
        }
        require(account.xp==34 && career.reputation(account.id)==12,"repeated payout after reconnect");
    }

    // Start every replay from a separate copy of both stores at the selected interruption.
    private static void boundaries(Path dir) throws Exception {
        Path live = Files.createDirectory(dir.resolve("boundaries"));
        Path players = Files.createDirectory(live.resolve("players"));
        var account = new Account(players);
        account.slots[0] = null;
        account.save();
        var profiles = Map.<String,Map<GuildData.Rank,List<GuildData.Contract>>>of("frontier",Map.of());
        GuildData guild = new GuildData(live.resolve("guild.yml"),profiles);
        guild.addHall(new GuildData.Hall("hall","Hall","frontier",UUID.randomUUID(),0,64,0,
                HallBuilder.Facing.NORTH,HallLayout.STONEWATCH));
        var hunt = solo().finish();
        guild.setHunt(account.id,hunt);
        var journal = new DeliveryJournal(live.resolve("journal"), () -> players);
        List<ItemStack> reward = List.of(new Stack(Material.EMERALD,3));
        var career = new GuildProgression(null,guild,live,settings());
        try (var recording = new jdk.jfr.Recording()) {
            recording.enable("jdk.FileForce").withThreshold(java.time.Duration.ZERO).withoutStackTrace();
            recording.start();
            DeliveryJournal.Entry entry = null;
            for (int phase=0; phase<=6; phase++) {
                switch (phase) {
                    case 1 -> entry = journal.stage(account.player,"payout",hunt.id(),account.id,reward,17);
                    case 2 -> require(journal.apply(account.player,entry),"player receipt failed");
                    case 3 -> career.record(account.id,hunt,false,false);
                    case 4 -> guild.setHunt(account.id,null);
                    case 5 -> { account.load(); journal.reconcile(account.player,guild,true); }
                    case 6 -> account.save();
                }
                Path copy = dir.resolve("boundary-"+phase);
                try (var paths = Files.walk(live)) {
                    for (Path path : paths.toList()) Files.copy(path,copy.resolve(live.relativize(path)));
                }
                GuildData restored = new GuildData(copy.resolve("guild.yml"),profiles);
                Path playerCopy = copy.resolve("players");
                var recoveredCareer = new GuildProgression(null,restored,copy,settings());
                var receiver = new Account(playerCopy,account.id);
                receiver.load();
                var replay = new DeliveryJournal(copy.resolve("journal"), () -> playerCopy);
                if (phase==4) {
                    // A seen receipt in RAM cannot retire the reservation if neither player file can be confirmed.
                    Path primary = playerCopy.resolve(account.id+".dat"), backup = playerCopy.resolve(account.id+".dat_old");
                    Path savedPrimary = Files.move(primary,copy.resolve("primary"));
                    Path savedBackup = Files.move(backup,copy.resolve("backup"));
                    try {
                        replay.reconcile(receiver.player,restored,true);
                        throw new AssertionError("retired a delivery without a saved player generation");
                    } catch (IOException expected) {
                        require(entry.seen(receiver.player) && Files.exists(copy.resolve("journal/"+entry.id()+".yml")),
                                "failed confirmation cleared receipt or reservation");
                    }
                    // Simulate recovery with the older player generation and the newer committed guild data.
                    Files.copy(savedBackup,primary);
                    Files.move(savedPrimary,backup);
                    receiver.load();
                }
                replay.reconcile(receiver.player,restored,true);
                if (restored.hunts.containsKey(account.id)) {
                    var pending = replay.stage(receiver.player,"payout",hunt.id(),account.id,reward,17);
                    require(replay.apply(receiver.player,pending),"failed to finish open turn-in");
                    recoveredCareer.record(account.id,hunt,false,false);
                    restored.setHunt(account.id,null);
                }
                receiver.save();
                receiver.load();
                replay.reconcile(receiver.player,restored,true);
                require(receiver.xp==17 && receiver.slots[0].getAmount()==3 && replay.pending(account.id).isEmpty()
                        && recoveredCareer.reputation(account.id)==5 && recoveredCareer.count(account.id,hunt.rank())==1,
                        "lost or repeated transfer at boundary "+phase);
            }
            recording.stop();
            verifyForces(recording,dir.resolve("durability.jfr"),live,account.id);
        }
    }

    private static void verifyForces(jdk.jfr.Recording recording, Path trace, Path live, UUID recipient) throws Exception {
        recording.dump(trace);
        var forced = new java.util.ArrayList<String>();
        for (var event : jdk.jfr.consumer.RecordingFile.readAllEvents(trace)) {
            if (!event.getEventType().getName().equals("jdk.FileForce")) continue;
            Path path = Path.of(event.getString("path")).toAbsolutePath().normalize();
            if (!path.startsWith(live) || !event.getBoolean("metaData")) continue;
            if (path.getFileName().toString().endsWith(".tmp")) path = path.resolveSibling("temp");
            forced.add(live.relativize(path).toString().replace(java.io.File.separatorChar,'/'));
        }
        require(forced.equals(List.of("journal/temp","journal","guild-progress/temp","guild-progress",
                "temp","","players/"+recipient+".dat","players/"+recipient+".dat_old","players","journal")),
                "unexpected file/directory force order: "+forced);
    }

    private static void inventoryPlanning() {
        Stack held = new Stack(Material.EMERALD, 60);
        Stack fixed = new Stack(Material.STONE, 64);
        Stack reward = new Stack(Material.EMERALD, 3);
        var full = new ItemStack[]{held, fixed};
        require(MarkAndMantle.withRewards(full, List.of(reward, reward)) == null, "partial transfer accepted");
        require(held.count == 60 && reward.count == 3, "full inventory mutated inputs");
        var room = new ItemStack[]{held, fixed, null};
        var result = MarkAndMantle.withRewards(room, List.of(reward, reward));
        require(result != null && result[0].getAmount() == 64 && result[1] == fixed && result[2].getAmount() == 2,
                "partial stacks or unchanged slot incorrect");
        require(held.count == 60 && room[2] == null && reward.count == 3 && result[2] != reward,
                "reward plan leaked into original inventory or prize");
        System.out.println("PASS inventory planning copies changed stacks only and leaves rejected transfers intact");
    }

    public static void main(String[] args) throws Exception {
        inventoryPlanning();
        ConfigurationSerialization.registerClass(Stack.class);
        Path dir = Path.of(args[0]).toAbsolutePath().normalize();
        completion(dir);
        registryValidation(dir);
        rollback(dir.resolve("rollback.yml"));
        backgroundRegistry(Files.createDirectory(dir.resolve("async-registry")));
        boundaries(dir);
        paperwork(Files.createDirectory(dir.resolve("paperwork")));
        var profiles = Map.<String,Map<GuildData.Rank,List<GuildData.Contract>>>of("frontier",Map.of());
        GuildData data = new GuildData(dir.resolve("guild-state.yml"),profiles);
        Path playerFiles = Files.createDirectory(dir.resolve("players"));
        var account = new Account(playerFiles);
        var stranger = new Account(playerFiles);
        UUID hunt = UUID.randomUUID();
        Path files = dir.resolve("reward-deliveries");
        var journal = new DeliveryJournal(files, () -> playerFiles);
        var gear = List.<ItemStack>of(new Stack(Material.IRON_INGOT,3));
        var grant = journal.stage(account.player,"gear",hunt,stranger.id,gear,17);
        try {
            journal.stage(stranger.player,"gear",hunt,stranger.id,gear,17);
            throw new AssertionError("Second recipient accepted");
        } catch (IOException expected) { /* First eligible opener owns the reservation. */ }
        journal = new DeliveryJournal(files, () -> playerFiles);
        require(journal.pending(account.id).size()==1,"saved reservation");
        journal.reconcile(account.player,data,true);
        require(account.xp==0 && account.slots[0].getType()==Material.STONE,"full inventory kept intact");
        account.slots[0]=null;
        journal.reconcile(account.player,data,false);
        require(account.xp==17 && account.slots[0].getAmount()==3 && grant.seen(account.player),"retry delivery");
        journal.reconcile(account.player,data,false);
        require(account.xp==17 && journal.pending(account.id).size()==1,"same-session replay");
        // A silent player write failure followed by process death loses inventory and PDC together.
        account.tags.clear(); account.slots[0]=null; account.xp=0;
        journal = new DeliveryJournal(files, () -> playerFiles);
        journal.reconcile(account.player,data,true);
        require(account.xp==17 && account.slots[0].getAmount()==3,"missing player save recovered");
        require(journal.pending(account.id).size()==1,"replay awaits fresh save acknowledgement");
        journal = new DeliveryJournal(files, () -> playerFiles);
        journal.reconcile(account.player,data,true);
        require(journal.pending(account.id).isEmpty() && !grant.seen(account.player),"acknowledged once");
        var milestone = journal.stage(account.player,"milestone-test",null,account.id,List.of(),3);
        journal.reconcile(account.player,data,true);
        journal.reconcile(account.player,data,true);
        require(account.xp==20 && account.tags.containsKey(MarkAndMantle.guildKey("milestone-test"))
                && !milestone.seen(account.player),"permanent milestone credit");
        journal.stage(account.player,"forfeit",hunt,account.id,List.of(),-9);
        journal.reconcile(account.player,data,true);
        require(account.xp==20 && journal.pending(account.id).isEmpty(),"uncommitted forfeit ignored");
        var recipient = new Account(playerFiles);
        recipient.slots[0] = null;
        var completed = solo().finish();
        data.addHall(new GuildData.Hall("hall","Hall","frontier",UUID.randomUUID(),0,64,0,
                HallBuilder.Facing.NORTH,HallLayout.STONEWATCH));
        data.setHunt(recipient.id,completed);
        journal.stage(recipient.player,"payout",completed.id(),recipient.id,gear,25,
                java.util.Set.of(), Map.of(),true);
        journal = new DeliveryJournal(files, () -> playerFiles);
        var payout = journal.get("payout",completed.id(),recipient.id);
        require(payout.paperworkBonus(), "staged return bonus survives restart");
        journal.reconcile(recipient.player,data,true);
        require(recipient.xp==0, "open turn-in waits for board and progression");
        require(journal.apply(recipient.player,payout), "turn-in applies at board");
        require(journal.apply(recipient.player,payout) && recipient.xp==25, "failed guild commit retry is idempotent");
        journal.reconcile(recipient.player,data,true);
        require(journal.pending(recipient.id).size()==1, "active payout still reserves gear after login");
        data.setHunt(recipient.id,null);
        recipient.tags.clear(); recipient.slots[0]=null; recipient.xp=0;
        journal.reconcile(recipient.player,data,true);
        journal.reconcile(recipient.player,data,true);
        require(recipient.xp==25 && recipient.slots[0].getAmount()==3 && journal.pending(recipient.id).isEmpty(),
                "retired turn-in replays lost player data once");
        var active = solo();
        data.setHunt(account.id,active);
        var penalty = journal.stage(account.player,"forfeit",active.id(),account.id,List.of(),-9);
        data.forfeitHunt(account.id,active,0,penalty.id());
        data = new GuildData(dir.resolve("guild-state.yml"),profiles);
        journal.reconcile(account.player,data,true);
        journal.reconcile(account.player,data,true);
        require(account.xp==11 && journal.pending(account.id).isEmpty() && data.retiredMap(active.mapId()),
                "forfeit applied once and cancelled map retained");
        System.out.println("PASS seven paired-store recovery checkpoints, recorded file and directory flush order, missing player files, stale paperwork retries, unchecked roster/cooldown rollback");
        System.out.println("PASS solo and party entitlements, recipient reservation, storage round-trip, full inventory, silent save failure, replay, milestone and forfeit");
    }
}
