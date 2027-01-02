package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Contract;
import com.iruixos.markandmantle.GuildData.Hunt;
import com.iruixos.markandmantle.GuildData.Prize;
import com.iruixos.markandmantle.GuildData.Rank;
import io.papermc.paper.event.entity.ItemTransportingEntityValidateTargetEvent;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.entity.CopperGolem;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.block.data.BlockData;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataContainer;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.function.Supplier;

import static com.iruixos.markandmantle.FixtureServer.*;

/** Run in an empty scratch directory with the staging JavaPlugin shell first on the classpath. */
public final class CacheCheck {
    private final FixtureServer server = new FixtureServer();
    private final MarkAndMantle plugin = new MarkAndMantle();
    private final GuildData data = new GuildData(Path.of(".","guild.yml"), Map.of());
    private final LootCaches caches = new LootCaches(plugin, new StructureProtection(plugin));
    private final CopperGolem golem = stub(CopperGolem.class,(m,a) -> unexpected(m));

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @SuppressWarnings("unchecked")
    private CacheCheck() throws Exception {
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled",false);
        field(MarkAndMantle.class,"bountyStructures").set(plugin,new BountyStructures(plugin,data));
        field(MarkAndMantle.class,"lootCaches").set(plugin,caches);
        server.tasks.clear(); // Startup integration-status tasks.
        field(MarkAndMantle.class,"data").set(plugin,data);
        field(MarkAndMantle.class,"payoutKey").set(plugin,MarkAndMantle.guildKey("last-payout"));
        plugin.deliveries = new DeliveryJournal(Path.of("deliveries"));
        var config = new YamlConfiguration();
        for (Rank rank : Rank.values()) {
            config.set("promotions."+rank+".completed-bounties",1);
            config.set("promotions."+rank+".defeated-targets",1);
            config.set("reputation.by-rank."+rank,1);
        }
        config.set("reputation.paperwork-return-bonus",0);
        field(MarkAndMantle.class,"progression").set(plugin,new GuildProgression(plugin,data,Path.of("."),config));
        var xp = (Map<Rank,Integer>)field(MarkAndMantle.class,"turnInXp").get(plugin);
        xp.put(Rank.A,0);
        ConfigurationSerialization.registerClass(DeliveryCheck.Stack.class);
        // Paper resolves Material properties using its live registries.
        field(Material.class,"blockType").set(Material.AIR,(Supplier<?>)() -> stub(BlockType.class,(m,a) -> m.equals("isAir")));
        field(Material.class,"itemType").set(Material.EMERALD,(Supplier<?>)() -> stub(ItemType.class,(m,a) -> switch(m) {
            case "createItemStack" -> new DeliveryCheck.Stack(Material.EMERALD,(int)a[0]);
            case "getMaxStackSize" -> 64;
            default -> unexpected(m);
        }));
        for (var material : List.of(Material.GLOWSTONE, Material.SPRUCE_WALL_SIGN, Material.STONE))
            field(Material.class,"blockType").set(material,(Supplier<?>)() -> stub(BlockType.class,(m,a) -> m.equals("isOccluding")));
        field(Material.class,"blockType").set(Material.EMERALD,(Supplier<?>)() -> null);
    }

    private static PersistentDataContainer tags(Map<Object,Object> values) {
        return stub(PersistentDataContainer.class,(m,a) -> switch(m) {
            case "get" -> values.get(a[0]);
            case "set" -> values.put(a[0],a[2]);
            case "has" -> values.containsKey(a[0]) && (a.length == 1
                    || ((PersistentDataType<?,?>)a[1]).getPrimitiveType().isInstance(values.get(a[0])));
            case "getKeys" -> Set.copyOf(values.keySet());
            case "remove" -> values.remove(a[0]);
            default -> unexpected(m);
        });
    }

    private final class Chest {
        final Map<Integer,Block> blocks = new HashMap<>();
        final World world = stub(World.class,(m,a) -> switch(m) {
            case "getBlockAt" -> blocks.get(((Location)a[0]).getBlockX());
            case "isChunkLoaded" -> true;
            case "getUID" -> server.worldId;
            case "getName" -> "cache-test";
            default -> unexpected(m);
        });
        final Location spot = new Location(world,4,64,4);
        final PersistentDataContainer marker = tags(new HashMap<>());
        Material chestType = Material.WAXED_COPPER_CHEST, signType = Material.AIR, lightType = Material.AIR;
        String backText = "";
        int clears, tileUpdates, signWrites, lightWrites;
        final Map<Object,Object> signTags = new HashMap<>();
        final Sign sign = stub(Sign.class,(m,a) -> switch(m) {
            case "getPersistentDataContainer" -> tags(signTags);
            case "getBlockData" -> stub(BlockData.class,(call,args) -> "minecraft:spruce_wall_sign[facing=north,waterlogged=false]");
            case "getSide" -> stub(SignSide.class,(call,args) -> switch(call) {
                case "getColor" -> DyeColor.BLACK;
                case "isGlowingText" -> a[0] == Side.FRONT;
                case "lines" -> List.of(Component.empty(),Component.text(a[0] == Side.FRONT ? "A Rank" : backText),
                        Component.empty(),Component.empty());
                default -> unexpected(call);
            });
            case "isWaxed" -> true;
            case "isOperatorFeaturesAllowed" -> false;
            case "getAllowedEditorUniqueId" -> null;
            default -> unexpected(m);
        });
        final Block light = stub(Block.class,(m,a) -> switch(m) {
            case "getType" -> lightType;
            case "getX","getZ" -> 4;
            case "getY" -> 63;
            case "getWorld" -> world;
            case "setType" -> { lightType = (Material)a[0]; lightWrites++; yield null; }
            default -> unexpected(m);
        });
        final Block signBlock = stub(Block.class,(m,a) -> switch(m) {
            case "getType" -> signType;
            case "getState" -> sign;
            case "getX" -> 4;
            case "getY" -> 64;
            case "getZ" -> 3;
            case "getWorld" -> world;
            case "setType" -> { signType = (Material)a[0]; signWrites++; yield null; }
            default -> unexpected(m);
        });
        final Inventory inventory = stub(Inventory.class,(m,a) -> switch(m) {
            case "getLocation" -> spot.clone();
            case "getContents" -> new ItemStack[0];
            case "isEmpty" -> true;
            case "getViewers" -> List.of();
            case "clear" -> { clears++; yield null; }
            default -> unexpected(m);
        });
        final Container tile = stub(Container.class,(m,a) -> switch(m) {
            case "getType" -> chestType;
            case "getBlock" -> blocks.get(4);
            case "getPersistentDataContainer" -> marker;
            case "getInventory" -> inventory;
            case "update" -> { tileUpdates++; yield true; }
            default -> unexpected(m);
        });
        final Block tracked = stub(Block.class,(m,a) -> switch(m) {
            case "getState" -> tile;
            case "getLocation" -> spot.clone();
            case "getWorld" -> world;
            case "getX","getZ" -> 4;
            case "getY" -> 64;
            case "getType" -> chestType;
            case "getRelative" -> a[0] == BlockFace.DOWN ? light : signBlock;
            case "setType" -> { chestType = (Material)a[0]; yield null; }
            default -> unexpected(m);
        });
        final Block ordinary = stub(Block.class,(m,a) -> m.equals("getType") ? Material.WAXED_COPPER_CHEST : unexpected(m));
        final Inventory untracked = stub(Inventory.class,(m,a) -> m.equals("getLocation") ? spot.clone().add(1,0,0) : unexpected(m));

        final Chunk chunk = stub(Chunk.class,(m,a) -> switch(m) {
            case "getTileEntities" -> {
                check(a != null && a.length == 2 && Boolean.FALSE.equals(a[1]),"recovery requested snapshots");
                @SuppressWarnings("unchecked")
                var filter=(java.util.function.Predicate<Block>)a[0];
                check(!filter.test(signBlock), "recovery included a non-chest tile");
                yield filter.test(tracked) ? List.of(tile) : List.of();
            }
            case "getWorld" -> world;
            case "getX","getZ" -> 0;
            default -> unexpected(m);
        });

        Chest(Hunt hunt, UUID owner, UUID participant, LootCaches.Access policy) {
            blocks.put(4,tracked);
            blocks.put(5,ordinary);
            var string = org.bukkit.persistence.PersistentDataType.STRING;
            marker.set(MarkAndMantle.guildKey("loot-cache"),string,"NORTH,"+(System.currentTimeMillis()+300_000)
                    +",AIR,AIR,AIR,"+owner+","+policy+","+participant);
            marker.set(MarkAndMantle.guildKey("personal-cache-hunt"),string,hunt.id().toString());
            marker.set(MarkAndMantle.guildKey("solo-cache"),org.bukkit.persistence.PersistentDataType.BYTE,(byte)1);
            caches.load(new ChunkLoadEvent(chunk,false));
            check(caches.isRewardInventory(inventory) && !caches.isRewardInventory(untracked),"cache recovery");
        }
    }

    private static final class Hunter {
        final UUID id = UUID.randomUUID();
        ItemStack[] slots = new ItemStack[4];
        Location location;
        boolean interruptFeedback;
        boolean permitted = true;
        String name = "Hunter-" + id.toString().substring(0, 6);
        final List<String> chat = new ArrayList<>();
        final PersistentDataContainer receipts = tags(new HashMap<>());
        final PlayerInventory inventory = stub(PlayerInventory.class,(m,a) -> switch(m) {
            case "getStorageContents" -> slots.clone();
            case "setStorageContents" -> slots = ((ItemStack[])a[0]).clone();
            case "getItemInOffHand" -> null;
            default -> unexpected(m);
        });
        final Player player = stub(Player.class,(m,a) -> switch(m) {
            case "getUniqueId" -> id;
            case "getName" -> name;
            case "hasPermission" -> permitted;
            case "getPersistentDataContainer" -> receipts;
            case "getInventory" -> inventory;
            case "getLocation" -> {
                if (interruptFeedback) throw new FeedbackInterrupted();
                yield location.clone();
            }
            case "getWorld" -> location.getWorld();
            case "isOnline" -> true;
            case "isDead" -> false;
            case "getGameMode" -> org.bukkit.GameMode.SURVIVAL;
            case "getExp" -> 0f;
            case "getLevel","getTotalExperience" -> 0;
            case "saveData" -> null;
            case "sendMessage" -> chat.add(a[0].toString());
            default -> unexpected(m);
        });
        int amount(Material type) { return count(Arrays.asList(slots),type); }
    }

    private static int count(List<ItemStack> items,Material type) {
        return items.stream().filter(i -> i != null && i.getType() == type).mapToInt(ItemStack::getAmount).sum();
    }

    private Hunt complete(Hunter owner) throws Exception {
        var contract = new Contract("Cache check","clue",EntityType.HUSK,List.of(new Prize(Material.EMERALD,2)),
                new CombatLoadout(null,null,null,null,Map.of()),"frontier/cache-check",List.of(),1,1);
        var active = new Hunt(UUID.randomUUID(),"hall",Rank.A,contract,0,0,80,-1,null,null,null,false,false);
        data.setHunt(owner.id,active);
        var done = active.finish();
        data.completeSolo(owner.id,done,List.of(new DeliveryCheck.Stack(Material.IRON_INGOT,3)),DeliveryCheck.round(done));
        return done;
    }

    private boolean open(Hunter hunter, Inventory inventory) {
        var view = stub(InventoryView.class,(m,a) -> switch(m) {
            case "getPlayer" -> hunter.player;
            case "getTopInventory" -> inventory;
            default -> unexpected(m);
        });
        var event = new InventoryOpenEvent(view);
        caches.open(event);
        return event.isCancelled();
    }

    private boolean transport(Block target, boolean initiallyAllowed) {
        var event = new ItemTransportingEntityValidateTargetEvent(golem,target);
        event.setAllowed(initiallyAllowed);
        caches.transportTarget(event);
        return event.isAllowed();
    }

    private void policies(LootCaches.Access policy, boolean[] allowed) throws Exception {
        for (int i=0; i<3; i++) {
            Hunter owner = new Hunter(), participant = new Hunter(), outsider = new Hunter();
            Hunter opener = List.of(owner,participant,outsider).get(i);
            Hunt hunt = complete(owner);
            Chest chest = new Chest(hunt,owner.id,participant.id,policy);
            opener.location = chest.spot;
            String context = policy + "/" + List.of("owner","participant","outsider").get(i);
            check(!transport(chest.tracked,true),context+" golem admitted to tracked chest");
            check(transport(chest.ordinary,true) && !transport(chest.ordinary,false),context+" untracked golem decision");
            check(!open(opener,chest.untracked) && server.tasks.isEmpty(),context+" intercepted ordinary chest");
            check(open(opener,chest.inventory),context+" claim chest opened as vanilla storage");
            check(server.tasks.size() == (allowed[i] ? 1 : 0),context+" scheduled redemption");
            server.tick();
            check(opener.amount(Material.IRON_INGOT) == (allowed[i] ? 3 : 0),context+" inventory");
            var entry = plugin.deliveries.get("gear",hunt.id(),owner.id);
            if (allowed[i]) {
                check(entry != null && entry.recipient().equals(opener.id) && entry.seen(opener.player),context+" receipt");
                check(transport(chest.tracked,true),context+" collected chest still tracked");
            } else {
                check(entry == null && plugin.gearAvailable(owner.id,hunt.id().toString()),context+" denied open consumed gear");
            }
        }
    }

    private void delayedAccess() throws Exception {
        var hunter = new Hunter();
        Hunt hunt = complete(hunter);
        var chest = new Chest(hunt,hunter.id,UUID.randomUUID(),LootCaches.Access.PUBLIC);
        hunter.location = chest.spot;
        check(open(hunter,chest.inventory), "queued public cache open");
        hunter.permitted=false;
        server.tick();
        check(hunter.amount(Material.IRON_INGOT)==0 && plugin.gearAvailable(hunter.id,hunt.id().toString()), "permission lost before payout");
        hunter.permitted=true;
        check(open(hunter,chest.inventory), "queued second cache open");
        var key=MarkAndMantle.guildKey("personal-cache-hunt");
        chest.marker.set(key, org.bukkit.persistence.PersistentDataType.STRING,UUID.randomUUID().toString());
        server.tick();
        check(hunter.amount(Material.IRON_INGOT)==0 && plugin.gearAvailable(hunter.id,hunt.id().toString()), "replacement chest issued stale reward");
        chest.marker.set(key, org.bukkit.persistence.PersistentDataType.STRING,hunt.id().toString());
        check(open(hunter,chest.inventory), "queued open before unload");
        caches.unload(new ChunkUnloadEvent(chest.chunk));
        caches.load(new ChunkLoadEvent(chest.chunk,false));
        server.tick();
        check(hunter.amount(Material.IRON_INGOT)==0 && caches.isRewardInventory(chest.inventory), "stale task touched a new generation");
        check(open(hunter,chest.inventory), "reopen after reload");
        server.tick();
        check(hunter.amount(Material.IRON_INGOT)==3, "fresh claim did not pay");
        System.out.println("PASS deferred cache claim rechecks permission, loaded generation, chest marker and hunt");
    }

    private void reservation(boolean chestFirst) throws Exception {
        Hunter owner = new Hunter(), visitor = new Hunter();
        Hunt hunt = complete(owner);
        Chest chest = new Chest(hunt,owner.id,UUID.randomUUID(),LootCaches.Access.PUBLIC);
        visitor.location = owner.location = chest.spot;
        check(open(visitor,chest.inventory) && server.tasks.size()==1,"public cache claim queued");
        if (chestFirst) server.tick();
        // Invoke the lectern's real staging step at the boundary before its player write.
        var stage = MarkAndMantle.class.getDeclaredMethod("stagePayout",Player.class,Hunt.class);
        stage.setAccessible(true);
        var payout = (DeliveryJournal.Entry)stage.invoke(plugin,owner.player,hunt);
        check(payout != null && count(payout.items(),Material.EMERALD)==2,"ordinary payout");
        check(count(payout.items(),Material.IRON_INGOT)==(chestFirst ? 0 : 3),"lectern gear reservation");
        check(!plugin.gearAvailable(owner.id,hunt.id().toString()),"gear remained available after reservation");
        if (!chestFirst) server.tick();
        check(visitor.amount(Material.IRON_INGOT)==(chestFirst ? 3 : 0),"cache contested payout");
        check(plugin.deliveries.apply(owner.player,payout),"apply reserved payout");
        check(owner.amount(Material.EMERALD)==2 && owner.amount(Material.IRON_INGOT)+visitor.amount(Material.IRON_INGOT)==3,
                "total delivered across chest and lectern");
        var reloaded = new DeliveryJournal(Path.of("deliveries"));
        check((reloaded.get("gear",hunt.id(),owner.id)!=null)==chestFirst,"durable chest reservation");
        check(count(reloaded.get("payout",hunt.id(),owner.id).items(),Material.IRON_INGOT)==(chestFirst ? 0 : 3),
                "durable lectern reservation");
    }

    private enum SignCase { ORIGINAL, EDITED, REPLACED, LEGACY, LEGACY_PUBLIC }

    private void close(Chest chest) {
        var view = stub(InventoryView.class,(m,a) -> m.equals("getTopInventory") ? chest.inventory : unexpected(m));
        caches.close(new InventoryCloseEvent(view));
        server.tick();
    }

    private Chest decorated(SignCase state) throws Exception {
        Hunter owner = new Hunter();
        Hunt hunt = complete(owner);
        Chest chest = new Chest(hunt,owner.id,owner.id,LootCaches.Access.PUBLIC);
        caches.unload(new ChunkUnloadEvent(chest.chunk));
        data.setHunt(owner.id,null);
        chest.lightType = Material.GLOWSTONE;
        chest.signType = Material.SPRUCE_WALL_SIGN;
        var decor = MarkAndMantle.guildKey("cache-decoration");
        if (state == SignCase.LEGACY_PUBLIC) {
            chest.marker.set(MarkAndMantle.guildKey("loot-cache"),PersistentDataType.STRING,"NORTH,1,AIR,AIR,AIR");
            chest.marker.remove(MarkAndMantle.guildKey("personal-cache-hunt"));
            chest.marker.remove(MarkAndMantle.guildKey("solo-cache"));
        } else if (state != SignCase.LEGACY) {
            String identity = UUID.randomUUID().toString();
            var signature = LootCaches.class.getDeclaredMethod("signature",Sign.class);
            signature.setAccessible(true);
            chest.marker.set(decor,PersistentDataType.STRING,identity);
            chest.marker.set(MarkAndMantle.guildKey("cache-sign-state"),PersistentDataType.STRING,(String)signature.invoke(null,chest.sign));
            if (state != SignCase.REPLACED) chest.signTags.put(decor,identity);
            if (state == SignCase.EDITED) chest.backText = "Visitor's note";
        }
        chest.marker.set(NamespacedKey.minecraft("visitor"),PersistentDataType.STRING,"keep");
        caches.load(new ChunkLoadEvent(chest.chunk,false));
        check(caches.isRewardInventory(chest.inventory),"decor fixture must start tracked");
        return chest;
    }

    private void decorations() throws Exception {
        for (SignCase state : SignCase.values()) {
            Chest chest = decorated(state);
            var tagsBefore = Map.copyOf(chest.signTags);
            String textBefore = chest.backText;
            close(chest);
            check(!caches.isRewardInventory(chest.inventory),state+" still tracked");
            if (state == SignCase.ORIGINAL) {
                check(chest.signType==Material.AIR && chest.chestType==Material.AIR && chest.signWrites==1,
                        "intact owned sign and its support should be cleaned");
            } else {
                check(chest.chestType==Material.WAXED_COPPER_CHEST && chest.signType==Material.SPRUCE_WALL_SIGN
                        && chest.signWrites==0 && chest.clears==0 && chest.tileUpdates==1,state+" sign or backing changed");
                check(textBefore.equals(chest.backText) && chest.signTags.equals(tagsBefore),state+" sign metadata changed");
                check(chest.marker.getKeys().equals(Set.of(NamespacedKey.minecraft("visitor"))),state+" chest metadata");
            }
            check(chest.lightType==Material.GLOWSTONE && chest.lightWrites==0,state+" unowned pedestal was changed");
            caches.load(new ChunkLoadEvent(chest.chunk,false));
            check(!caches.isRewardInventory(chest.inventory),state+" retired chest revived after reload");
        }
    }

    /** The real adapter reflects this signature on the registered Nexora plugin. */
    public interface GateProvider extends Plugin {
        boolean hasRegisteredGates(World world, BoundingBox bounds);
    }

    private void deferredCleanup(boolean unavailable) throws Exception {
        Chest chest = decorated(SignCase.ORIGINAL);
        List<BoundingBox> observations = new ArrayList<>();
        String name = unavailable ? "CoreProtect" : "Nexora";
        Plugin provider = unavailable ? stub(Plugin.class,(m,a) -> m.equals("isEnabled") ? false : unexpected(m)) :
                stub(GateProvider.class,(m,a) -> switch(m) {
                    case "isEnabled" -> true;
                    case "hasRegisteredGates" -> {
                        check(a[0]==chest.world,"wrong cache world");
                        var bounds = (BoundingBox)a[1];
                        observations.add(bounds);
                        yield bounds.contains(4.5,64.5,3.5); // Only the sign is in the gate.
                    }
                    default -> unexpected(m);
                });
        server.plugins.put(name,provider);
        try { close(chest); } finally { server.plugins.remove(name); }
        if (unavailable) {
            check(!caches.isRewardInventory(chest.inventory) && chest.chestType == Material.AIR && chest.signType == Material.AIR
                    && chest.lightType == Material.GLOWSTONE, "CoreProtect outage delayed owned cache cleanup");
            return;
        }
        check(observations.stream().anyMatch(box -> box.contains(4.5,63.5,4.5)
                && box.contains(4.5,64.5,4.5)), "gate did not receive the full footprint");
        check(caches.isRewardInventory(chest.inventory) && chest.chestType==Material.WAXED_COPPER_CHEST
                && chest.signWrites==0 && chest.lightWrites==0 && chest.tileUpdates==0 && chest.clears==0,
                name+" denial modified the cache");
        caches.unload(new ChunkUnloadEvent(chest.chunk));
        caches.load(new ChunkLoadEvent(chest.chunk,false));
        close(chest);
        check(!caches.isRewardInventory(chest.inventory) && chest.chestType==Material.AIR && chest.signType==Material.AIR
                && chest.lightType==Material.GLOWSTONE,name+" clear retry failed");
    }

    private final class PlacementArea {
        private final Map<GuildData.Point,Block> blocks = new HashMap<>();
        boolean surveyed, changed;
        int checks;
        final World world = stub(World.class,(m,a) -> switch(m) {
            case "getUID" -> server.worldId;
            case "getName" -> "cache-placement";
            case "getWorldBorder" -> stub(org.bukkit.WorldBorder.class,
                    (method, args) -> method.equals("isInside") ? true : unexpected(method));
            case "isChunkLoaded" -> true;
            case "getMinHeight" -> -64;
            case "getMaxHeight" -> 320;
            case "getBlockAt" -> block((int)a[0],(int)a[1],(int)a[2]);
            case "getNearbyEntities" -> {
                // The initial region check has passed. New protection arrives during the final terrain check.
                if (surveyed) changed = true;
                yield List.of();
            }
            default -> unexpected(m);
        });

        private Block block(int x,int y,int z) {
            return blocks.computeIfAbsent(new GuildData.Point(x,y,z),ignored -> stub(Block.class,(m,a) -> switch(m) {
                case "getWorld" -> world;
                case "getX" -> x;
                case "getY" -> y;
                case "getZ" -> z;
                case "getType" -> y<=63 ? Material.STONE : Material.AIR;
                case "getRelative" -> {
                    var face = (BlockFace)a[0];
                    yield block(x+face.getModX(),y+face.getModY(),z+face.getModZ());
                }
                default -> throw new AssertionError("Placement entered protected world operation "+m);
            }));
        }
    }

    private void latePlacementVeto(boolean outage) throws Exception {
        Hunter hunter = new Hunter();
        Hunt hunt = complete(hunter);
        PlacementArea area = new PlacementArea();
        hunter.location = new Location(area.world,8.5,64,8.5);
        int[] unavailableChecks = {0};
        server.plugins.put("Nexora",stub(GateProvider.class,(m,a) -> switch(m) {
            case "isEnabled" -> {
                if (outage && area.changed) { unavailableChecks[0]++; yield false; }
                yield true;
            }
            case "hasRegisteredGates" -> {
                var bounds = (BoundingBox)a[1];
                check(bounds.getHeight()==2 && bounds.getWidthX()*bounds.getWidthZ()==2,"wrong placement footprint");
                area.surveyed = true;
                area.checks++;
                yield area.changed;
            }
            default -> unexpected(m);
        }));
        try { caches.placePersonal(hunter.player,hunt); } finally { server.plugins.remove("Nexora"); }
        check(area.changed && (outage ? unavailableChecks[0]>0 : area.checks>=2) && plugin.gearAvailable(hunter.id,hunt.id().toString())
                && hunter.amount(Material.IRON_INGOT)==0,"late protection change ignored or equipment consumed");
    }

    private static final class Slip {
        final UUID id = UUID.randomUUID();
        final Map<Object,Object> values = new HashMap<>();
        boolean removed, unlimited = true;
        int age = 200, delay;
        final Item item = stub(Item.class,(m,a) -> switch(m) {
            case "getUniqueId" -> id;
            case "getPersistentDataContainer" -> tags(values);
            case "isValid" -> !removed;
            case "remove" -> { removed=true; yield null; }
            case "isUnlimitedLifetime" -> unlimited;
            case "setUnlimitedLifetime" -> { unlimited=(boolean)a[0]; yield null; }
            case "setTicksLived" -> { age=(int)a[0]; yield null; }
            case "setPickupDelay" -> { delay=(int)a[0]; yield null; }
            default -> unexpected(m);
        });
        Slip(UUID owner, UUID hunt) {
            if (owner!=null) values.put(MarkAndMantle.guildKey("gear-entitlement-owner"),owner.toString());
            if (hunt!=null) values.put(MarkAndMantle.guildKey("personal-cache-hunt"),hunt.toString());
        }
    }

    private static final class FeedbackInterrupted extends RuntimeException {}

    private void claimAtLectern(Hunter hunter,Hunt hunt) throws Exception {
        // This fixture has no saved map or native sound registry. Interrupt at the final location
        // lookup for celebration effects and assert the preceding durable turn-in and slip removal.
        var singleton = field(Bukkit.class,"server");
        var previous = Bukkit.getServer();
        hunter.interruptFeedback = true;
        try {
            singleton.set(null,stub(Server.class,(m,a) -> switch(m) {
                case "getSpawnRadius" -> 0;
                case "getMap" -> null;
                case "getMinecraftVersion" -> previous.getMinecraftVersion();
                case "getBukkitVersion" -> previous.getBukkitVersion();
                case "getVersion" -> previous.getVersion();
                default -> unexpected(m);
            }));
            var claim = MarkAndMantle.class.getDeclaredMethod("claim",Player.class,Hunt.class);
            claim.setAccessible(true);
            try { claim.invoke(plugin,hunter.player,hunt); }
            catch (java.lang.reflect.InvocationTargetException failure) {
                if (!(failure.getCause() instanceof FeedbackInterrupted)) throw failure;
            }
        } finally {
            singleton.set(null,previous);
            hunter.interruptFeedback=false;
        }
    }

    private void damagedSlips() throws Exception {
        Hunter hunter = new Hunter();
        Hunt hunt = complete(hunter);
        var ownerKey = MarkAndMantle.guildKey("gear-entitlement-owner");
        var huntKey = MarkAndMantle.guildKey("personal-cache-hunt");
        var privateKey = MarkAndMantle.guildKey("private-loot-owner");
        var chunk = stub(Chunk.class,(m,a) -> server.world);
        List<Slip> damaged = new ArrayList<>();
        for (boolean loadFirst : List.of(false,true)) {
            for (var key : List.of(ownerKey,huntKey,privateKey)) {
                for (Object invalid : List.of("", "broken-uuid", "1-1-1-1-1", "z".repeat(36), 37)) {
                    Slip slip = new Slip(hunter.id,hunt.id());
                    if (loadFirst) {
                        // The previously valid slip was indexed before its metadata was damaged.
                        caches.loadItems(new EntitiesLoadEvent(chunk,List.of(slip.item)));
                    }
                    if (invalid.equals("") && !key.equals(privateKey)) slip.values.remove(key);
                    else slip.values.put(key,invalid);
                    Map<Object,Object> original = Map.copyOf(slip.values);
                    if (loadFirst) {
                        caches.loadItems(new EntitiesLoadEvent(chunk,List.of(slip.item)));
                        check(!slip.removed && slip.values.equals(original),"load discarded damaged "+key);
                    }
                    var pickup = new EntityPickupItemEvent(hunter.player,slip.item,0);
                    caches.privatePickup(pickup);
                    check(pickup.isCancelled() && !slip.removed && slip.delay>0 && !slip.unlimited
                            && slip.values.equals(original),"damaged "+key+" / "+invalid+" physical item or tags changed");
                    slip.age=123;
                    caches.privatePickup(new EntityPickupItemEvent(hunter.player,slip.item,0));
                    check(slip.age==123 && !slip.removed,"damaged finite slip age reset on repeated pickup");
                    damaged.add(slip);
                }
            }
        }
        // Recovery alone must make an old damaged slip despawnable, even if no one ever touches it.
        Slip loaded = new Slip(hunter.id,null);
        caches.loadItems(new EntitiesLoadEvent(chunk,List.of(loaded.item)));
        check(!loaded.removed && !loaded.unlimited,"partial slip remained immortal on load");
        check(hunter.amount(Material.IRON_INGOT)==0 && plugin.gearAvailable(hunter.id,hunt.id().toString())
                && plugin.deliveries.get("gear",hunt.id(),hunter.id)==null,"damaged slips consumed a live entitlement");
        // Ordinary items and old owner-bound gear from before claim slips keep their vanilla pickup semantics.
        Slip ordinary = new Slip(null,null), oldGear = new Slip(null,null);
        oldGear.values.put(privateKey,hunter.id.toString());
        caches.loadItems(new EntitiesLoadEvent(chunk,List.of(oldGear.item,ordinary.item)));
        for (Slip item : List.of(oldGear,ordinary)) {
            var pickup = new EntityPickupItemEvent(hunter.player,item.item,0);
            caches.privatePickup(pickup);
            check(!pickup.isCancelled() && !item.removed && item.age==200,"unmarked or legacy gear intercepted");
        }
        var blocked = new EntityPickupItemEvent(new Hunter().player,oldGear.item,0);
        caches.privatePickup(blocked);
        check(blocked.isCancelled(),"unauthorized legacy private gear pickup");
        // UUID case is immaterial. Redeeming a genuine claim must leave damaged items physically intact.
        Slip valid = new Slip(hunter.id,hunt.id());
        valid.values.put(huntKey,hunt.id().toString().toUpperCase(Locale.ROOT));
        valid.values.put(ownerKey,hunter.id.toString().toUpperCase(Locale.ROOT));
        caches.loadItems(new EntitiesLoadEvent(chunk,List.of(valid.item)));
        check(!valid.removed,"valid uppercase claim retired as stale");
        var pickup = new EntityPickupItemEvent(hunter.player,valid.item,0);
        caches.privatePickup(pickup);
        check(pickup.isCancelled() && valid.removed && hunter.amount(Material.IRON_INGOT)==3
                && damaged.stream().noneMatch(slip -> slip.removed),"valid claim or malformed-slip untracking failed");
        Slip stale = new Slip(hunter.id,hunt.id());
        var stalePickup = new EntityPickupItemEvent(hunter.player,stale.item,0);
        caches.privatePickup(stalePickup);
        check(stalePickup.isCancelled() && stale.removed && hunter.amount(Material.IRON_INGOT)==3,
                "valid stale slip on first pickup was retained or paid twice");
    }

    private void slips() throws Exception {
        Hunter first = new Hunter(), second = new Hunter(), outsider = new Hunter();
        Hunt shared = complete(first);
        // The two completed party records have the same hunt ID and independent claims.
        data.setHunt(first.id,null);
        data.setParty(first.id,Set.of(first.id,second.id));
        var active = new Hunt(shared.id(),shared.hall(),shared.rank(),shared.contract(),0,0,80,-1,null,null,null,false,false);
        data.setHunt(first.id,active);
        var gear = List.<ItemStack>of(new DeliveryCheck.Stack(Material.IRON_INGOT,3));
        data.completeParty(first.id,active.finish(),Set.of(first.id,second.id),Map.of(first.id,gear,second.id,gear),DeliveryCheck.round(active));
        Slip live = new Slip(first.id,shared.id()), duplicate = new Slip(first.id,shared.id());
        Slip unloaded = new Slip(first.id,shared.id()), other = new Slip(second.id,shared.id());
        Slip stale = new Slip(first.id,UUID.randomUUID()), ordinary = new Slip(null,null);
        Slip partial = new Slip(null,shared.id());
        var chunk = stub(Chunk.class,(m,a) -> server.world);
        var load = new EntitiesLoadEvent(chunk,List.of(live.item,duplicate.item,unloaded.item,other.item,
                stale.item,ordinary.item,partial.item));
        caches.loadItems(load);
        check(stale.removed && !live.removed && !other.removed && !live.unlimited && live.age==1,"loaded stale/live slips");
        check(!ordinary.removed && ordinary.age==200 && !partial.removed,"unmarked/partial item modified");
        live.values.put(MarkAndMantle.guildKey("private-loot-owner"),first.id.toString());
        var denied = new EntityPickupItemEvent(outsider.player,live.item,0);
        caches.privatePickup(denied);
        check(denied.isCancelled() && !live.removed && outsider.amount(Material.IRON_INGOT)==0,"private slip leaked reward");
        Arrays.fill(first.slots,new DeliveryCheck.Stack(Material.STONE,64));
        var full = new EntityPickupItemEvent(first.player,live.item,0);
        caches.privatePickup(full);
        check(full.isCancelled() && !live.removed && live.delay>0 && plugin.gearAvailable(first.id,shared.id().toString()),
                "unsuccessful claim retired the live slip");
        caches.unloaded(new EntityRemoveEvent(unloaded.item,EntityRemoveEvent.Cause.UNLOAD));
        first.slots[0]=null;
        check(plugin.redeemGear(first.player,first.id,shared.id().toString()),"first real gear delivery");
        check(live.removed && duplicate.removed && !unloaded.removed && !other.removed
                && first.amount(Material.IRON_INGOT)==3,"loaded retirement crossed owner or chunk boundary");
        caches.loadItems(new EntitiesLoadEvent(chunk,List.of(unloaded.item,other.item)));
        check(unloaded.removed && !other.removed && plugin.gearAvailable(second.id,shared.id().toString()),
                "stale slip survived chunk reload or peer lost gear");
        // A vanilla pickup of a late duplicate must neither transfer the paper nor pay again.
        var raced = new EntityPickupItemEvent(first.player,unloaded.item,0);
        caches.privatePickup(raced);
        check(raced.isCancelled() && first.amount(Material.IRON_INGOT)==3,"late pickup duplicated already-paid gear");
        claimAtLectern(second,data.hunts.get(second.id));
        check(other.removed && !data.hunts.containsKey(second.id) && second.amount(Material.IRON_INGOT)==3
                && second.amount(Material.EMERALD)==2,"lectern claim left a loaded slip or wrong balances");
        Slip afterRestart = new Slip(second.id,shared.id());
        caches.loadItems(new EntitiesLoadEvent(chunk,List.of(afterRestart.item,ordinary.item)));
        check(afterRestart.removed && !ordinary.removed,"late slip survived a completed lectern payout");
    }

    private void recoveryCommand() throws Exception {
        // Use a writable flat Paper fixture for the command, chest, sign, right-click and cleanup.
        var w = new BoardWorld();
        w.flatTerrain = true;
        var owner = new Hunter();
        var visitor = new Hunter();
        owner.location = visitor.location = new Location(w.world, 40.5, 128, 40.5);
        w.players.add(owner.player);
        w.players.add(visitor.player);
        var messages = new ArrayList<String>();
        boolean[] permitted = {false};
        var sender = stub(org.bukkit.command.ConsoleCommandSender.class, (m,a) -> switch (m) {
            case "hasPermission" -> permitted[0];
            case "sendMessage" -> messages.add(a[0].toString());
            default -> unexpected(m);
        });
        java.util.function.BiConsumer<String,String> command = (line, expected) -> {
            messages.clear();
            plugin.onCommand(sender, null, "mam", ("bounty rewardchest" + (line.isEmpty() ? "" : " " + line)).split(" "));
            check(messages.stream().anyMatch(m -> m.contains(expected)), line + " returned " + messages);
        };
        command.accept(owner.name, "permission");
        check(!plugin.onTabComplete(sender,null,"mam",new String[]{"bounty","reward"}).contains("rewardchest"), "exposed admin action");
        permitted[0] = true;
        check(plugin.onTabComplete(sender,null,"mam",new String[]{"bounty","reward"}).contains("rewardchest"), "missing admin completion");
        command.accept("", "Use /mam bounty rewardchest");
        command.accept(UUID.randomUUID().toString(), "online");
        command.accept(owner.name, "no completed bounty");
        var hunt = complete(owner);
        var id = hunt.id().toString();
        owner.receipts.set(MarkAndMantle.guildKey("last-personal-gear"), PersistentDataType.STRING, id);
        command.accept(owner.name, "already claimed");
        owner.receipts.remove(MarkAndMantle.guildKey("last-personal-gear"));
        w.plugins.put("Nexora", stub(Plugin.class, (m,a) -> m.equals("isEnabled") ? false : unexpected(m)));
        command.accept(owner.name, "Could not place");
        check(w.writes == 0 && plugin.gearAvailable(owner.id,id), "protected placement consumed gear");
        w.plugins.clear();
        command.accept(owner.name, "Placed A-rank");
        check(owner.chat.stream().anyMatch(m -> m.contains("Placed A-rank") && m.contains("willowmere at")), "hunter missing coordinates");
        var point = w.cells.entrySet().stream().filter(e -> e.getValue().shape.getMaterial() == Material.WAXED_COPPER_CHEST)
                .map(Map.Entry::getKey).findFirst().orElseThrow();
        int writes = w.writes;
        command.accept(owner.id.toString(), "Existing A-rank");
        check(w.writes == writes, "repeated command placed another chest");
        var inventory = ((Container)w.block(point).getState()).getInventory();
        owner.location = visitor.location = new Location(w.world,point.x(),point.y(),point.z());
        check(open(visitor,inventory) && visitor.amount(Material.IRON_INGOT) == 0, "visitor took personal recovery gear");
        check(open(owner,inventory) && owner.amount(Material.IRON_INGOT) == 3, "owner did not receive original gear");
        command.accept(owner.name, "already claimed");
        var stored = new DeliveryJournal(Path.of("deliveries")).get("gear",hunt.id(),owner.id);
        check(stored != null && stored.recipient().equals(owner.id) && stored.items().getFirst().getAmount() == 3, "durable gear receipt");
        var empty = new Hunter();
        w.players.add(empty.player);
        var active = new Hunt(UUID.randomUUID(), "hall", Rank.D, hunt.contract(),0,0,80,-1,null,null,null,false,false);
        data.setHunt(empty.id,active);
        command.accept(empty.name, "no completed bounty");
        data.completeSolo(empty.id,active.finish(),List.of(),DeliveryCheck.round(active));
        command.accept(empty.name, "no saved equipment");
        var leader = new Hunter();
        var ally = new Hunter();
        w.players.add(leader.player);
        w.players.add(ally.player);
        ally.location = new Location(w.world, 100.5,128,100.5);
        var roster = Set.of(leader.id, ally.id);
        data.setParty(leader.id,roster);
        var partyHunt = new Hunt(UUID.randomUUID(),"hall",Rank.S,hunt.contract(),0,0,80,-1,null,null,null,false,false);
        data.setHunt(leader.id,partyHunt);
        data.completeParty(leader.id,partyHunt.finish(),roster,Map.of(leader.id,List.of(),
                ally.id,List.of(new DeliveryCheck.Stack(Material.IRON_INGOT,7))),DeliveryCheck.round(partyHunt));
        command.accept(leader.name, "no saved equipment");
        command.accept(ally.name, "Placed S-rank");
        var partyChest = w.cells.entrySet().stream().filter(e -> e.getValue().shape.getMaterial() == Material.WAXED_COPPER_CHEST
                && e.getKey().x() > 80).map(Map.Entry::getKey).findFirst().orElseThrow();
        ally.location = new Location(w.world,partyChest.x(),partyChest.y(),partyChest.z());
        check(open(ally,((Container)w.block(partyChest).getState()).getInventory()) && ally.amount(Material.IRON_INGOT) == 7,
                "party member did not receive their personal equipment");
        System.out.println("PASS admin chest recovery by name and UUID, personal solo and party gear, duplicate requests, durable reservations, missing and empty rolls");
    }

    @SuppressWarnings("unchecked")
    private void interruptedShutdown() throws Exception {
        Path checkpoint = Path.of("shutdown-checkpoint.yml");
        var subject = new MarkAndMantle();
        var guild = new GuildData(checkpoint, Map.of());
        var cache = new LootCaches(subject, new StructureProtection(subject));
        field(MarkAndMantle.class, "lootCaches").set(subject, cache);
        field(MarkAndMantle.class, "encounters").set(subject, new Encounters(subject, guild, 30, null, cache));
        var displays = (Map<Block,org.bukkit.entity.BlockDisplay>) field(LootCaches.class, "pedestals").get(cache);
        displays.put(null, stub(org.bukkit.entity.BlockDisplay.class, (method, args) -> {
            throw new IllegalStateException("simulated display removal failure");
        }));
        subject.onDisable();
        check(Files.isRegularFile(checkpoint) && new GuildData(checkpoint, Map.of()).hunts.isEmpty(),
                "reward-display failure skipped the final encounter checkpoint");
        System.out.println("PASS final encounter checkpoint survives an earlier reward-display shutdown failure");
    }

    public static void main(String[] args) throws Exception {
        Files.writeString(Path.of("config.yml"),"bounties:\n  loot-cache:\n    access: OWNER_ONLY\n",StandardOpenOption.CREATE_NEW);
        CacheCheck test = new CacheCheck();
        test.policies(LootCaches.Access.OWNER_ONLY,new boolean[]{true,false,false});
        test.policies(LootCaches.Access.PARTICIPANTS,new boolean[]{true,true,false});
        test.policies(LootCaches.Access.PUBLIC,new boolean[]{true,true,true});
        test.delayedAccess();
        test.reservation(true);
        test.reservation(false);
        test.decorations();
        test.deferredCleanup(false);
        test.deferredCleanup(true);
        test.latePlacementVeto(false);
        test.latePlacementVeto(true);
        test.damagedSlips();
        System.out.println("PASS damaged claim IDs on load and pickup, finite lifetime, retained items and legacy private gear");
        test.slips();
        test.recoveryCommand();
        test.interruptedShutdown();
        System.out.println("PASS cache ownership, current claim retry, cleanup during CoreProtect outage and stale claim slips");
        System.out.println("PASS cache transport, 9 player access cases, ordinary chests, chest-first and lectern-first reservations");
    }
}
