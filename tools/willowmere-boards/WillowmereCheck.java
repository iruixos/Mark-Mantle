package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.Event.Result;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.LecternInventory;
import org.bukkit.persistence.PersistentDataType;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.*;

import static com.iruixos.markandmantle.FixtureServer.*;

/** Read yesterday's actual registry, journal and undo file in today's plugin. */
public final class WillowmereCheck {
    static final UUID OWNER = new UUID(3,4);
    static final String PROFILE = "mangrove-swamp";
    static final Path DIR = Path.of(".").toAbsolutePath();
    static final Path STATE = DIR.resolve("guild-state.yml");
    static final Path UNDO = DIR.resolve("home.dat.gz");
    static final Path INTENT = DIR.resolve("home.pending");

    static Hall hall(HallBuilder.Facing facing) {
        return new Hall("home","Willowmere",PROFILE,BoardWorld.ID,-16,70,-19,facing,HallLayout.WILLOWMERE);
    }

    static GuildData reload() throws Exception {
        return new GuildData(STATE,Map.of(PROFILE,Map.of()));
    }

    static void writeOld(BoardWorld world, Hall hall) throws Exception {
        check(hall.localLectern(Rank.S).equals(new Point(-8,6,21)), "writer must run against dev.22");
        var data=reload();
        data.addHall(hall);
        var contract=new Contract("Tracker","Reeds",EntityType.HUSK,List.of(new Prize(Material.EMERALD,1)),
                new CombatLoadout(null,null,null,null,Map.of()),"swamp:tracker",List.of(),1,1);
        data.setHunt(OWNER,new Hunt(new UUID(1,2),hall.id(),Rank.B,contract,40,40,60,10,null,null,null,false,false));
        new HallJournal(hall,HallJournal.Action.REMOVE).write(INTENT);
        var blueprint=HallBuilder.blueprint(hall);
        var blocks=new LinkedHashMap<Point,BlockData>();
        var before=new HashMap<Point,String>();
        // Simulate the actual subset of terrain edits around the two old board assemblies.
        for (Rank rank : List.of(Rank.B,Rank.S)) {
            Point local=hall.localLectern(rank);
            for(int z=local.z()-1;z<=local.z()+1;z++) for(int x=-9;x<=-8;x++) for(int y=6;y<=9;y++) {
                Point p=hall.at(new Point(x,y,z));
                if (blueprint.containsKey(p)) {
                    blocks.put(p,blueprint.get(p));
                    before.put(p,p.equals(hall.lectern(Rank.B)) ? "minecraft:stone" : "minecraft:air");
                }
            }
        }
        // Already empty at the future S board. The original B destination was cleared during grading.
        Point b=hall.at(new Point(8,1,12));
        blocks.put(b,world.data(Material.AIR));
        before.put(b,"minecraft:dirt");
        HallRemoval.prepare(UNDO,new HallBuilder.Plan(hall,blocks,before,0,0,List.of(),List.of()));
    }

    static Field field(String name) throws Exception {
        var f=MarkAndMantle.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    static Method method(String name) {
        return Arrays.stream(MarkAndMantle.class.getDeclaredMethods()).filter(m -> m.getName().equals(name))
                .peek(m -> m.setAccessible(true)).findFirst().orElseThrow();
    }

    static MarkAndMantle start(GuildData data) throws Exception {
        var plugin=new MarkAndMantle();
        try { field("hallWork").set(plugin, HallWork.INLINE); }
        catch (NoSuchFieldException legacy) { /* RC16 executes its hall work directly. */ }
        field("data").set(plugin,data);
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled", false);
        field("bountyStructures").set(plugin,new BountyStructures(plugin,data));
        field("hallProtection").set(plugin,new HallProtection(false,inv -> false));
        method("startHalls").invoke(plugin);
        return plugin;
    }

    static void populate(BoardWorld world, Hall hall) {
        world.cells.clear();
        HallBuilder.blueprint(hall).forEach((p,shape) -> world.cells.put(p,world.new Cell(shape)));
        // Exercise a pending board migration independently of the decorative fixture batches.
        for (var fixture : hall.layout().style.fixtures) {
            world.block(hall.at(fixture.position())).getChunk().getPersistentDataContainer().set(
                    HallStyle.marker(hall, fixture.position()), PersistentDataType.BYTE, (byte) 1);
        }
        for (Rank rank:Rank.values()) {
            HallBuilder.stockBoard(world.world,hall,rank);
            HallBuilder.sign(world.world,hall.rankSign(rank),"",rank+"-Rank","Bounties");
        }
    }

    static Object station(MarkAndMantle plugin, BoardWorld world, Point p) throws Exception {
        return method("station").invoke(plugin,world.block(p));
    }

    static long chunkKey(Point p) { return Chunk.getChunkKey(p.x() >> 4,p.z() >> 4); }

    static void load(MarkAndMantle plugin, BoardWorld world, Point point) {
        world.unloaded.remove(chunkKey(point));
        plugin.updateHallChunk(new ChunkLoadEvent(world.chunk(point.x() >> 4,point.z() >> 4),false));
    }

    static void guards(BoardWorld w, Hall hall, HallBoardUpdate update) {
        var dest=update.newHall.lectern(Rank.B);
        var old=hall.lectern(Rank.S);
        var sign=hall.rankSign(Rank.B);
        var banner=hall.at(new Point(-9,9,17));
        var playerTag=NamespacedKey.minecraft("player");
        w.cell(banner).tags.set(playerTag,PersistentDataType.BYTE,(byte)1);
        check(banner.equals(update.conflict(w.world,false)), "preserve banner PDC");
        w.cell(banner).tags.remove(playerTag);
        w.cell(banner).patterns = hall.layout().style.patterns();
        check(banner.equals(update.conflict(w.world,false)), "preserve a player's patterned rank banner");
        w.cell(banner).patterns = List.of();
        w.cell(sign).text.get(Side.BACK).set(0,net.kyori.adventure.text.Component.text("Property"));
        check(sign.equals(update.conflict(w.world,false)), "preserve custom sign back");
        w.cell(sign).text.get(Side.BACK).set(0,net.kyori.adventure.text.Component.empty());
        var book=w.cell(old).book;
        w.cell(old).book=HallBuilder.boardBook(hall,Rank.D);
        check(old.equals(update.conflict(w.world,false)), "preserve different book");
        w.cell(old).book=null;
        check(old.equals(update.conflict(w.world,false)), "unmarked empty original");
        w.cell(old).book=book;
        w.cells.put(dest,w.new Cell(w.data(Material.BARREL)));
        check(dest.equals(update.conflict(w.world,false)), "preserve occupied destination");
        w.cells.remove(dest);
        var plinth=hall.at(new Point(9,1,12));
        w.cells.put(plinth,w.new Cell(w.data(Material.MANGROVE_PLANKS)));
        check(plinth.equals(update.conflict(w.world,false)), "unmarked player plinth matching new layout");
        w.cells.remove(plinth);
        check(update.conflict(w.world,false)==null, "clean preflight");
    }

    static void events(MarkAndMantle plugin, BoardWorld w, Hall old, Hall hall) throws Exception {
        UUID visitorId=UUID.randomUUID();
        Player visitor=stub(Player.class,(m,a) -> switch (m) {
            case "getUniqueId" -> visitorId;
            case "hasPermission" -> false;
            case "sendMessage" -> null;
            default -> unexpected(m);
        });
        var rules=(HallProtection)field("hallProtection").get(plugin);
        for (Rank rank : Rank.values()) {
            Point p=hall.lectern(rank);
            var block=w.block(p);
            var click=new PlayerInteractEvent(visitor,Action.RIGHT_CLICK_BLOCK,null,block,BlockFace.UP,EquipmentSlot.HAND);
            rules.interact(click);
            check(click.useInteractedBlock()!=Result.DENY,"visitor lectern service");
            plugin.lectern(click);
            check(click.useInteractedBlock()==Result.DENY,"station routed");
            var lectern = (Lectern) block.getState();
            var take = new PlayerTakeLecternBookEvent(visitor, (LecternInventory) lectern.getInventory(), lectern);
            plugin.takeBook(take);
            check(take.isCancelled(),"mapped book guard");
            var label=new SignChangeEvent(w.block(hall.rankSign(rank)),visitor,List.of(),Side.FRONT);
            rules.sign(label);
            check(label.isCancelled(),"sign edit guard");
            check(w.cell(p).book.equals(HallBuilder.boardBook(hall,rank)), "generated book " + rank);
            check(HallBoardUpdate.isBoardSign((Sign)w.block(hall.rankSign(rank)).getState(),rank),"generated label "+rank);
        }
        for (Rank moved:List.of(Rank.B,Rank.S)) {
            var retired=w.block(old.lectern(moved));
            var current=w.block(hall.lectern(moved));
            var blast=new ArrayList<>(List.of(retired,current));
            plugin.entityExplosion(new EntityExplodeEvent(null,new Location(w.world,0,0,0),blast,1,ExplosionResult.DESTROY));
            check(blast.equals(List.of(retired)), "explosion index still at old station");
            var legacyBreak=new BlockBreakEvent(retired,visitor);
            plugin.breakLectern(legacyBreak);
            check(!legacyBreak.isCancelled(),"retired station break lookup");
            var currentBreak=new BlockBreakEvent(current,visitor);
            plugin.breakLectern(currentBreak);
            check(currentBreak.isCancelled(),"current station break lookup");
        }
    }

    @SuppressWarnings("unchecked")
    static void verify(BoardWorld w, Hall fresh) throws Exception {
        var data=reload();
        Hall old=data.halls.get("home");
        check(old.boardVersion()==1 && fresh.boardVersion()==2 && old.blockRecordIdentity().equals(fresh.blockRecordIdentity()),"identity");
        check(HallJournal.read(INTENT).hall().equals(old),"dev.22 operation journal");
        HallRemoval.verifyRecord(UNDO,fresh);
        var update=new HallBoardUpdate(old);
        Point b=fresh.lectern(Rank.B),s=fresh.lectern(Rank.S);
        check(b.equals(old.at(new Point(8,1,12))) && s.equals(old.at(new Point(-8,6,19))),"new board positions");
        populate(w,old);
        guards(w,old,update);

        w.unloaded.add(chunkKey(b));
        var plugin=start(data);
        Object oldStation=station(plugin,w,old.lectern(Rank.B));
        check(oldStation!=null && station(plugin,w,b)==null && w.saves==0,"keep old index until all chunks load");
        // Blank sign produced after its new block data reached the world. Restart with the old registry.
        Point newSign=fresh.rankSign(Rank.B);
        var unavailable = stub(org.bukkit.plugin.Plugin.class,(m,a) -> m.equals("isEnabled") ? false : unexpected(m));
        w.afterSave = () -> w.plugins.put("WorldGuard", unavailable);
        int beforeClaim = w.writes;
        load(plugin,w,b);
        check(w.writes == beforeClaim && data.halls.get("home").equals(old),"claim during marker flush was ignored");
        w.afterSave = () -> {};
        w.plugins.clear();
        w.interruptTile=newSign;
        check(w.delayed.size()==1,"expected one retained board operation");
        w.delayed.removeFirst().run();
        check(reload().halls.get("home").equals(old) && w.cell(newSign).shape.getMaterial()==Material.MANGROVE_WALL_SIGN
                && HallBoardUpdate.markers(w.world,old).has(HallBoardUpdate.marker(old)), "recoverable partial update");
        // The same interrupted state is safely removable, including terrain under both board layouts.
        var saved=new HashMap<>(w.cells);
        HallRemoval.Result partial=HallRemoval.undo(UNDO,w.world,old,false);
        check(partial.skipped()==0 && w.block(old.lectern(Rank.B)).getType()==Material.STONE
                && w.block(b).getType()==Material.DIRT,"undo mixed migration");
        w.cells.clear();
        w.cells.putAll(saved);

        // A player edit after interruption must still block recovery. An old lookup remains active while deferred.
        w.cell(newSign).text.get(Side.BACK).set(2,net.kyori.adventure.text.Component.text("Stop"));
        data=reload();
        plugin=start(data);
        check(data.halls.get("home").equals(old),"keep edited mixed state");
        oldStation=station(plugin,w,old.lectern(Rank.B));
        Map<UUID,Object> pending=(Map<UUID,Object>)field("pendingStations").get(plugin);
        var accepting=(Map<UUID,UUID>)field("accepting").get(plugin);
        pending.put(OWNER,oldStation);
        accepting.put(OWNER,UUID.randomUUID());
        var offers=(Map<UUID,List<Object>>)field("offers").get(plugin);
        var offerType=Arrays.stream(MarkAndMantle.class.getDeclaredClasses()).filter(c -> c.getSimpleName().equals("Offer"))
                .findFirst().orElseThrow().getDeclaredConstructors()[0];
        offerType.setAccessible(true);
        UUID browsing=UUID.randomUUID();
        offers.put(browsing,List.of(offerType.newInstance(UUID.randomUUID(),oldStation,data.hunts.get(OWNER).contract(),1L,10L,null)));
        w.cell(newSign).text.get(Side.BACK).set(2,net.kyori.adventure.text.Component.empty());

        // Physical move committed, registry move failed. Keep old sessions until registry publication.
        var backup=Files.move(STATE,DIR.resolve("old-state.yml"));
        Files.createDirectory(STATE);
        try {
            load(plugin,w,newSign);
            check(data.halls.get("home").equals(old) && accepting.containsKey(OWNER),"failed registry publication");
            update.verifyApplied(w.world);
        } finally {
            Files.delete(STATE);
            Files.move(backup,STATE);
        }
        int afterMove=w.writes;
        load(plugin,w,newSign);
        check(w.writes==afterMove && offers.isEmpty(),"completed blocks rewritten or retired offers still valid");
        check(data.halls.get("home").equals(fresh) && reload().halls.get("home").equals(fresh),"committed registry and reload");
        check(pending.isEmpty() && accepting.isEmpty() && station(plugin,w,old.lectern(Rank.B))==null
                && station(plugin,w,old.lectern(Rank.S))==null,"retired station lookup/search");
        Object newStation=station(plugin,w,b);
        check((boolean)method("matches").invoke(null,reload().hunts.get(OWNER),newStation),"dev.22 active hunt at new B board");
        var at=MarkAndMantle.class.getDeclaredMethod("atStation",Location.class,newStation.getClass());
        at.setAccessible(true);
        var position=Encounters.pointLocation(w.world,b);
        check(!(boolean)at.invoke(plugin,position,oldStation) && (boolean)at.invoke(plugin,position,newStation),"session identity");
        events(plugin,w,old,fresh);
        var visitor = stub(Player.class,(m,a) -> switch(m) {
            case "getWorld" -> w.world;
            case "getLocation" -> position;
            case "getUniqueId" -> browsing;
            case "sendMessage" -> null;
            default -> unexpected(m);
        });
        var choice = UUID.randomUUID();
        offers.put(browsing,List.of(offerType.newInstance(choice,newStation,data.hunts.get(OWNER).contract(),
                1L,Long.MAX_VALUE,null)));
        check(plugin.canReturnToBoard(visitor),"current visitor can reopen");
        w.plugins.put("WorldGuard",unavailable);
        check(!plugin.canReturnToBoard(visitor),"retained board offer bypassed protection outage");
        method("bookAction").invoke(plugin,visitor,"accept",choice.toString());
        check(!accepting.containsKey(browsing),"offered contract accepted despite lost board access");
        w.plugins.clear();
        int writes=w.writes,saves=w.saves;
        start(reload());
        check(writes==w.writes && saves==w.saves,"committed reload repeated migration");

        w.cell(s).book=HallBuilder.boardBook(fresh,Rank.A);
        var changed=fresh.rankSign(Rank.B);
        w.cell(changed).text.get(Side.FRONT).set(0,net.kyori.adventure.text.Component.text("Mine"));
        var undo=HallRemoval.undo(UNDO,w.world,fresh,false);
        check(undo.skipped()==2 && w.block(b).getType()==Material.DIRT
                && w.block(old.lectern(Rank.B)).getType()==Material.STONE,"original dev.22 terrain or custom tile");
        for (var p:update.edits.keySet()) {
            if (!Set.of(b,s,old.lectern(Rank.B),changed).contains(p)) check(w.block(p).getType()==Material.AIR,"stranded block "+p);
        }
        check(HallRemoval.undo(UNDO,w.world,fresh,false).reverted()==0,"repeat removal");

        var file=Files.createDirectories(DIR.resolve("new")).resolve("home.pending");
        var journal=new HallJournal(fresh,HallJournal.Action.CREATE);
        journal.write(file);
        check(HallJournal.read(file).equals(journal),"dev.23 journal round trip");
        Path newUndo=DIR.resolve("new/home.dat.gz");
        var shape=HallBuilder.blueprint(fresh).get(b);
        HallRemoval.prepare(newUndo,new HallBuilder.Plan(fresh,Map.of(b,shape),Map.of(b,"minecraft:dirt"),0,0,List.of(),List.of()));
        populate(w,fresh);
        check(HallRemoval.undo(newUndo,w.world,fresh,false).reverted()==1 && w.block(s).getType()==Material.LECTERN,
                "current undo only touches recorded cells");
    }

    static void transactions(BoardWorld w, Hall hall) throws Exception {
        var state = DIR.resolve("transaction-state.yml");
        var profiles = Map.<String,Map<Rank,List<Contract>>>of(PROFILE,Map.of());
        var data = new GuildData(state,profiles);
        data.addHall(hall);
        var point = hall.lectern(Rank.B);
        var block = w.block(point);
        var dir = Files.createDirectories(DIR.resolve("hall-blocks"));
        Path journal = dir.resolve("home.pending"), undo = dir.resolve("home.dat.gz");
        Files.writeString(journal,"corrupt");
        int writes = w.writes;
        var plugin = start(data);
        var guard = (HallProtection)field("hallProtection").get(plugin);
        check(station(plugin,w,point)==null && guard.regions.contains(block),"corrupt journal disabled the local guard");
        method("removeHall").invoke(plugin,w.console,hall.id());
        check(Files.readString(journal).equals("corrupt") && w.writes==writes,"corrupt intent overwritten");
        Files.delete(journal);

        plugin = start(new GuildData(state,profiles));
        method("removeHall").invoke(plugin,w.console,hall.id());
        check(Files.exists(journal) && !Files.exists(undo) && w.writes==writes,"missing original triggered template removal");
        plugin = start(new GuildData(state,profiles));
        check(station(plugin,w,point)==null && new GuildData(state,profiles).halls.containsKey(hall.id()),
                "missing undo replay lost registration or exposed a board");
        var plan = new HallBuilder.Plan(hall,Map.of(point,w.data(Material.AIR)),Map.of(point,"minecraft:dirt"),0,0,List.of(),List.of());
        HallRemoval.prepare(undo,plan);
        w.cells.put(point,w.new Cell(w.data(Material.AIR)));
        var unavailable = stub(org.bukkit.plugin.Plugin.class,(m,a) -> m.equals("isEnabled") ? false : unexpected(m));
        w.plugins.put("WorldGuard",unavailable);
        plugin = start(new GuildData(state,profiles));
        check(w.writes==writes && Files.exists(undo) && Files.exists(journal),"blocked replay lost evidence");
        int saves = w.saves;
        for (long ticks : new long[]{20,40,80,160,320,640,1200,1200}) {
            check(w.delayed.size()==1 && w.scheduledDelays.getLast()==ticks,"duplicate retry or unexpected backoff at "+ticks);
            w.delayed.removeFirst().run();
            check(w.writes==writes && w.saves==saves && Files.exists(journal),"blocked poll mutated the world or intent");
        }
        w.plugins.clear();

        var visitor = stub(Player.class,(m,a) -> m.equals("getBoundingBox") ? HallSiteChecks.bounds(List.of(point)) : unexpected(m));
        w.players.add(visitor);
        w.delayed.removeFirst().run();
        check(w.delayed.size()==1 && w.writes==writes && Files.exists(undo),"occupied replay failed to defer");
        w.delayed.removeFirst().run();
        check(w.delayed.size()==1 && w.writes==writes,"occupied hall failed cheap retry");
        w.players.clear();
        w.delayed.removeFirst().run();
        check(w.writes==writes+1 && w.block(point).getType()==Material.DIRT && !Files.exists(undo)
                && !Files.exists(journal) && new GuildData(state,profiles).halls.isEmpty(),"clear retry did not finish restoration");
        System.out.println("PASS corrupt intent, missing original, active claim and occupied-to-clear restart recovery");
    }

    static void frostline(BoardWorld w) {
        Hall old=new Hall("ice","Frostline","frost",BoardWorld.ID,30,70,0,HallBuilder.Facing.NORTH,HallLayout.FROSTLINE,1);
        populate(w,old);
        var update=new HallBoardUpdate(old);
        w.cell(old.lectern(Rank.S)).book=null;
        HallBuilder.stockBoard(w.world,update.newHall,Rank.C);
        check(update.conflict(w.world,false)==null,"unmarked dev.21 Frostline mix with an empty old lectern");
        update.apply(w.world);
        for (var entry:update.edits.entrySet()) check(entry.getValue().replacement().matches(w.block(entry.getKey()).getState(),update.newHall),
                "incomplete Frostline move");
    }

    public static void main(String[] args) throws Exception {
        var w=new BoardWorld();
        Hall hall=hall(HallBuilder.Facing.valueOf(args[1]));
        if (args[0].equals("dev22")) writeOld(w,hall);
        else {
            verify(w,hall);
            if (args[1].equals("NORTH")) transactions(w,hall);
            frostline(w);
            System.out.println("PASS Willowmere migration, access, legacy undo and Frostline compatibility: "+args[1]);
        }
    }
}
