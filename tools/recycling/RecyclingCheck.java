package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.RecyclingGear.Tier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.serialization.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.*;
import static com.iruixos.markandmantle.FixtureServer.*;

public final class RecyclingCheck {
    @SerializableAs("RecyclingTestItem")
    public static final class Stack extends ItemStack {
        Material type;
        int amount, levels;
        final PersistentDataContainer tags = BoardWorld.tags();
        private static final NamespacedKey stamp = MarkAndMantle.guildKey("issued-gear-v1");
        Stack(Material type, int amount) { this.type = type; this.amount = amount; }
        public Material getType() { return type; }
        public int getAmount() { return amount; }
        public void setAmount(int n) { amount = n; }
        public int getMaxStackSize() { return switch (type) {
            case IRON_SWORD, DIAMOND_SWORD, NETHERITE_AXE -> 1;
            case ENDER_PEARL -> 16;
            default -> 64;
        }; }
        public boolean isEmpty() { return amount == 0 || type == Material.AIR; }
        Component title;
        List<Component> lines;
        public boolean hasItemMeta() { return title != null || lines != null || !tags.isEmpty(); }
        public ItemMeta getItemMeta() { return stub(ItemMeta.class, (m,a) -> switch (m) {
            case "displayName" -> { if (a != null) title=(Component)a[0]; yield title; }
            case "lore" -> lines; case "getPersistentDataContainer" -> tags; default -> unexpected(m); }); }
        public boolean setItemMeta(ItemMeta meta) { return true; }
        public List<Component> lore() { return lines; }
        public void lore(List<? extends Component> value) {
            lines=value==null ? null : List.copyOf(value);
        }
        static String encode(Component value) {
            return Base64.getEncoder().encodeToString(GsonComponentSerializer.gson().serialize(value).getBytes(StandardCharsets.UTF_8));
        }
        static Component component(String encoded) {
            return GsonComponentSerializer.gson().deserialize(new String(Base64.getDecoder().decode(encoded),StandardCharsets.UTF_8));
        }
        public io.papermc.paper.persistence.PersistentDataContainerView getPersistentDataContainer() { return tags; }
        public boolean editPersistentDataContainer(Consumer<PersistentDataContainer> edit) { edit.accept(tags); return true; }
        public Map<Enchantment,Integer> getEnchantments() { return levels == 0 ? Map.of() : Collections.singletonMap(null,levels); }
        public boolean isSimilar(ItemStack other) { return other instanceof Stack s && type == s.type && levels == s.levels
                && Objects.equals(title,s.title) && Objects.equals(lines,s.lines)
                && Objects.equals(tags.get(stamp,PersistentDataType.STRING),s.tags.get(stamp,PersistentDataType.STRING)); }
        public boolean equals(Object other) { return other instanceof Stack s && isSimilar(s) && amount == s.amount; }
        public int hashCode() { return Objects.hash(type,amount,levels); }
        public Stack clone() { return unpack(pack()); }
        // Keep the fixture's simple item fields inside a real compressed compound.
        public byte[] serializeAsBytes() {
            var bytes = new java.io.ByteArrayOutputStream();
            try (var data = new java.io.DataOutputStream(new java.util.zip.GZIPOutputStream(bytes))) {
                data.writeByte(10); data.writeUTF("");
                data.writeByte(8); data.writeUTF("fixture"); data.writeUTF(pack());
                data.writeByte(0);
            } catch (java.io.IOException failure) { throw new AssertionError(failure); }
            return bytes.toByteArray();
        }
        private String pack() {
            return type + " " + amount + " " + levels + " " + tags.getOrDefault(stamp,PersistentDataType.STRING,"")
                    + " " + (title == null ? "" : encode(title)) + " " + (lines == null ? "" : String.join(",",lines.stream().map(Stack::encode).toList()));
        }
        public static Stack decode(byte[] bytes) {
            try (var data = new java.io.DataInputStream(new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(bytes)))) {
                if (data.readByte()!=10 || !data.readUTF().isEmpty() || data.readByte()!=8
                        || !data.readUTF().equals("fixture")) throw new AssertionError("Unexpected fixture header");
                var stack = unpack(data.readUTF());
                if (data.readByte()!=0 || data.read()!=-1) throw new AssertionError("Unexpected fixture trailer");
                return stack;
            } catch (java.io.IOException failure) { throw new AssertionError(failure); }
        }
        private static Stack unpack(String raw) {
            var fields = raw.split(" ",-1);
            var s = new Stack(Material.valueOf(fields[0]), Integer.parseInt(fields[1]));
            s.levels = Integer.parseInt(fields[2]);
            if (!fields[3].isEmpty()) s.tags.set(stamp,PersistentDataType.STRING,fields[3]);
            if (!fields[4].isEmpty()) s.title=component(fields[4]);
            if (!fields[5].isEmpty()) s.lines=Arrays.stream(fields[5].split(",")).map(Stack::component).toList();
            return s;
        }
        public Map<String,Object> serialize() { return Map.of("value",pack()); }
        public static Stack deserialize(Map<String,Object> data) { return unpack(data.get("value").toString()); }
    }

    private final BoardWorld world = new BoardWorld();
    private final MarkAndMantle plugin = new MarkAndMantle();
    private final GuildData data = new GuildData(Path.of("guild.yml"),Map.of());
    private final Path root = Path.of("recycling"), receipts = root.resolve("exchanges");
    private final RecyclingGear issuer = new RecyclingGear(root);
    private final Path ratesFile = Path.of("recycling-rates.yml");
    private final Map<UUID,Long> reputation = new HashMap<>();
    private int reputationReads;
    private RecyclingRates rates;
    private final BountyLoot catalogue;
    private final Map<Stack,Tier> historical = new LinkedHashMap<>();
    private RecyclingLedger ledger;
    private DeliveryJournal deliveries;
    private GearRecycler recycler;
    private HallProtection protection;
    private final Hall hall = new Hall("test","Test","frontier",BoardWorld.ID,0,127,0,HallBuilder.Facing.SOUTH,HallLayout.STONEWATCH);
    private RecyclingStations.Spot spot;
    private static final Stack air = new Stack(Material.AIR,0);

    static void field(Object target, String name, Object value) throws Exception {
        var f = target.getClass().getDeclaredField(name);
        f.setAccessible(true); f.set(target,value);
    }

    private RecyclingCheck() throws Exception {
        world.flatTerrain = true;
        ConfigurationSerialization.registerClass(Stack.class);
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled",false);
        field(plugin,"data",data);
        field(plugin,"bountyStructures",new BountyStructures(plugin,data));
        var itemType = Material.class.getDeclaredField("itemType");
        itemType.setAccessible(true);
        var stock = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(
                Objects.requireNonNull(BountyLoot.class.getResourceAsStream("/equipment-loot.yml")),StandardCharsets.UTF_8));
        var materials = EnumSet.of(Material.AIR,Material.DIRT,Material.GOLD_NUGGET,Material.EMERALD,Material.DIAMOND,
                Material.NETHERITE_SCRAP,Material.NETHERITE_AXE,Material.IRON_SWORD,Material.DIAMOND_SWORD,
                Material.IRON_INGOT,Material.ENDER_PEARL,Material.COPPER_INGOT);
        itemType.set(Material.WATER, (Supplier<?>) () -> null);
        var pools=stock.getConfigurationSection("pools");
        for (String pool:pools.getKeys(false)) {
            var entries=pools.getConfigurationSection(pool+".items");
            for (String id:entries.getKeys(false)) materials.add(Material.valueOf(entries.getString(id+".material")));
        }
        for (Material t : materials) {
            itemType.set(t,(Supplier<?>) () -> stub(ItemType.class,(m,a) -> switch (m) {
                case "createItemStack" -> new Stack(t,(int)a[0]);
                case "getMaxStackSize" -> new Stack(t,1).getMaxStackSize();
                case "getMaxDurability" -> (short)(EnumSet.of(Material.AIR,Material.DIRT,Material.GOLD_NUGGET,Material.EMERALD,Material.DIAMOND,Material.NETHERITE_SCRAP,Material.IRON_INGOT,Material.ENDER_PEARL).contains(t) ? 0 : 600);
                default -> unexpected(m);
            }));
        }
        world.extraServer = (m,a) -> switch(m) {
            case "createInventory" -> inventory((InventoryHolder)a[0],(int)a[1]);
            case "getOfflinePlayer" -> world.players.stream().filter(p->p.getUniqueId().equals(a[0])).findFirst().orElse(null);
            default -> unexpected(m);
        };
        var config = new YamlConfiguration();
        for (Tier tier : Tier.values()) {
            String id = tier.name().toLowerCase(Locale.ROOT);
            config.set("rarities."+id+".label",stock.getString("rarities."+id+".label"));
        }
        for (String pool:pools.getKeys(false)) {
            var entries=pools.getConfigurationSection(pool+".items");
            for (String id:entries.getKeys(false)) {
                var template=entries.getConfigurationSection(id);
                String dest="pools.stock-"+pool+".items."+id+".";
                for (String field:List.of("material","title","lore","rarity","chance"))
                    config.set(dest+field,template.get(field));
                var stack=new Stack(Material.valueOf(template.getString("material")),1);
                String title=PlainTextComponentSerializer.plainText().serialize(MiniMessage.miniMessage().deserialize(template.getString("title")));
                stack.title=Component.text(title.replace('’','\''),NamedTextColor.GRAY);
                String rarity=template.getString("rarity");
                stack.lines=List.of(MiniMessage.miniMessage().deserialize(stock.getString("rarities."+rarity+".label")));
                historical.put(stack,Tier.defaultFor(rarity));
            }
        }
        config.set("pools.tools.items.sword.material","IRON_SWORD");
        config.set("pools.tools.items.sword.rarity","common");
        config.set("pools.tools.items.sword.chance",100);
        config.set("pools.tools.items.sword.enchantment-count",0);
        for (var rank : GuildData.Rank.values()) {
            config.set("ranks."+rank+".tools",100); config.set("multi-target-ranks."+rank+".tools",100);
            config.set("equipment-rolls.single-target."+rank+".guaranteed",1);
            config.set("equipment-rolls.multi-target."+rank+".guaranteed",1);
        }
        catalogue = BountyLoot.load(config,issuer);
        data.addHall(hall);
        load();
    }

    private void load() throws Exception {
        if (recycler != null) recycler.stop();
        world.delayed.clear();
        world.scheduledDelays.clear();
        rates = RecyclingRates.load(plugin);
        ledger = new RecyclingLedger(receipts);
        deliveries = new DeliveryJournal(Path.of("deliveries"), () -> Path.of("."));
        deliveries.recycling(ledger,catalogue,issuer);
        var stations = new RecyclingStations(plugin,ledger,root);
        recycler = new GearRecycler(plugin,data,issuer,catalogue,ledger,deliveries,stations,rates,
                id -> { reputationReads++; return reputation.getOrDefault(id, 0L); });
        field(plugin,"recycler",recycler);
        protection = new HallProtection(false,inv -> false);
        data.halls.values().forEach(h->protection.index(h,false));
        protection.recyclingButton(stations::isButton);
        recycler.start();
    }

    private static Inventory inventory(InventoryHolder holder, int size) {
        ItemStack[] items = new ItemStack[size];
        return stub(Inventory.class,(m,a) -> switch (m) {
            case "getHolder" -> holder; case "getLocation" -> null;
            case "getSize" -> size; case "getItem" -> items[(int)a[0]];
            case "getContents" -> items.clone(); case "isEmpty" -> Arrays.stream(items).allMatch(Objects::isNull);
            case "setItem" -> {items[(int)a[0]]=(ItemStack)a[1];yield null;}
            case "clear" -> {Arrays.fill(items,null);yield null;}
            default -> unexpected(m);
        });
    }

    private final class User {
        final UUID id = UUID.randomUUID();
        final PersistentDataContainer tags = BoardWorld.tags();
        ItemStack[] slots = new ItemStack[36];
        final List<String> messages = new ArrayList<>();
        final List<Float> bonusNotes = new ArrayList<>();
        final Inventory empty = inventory(null, 27);
        Inventory top = empty;
        boolean failSave, denyOpen;
        final PlayerInventory storage = stub(PlayerInventory.class,(m,a) -> switch(m) {
            case "getStorageContents" -> slots.clone(); case "setStorageContents" -> {slots=((ItemStack[])a[0]).clone();yield null;}
            default -> unexpected(m);
        });
        final InventoryView view = stub(InventoryView.class,(m,a) -> switch (m) {
            case "getPlayer" -> this.player(); case "getTopInventory" -> top; case "getBottomInventory" -> storage;
            case "getInventory" -> (int)a[0] < 27 ? top : storage; case "convertSlot" -> (int)a[0] < 27 ? a[0] : (int)a[0]-27;
            case "getCursor" -> air; default -> unexpected(m);
        });
        Player player() { return player; }
        final Player player = stub(Player.class,(m,a) -> switch (m) {
            case "getUniqueId" -> id; case "getName" -> "Hunter" + id.toString().substring(0,8); case "getWorld" -> world.world; case "getGameMode" -> GameMode.SURVIVAL;
            case "getLocation" -> spot.chest(world.world).getLocation();
            case "getInventory" -> storage; case "getOpenInventory" -> view; case "getPersistentDataContainer" -> tags;
            case "isOnline","hasPermission" -> true; case "isDead" -> false; case "getExp" -> 0f; case "getTotalExperience","getLevel" -> 0;
            case "sendMessage" -> { messages.add(a[a.length-1].toString());yield null; }
            case "playSound" -> {
                if (a[1] == Sound.BLOCK_NOTE_BLOCK_BELL) bonusNotes.add((float)a[a.length - 1]);
                yield null;
            }
            case "sendBlockChange","setLevel","setExp","setTotalExperience" -> null;
            case "saveData" -> {if (failSave) throw new IllegalStateException("injected player save failure");yield null;}
            case "openInventory" -> {
                if (denyOpen) yield null;
                close(); top=(Inventory)a[0]; yield view;
            }
            case "closeInventory" -> { close(); yield null; }
            default -> unexpected(m);
        });
        User() { world.players.add(player); }
        void close() {
            if (top != empty) { recycler.closed(new InventoryCloseEvent(view)); top=empty; }
        }
        void interact(Block block) {
            var e = new PlayerInteractEvent(player,Action.RIGHT_CLICK_BLOCK,null,block,BlockFace.UP,EquipmentSlot.HAND);
            protection.interact(e);
            check(e.useInteractedBlock() != Event.Result.DENY,"hall protection permits the marked fixture");
            recycler.interact(e);
            check(e.isCancelled(),"only the guild handles this physical interaction");
        }
        void open() { finishFeedback(); interact(spot.chest(world.world)); }
        void press() { close(); interact(spot.button(world.world)); }
        void click(int slot) {
            var e = new InventoryClickEvent(view,InventoryType.SlotType.CONTAINER,slot,ClickType.LEFT,InventoryAction.PICKUP_ALL);
            recycler.click(e); check(e.isCancelled(),"native item movement is suppressed");
        }
        int count(Material material) { return Arrays.stream(slots).filter(Objects::nonNull).filter(i->i.getType()==material).mapToInt(ItemStack::getAmount).sum(); }
    }

    private void finishFeedback() {
        for (long delay=1;delay<=12;delay++) {
            int index;
            while ((index=world.scheduledDelays.indexOf(delay)) >= 0) {
                world.scheduledDelays.remove(index);
                world.delayed.remove(index).run();
            }
        }
    }

    private static Point offset(Point p,BlockFace f) {
        return new Point(p.x()+f.getModX(),p.y()+f.getModY(),p.z()+f.getModZ());
    }
    private void layouts() {
        for (var layout : HallLayout.values()) for (var direction : HallBuilder.Facing.values()) {
            var site = new HallBuilder.Site(layout.id,layout.id,layout.defaultProfile,world.world,0,0,direction,128,layout);
            var plan = HallBuilder.plan(site,3);
            for (int i = 0; i < 3; i++) {
                var target = RecyclingStations.Spot.at(plan.hall(),i);
                if (layout==HallLayout.TIDEGLASS && i==0) {
                    var h=plan.hall();
                    check(target.chest().equals(h.at(new Point(-5,1,5))) && target.button().equals(h.at(new Point(-5,2,5)))
                            && target.sign().equals(h.at(new Point(-6,2,5))) && target.facing()==h.facing().direction(0,1),
                            "Tideglass station misses the indicated front-wall pillar");
                    check(plan.edits().get(h.at(new Point(-5,2,4))).getMaterial()==Material.STRIPPED_SPRUCE_LOG,
                            "Tideglass button is not backed by the spruce pillar");
                }
                check(target.button().equals(new Point(target.chest().x(),target.chest().y()+1,target.chest().z())),"button vertically above chest");
                check(target.sign().y()==target.button().y() && Math.abs(target.sign().x()-target.button().x())
                        + Math.abs(target.sign().z()-target.button().z())==1,"adjacent sign");
                for (var pt : target.points()) {
                    var cell=plan.edits().get(pt);
                    check(cell==null || cell.getMaterial().isAir(),"fixture would overwrite layout at "+layout+"/"+pt);
                    var wall=plan.edits().get(offset(pt,target.facing().getOppositeFace()));
                    check(wall!=null && wall.isFaceSturdy(target.facing(),BlockSupport.FULL),"missing interior wall at "+layout+"/"+direction+"/"+pt);
                    var front=plan.edits().get(offset(pt,target.facing()));
                    check(front==null || front.getMaterial().isAir(),"blocked station approach");
                }
                check(plan.edits().get(offset(target.chest(),BlockFace.DOWN)).isFaceSturdy(BlockFace.UP,BlockSupport.FULL),"missing floor");
            }
        }
        var plan=HallBuilder.plan(new HallBuilder.Site(hall.id(),hall.name(),hall.profile(),world.world,hall.x(),hall.z(),
                hall.facing(),hall.floor(),hall.layout()),3);
        plan.edits().forEach((point,shape)->world.block(point).setBlockData(shape,false));
        var first = RecyclingStations.Spot.at(hall,0);
        first.chest(world.world).setType(Material.STONE,false);
        int writes = world.writes;
        recycler.stations.ensure(hall);
        spot = RecyclingStations.Spot.at(hall,1);
        check(spot.owns(spot.chest(world.world)) && recycler.stations.isButton(spot.button(world.world)),"fallback installed");
        check(first.chest(world.world).getType()==Material.STONE && world.writes==writes+3,"preserved decorated primary position");
        recycler.stations.ensure(hall); check(world.writes==writes+3,"no repeated block writes");
        System.out.println("PASS all 72 station positions across six hall layouts and four facings, decorated fallback and wall installation");
    }

    private Stack issue(Material mat, Tier tier, int levels) {
        var stack=new Stack(mat,1); stack.levels=levels;issuer.issue(stack,tier,UUID.randomUUID()); return stack;
    }

    private void feedback() {
        var owner=new User(); var visitor=new User();
        var chest=spot.chest(world.world);
        var inputOpen=new BoardWorld.Lid(spot.chest(),RecyclingStations.INPUT,true);
        var inputClose=new BoardWorld.Lid(spot.chest(),RecyclingStations.INPUT,false);
        var payoutOpen=new BoardWorld.Lid(spot.chest(),RecyclingStations.OUTPUT,true);
        var payoutClose=new BoardWorld.Lid(spot.chest(),RecyclingStations.OUTPUT,false);
        world.lids.clear(); world.sounds.clear();
        owner.denyOpen=true; owner.interact(chest);
        check(world.lids.isEmpty(),"cancelled inventory open moved the lid");
        owner.denyOpen=false; owner.interact(chest); visitor.interact(chest);
        owner.close();
        check(world.lids.equals(List.of(inputOpen)),"another viewer should hold the shared lid open");
        visitor.close(); owner.interact(chest); finishFeedback();
        check(world.lids.equals(List.of(inputOpen,inputClose,inputOpen)) && world.cell(spot.chest()).lidOpen,
                "reopening during the closing animation lost the new viewer");
        owner.slots[0]=issue(Material.IRON_SWORD,Tier.COMMON,0);
        owner.click(27); owner.press(); visitor.interact(chest);
        check(ledger.active(hall.blockRecordIdentity())==null && world.sounds.isEmpty(),"the quote played a success jingle");
        owner.press();
        check(ledger.active(hall.blockRecordIdentity())!=null && world.sounds.size()==1 && visitor.top==visitor.empty
                && world.lids.getLast().equals(inputClose) && chest.getType()==RecyclingStations.INPUT,
                "confirmation interrupted the copper closing animation or missed the first note");
        owner.interact(chest);
        check(owner.top==owner.empty && owner.messages.getLast().contains("chest is closing"),"early click during conversion");
        finishFeedback();
        check(world.sounds.stream().map(BoardWorld.PlayedSound::pitch).toList().equals(List.of(1f,1.26f,1.5f))
                && world.sounds.stream().allMatch(s -> s.sound()==Sound.BLOCK_NOTE_BLOCK_CHIME && s.category()==SoundCategory.BLOCKS
                    && s.at().equals(chest.getLocation().add(.5,.5,.5))),"incorrect confirmation notes or sound position");
        int recent=world.lids.size();
        visitor.open(); check(visitor.top==visitor.empty && world.lids.size()==recent,"private payout played a lid event for another player");
        owner.press(); owner.open(); check(world.lids.getLast().equals(payoutOpen),"waxed chest failed to open");
        owner.click(0);
        check(owner.count(Material.GOLD_NUGGET)==2 && world.lids.getLast().equals(payoutClose)
                && chest.getType()==RecyclingStations.OUTPUT,"final claim cut off the waxed closing animation");
        finishFeedback();
        check(chest.getType()==RecyclingStations.INPUT && world.sounds.size()==3,"claim or extra button press replayed the confirmation");
        System.out.println("PASS native lids on both chest materials, shared viewers, rejected opens, rapid reopening, phase changes and one three-note jingle per confirmed sale");
    }

    private void historicalDeposits() throws Exception {
        User hunter = new User();
        var tiers = EnumSet.noneOf(Tier.class);
        boolean cap=false, tool=false, weapon=false;
        for (var example : historical.entrySet()) {
            Stack item=example.getKey().clone();
            var tier=example.getValue();
            cap |= item.type==Material.LEATHER_HELMET;
            tool |= item.type.name().endsWith("_AXE");
            weapon |= item.type.name().endsWith("_SWORD");
            tiers.add(tier);
            item.levels = tier.ordinal()+1;
            hunter.slots[0]=item;
            hunter.open(); hunter.click(27);
            var marked=hunter.top.getItem(0);
            var issue=issuer.identify(marked);
            check(hunter.slots[0]==null && issue!=null && issue.tier()==tier && issue.enchantLevels()==item.levels,
                    "could not deposit old "+item.type+" from "+item.title);
            hunter.click(0);
            var returned=(Stack)hunter.slots[0];
            check(item.title.equals(returned.title) && item.lines.equals(returned.lines),"withdrawal changed legacy labels");
            hunter.click(27);
            check(issue.equals(issuer.identify(hunter.top.getItem(0))),"withdrawal and redeposit minted a second serial");
            hunter.click(0);
        }
        check(cap && tool && weapon && tiers.size()==4,"stock historical equipment coverage");
        var retired=new Stack(Material.NETHERITE_AXE,1);
        retired.title=Component.text("[Epic] ").append(Component.text("Retired Woodsman's Axe",NamedTextColor.BLUE));
        retired.lines=List.of(Component.text("Epic Bounty Loot"),Component.text("An earlier season"));
        retired.levels=16;
        hunter.slots[0]=retired; hunter.open(); hunter.click(27);
        check(issuer.identify(hunter.top.getItem(0)).enchantLevels()==12,"retired catalogue entry or legacy bonus cap");
        hunter.press(); hunter.press();
        var sale=ledger.active(hall.blockRecordIdentity());
        check(sale!=null && sale.quote().lots().contains(new RecyclingGear.Lot(Material.NETHERITE_SCRAP,1)),"old epic netherite payout");
        hunter.open(); for (int i=0;i<sale.quote().lots().size();i++) hunter.click(i);
        var capItem=historical.keySet().stream().filter(i->i.type==Material.LEATHER_HELMET).findFirst().orElseThrow().clone();
        capItem.lines=null;
        check(issuer.identify(catalogue.forDeposit(capItem)).tier()==Tier.COMMON,"old exact catalogue title without lore");
        var foreign = retired.clone(); new RecyclingGear(Path.of("foreign")).issue(foreign,Tier.EPIC,UUID.randomUUID());
        var damaged=retired.clone(); damaged.tags.set(Stack.stamp,PersistentDataType.STRING,"damaged");
        var mismatch=retired.clone(); mismatch.lines=List.of(Component.text("Common Bounty Loot"));
        var prefixOnly=retired.clone(); prefixOnly.lines=null;
        var wrongMaterial=capItem.clone(); wrongMaterial.type=Material.DIAMOND_SWORD;
        var anvil=capItem.clone();
        anvil.title=Component.text(PlainTextComponentSerializer.plainText().serialize(anvil.title));
        var ordinary=retired.clone(); ordinary.type=Material.DIRT;
        for (var invalid : List.of(foreign,damaged,mismatch,prefixOnly,wrongMaterial,ordinary,anvil)) {
            hunter.slots[0]=invalid; hunter.open(); hunter.click(27);
            check(hunter.top.isEmpty() && hunter.slots[0]==invalid,"unrecognized gear accepted or consumed");
        }
        System.out.println("PASS "+historical.size()+" stock legacy equipment entries through deposit, withdrawal and redeposit across all four tiers, retired gear payout and invalid marks");
    }

    private void sign(String state,String claimant,NamedTextColor colour) {
        var tile=(Sign)world.block(spot.sign()).getState();
        var face=tile.getSide(org.bukkit.block.sign.Side.FRONT);
        check(tile.isWaxed() && face.isGlowingText() && face.line(1).equals(Component.text("Gear Recycle"))
                && face.line(2).equals(Component.text(state,colour))
                && PlainTextComponentSerializer.plainText().serialize(face.line(3)).equals(claimant),"wrong station sign "+face.lines());
    }

    private void pricing() throws Exception {
        var gear = List.of(issue(Material.IRON_SWORD,Tier.COMMON,0), issue(Material.IRON_SWORD,Tier.UNCOMMON,2),
                issue(Material.DIAMOND_SWORD,Tier.RARE,3), issue(Material.DIAMOND_SWORD,Tier.EPIC,0),
                issue(Material.NETHERITE_AXE,Tier.EPIC,16));
        var lots = issuer.quote(new ArrayList<ItemStack>(gear),ledger::spent,rates).lots();
        var totals = new EnumMap<Material,Integer>(Material.class);
        lots.forEach(lot -> totals.merge(lot.material(), lot.amount(), Integer::sum));
        check(totals.equals(Map.of(Material.GOLD_NUGGET,42,Material.DIAMOND,2,Material.EMERALD,1,Material.NETHERITE_SCRAP,1)),
                "complete economy table and original enchantment cap");
        List<ItemStack> full = new ArrayList<>();
        for (int i=0;i<27;i++) full.add(issue(Material.NETHERITE_AXE,Tier.EPIC,12));
        var fullQuote = issuer.quote(full,ledger::spent,rates);
        check(fullQuote.lots().size()<=27 && fullQuote.lots().stream().allMatch(x->x.amount()>0 && x.amount()<=64),
                "maximum valid input fits the payout chest");
        full.set(13,new Stack(Material.EMERALD,1));
        try {issuer.quote(full,ledger::spent,rates);throw new AssertionError("accepted a mixed tray");}
        catch(IllegalArgumentException expected) {}
        check(new RecyclingGear(root).identify(gear.getFirst()).equals(issuer.identify(gear.getFirst())),"key survives restart");
        System.out.println("PASS every price tier, bonus cap, packed payout and whole-deposit validation");
    }

    private void gradedGear() throws Exception {
        check(Files.readString(ratesFile).contains("2 x 1 + 5 x 2 = 12 nuggets")
                && Files.notExists(Path.of("recycling-bonuses.yml")), "expected one annotated settings file");
        var expected = Map.of(Material.LEATHER_HELMET,3, Material.IRON_SWORD,4, Material.DIAMOND_SWORD,6, Material.NETHERITE_AXE,8);
        for (var entry : expected.entrySet()) {
            var quote = issuer.quote(List.of(issue(entry.getKey(), Tier.COMMON, 0)), ledger::spent, rates);
            check(RecyclingRates.totals(quote.lots()).equals(Map.of(Material.GOLD_NUGGET, entry.getValue())), "material supplement " + entry.getKey());
        }
        var id = UUID.randomUUID();
        var one = new RecyclingGear.Issue(id, Material.IRON_SWORD, Tier.COMMON, 4, 1);
        var two = new RecyclingGear.Issue(id, Material.IRON_SWORD, Tier.COMMON, 4, 2);
        check(RecyclingRates.totals(rates.payout(List.of(one))).get(Material.GOLD_NUGGET) == 13
                && RecyclingRates.totals(rates.payout(List.of(two))).get(Material.GOLD_NUGGET) == 14, "same level sum ignored distinct count");
        if (Files.exists(Path.of("rc12-gear.bin"))) {
            var old = Stack.decode(Files.readAllBytes(Path.of("rc12-gear.bin")));
            old.levels = 12;
            var original = issuer.identify(old);
            check(original.enchantLevels() == 5 && original.enchantments() == 1, "old stamp used edited enchantments");
            var sale = ledger.active("old-hall");
            check(sale.taken(0) && sale.firstSlot() == 0 && ledger.spent(original.id())
                    && RecyclingRates.totals(sale.quote().lots()).equals(Map.of(Material.GOLD_NUGGET,10, Material.DIAMOND,1,
                    Material.NETHERITE_SCRAP,1)), "recomputed an RC12 sale");
            check(RecyclingRates.totals(issuer.quote(List.of(old), ignored -> false, rates).lots()).get(Material.GOLD_NUGGET) == 17,
                    "old stamp lost its verified level total or material supplement");
            System.out.println("PASS actual RC12 signed gear and a partially claimed RC12 receipt on the current build");
        }
        System.out.println("PASS stock leather, iron, diamond and netherite, independent level and enchantment count payments");
    }

    private String bonusTables(String mode) {
        return """
                tiers:
                  common: {GOLD_NUGGET: 2}
                  uncommon: {GOLD_NUGGET: 6}
                  rare: {EMERALD: 1}
                  epic: {DIAMOND: 1}
                gear:
                  materials: {iron: {GOLD_NUGGET: 2}}
                  epic-netherite: {NETHERITE_SCRAP: 1}
                enchantments:
                  distinct: {payout: {GOLD_NUGGET: 1}, cap: 12}
                  total-levels: {payout: {GOLD_NUGGET: 2}, cap: 12}
                bonus-loot:
                  enabled: true
                  roll-mode: MODE
                  tables:
                    advanced:
                      min-reputation: 100
                      drops:
                        COPPER_INGOT: {chance: 100, min: 2, max: 4}
                        IRON_SWORD: {chance: 100, min: 25, max: 25}
                        ENDER_PEARL: {chance: 12.5, min: 1, max: 1}
                        DIAMOND: {chance: 0, min: 1, max: 1}
                    entry:
                      min-reputation: 50
                      drops:
                        EMERALD: {chance: 100, min: 1, max: 1}
                """.replace("MODE", mode);
    }

    private void rollModes() throws Exception {
        var ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        for (String mode : List.of("PER_PIECE", "PER_EXCHANGE")) {
            String cfg = bonusTables(mode);
            Files.writeString(ratesFile, cfg);
            var loot = RecyclingRates.load(plugin).loot;
            check(Files.readString(ratesFile).equals(cfg), "overwrote custom loot");
            int rolls = mode.equals("PER_PIECE") ? ids.size() : 1;
            check(loot.roll(ids, () -> 49, issuer).isEmpty(), "awarded below lowest threshold");
            check(loot.roll(ids, () -> 50, issuer).equals(Map.of(Material.EMERALD, rolls))
                    && loot.roll(ids, () -> 99, issuer).equals(Map.of(Material.EMERALD, rolls)), "roll count or threshold boundary");
            var awards = loot.roll(ids, () -> 100, issuer);
            check(awards.get(Material.IRON_SWORD) == 25 * rolls && awards.get(Material.COPPER_INGOT) >= 2 * rolls
                    && awards.get(Material.COPPER_INGOT) <= 4 * rolls && !awards.containsKey(Material.EMERALD)
                    && !awards.containsKey(Material.DIAMOND), "wrong table, quantity range, or failed 0/100 boundaries");
            check(loot.roll(ids.reversed(), () -> 40000, new RecyclingGear(root)).equals(awards), "retry or tray ordering rerolled");
            if (rolls > 1) {
                var split = new EnumMap<Material,Integer>(Material.class);
                for (UUID id : ids) loot.roll(List.of(id), () -> 100, issuer).forEach((m,n) -> split.merge(m,n,Integer::sum));
                check(split.equals(awards), "splitting a per-piece exchange changed the award");
            }
        }
        var settings = new YamlConfiguration();
        settings.loadFromString(bonusTables("PER_EXCHANGE"));
        var fixedFolder = Files.createDirectory(Path.of("roll-fixture"));
        Files.write(fixedFolder.resolve("issuer.key"), new byte[32]);
        var fixedIssuer = new RecyclingGear(fixedFolder);
        var outcomes = new HashSet<Integer>();
        var quantities = new HashSet<Integer>();
        var loot = new RecyclingBonusLoot(settings);
        for (int n = 0; n < 200; n++) {
            var awards = loot.roll(List.of(new UUID(0,n)), () -> 100, fixedIssuer);
            outcomes.add(awards.getOrDefault(Material.ENDER_PEARL, 0));
            quantities.add(awards.get(Material.COPPER_INGOT));
        }
        check(outcomes.equals(Set.of(0,1)) && quantities.equals(Set.of(2,3,4)), "fractional chance or inclusive range failed");
        settings.set("bonus-loot.enabled",false);
        check(new RecyclingBonusLoot(settings).roll(ids, () -> {throw new AssertionError("disabled loot read reputation");}, issuer).isEmpty(),
                "disabled loot rolled");
        System.out.println("PASS both admin roll modes, independent percentages, inclusive ranges, stable retries and highest eligible reputation bracket");
    }

    private void bonusValidation() throws Exception {
        String config = bonusTables("PER_PIECE");
        String entry = "bonus-loot.tables.entry.drops.EMERALD";
        record Edit(String field, Object value) {}
        var invalid = List.of(new Edit("bonus-loot.enabled", "yes please"), new Edit("bonus-loot.roll-mode", "PER_PLAYER"),
                new Edit("bonus-loot.tables.entry.min-reputation", -1), new Edit("bonus-loot.tables.entry.min-reputation", 100),
                new Edit(entry + ".chance", -0.1), new Edit(entry + ".chance", 100.1), new Edit(entry + ".chance", Double.NaN),
                new Edit(entry + ".chance", Double.POSITIVE_INFINITY), new Edit(entry + ".chance", "10%"),
                new Edit(entry + ".min", 0), new Edit(entry + ".min", 1.5), new Edit(entry + ".max", 0),
                new Edit(entry + ".max", 1729), new Edit("bonus-loot.tables.entry.drops.AIR", Map.of()),
                new Edit("bonus-loot.tables.entry.drops.WATER", Map.of()), new Edit("bonus-loot.tables.entry.drops.MISSING_ITEM", Map.of()),
                new Edit("gear.materials.iron_sword", Map.of("EMERALD", 1)), new Edit("gear.materials.missing", Map.of()),
                new Edit("enchantments.distinct.cap", 13), new Edit("enchantments.distinct.payout.GOLD_NUGGET", -1));
        for (var edit : invalid) {
            var yaml = new YamlConfiguration();
            yaml.loadFromString(config);
            yaml.set(edit.field(), edit.value());
            yaml.save(ratesFile.toFile());
            try {
                RecyclingRates.load(plugin);
                throw new AssertionError("accepted invalid bonus setting " + edit);
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains("recycling-rates.yml " + edit.field()), "wrong error location: " + expected);
            }
        }
        Files.writeString(ratesFile, "gear: [\n");
        try {
            RecyclingRates.load(plugin);
            throw new AssertionError("accepted malformed bonus YAML");
        } catch (org.bukkit.configuration.InvalidConfigurationException expected) {
            check(expected.getMessage().contains("recycling-rates.yml"), "missing bonus filename");
        }
        var yaml = new YamlConfiguration();
        yaml.loadFromString(config);
        yaml.set("bonus-loot.tables", Map.of());
        yaml.save(ratesFile.toFile());
        check(RecyclingRates.load(plugin).loot.roll(List.of(UUID.randomUUID()), () -> 100, issuer).isEmpty(), "empty tables still paid");
        System.out.println("PASS bonus configuration errors identify file and field, including odds, quantities, reputation thresholds and materials");
    }

    private void surpriseExchange() throws Exception {
        Files.writeString(ratesFile, bonusTables("PER_PIECE").replace("25, max: 25", "27, max: 27"));
        load(); recycler.stations.ensure(hall);
        var hunter = new User(); var guest = new User();
        reputation.put(hunter.id, 50L);
        var first = issue(Material.IRON_SWORD, Tier.COMMON, 0);
        var second = issue(Material.IRON_SWORD, Tier.COMMON, 0);
        hunter.slots[0] = first; hunter.slots[1] = second;
        int reads = reputationReads;
        hunter.open(); hunter.click(27); hunter.click(28); hunter.press();
        String prompt = hunter.messages.getLast();
        check(prompt.contains("8 × gold nugget") && !prompt.contains("copper") && !prompt.contains("iron sword") && !prompt.contains("emerald")
                && reputationReads == reads && hunter.bonusNotes.isEmpty(), "preview disclosed or rolled bonus loot");
        reputation.put(hunter.id, 100L);
        var ids = List.of(issuer.identify(first).id(), issuer.identify(second).id());
        var expected = rates.loot.roll(ids, () -> 100, issuer);
        Path backup = root.resolve("temporarily-offline");
        Files.move(receipts, backup); Files.createFile(receipts);
        try { hunter.press(); }
        finally { Files.delete(receipts); Files.move(backup, receipts); }
        check(hunter.messages.stream().noneMatch(m -> m.contains("Guild recycling bonus!")) && ledger.active(hall.blockRecordIdentity()) == null
                && !ledger.spent(ids.getFirst()), "failed sale revealed or consumed the loot");
        hunter.press(); finishFeedback();
        var sale = ledger.active(hall.blockRecordIdentity());
        var combined = new EnumMap<Material,Integer>(Material.class);
        combined.putAll(expected); combined.merge(Material.GOLD_NUGGET, 8, Integer::sum);
        check(RecyclingRates.totals(sale.quote().lots()).equals(combined) && sale.quote().lots().size() > 27,
                "committed payout lost the guaranteed payment or confirmed bonus");
        check(hunter.bonusNotes.equals(List.of(1.5f,2f)) && guest.bonusNotes.isEmpty()
                && hunter.messages.stream().filter(m -> m.contains("Guild recycling bonus!") && m.contains("54 × iron sword")).count() == 1,
                "wrong bonus notification");
        hunter.press(); guest.open();
        check(guest.top == guest.empty && hunter.bonusNotes.size() == 2, "bonus was replayed or private payout exposed");
        hunter.open();
        for (int slot = 0; slot < 27; slot++) hunter.click(slot);
        check(ledger.active(sale.hall()).firstSlot() == 27, "did not advance to the next 27 stacks");
        var receipt = receipts.resolve(sale.id() + ".yml");
        var yaml = YamlConfiguration.loadConfiguration(receipt.toFile());
        yaml.set("private-until", System.currentTimeMillis() - 1);
        GuildData.saveYaml(yaml, receipt);
        Files.writeString(ratesFile, bonusTables("PER_EXCHANGE").replace("enabled: true", "enabled: false"));
        load(); recycler.stations.ensure(hall);
        var resumed = ledger.active(sale.hall());
        check(resumed.firstSlot() == 27 && resumed.taken(0) && resumed.owner().equals(hunter.id) && resumed.quote().equals(sale.quote()),
                "new settings or restart altered the outstanding page");
        guest.open(); check(guest.messages.getLast().contains("2 of"), "public payout page unavailable");
        while (resumed != null) {
            int firstSlot = resumed.firstSlot();
            for (int slot = 0; slot < resumed.pageSize(); slot++) guest.click(slot);
            resumed = ledger.active(sale.hall());
            if (resumed != null) {
                check(resumed.firstSlot() > firstSlot, "public claims did not advance the page");
                guest.open();
            }
        }
        finishFeedback();
        check(ledger.active(sale.hall()) == null && ledger.spent(ids.get(1)), "last page did not retire the sale");
        combined.forEach((material,n) -> check(hunter.count(material) + guest.count(material) == n, "partial/public payouts lost or duplicated " + material));
        check(hunter.bonusNotes.size() == 2 && guest.bonusNotes.isEmpty(), "collection replayed a bonus jingle");
        System.out.println("PASS sealed button quote, reputation at confirmation, failed-save retry, winner-only jingle, overflow pages, restart and public pickup");
    }

    private void singleExchangeAndMiss() throws Exception {
        var yaml = new YamlConfiguration();
        yaml.loadFromString(bonusTables("PER_EXCHANGE"));
        yaml.set("bonus-loot.tables.starter.min-reputation", 0);
        yaml.set("bonus-loot.tables.starter.drops.EMERALD", Map.of("chance", 0, "min", 1, "max", 1));
        yaml.save(ratesFile.toFile());
        load();
        recycler.stations.ensure(hall);
        for (long rep : List.of(50L, 0L)) {
            var hunter = new User();
            reputation.put(hunter.id, rep);
            hunter.slots[0] = issue(Material.IRON_SWORD, Tier.COMMON, 0);
            hunter.slots[1] = issue(Material.IRON_SWORD, Tier.COMMON, 0);
            hunter.open(); hunter.click(27); hunter.click(28); hunter.press();
            check(!hunter.messages.getLast().contains("emerald"), "per-exchange preview disclosed the bonus");
            hunter.press(); finishFeedback();
            var sale = ledger.active(hall.blockRecordIdentity());
            var expected = rep > 0 ? Map.of(Material.GOLD_NUGGET, 8, Material.EMERALD, 1) : Map.of(Material.GOLD_NUGGET, 8);
            check(RecyclingRates.totals(sale.quote().lots()).equals(expected), "whole-tray result diverged from the configured odds");
            check(hunter.bonusNotes.size() == (rep > 0 ? 2 : 0) && hunter.messages.stream().filter(m -> m.contains("Guild recycling bonus!"))
                    .count() == (rep > 0 ? 1 : 0), "wrong feedback on a batch hit or miss");
            hunter.open();
            for (int i = 0; i < sale.pageSize(); i++) hunter.click(i);
        }
        System.out.println("PASS physical per-exchange sale pays a single bonus for two pieces, and a missed roll pays only the quote");
    }

    private void disableSupplements() throws Exception {
        var yaml = YamlConfiguration.loadConfiguration(ratesFile.toFile());
        yaml.set("gear.materials",Map.of()); yaml.set("enchantments.distinct.payout",Map.of());
        yaml.set("bonus-loot.enabled", false);
        yaml.save(ratesFile.toFile());
        load(); recycler.stations.ensure(hall);
    }

    private void configurableRates() throws Exception {
        String stock = Files.readString(ratesFile);
        User hunter = new User(), bulk = new User();
        hunter.slots[0] = issue(Material.NETHERITE_AXE, Tier.EPIC, 7);
        hunter.open(); hunter.click(27); hunter.press();
        check(hunter.messages.getLast().contains("14 × gold nugget"), "expected a pending stock quote");
        var first = issue(Material.IRON_SWORD, Tier.COMMON, 1);
        var second = issue(Material.IRON_SWORD, Tier.COMMON, 0);
        bulk.slots[0] = first; bulk.slots[1] = second;
        bulk.open(); bulk.click(27); bulk.click(28); bulk.close();

        String custom = """
                tiers:
                  common: {IRON_SWORD: 26}
                  uncommon: {EMERALD: 7}
                  rare: {ENDER_PEARL: 4}
                  epic: {ENDER_PEARL: 17, IRON_INGOT: 2}
                gear:
                  materials: {}
                  epic-netherite: {IRON_SWORD: 2}
                enchantments:
                  distinct: {payout: {}, cap: 12}
                  total-levels: {payout: {IRON_INGOT: 3}, cap: 2}
                bonus-loot: {enabled: false, roll-mode: PER_PIECE, tables: {}}
                """;
        Files.writeString(ratesFile, custom);
        load(); recycler.stations.ensure(hall);
        check(Files.readString(ratesFile).equals(custom), "startup rewrote the operator's rates");
        for (Tier tier : List.of(Tier.UNCOMMON, Tier.RARE, Tier.EPIC)) {
            var quote = issuer.quote(List.of(issue(Material.DIAMOND_SWORD, tier, 0)), ledger::spent, rates);
            String expected = switch (tier) {
                case UNCOMMON -> "7 × emerald";
                case RARE -> "4 × ender pearl";
                default -> "17 × ender pearl";
            };
            check(quote.description().contains(expected) && !quote.description().contains("iron sword"), "wrong base or bonus for " + tier);
        }
        bulk.press();
        check(bulk.messages.getLast().contains("52 × iron sword") && ledger.active(hall.blockRecordIdentity()) == null,
                "a large pre-existing deposit did not get its full quote");
        bulk.open(); bulk.click(1);
        check(second.equals(bulk.slots[0]) && first.equals(bulk.top.getItem(0)), "oversized deposit could not be divided");
        bulk.click(27);
        check(bulk.slots[0] == null && second.equals(bulk.top.getItem(1)), "large deposit lost an item");
        bulk.click(1);
        bulk.press();
        check(bulk.messages.getLast().contains("26 × iron sword") && bulk.messages.getLast().contains("3 × iron ingot"),
                "a payout using exactly 27 slots was refused");
        recycler.returnGear(bulk.player);
        check(bulk.count(Material.IRON_SWORD) == 2, "oversized deposit was not fully recoverable");

        hunter.press();
        String offer = hunter.messages.getLast();
        check(ledger.active(hall.blockRecordIdentity()) == null && offer.contains("15 seconds")
                && offer.contains("17 × ender pearl") && offer.contains("8 × iron ingot") && offer.contains("2 × iron sword"),
                "pending quote did not require fresh consent at the new prices");
        hunter.press();
        var sale = ledger.active(hall.blockRecordIdentity());
        var lots = sale.quote().lots();
        check(lots.size() == 5
                && lots.stream().filter(lot -> lot.material() == Material.ENDER_PEARL).map(RecyclingGear.Lot::amount).toList().equals(List.of(16,1))
                && lots.stream().filter(lot -> lot.material() == Material.IRON_SWORD && lot.amount() == 1).count() == 2,
                "payout used illegal stack sizes");
        hunter.open(); hunter.click(0); hunter.close();
        Files.writeString(ratesFile, stock);
        load(); recycler.stations.ensure(hall);
        var resumed = ledger.active(sale.hall());
        check(resumed.quote().equals(sale.quote()) && resumed.taken(0) && resumed.owner().equals(hunter.id)
                && resumed.privateUntil() == sale.privateUntil(), "rate edit changed a confirmed or partly claimed payout");
        hunter.open();
        for (int slot = 0; slot < lots.size(); slot++) hunter.click(slot);
        finishFeedback();
        check(hunter.count(Material.ENDER_PEARL) == 17 && hunter.count(Material.IRON_INGOT) == 8
                && hunter.count(Material.IRON_SWORD) == 2 && ledger.active(sale.hall()) == null,
                "wrong totals after restart or repeated claim");
        ItemStack payoutSword = Arrays.stream(hunter.slots).filter(item -> item != null && item.getType() == Material.IRON_SWORD).findFirst().orElseThrow();
        check(catalogue.forDeposit(payoutSword) == null, "a plain payout became recyclable gear");
        System.out.println("PASS custom rates for all rarities, merged bonuses, fresh quotes after restart, multi-page quotes and prior payouts after a rate edit");
    }

    private void rateValidation() throws Exception {
        String stock = Files.readString(ratesFile);
        var invalid = Map.<String, Object>ofEntries(
                Map.entry("tiers.common.NOT_A_MATERIAL", 1), Map.entry("tiers.common.AIR", 1), Map.entry("tiers.common.WATER", 1),
                Map.entry("tiers.uncommon.GOLD_NUGGET", 0), Map.entry("tiers.rare.EMERALD", -1),
                Map.entry("tiers.epic.DIAMOND", 1.5), Map.entry("tiers.common.GOLD_NUGGET", "2"),
                Map.entry("tiers.epic.IRON_SWORD", 27), Map.entry("tiers.rare.ENDER_PEARL", 433),
                Map.entry("tiers.uncommon", Map.of()), Map.entry("enchantments.total-levels.cap", 13),
                Map.entry("enchantments.total-levels.payout", List.of("EMERALD")), Map.entry("tiers.epic.diamond", 2));
        for (var edit : invalid.entrySet()) {
            var yaml = new YamlConfiguration();
            yaml.loadFromString(stock);
            yaml.set(edit.getKey(), edit.getValue());
            yaml.save(ratesFile.toFile());
            try {
                RecyclingRates.load(plugin);
                throw new AssertionError("accepted invalid rate " + edit);
            } catch (IllegalArgumentException expected) {
                String path = edit.getKey().equals("tiers.epic.IRON_SWORD") ? "tiers.epic" : edit.getKey();
                check(expected.getMessage().contains("recycling-rates.yml") && expected.getMessage().toLowerCase(Locale.ROOT)
                        .contains(path.toLowerCase(Locale.ROOT)), "missing rate location for " + edit);
            }
        }
        Files.writeString(ratesFile, "tiers: [\n");
        try {
            RecyclingRates.load(plugin);
            throw new AssertionError("accepted malformed rate YAML");
        } catch (org.bukkit.configuration.InvalidConfigurationException expected) {
            check(expected.getMessage().contains("recycling-rates.yml"), "missing filename on malformed YAML");
        }
        var yaml = new YamlConfiguration();
        yaml.loadFromString(stock);
        yaml.set("enchantments.total-levels.payout", Map.of());
        yaml.set("gear.epic-netherite", Map.of());
        yaml.save(ratesFile.toFile());
        var rolled = List.<ItemStack>of(issue(Material.NETHERITE_AXE, Tier.EPIC, 12));
        check(issuer.quote(rolled, ledger::spent, RecyclingRates.load(plugin)).description().equals("1 × diamond"),
                "empty bonus sections still paid extras");
        yaml.loadFromString(stock);
        yaml.set("enchantments.total-levels.cap", 0);
        yaml.save(ratesFile.toFile());
        var capped = issuer.quote(rolled, ledger::spent, RecyclingRates.load(plugin));
        check(capped.lots().size() == 2 && !capped.description().contains("gold nugget"), "zero cap still paid enchantments");
        Files.writeString(ratesFile, stock);
        System.out.println("PASS disabled bonuses, zero cap, malformed YAML, invalid item types, quantities and impossible single-item payouts");
    }

    private void malformedSales() throws Exception {
        var dir = Files.createDirectory(Path.of("malformed-ledger"));
        var test = new RecyclingLedger(dir);
        var quote=issuer.quote(List.of(issue(Material.IRON_SWORD,Tier.COMMON,0)),test::spent,rates);
        var sale=test.sell("isolated", UUID.randomUUID(), "Hunter", quote, System.currentTimeMillis());
        var path=dir.resolve(sale.id()+".yml");
        String original=Files.readString(path);
        for (var row : List.of(Map.entry("collected",4294967296L),Map.entry("collected",0.5),Map.entry("private-until",1.5))) {
            var yaml=new YamlConfiguration();
            yaml.loadFromString(original);
            yaml.set(row.getKey(),row.getValue());
            String changed=yaml.saveToString();
            Files.writeString(path,changed);
            try {
                new RecyclingLedger(dir);
                throw new AssertionError("coerced saved sale " + row);
            } catch (java.io.IOException expected) {
                check(Files.readString(path).equals(changed), "rewrote a malformed sale");
            }
        }
        Files.writeString(path,original);
        check(new RecyclingLedger(dir).active("isolated")!=null, "valid sale blocked after repair");
        System.out.println("PASS corrupt collection masks and fractional timestamps never reopen a sold stack");
    }

    private void offlineClaim() throws Exception {
        User hunter = new User();
        var signed = issue(Material.IRON_SWORD,Tier.COMMON,0);
        var quote = issuer.quote(List.of(signed),ledger::spent,rates);
        var sale = ledger.sell(hall.blockRecordIdentity(), hunter.id, hunter.player.getName(), quote, System.currentTimeMillis());
        var entry = deliveries.stage(hunter.player, RecyclingLedger.kind(0), sale.id(),hunter.id, List.of(quote.lots().getFirst().item()),0);
        // Process exits after the clicked stack was reserved and before player inventory was written.
        load();
        ledger.releaseOfflineReservations(deliveries,hunter.id::equals);
        check(ledger.active(sale.hall())==null && !entry.seen(hunter.player),"offline accepted claim frees the station");
        deliveries.reconcile(hunter.player,data,false); deliveries.reconcile(hunter.player,data,false);
        check(hunter.count(Material.GOLD_NUGGET)==2 && entry.seen(hunter.player),"claimed stack follows its hunter exactly once after reconnect");
        check(new RecyclingLedger(receipts).spent(issuer.identify(signed).id()),"completed sale still rejects spent serials");
        System.out.println("PASS interrupted offline claimant keeps the reserved stack and frees the hall");
    }

    private void upgradeFloorStation() throws Exception {
        var floor=RecyclingStations.Spot.floor(hall,2);
        var wall=RecyclingStations.Spot.at(hall,1);
        for (int i=0;i<3;i++) RecyclingStations.Spot.at(hall,i).chest(world.world).setType(Material.BOOKSHELF,false);
        var anchor=UUID.nameUUIDFromBytes(hall.blockRecordIdentity().getBytes(StandardCharsets.UTF_8)).toString();
        var yaml=new YamlConfiguration();
        yaml.set(anchor,2); // Literal RC5 stations.yml format and placement.
        GuildData.saveYaml(yaml,root.resolve("stations.yml"));
        var chest=floor.chest(world.world);
        var sw=(org.bukkit.block.data.type.Switch)RecyclingStations.BUTTON.createBlockData();
        sw.setAttachedFace(org.bukkit.block.data.FaceAttachable.AttachedFace.FLOOR);
        sw.setFacing(floor.facing()); floor.button(world.world).setBlockData(sw,false);
        var shape=(org.bukkit.block.data.type.Chest)RecyclingStations.INPUT.createBlockData();
        shape.setFacing(floor.facing()); chest.setBlockData(shape,false);
        var tile=(Chest)chest.getState();
        tile.getPersistentDataContainer().set(MarkAndMantle.guildKey("recycling-station"),PersistentDataType.STRING,hall.blockRecordIdentity());
        tile.update(false,false);
        load(); recycler.stations.ensure(hall); spot=floor;
        var depositor=new User(); depositor.slots[0]=issue(Material.IRON_SWORD,Tier.COMMON,1);
        depositor.open();depositor.click(27);depositor.press();
        var owner=new User();owner.slots[0]=issue(Material.NETHERITE_AXE,Tier.EPIC,5);
        owner.open();owner.click(27);owner.press();owner.press();
        var sale=ledger.active(hall.blockRecordIdentity());
        owner.open();owner.click(0);
        int claimed=owner.count(sale.quote().lots().getFirst().material());
        var file=receipts.resolve(sale.id()+".yml");
        var record=YamlConfiguration.loadConfiguration(file.toFile());
        record.set("owner-name",null); // RC5 receipts recorded the claimant UUID only.
        GuildData.saveYaml(record,file);
        load();
        wall.chest(world.world).setType(Material.AIR,false);
        world.cell(floor.chest()).stored=true;
        recycler.stations.ensure(hall);
        check(wall.chest(world.world).getType().isAir(),"moved a chest holding physical items");
        world.cell(floor.chest()).stored=false;
        world.interruptRemoval=floor.button();
        recycler.stations.ensure(hall);
        check(wall.owns(wall.chest(world.world)) && floor.owns(chest) && !recycler.stations.serving(wall),
                "interrupted move lost original station or exposed two desks");
        world.afterSave=()->{ throw new IllegalStateException("injected stop after saving both sets of blocks"); };
        load(); recycler.stations.ensure(hall);
        check(chest.getType().isAir() && wall.owns(wall.chest(world.world)),"interrupted world save lost the wall station");
        world.afterSave=()->{};
        load();recycler.stations.ensure(hall);spot=wall;
        check(recycler.stations.serving(wall) && !recycler.stations.serving(floor) && chest.getType().isAir()
                && floor.button(world.world).getType().isAir(),"RC5 floor station still serves after relocation");
        sign("Claim Payout",owner.player.getName(),NamedTextColor.GOLD);
        check(RecyclingStations.Spot.at(hall,0).chest(world.world).getType()==Material.BOOKSHELF,"overwrote an edited wall");
        load();recycler.stations.ensure(hall);
        owner.open();check(owner.top.getItem(0)==null && owner.count(sale.quote().lots().getFirst().material())==claimed,
                "replayed a partly collected RC5 payout");
        for(int i=1;i<sale.quote().lots().size();i++) owner.click(i);
        finishFeedback();
        sign("Ready","",NamedTextColor.GREEN);
        depositor.open();check(issuer.identify(depositor.top.getItem(0))!=null,"relocation lost a personal deposit");
        depositor.press();check(ledger.active(sale.hall())==null,"floor button confirmed a quote on the wall");
        check(recycler.stations.protectedBlock(world.block(offset(wall.sign(),wall.facing().getOppositeFace())))
                && recycler.stations.protectedBlock(world.block(offset(wall.button(),wall.facing().getOppositeFace()))),"wall supports unprotected");
        System.out.println("PASS RC5 integer anchor and unnamed private receipt, blocked walls, saved deposit, nonempty physical chest, interrupted relocation, partial payout, owner sign and reset");
    }

    private void workflow() throws Exception {
        User owner = new User(), other = new User();
        var epic = issue(Material.NETHERITE_AXE,Tier.EPIC,5);
        var common = issue(Material.IRON_SWORD,Tier.COMMON,0);
        var contract = new GuildData.Contract("test","test",org.bukkit.entity.EntityType.HUSK,List.of(),
                new CombatLoadout(null,null,null,null,Map.of()),"frontier:test",List.of(),1,1);
        var rolled = catalogue.roll(GuildData.Rank.D,contract,new Random(42)).getFirst();
        check(issuer.identify(rolled).tier()==Tier.COMMON,"normal catalogue roll carries its original tier");
        for (boolean duplicates : List.of(true, false)) {
            var repeated = new GuildData.Contract("test","test",contract.mob(),List.of(),contract.combat(),
                    "frontier:test",List.of(),1,1,new BountyLoot.Rolls(3,1,100,duplicates),2,false);
            var results = catalogue.roll(GuildData.Rank.D,repeated,new Random(42));
            check(results.size()==(duplicates?4:1) && results.stream().allMatch(i -> i.getType()==Material.IRON_SWORD)
                    && results.stream().map(issuer::identify).distinct().count()==results.size(),
                    "single-entry catalogue must respect duplicates, exhaustion and separate serials");
        }
        var old = new Stack(Material.IRON_SWORD,1);
        var id = UUID.randomUUID();
        var saved = issuer.identify(deliveries.issuedGear(id,owner.id,List.of(old)).getFirst());
        check(saved.tier()==Tier.COMMON && saved.equals(issuer.identify(deliveries.issuedGear(id,owner.id,List.of(old)).getFirst()))
                && issuer.identify(old)==null,"legacy equipment in guild custody gets a stable serial; ordinary gear stays unsigned");
        var milestone = deliveries.stage(other.player,"milestone-champion",null,other.id,
                List.of(new Stack(Material.DIAMOND_SWORD,1),new Stack(Material.EMERALD,2)),0);
        check(deliveries.apply(other.player,milestone) && issuer.identify(other.slots[0]).tier()==Tier.RARE
                && issuer.identify(other.slots[1])==null,"milestone sword signed without marking ordinary currency");
        var altered = epic.clone();altered.type=Material.DIAMOND_SWORD;
        check(issuer.identify(altered)==null,"material substitution rejected");
        var forged = epic.clone();forged.tags.set(Stack.stamp,PersistentDataType.STRING,
                forged.tags.get(Stack.stamp,PersistentDataType.STRING).replace("/EPIC/","/RARE/"));
        check(issuer.identify(forged)==null,"edited issue record rejected");
        var foreign = new RecyclingGear(Path.of("foreign"));check(foreign.identify(epic)==null,"different issuing server rejected");
        epic.levels=12; check(issuer.identify(epic).enchantLevels()==5,"later enchantments do not raise exchange value");
        owner.slots[0]=epic;owner.slots[1]=common;owner.slots[2]=old;owner.slots[3]=epic.clone();
        sign("Ready","",NamedTextColor.GREEN);
        owner.open();owner.click(29);check(owner.top.isEmpty() && owner.slots[2]==old,"foreign item retained");
        owner.failSave=true;owner.click(27);owner.failSave=false;
        check(owner.slots[0].equals(epic) && owner.top.isEmpty(),"failed deposit save rolled back");
        owner.click(27);owner.click(28);owner.click(30);
        check(owner.top.getItem(0).equals(epic) && owner.top.getItem(1).equals(common)
                && owner.top.getItem(2)==null && owner.slots[3]!=null,"duplicate deposit blocked");
        other.open();check(other.top.isEmpty(),"deposits are private");
        other.press();check(ledger.active(hall.blockRecordIdentity())==null,"visitor cannot confirm another player's items");
        owner.press();check(owner.messages.getLast().contains("15 seconds") && owner.messages.getLast().contains("12 × gold nugget"),"exact quote");
        owner.open();owner.click(1);owner.press();
        check(ledger.active(hall.blockRecordIdentity())==null,"changing deposits cancels the old confirmation");
        var quote = issuer.quote(List.of(epic),ledger::spent,rates);
        var timer = new GearRecycler.Confirmation("hall",spot.button(),quote,20);
        check(timer.matches("hall",spot.button(),quote,20+TimeUnit.SECONDS.toNanos(15)-1)
                && !timer.matches("hall",spot.button(),quote,20+TimeUnit.SECONDS.toNanos(15)),"strict physical confirmation deadline");
        // Start with an expired confirmation so the actual next button event must obtain a new quote.
        var f = GearRecycler.class.getDeclaredField("confirmations");f.setAccessible(true);
        @SuppressWarnings("unchecked") var pending = (Map<UUID,GearRecycler.Confirmation>)f.get(recycler);
        pending.put(owner.id,new GearRecycler.Confirmation(hall.blockRecordIdentity(),spot.button(),quote,System.nanoTime()-TimeUnit.SECONDS.toNanos(16)));
        owner.press();check(ledger.active(hall.blockRecordIdentity())==null,"expired button does not exchange gear");
        owner.open();check(owner.top.getItem(0).equals(epic),"expired quote preserves the deposit");
        var depositSnapshot=owner.tags.get(MarkAndMantle.guildKey("recycling-deposits"),PersistentDataType.BYTE_ARRAY);
        var field = MarkAndMantle.class.getDeclaredField("activeHallWrites");
        field.setAccessible(true);
        @SuppressWarnings("unchecked") var writes = (Set<String>)field.get(plugin);
        writes.add(hall.id());
        owner.press();
        check(ledger.active(hall.blockRecordIdentity())==null
                && Arrays.equals(depositSnapshot,owner.tags.get(MarkAndMantle.guildKey("recycling-deposits"),PersistentDataType.BYTE_ARRAY)),
                "sale committed while hall removal was queued");
        writes.remove(hall.id());
        owner.press();var sale=ledger.active(hall.blockRecordIdentity());
        finishFeedback();
        check(sale!=null && spot.chest(world.world).getType()==RecyclingStations.OUTPUT,"confirmed payout turns chest waxed");
        sign("Claim Payout",owner.player.getName(),NamedTextColor.GOLD);
        var intent = root.resolve(hall.id()+".pending");
        new HallJournal(hall,HallJournal.Action.REMOVE).write(intent);
        plugin.restoreHallIntent(intent);
        check(Files.notExists(intent) && plugin.servingHall(hall) && recycler.hasPayout(hall),
                "cold recovery must unlock the existing sale without destroying the hall");
        System.out.println("PASS queued hall removal rejects new sales and legacy pending removal yields to an unpaid sale");
        check(sale.privateUntil()-System.currentTimeMillis()>599_000 && !sale.availableTo(other.id,sale.privateUntil()-1)
                && sale.availableTo(other.id,sale.privateUntil()),"private boundary");
        other.top=other.empty;other.open();check(other.top==other.empty && other.messages.getLast().contains("reserved"),"private payout ACL");
        try {recycler.stations.remove(world.world,hall,b->{});throw new AssertionError("removed unpaid hall");}
        catch(java.io.IOException expected) {}
        owner.open();
        int first=0;var lot=sale.quote().lots().get(first);
        var current=owner.slots.clone();Arrays.fill(owner.slots,new Stack(Material.DIRT,64));owner.click(first);
        check(!ledger.active(sale.hall()).taken(first) && deliveries.get(RecyclingLedger.kind(first),sale.id(),owner.id)==null,"no capacity leaves lot unreserved");
        owner.slots=current;owner.click(first);int delivered=owner.count(lot.material());owner.click(first);
        check(delivered==lot.amount() && owner.count(lot.material())==delivered,"partial collection exactly once");
        var snapshot=YamlConfiguration.loadConfiguration(receipts.resolve(sale.id()+".yml").toFile());
        long deadline=System.currentTimeMillis()+1500;
        snapshot.set("private-until",deadline); GuildData.saveYaml(snapshot,receipts.resolve(sale.id()+".yml"));
        owner.tags.set(MarkAndMantle.guildKey("recycling-deposits"),PersistentDataType.BYTE_ARRAY,depositSnapshot);
        load();recycler.stations.ensure(hall);
        sign("Claim Payout",owner.player.getName(),NamedTextColor.GOLD);
        Thread.sleep(Math.max(0,deadline-System.currentTimeMillis())+1);
        world.repeating.getLast().run();
        other.open();
        sign("Claim Payout","Free to Public",NamedTextColor.GOLD);
        var restored=ledger.active(sale.hall());
        check(restored.taken(first) && other.top.getItem(first)==null && other.top!=other.empty,"restart preserves partial payout, expiry and claim ownership");
        int next=1;
        var nextLot=sale.quote().lots().get(next);
        deliveries.stage(other.player,RecyclingLedger.kind(next),sale.id(),owner.id,List.of(nextLot.item()),0);
        owner.open();owner.click(next);
        check(!ledger.active(sale.hall()).taken(next),"two claimants cannot share a reserved lot");
        deliveries.reconcile(other.player,data,false);
        check(other.count(nextLot.material())>=nextLot.amount() && ledger.active(sale.hall()).taken(next),"interrupted collection reconciles on login");
        for(int i=next+1;i<sale.quote().lots().size();i++) other.click(i);
        finishFeedback();
        check(ledger.active(sale.hall())==null && spot.chest(world.world).getType()==RecyclingStations.INPUT,"final stack resets chest");
        owner.open();check(owner.top.isEmpty(),"restored player snapshot cannot resurrect redeemed deposit");
        owner.click(30);check(owner.top.isEmpty(),"previously redeemed serial cannot be paid twice");
        var physical=spot.chest(world.world);
        var denied = new PlayerInteractEvent(other.player,Action.RIGHT_CLICK_BLOCK,null,physical,BlockFace.UP,EquipmentSlot.HAND);
        denied.setUseInteractedBlock(Event.Result.DENY);other.top=other.empty;recycler.interact(denied);
        check(other.top==other.empty,"external access denial respected");
        other.slots[0]=issue(Material.IRON_SWORD,Tier.UNCOMMON,0);other.open();other.click(27);recycler.returnGear(other.player);
        check(other.slots[0]!=null && other.top.isEmpty(),"unconfirmed gear can return independently");
        recycler.stations.remove(world.world,hall,b->{});
        check(physical.getType()==Material.AIR && spot.button(world.world).getType()==Material.AIR,"safe station removal after collection");
        check(world.coreProtectRequests==1 || world.coreProtectRequests==0,"station use never waits for placement history");
        System.out.println("PASS signed catalogue, pending and milestone gear, mixed/duplicate deposits, private trays, failed saves, exact quote, timeout and confirmation");
        System.out.println("PASS private, partial and public claims, restart and stale inventory replay, full storage, concurrent reservations, final reset and removal");
    }

    private void upgradeTideglass() throws Exception {
        var dock=new Hall("dock","Tideglass","coast",BoardWorld.ID,160,127,0,HallBuilder.Facing.EAST,HallLayout.TIDEGLASS);
        data.addHall(dock);
        var plan=HallBuilder.plan(new HallBuilder.Site(dock.id(),dock.name(),dock.profile(),world.world,dock.x(),dock.z(),
                dock.facing(),dock.floor(),dock.layout()),3);
        plan.edits().forEach((point,state)->world.block(point).setBlockData(state,false));
        var anchor=UUID.nameUUIDFromBytes(dock.blockRecordIdentity().getBytes(StandardCharsets.UTF_8)).toString();
        var path=root.resolve("stations.yml");
        var anchors=YamlConfiguration.loadConfiguration(path.toFile());
        anchors.set(anchor+".wall",0); // RC6 saved this coordinate between the D and C boards.
        GuildData.saveYaml(anchors,path);
        var old=RecyclingStations.Spot.previousWall(dock,0);
        check(old.chest().equals(dock.at(new Point(-9,1,8))),"incorrect RC6 source");
        var next=RecyclingStations.Spot.at(dock,0);
        for (int i=0;i<3;i++) RecyclingStations.Spot.at(dock,i).chest(world.world).setType(Material.BOOKSHELF,false);
        var mark=MarkAndMantle.guildKey("recycling-station");
        var shape=(org.bukkit.block.data.type.Chest)RecyclingStations.INPUT.createBlockData();
        shape.setFacing(old.facing()); old.chest(world.world).setBlockData(shape,false);
        var tile=(Chest)old.chest(world.world).getState();
        tile.getPersistentDataContainer().set(mark,PersistentDataType.STRING,dock.blockRecordIdentity());tile.update(false,false);
        var button=(org.bukkit.block.data.type.Switch)RecyclingStations.BUTTON.createBlockData();
        button.setAttachedFace(org.bukkit.block.data.FaceAttachable.AttachedFace.WALL);
        button.setFacing(old.facing());old.button(world.world).setBlockData(button,false);
        var signData=(org.bukkit.block.data.Directional)RecyclingStations.SIGN.createBlockData();
        signData.setFacing(old.facing());world.block(old.sign()).setBlockData(signData,false);
        var signTile=(Sign)world.block(old.sign()).getState();
        signTile.getPersistentDataContainer().set(mark,PersistentDataType.STRING,dock.blockRecordIdentity());signTile.update(false,false);

        load(); recycler.stations.ensure(dock); spot=old;
        check(recycler.stations.serving(old),"obstructed front wall made the original station unusable");
        var depositor=new User(); var deposited=issue(Material.IRON_SWORD,Tier.COMMON,1);
        depositor.slots[0]=deposited; depositor.open();depositor.click(27);depositor.close();
        var owner=new User(); owner.slots[0]=issue(Material.NETHERITE_AXE,Tier.EPIC,5);
        owner.open();owner.click(27);owner.press();owner.press();owner.open();owner.click(0);
        var sale=ledger.active(dock.blockRecordIdentity());
        check(sale!=null && sale.taken(0) && sale.quote().lots().size()>1,"could not prepare partial RC6 payout");
        int paid=owner.count(sale.quote().lots().getFirst().material());
        sign("Claim Payout",owner.player.getName(),NamedTextColor.GOLD);

        next.chest(world.world).setType(Material.AIR,false);
        recycler.stations.ensure(dock);
        check(next.chest(world.world).getType().isAir(),"moved a station while a hunter was viewing it");
        world.interruptRemoval=old.button();
        owner.close(); finishFeedback();
        check(old.owns(old.chest(world.world)) && old.buttonMatches(old.button(world.world)) && old.ownsSign(world.block(old.sign()))
                && next.owns(next.chest(world.world)) && next.buttonMatches(next.button(world.world)) && next.ownsSign(world.block(next.sign()))
                && recycler.stations.serving(old) && !recycler.stations.serving(next),"interrupted Tideglass move split or duplicated service");
        load(); recycler.stations.ensure(dock); spot=next;
        var migrated=YamlConfiguration.loadConfiguration(path.toFile());
        check(!migrated.contains(anchor+".wall") && migrated.isInt(anchor+".front-wall") && migrated.getInt(anchor+".front-wall")==0,
                "new Tideglass anchor was not committed");
        for (Point cell:old.points()) check(world.block(cell).getType().isAir() && recycler.stations.at(world.block(cell))==null,
                "obsolete fixture on lectern wall");
        for (Point cell:next.points()) {
            var block=world.block(cell);
            check(recycler.stations.at(block).equals(next) && recycler.stations.fixture(block)
                    && ((org.bukkit.block.data.Directional)block.getBlockData()).getFacing()==next.facing(),
                    "relocated chest, button or sign detached from the new wall");
        }
        check(world.block(dock.at(new Point(-8,1,7))).getType()==Material.LECTERN
                && world.block(dock.at(new Point(-5,2,4))).getType()==Material.STRIPPED_SPRUCE_LOG,"altered D board or timber wall");
        check(RecyclingStations.Spot.at(dock,1).chest(world.world).getType()==Material.BOOKSHELF,"overwrote custom furniture");
        load(); recycler.stations.ensure(dock);
        check(ledger.active(sale.hall()).equals(sale) && recycler.stations.serving(next),"migration changed the partial payout, owner or deadline");
        sign("Claim Payout",owner.player.getName(),NamedTextColor.GOLD);
        depositor.open();check(depositor.top==depositor.empty,"private payout exposed at new site");
        owner.open();check(owner.top.getItem(0)==null && owner.count(sale.quote().lots().getFirst().material())==paid,
                "already collected stack was duplicated");
        for (int i=1;i<sale.quote().lots().size();i++) owner.click(i);
        finishFeedback();sign("Ready","",NamedTextColor.GREEN);
        depositor.open();check(deposited.equals(depositor.top.getItem(0)),"private deposit lost during relocation");depositor.close();
        System.out.println("PASS existing Tideglass RC6 wall to front pillar, all three fixtures, continued service during obstruction, viewer hold, interrupted move, restart, partial payout and other hunter's deposit");
    }

    public static void main(String[] args) throws Exception {
        var fixture = new RecyclingCheck(); fixture.layouts(); fixture.gradedGear(); fixture.rollModes(); fixture.bonusValidation();
        fixture.surpriseExchange(); fixture.singleExchangeAndMiss();
        fixture.disableSupplements(); fixture.pricing(); fixture.rateValidation(); fixture.configurableRates();
        fixture.feedback(); fixture.historicalDeposits();
        fixture.workflow(); fixture.malformedSales(); fixture.offlineClaim(); fixture.upgradeFloorStation(); fixture.upgradeTideglass();
    }
}
