package com.iruixos.markandmantle;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.serialization.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.*;
import static com.iruixos.markandmantle.FixtureServer.*;
import static com.iruixos.markandmantle.GuildData.Rank;

public final class MilestoneCheck {
    private static final Path FILE=Path.of("guild-progression.yml");
    private final MarkAndMantle plugin=new MarkAndMantle();
    private final GuildData guild=new GuildData(Path.of("guild.yml"),Map.of());
    private final Path players=Files.createDirectories(Path.of("players"));
    private final RecyclingGear issuer=new RecyclingGear(Path.of("recycling"));
    private final BoardWorld world;
    private final BountyLoot catalogue;
    private GuildProgression career;
    private DeliveryJournal deliveries;
    private static final Set<Material> stackable=EnumSet.of(Material.STONE,Material.ARROW,Material.COOKED_BEEF,
            Material.DIAMOND,Material.EMERALD,Material.NETHERITE_INGOT,Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE);

    @SerializableAs("MilestoneEquipment")
    public static final class Gear extends ItemStack {
        final Material type;
        int amount;
        final Map<Enchantment,Integer> enchants=new LinkedHashMap<>();
        Component label;
        List<Component> lore=List.of();
        final PersistentDataContainer tags=BoardWorld.tags();
        static final NamespacedKey stamp=MarkAndMantle.guildKey("issued-gear-v1");
        Gear(Material type,int amount) { this.type=type; this.amount=amount; }
        public Material getType(){return type;}
        public int getAmount(){return amount;}
        public void setAmount(int n){amount=n;}
        public boolean isEmpty(){return amount<=0;}
        public int getMaxStackSize(){return stackable.contains(type)?64:1;}
        @SuppressWarnings("unchecked")
        public ItemMeta getItemMeta(){return stub(ItemMeta.class,(method,args)->switch(method){
            case "displayName" -> {if(args!=null)label=(Component)args[0];yield label;}
            case "lore" -> {if(args!=null)lore=(List<Component>)args[0];yield lore;}
            default -> unexpected(method);
        });}
        public boolean setItemMeta(ItemMeta ignored){return true;}
        public void addEnchantment(Enchantment enchant,int level){enchants.put(enchant,level);}
        public Map<Enchantment,Integer> getEnchantments(){return Map.copyOf(enchants);}
        public boolean isSimilar(ItemStack other){return other instanceof Gear g && type==g.type && enchants.equals(g.enchants)
                && Objects.equals(tags.get(stamp,PersistentDataType.STRING),g.tags.get(stamp,PersistentDataType.STRING));}
        public Gear clone() {
            Gear copy = deserialize(serialize());
            copy.label = label;
            copy.lore = List.copyOf(lore);
            return copy;
        }
        public io.papermc.paper.persistence.PersistentDataContainerView getPersistentDataContainer(){return tags;}
        public boolean editPersistentDataContainer(Consumer<PersistentDataContainer> edit){edit.accept(tags);return true;}
        public Map<String,Object> serialize(){
            var result=new LinkedHashMap<String,Object>();
            result.put("type",type.name());result.put("amount",amount);
            enchants.forEach((e,n)->result.put("enchant-"+e.getKey().getKey(),n));
            if(tags.has(stamp,PersistentDataType.STRING))result.put("stamp",tags.get(stamp,PersistentDataType.STRING));
            return result;
        }
        public static Gear deserialize(Map<String,Object> map){
            var g=new Gear(Material.valueOf((String)map.get("type")),(int)map.get("amount"));
            for(var e:Enchantment.values()) if(map.get("enchant-"+e.getKey().getKey()) instanceof Integer n)g.enchants.put(e,n);
            if(map.get("stamp") instanceof String v) g.tags.set(stamp,PersistentDataType.STRING,v);
            return g;
        }
    }

    MilestoneCheck() throws Exception {
        world=new BoardWorld();
        ConfigurationSerialization.registerClass(Gear.class);
        ConfigurationSerialization.registerClass(DeliveryCheck.Stack.class);
        var stock=new YamlConfiguration();
        try(var reader=new java.io.InputStreamReader(plugin.getResource("guild-progression.yml"),java.nio.charset.StandardCharsets.UTF_8)){
            stock.load(reader);
        }
        var itemType=Material.class.getDeclaredField("itemType");itemType.setAccessible(true);
        var types=EnumSet.copyOf(stackable);
        types.addAll(List.of(Material.BOOK,Material.GRAY_DYE,Material.EXPERIENCE_BOTTLE,Material.NAME_TAG,Material.LIME_DYE,
                Material.ENCHANTED_BOOK,Material.BARRIER,Material.WRITABLE_BOOK,Material.COMPASS,Material.PAPER,Material.PLAYER_HEAD));
        var catalogues = new ArrayList<>(List.of(stock));
        if (Files.exists(Path.of("operator.yml"))) catalogues.add(read(Path.of("operator.yml")));
        for (var config : catalogues)
            for(String key:GuildData.child(config,"milestones").getKeys(false))
                for(String value:config.getStringList("milestones."+key+".items"))types.add(Material.valueOf(value.split(" ")[0].toUpperCase(Locale.ROOT)));
        for(Material material:types) itemType.set(material,(Supplier<?>)()->stub(ItemType.class,(op,args)->switch(op){
            case "createItemStack" -> new Gear(material,(int)args[0]);
            case "getMaxDurability" -> (short)(stackable.contains(material)?0:450);
            case "getMaxStackSize" -> stackable.contains(material)?64:1;
            case "translationKey" -> "item.minecraft."+material.name().toLowerCase(Locale.ROOT);
            default -> unexpected(op);
        }));
        var equipment=new YamlConfiguration();
        equipment.set("rarities.common.label","Common");
        equipment.set("pools.sword.items.guild.material","DIAMOND_SWORD");
        equipment.set("pools.sword.items.guild.rarity","common");
        equipment.set("pools.sword.items.guild.chance",100);
        for(Rank r:Rank.values()){
            equipment.set("ranks."+r+".sword",100);equipment.set("multi-target-ranks."+r+".sword",100);
            equipment.set("equipment-rolls.single-target."+r+".guaranteed",1);
            equipment.set("equipment-rolls.multi-target."+r+".guaranteed",1);
        }
        catalogue=BountyLoot.load(equipment,issuer);
        reload();
    }

    private void reload() throws Exception {
        if(career!=null)career.stop();
        career=GuildProgression.load(plugin,guild);
        deliveries=new DeliveryJournal(Path.of("deliveries"),()->players);
        deliveries.recycling(null,catalogue,issuer);plugin.deliveries=deliveries;
    }
    private static YamlConfiguration read(Path p) throws Exception {var c=new YamlConfiguration();c.load(p.toFile());return c;}
    private static String plain(net.kyori.adventure.text.Component c){return PlainTextComponentSerializer.plainText().serialize(c);}
    private static void denied(String why, Throwing action) throws Exception {
        try {action.run();throw new AssertionError("Expected "+why);}
        catch(IllegalArgumentException expected){check(expected.getMessage().contains(why),expected.getMessage());}
    }
    private interface Throwing {void run() throws Exception;}

    private void upgrade() throws Exception {
        var stock=read(FILE);
        check(stock.getConfigurationSection("milestones").getKeys(false).size()==25,"fresh track size");
        check(stock.getConfigurationSection("titles.entries").getKeys(false).size()==31,"title count");
        Files.copy(Path.of("rc7.yml"),FILE,StandardCopyOption.REPLACE_EXISTING);
        reload();
        check(read(FILE).getValues(true).keySet().equals(stock.getValues(true).keySet()),"RC7 and fresh keys differ");
        var upgraded=read(FILE);
        for(String key:stock.getKeys(true)) if(!stock.isConfigurationSection(key))
            check(Objects.equals(stock.get(key),upgraded.get(key)),"different upgraded field "+key);
        byte[] saved=Files.readAllBytes(FILE);var time=Files.getLastModifiedTime(FILE);reload();
        check(Arrays.equals(saved,Files.readAllBytes(FILE)) && time.equals(Files.getLastModifiedTime(FILE)),"second migration rewrote config");
        var custom=read(Path.of("rc7.yml"));
        custom.set("milestones.champion.items",List.of("EMERALD 11"));custom.set("milestones.champion.reputation",1200);custom.set("milestones.veteran",null);
        custom.set("milestones.legendary.name","My old prize");custom.set("titles.entries.vanguard.reputation",111);
        custom.createSection("milestones.trailhand",stock.getConfigurationSection("milestones.trailhand").getValues(false));
        custom.set("milestones.trailhand.xp",17);custom.set("reputation.by-rank.A",65);
        custom.set("milestones.custom",stock.getConfigurationSection("milestones.first-steps").getValues(false));
        GuildData.saveYaml(custom,FILE);reload();custom=read(FILE);
        check(custom.getStringList("milestones.champion.items").equals(List.of("EMERALD 11")) && !custom.contains("milestones.veteran")
                && !custom.contains("titles.entries.veteran-hunter") && custom.getInt("titles.entries.vanguard.reputation")==111
                && custom.getInt("titles.entries.champion.reputation")==500
                && custom.getString("milestones.legendary.name").equals("My old prize") && custom.getInt("milestones.trailhand.xp")==17
                && custom.getInt("reputation.by-rank.A")==65 && custom.isConfigurationSection("milestones.custom"),"lost customization");
        custom=read(Path.of("rc7.yml"));custom.set("milestones",Map.of("custom",Map.of("reputation",10,"xp",3)));
        custom.set("titles.entries",Map.of());GuildData.saveYaml(custom,FILE);reload();
        check(read(FILE).getConfigurationSection("milestones").getKeys(false).equals(Set.of("custom"))
                && read(FILE).getConfigurationSection("titles.entries").getKeys(false).isEmpty(),"repopulated a private track");
        var bad=read(Path.of("rc7.yml"));bad.set("milestones.seasoned.items",List.of("DIAMOND_SWORD 1 sharpness=8"));
        GuildData.saveYaml(bad,FILE);saved=Files.readAllBytes(FILE);
        denied("milestones.seasoned.items",this::reload);check(Arrays.equals(saved,Files.readAllBytes(FILE)),"invalid migration published");
        Files.delete(FILE);reload();
        System.out.println("PASS fresh and actual RC7 tracks match, selective upgrade, deleted rows, custom-only settings, validation before save and idempotent restart");
    }

    private void state(DeliveryCheck.Account a,Rank rank,int rep,boolean legacy) throws Exception {
        var state=new YamlConfiguration();state.set("rank",rank.name());state.set("reputation",rep);
        if(legacy){state.set("selected-title","legendary");state.set("unlocked.legendary",true);}
        GuildData.saveYaml(state,Path.of("guild-progress",a.id()+".yml"));reload();
    }
    @SuppressWarnings("unchecked")
    private boolean title(UUID id,String key) throws Exception {
        var field=GuildProgression.class.getDeclaredField("titleById");field.setAccessible(true);
        var value=((Map<String,GuildProgression.GuildTitle>)field.get(career)).get(key);
        var test=GuildProgression.class.getDeclaredMethod("unlocked",UUID.class,GuildProgression.GuildTitle.class);test.setAccessible(true);
        return (boolean)test.invoke(career,id,value);
    }

    private void claims() throws Exception {
        var a=new DeliveryCheck.Account(players);a.player.getInventory().setStorageContents(new ItemStack[12]);
        state(a,Rank.A,18000,false);career.override(a.id(),Rank.S);
        denied("earned rank S",()->career.claimMilestone(a.player,"forgekeeper",deliveries));check(!title(a.id(),"forgekeeper"),"override title");
        state(a,Rank.S,17999,false);denied("18000",()->career.claimMilestone(a.player,"forgekeeper",deliveries));
        state(a,Rank.S,17900,false);
        var target=new GuildData.Contract("Test","Target",org.bukkit.entity.EntityType.HUSK,List.of(),
                new CombatLoadout(null,null,null,null,Map.of()),"frontier:test",List.of(),1,1);
        var hunt=new GuildData.Hunt(UUID.randomUUID(),"hall",Rank.S,target,0,0,80,0,null,null,null,false,false).finish();
        career.notify(a.player,career.record(a.id(),hunt,false,false));
        career.notify(a.player,career.record(a.id(),hunt,false,false));
        check(career.reputation(a.id())==18000 && a.messages.stream().map(MilestoneCheck::plain).filter(m->m.contains("You reached Forgekeeper")).count()==1,
                "normal S turn-in or replayed milestone announcement");
        check(title(a.id(),"forgekeeper")&&!title(a.id(),"legendary"),"template gate or early final title");
        a.player.getInventory().setStorageContents(new ItemStack[]{new Gear(Material.STONE,64)});
        denied("Make room",()->career.claimMilestone(a.player,"forgekeeper",deliveries));
        check(deliveries.get("milestone-forgekeeper",null,a.id())==null,"full inventory left an unintended reservation");
        a.player.getInventory().setStorageContents(new ItemStack[12]);career.claimMilestone(a.player,"forgekeeper",deliveries);
        reload();a.load();denied("already claimed",()->career.claimMilestone(a.player,"forgekeeper",deliveries));
        var first=a.player.getInventory().getStorageContents()[0];
        check(first.getType()==Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE && first.getAmount()==1 && !issuer.stamped(first),"template is not an ordinary vanilla item");
        career.claimMilestone(a.player,"champion",deliveries);
        var sword=Arrays.stream(a.player.getInventory().getStorageContents()).filter(Objects::nonNull).filter(i->i.getType()==Material.DIAMOND_SWORD).findFirst().orElseThrow();
        var signed=issuer.identify(sword);
        check(signed!=null && signed.enchantLevels()==3 && signed.enchantments()==2 && sword.getEnchantments().size()==2,"enchanted champion delivery or recycling value");
        var preview=MilestoneItems.preview(List.of(sword)).stream().map(MilestoneCheck::plain).toList();
        check(preview.contains("  sharpness 2") && preview.contains("  unbreaking 1"),"missing preview enchantments");
        career.claimMilestone(a.player,"night-warden",deliveries);
        var helm=Arrays.stream(a.player.getInventory().getStorageContents()).filter(Objects::nonNull).filter(i->i.getType()==Material.DIAMOND_HELMET).findFirst().orElseThrow();
        check(issuer.identify(helm).enchantLevels()==5,"enchanted armour not signed");
        var old=new DeliveryCheck.Account(players);old.player.getInventory().setStorageContents(new ItemStack[8]);
        old.player.getPersistentDataContainer().set(MarkAndMantle.guildKey("milestone-legendary"),PersistentDataType.BYTE,(byte)1);
        state(old,Rank.A,1000,true);check(title(old.id(),"legendary"),"revoked RC7 title");
        denied("already claimed",()->career.claimMilestone(old.player,"legendary",deliveries));
        denied("40000",()->career.claimMilestone(old.player,"legendary-hunter",deliveries));
        state(old,Rank.S,40000,true);career.claimMilestone(old.player,"legendary-hunter",deliveries);reload();old.load();
        denied("already claimed",()->career.claimMilestone(old.player,"legendary-hunter",deliveries));
        check(issuer.identify(old.player.getInventory().getStorageContents()[0]).enchantLevels()==11,"wrong final sword");
        var staged=new DeliveryCheck.Account(players);staged.player.getInventory().setStorageContents(new ItemStack[2]);
        deliveries.stage(staged.player,"milestone-champion",null,staged.id(),List.of(new Gear(Material.DIAMOND_SWORD,1)),500);
        reload();career.claimMilestone(staged.player,"champion",deliveries);
        check(issuer.identify(staged.player.getInventory().getStorageContents()[0]).enchantLevels()==0,"rewrote already reserved RC7 reward");
        System.out.println("PASS earned rank, exact threshold, full inventory and single template across restart; enchanted weapons and armour, previews, recycling values, old entitlements and separate finale");
    }

    private void invalidItems() throws Exception {
        for(String item:List.of("DIAMOND_SWORD 1 sharpness=0","DIAMOND_SWORD 1 sharpness=6","DIAMOND_SWORD 1 unknown=1",
                "DIAMOND_SWORD 1 power=1","DIAMOND_SWORD 1 sharpness=2 smite=3","DIAMOND_SWORD 1 sharpness=2 minecraft:sharpness=3",
                "DIAMOND_SWORD 2","EMERALD 0","BOW 1 power=x")){
            var entry=new YamlConfiguration();entry.set("items",List.of(item));denied("invalid reward",()->MilestoneItems.read(entry));
        }
        var stock=read(FILE);var rewards=stock.getConfigurationSection("milestones");var rep=new TreeSet<Integer>();
        int templates=0;
        for(String id:rewards.getKeys(false)){
            var row=rewards.getConfigurationSection(id);check(rep.add(row.getInt("reputation")),"duplicate threshold");
            for(ItemStack item:MilestoneItems.read(row)) if(item.getType()==Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE)templates+=item.getAmount();
        }
        check(rep.size()==25 && rep.last()==40000 && templates==1,"stock track pacing or template supply");
        System.out.println("PASS 25 reward tiers, 31 titles, one stock template and vanilla item eligibility, level and conflict limits");
    }
    private static Inventory inventory(InventoryHolder holder, int size) {
        var contents = new ItemStack[size];
        return stub(Inventory.class, (method, args) -> switch (method) {
            case "getHolder" -> holder;
            case "getSize" -> size;
            case "getItem" -> contents[(int) args[0]];
            case "setItem" -> { contents[(int) args[0]] = (ItemStack) args[1]; yield null; }
            default -> unexpected(method);
        });
    }

    private final class MenuUser {
        final DeliveryCheck.Account account = new DeliveryCheck.Account(players);
        final Inventory empty = inventory(null, 9);
        Inventory top = empty;
        boolean permitted = true, online = true;
        final Player player = (Player) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{Player.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getOpenInventory" -> view(top);
                    case "openInventory" -> { top = (Inventory) args[0]; yield view(top); }
                    case "closeInventory" -> { top = empty; yield null; }
                    case "getName" -> "Hunter";
                    case "hasPermission" -> permitted;
                    case "isOnline" -> online;
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> method.invoke(account.player, args);
                });

        InventoryView view(Inventory displayed) {
            return stub(InventoryView.class, (method, args) -> switch (method) {
                case "getTopInventory" -> displayed;
                case "getPlayer" -> player;
                case "getBottomInventory" -> player.getInventory();
                case "convertSlot" -> args[0];
                case "getInventory" -> (int) args[0] < displayed.getSize() ? displayed : player.getInventory();
                default -> unexpected(method);
            });
        }

        void click(Inventory displayed, int slot, ClickType type) {
            var event = new InventoryClickEvent(view(displayed), InventoryType.SlotType.CONTAINER, slot, type, InventoryAction.NOTHING);
            career.guildClick(event);
            check(event.isCancelled(), "native inventory move at slot " + slot + " with " + type);
        }

        void click(int slot) { click(top, slot, ClickType.LEFT); }

        String label(int slot) {
            var item = top.getItem(slot);
            if (item == null) return "";
            var label = item.getItemMeta().displayName();
            return label == null ? "" : plain(label);
        }

        int slot(String name) {
            for (int i = 0; i < top.getSize(); i++) if (name.equals(label(i))) return i;
            throw new AssertionError("Missing menu entry " + name);
        }

        List<String> lore(int slot) {
            return top.getItem(slot).getItemMeta().lore().stream().map(MilestoneCheck::plain).toList();
        }
    }

    private void milestoneMenu() throws Exception {
        world.extraServer = (method,args) -> {
            check(method.equals("createInventory"), "unexpected server call " + method);
            return inventory((InventoryHolder) args[0], (int) args[1]);
        };
        var user = new MenuUser();
        state(user.account, Rank.B, 500, false);
        career.menu(user.player);
        user.click(user.slot("Milestones and rewards"));
        int champion = user.slot("Guild Champion");
        check(user.lore(champion).containsAll(List.of("  sharpness 2","  unbreaking 1","Title • Guild Champion","Available")), "milestone hover");
        user.click(user.slot("Forgekeeper"));
        check(user.label(53).equals("Locked") && user.lore(46).contains("Earned rank: B / S")
                && user.top.getItem(0).getType() == Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, "locked tier preview");
        Inventory locked = user.top;
        user.click(53);
        check(user.top == locked, "claimed locked reward");
        user.click(45);
        user.click(champion);
        check(user.top.getItem(0).getAmount() == 4 && user.top.getItem(1).getEnchantments().size() == 2
                && user.label(46).equals("500 XP") && user.lore(47).contains("Title • Guild Champion"), "actual reward stacks or XP");
        Inventory review = user.top;
        var outsider = new MenuUser();
        outsider.click(review, 53, ClickType.LEFT);
        for (ClickType click : List.of(ClickType.SHIFT_LEFT, ClickType.NUMBER_KEY, ClickType.DOUBLE_CLICK, ClickType.MIDDLE, ClickType.SWAP_OFFHAND, ClickType.DROP, ClickType.RIGHT))
            user.click(review, 53, click);
        var example = new Gear(Material.DIAMOND,1);
        var drag = new InventoryDragEvent(user.view(review), example, example, false, Map.of(0,example));
        career.guildDrag(drag);
        var creative = new InventoryCreativeEvent(user.view(review), InventoryType.SlotType.CONTAINER, 1, example);
        career.guildClick(creative);
        user.click(54); user.click(1);
        user.permitted = false; user.click(53); user.permitted = true;
        user.online = false; user.click(53); user.online = true;
        check(drag.isCancelled() && creative.isCancelled() && user.top == review && deliveries.get("milestone-champion",null,user.account.id()) == null,
                "preview inputs, ownership or permissions");
        user.click(53);
        check(user.top == review && user.account.messages.stream().map(MilestoneCheck::plain).anyMatch(s -> s.contains("Make room")), "full inventory on confirm");
        user.player.getInventory().setStorageContents(new ItemStack[8]);
        user.click(53);
        check(user.lore(champion).contains("Claimed") && user.player.getTotalExperience() == 500, "successful GUI claim");
        user.click(review, 53, ClickType.LEFT);
        check(user.player.getTotalExperience() == 500, "stale confirmation paid twice");
        user.click(champion);
        check(user.label(53).equals("Claimed"), "claimed reward inspection");
        user.click(47);
        int title = user.slot("Guild Champion");
        check(user.lore(title).contains("RARE") && user.lore(title).contains("Click to equip"), "eligible title state");
        int lockedTitle = user.slot("Packbreaker");
        check(user.lore(lockedTitle).containsAll(List.of("Multi-target wins: 0/50", "Locked")), "specialist title progress");
        var before = user.top; user.click(lockedTitle);
        check(user.top == before, "locked title selection");
        user.click(title);
        check(user.lore(title).contains("Equipped") && read(Path.of("guild-progress",user.account.id()+".yml")).getString("selected-title").equals("champion"), "equip from inventory");
        user.click(53);
        check(user.lore(title).contains("Click to equip") && !read(Path.of("guild-progress",user.account.id()+".yml")).contains("selected-title"), "hide title");
        user.click(45);
        user.click(user.slot("Titles"));
        user.click(52);
        check(user.lore(champion).contains("Claimed"), "receptionist navigation");
        world.players.add(user.player);
        career.stop();
        check(user.top == user.empty, "stopped plugin left reward examples open");
        world.players.remove(user.player);
        reload();
        System.out.println("PASS receptionist chest, locked and claimed previews, exact item stacks and XP, explicit claim, full inventory, title equip/hide and read-only click/drag/creative handling");
    }

    private void pagingAndReservations() throws Exception {
        var config = read(FILE);
        for (int n = 0; n < 48; n++) {
            config.set("milestones.extra-" + n + ".reputation", 40001 + n);
            config.set("milestones.extra-" + n + ".xp", 0);
            config.set("titles.entries.extra-" + n + ".milestone", "extra-" + n);
        }
        var many = new ArrayList<>(Collections.nCopies(46, "ARROW 16"));
        many.add("DIAMOND 4");
        config.set("milestones.extra-47.items", many);
        GuildData.saveYaml(config, FILE);
        var user = new MenuUser();
        state(user.account, Rank.S, 50000, false);
        career.command(user.player, new String[]{"milestones", "999"});
        user.click(user.slot("extra-47"));
        user.click(50);
        check(user.top.getItem(1).getType() == Material.DIAMOND && user.label(49).equals("Page 2 of 2"), "second reward page");
        user.click(48); user.click(45);
        check(user.label(49).equals("Page 2 of 2"), "loss of originating milestone page");
        user.click(48); user.click(53); user.click(50);
        int title = user.slot("extra-47"); user.click(title);
        check(user.label(49).equals("Page 2 of 2") && user.lore(title).contains("Equipped"), "title page after equip");
        user.click(53); check(user.label(49).equals("Page 2 of 2"), "title page after hide");
        career.command(user.player, new String[]{"title","extra-46"});
        check(user.lore(user.slot("extra-46")).contains("Equipped"), "direct title command");
        career.command(user.player, new String[]{"title","none"});
        deliveries.stage(user.player,"milestone-champion",null,user.account.id(), List.of(new Gear(Material.DIAMOND_SWORD,1)),43);
        career.command(user.player, new String[]{"milestones"});
        user.click(user.slot("Guild Champion"));
        check(user.label(46).equals("43 XP") && user.top.getItem(0).getType()==Material.DIAMOND_SWORD
                && user.top.getItem(0).getEnchantments().isEmpty() && user.top.getItem(1)==null, "old receipt preview");
        user.player.getInventory().setStorageContents(new ItemStack[4]); user.click(53);
        check(user.player.getTotalExperience()==43 && user.lore(user.slot("Guild Champion")).contains("Claimed"), "original reservation delivery");
        Files.delete(FILE); reload();
        System.out.println("PASS 73 tiers, 79 titles, a 47-stack reward, return pages, direct title commands and a prior reward reservation");
    }

    private void operatorMenu() throws Exception {
        if (!Files.exists(Path.of("operator.yml"))) return;
        var config = read(FILE);
        var operator = read(Path.of("operator.yml"));
        var submitted = GuildData.child(operator, "milestones");
        config.set("milestones",submitted);
        if (operator.contains("titles")) {
            config.set("titles", operator.get("titles"));
        } else {
            var entries = config.getConfigurationSection("titles.entries");
            for (String key : entries.getKeys(false)) {
                String link = entries.getString(key + ".milestone");
                if (link != null && !submitted.isConfigurationSection(link)) entries.set(key, null);
            }
        }
        GuildData.saveYaml(config, FILE);
        var user = new MenuUser();
        state(user.account, Rank.S, 40000, false);
        var rows = new ArrayList<>(submitted.getKeys(false));
        rows.sort(Comparator.comparingLong(id -> submitted.getLong(id + ".reputation")));
        for (int index = 0; index < rows.size(); index++) {
            var row = submitted.getConfigurationSection(rows.get(index));
            career.command(user.player,new String[]{"milestones",Integer.toString(index/45+1)});
            user.click(index%45);
            check(user.label(46).equals(row.getInt("xp") + " XP"), "configured XP for " + rows.get(index));
            var items = MilestoneItems.read(row);
            for (int i = 0; i < items.size(); i++) {
                if (i != 0 && i%45 == 0) user.click(50);
                ItemStack actual = user.top.getItem(i%45), expected = items.get(i);
                check(actual.getType()==expected.getType() && actual.getAmount()==expected.getAmount()
                        && actual.getEnchantments().equals(expected.getEnchantments()), "configured reward " + rows.get(index));
            }
        }
        System.out.println("PASS operator-supplied " + rows.size() + " milestone reward screens retained item types, amounts, enchantments and XP");
    }
    public static void main(String[] args) throws Exception {
        var check=new MilestoneCheck();check.upgrade();check.claims();check.invalidItems();check.milestoneMenu();check.pagingAndReservations();check.operatorMenu();
    }
}
