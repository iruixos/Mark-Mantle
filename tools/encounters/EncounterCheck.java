package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockType;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemType;
import org.bukkit.persistence.PersistentDataContainer;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/** Compile against Paper and run with the dev22-staging JavaPlugin lifecycle shell. */
public final class EncounterCheck {
    private static final UUID WORLD = UUID.randomUUID();
    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID ALLY = UUID.randomUUID();
    private static final Map<UUID, Entity> loaded = new HashMap<>();
    private static final Map<UUID, Entity> onDisk = new HashMap<>();
    private static final Map<UUID, Player> players = new HashMap<>();
    private static final Point ANCHOR = new Point(15, 64, 0);
    private static SpawnFixture spawns;
    private static java.util.function.BiPredicate<Integer,Integer> dry;

    private static final class SpawnFixture {
        final GuildData data;
        final Hunt original;
        int attempted;
        int failAt;
        final Map<UUID,Mob> mobs = new HashMap<>();

        SpawnFixture(GuildData data,Hunt original) {
            this.data = data;
            this.original = original;
        }

        Mob spawn(Location at) {
            if (original != null) require(data.hunts.get(OWNER) == original, "published a partial spawn batch");
            if (++attempted == failAt) throw new IllegalStateException("cancel batch");
            UUID id = UUID.randomUUID();
            Mob mob = stub(Mob.class,(m,a) -> switch (m) {
                case "getUniqueId" -> id;
                case "getLocation" -> at.clone();
                case "getWorld" -> at.getWorld();
                case "isValid" -> mobs.containsKey(id);
                case "remove" -> mobs.remove(id);
                default -> null;
            });
            mobs.put(id,mob);
            return mob;
        }
    }

    private static <T> T stub(Class<T> type, BiFunction<String, Object[], Object> fn) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) ->
                switch (method.getName()) {
                    case "equals" -> self == args[0];
                    case "hashCode" -> System.identityHashCode(self);
                    case "toString" -> type.getSimpleName() + " fixture";
                    default -> fn.apply(method.getName(), args);
                }));
    }

    private static void require(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private static void invalid(Runnable parse, String field) {
        try {
            parse.run();
            throw new AssertionError("Accepted invalid " + field);
        } catch (IllegalArgumentException expected) {
            require(expected.getMessage().contains(field), expected.getMessage());
        }
    }

    private static void materialType(Material mat, String field, Object type) throws ReflectiveOperationException {
        var supplier = Material.class.getDeclaredField(field);
        supplier.setAccessible(true);
        supplier.set(mat, (Supplier<?>) () -> type);
    }

    private static int playerLookups;
    private static void bootstrap() throws ReflectiveOperationException {
        var chunk = stub(Chunk.class, (name,args) -> onDisk.values().toArray(Entity[]::new));
        var world = stub(World.class, (name,args) -> switch (name) {
            case "getUID" -> WORLD;
            case "getDifficulty" -> Difficulty.NORMAL;
            case "getChunkAt" -> chunk;
            case "getEntities" -> List.copyOf(loaded.values());
            case "spawnEntity" -> spawns.spawn((Location)args[0]);
            case "isChunkGenerated" -> true;
            case "isChunkLoaded" -> dry != null || (int)args[0] == 0 && (int)args[1] == 0;
            case "getMinHeight" -> -64;
            case "getMaxHeight" -> 320;
            case "getHighestBlockYAt" -> 63;
            case "getWorldBorder" -> stub(WorldBorder.class, (m,a) -> true);
            case "getBlockAt" -> {
                int x = (int)args[0], y = (int)args[1], z = (int)args[2];
                require(dry != null || x >> 4 == 0 && z >> 4 == 0, "probed an unloaded chunk");
                boolean safe = dry != null ? dry.test(x,z) : spawns != null || x == 13 && z == 1;
                Material type = y == 63 && safe ? Material.STONE : Material.AIR;
                yield stub(Block.class, (m,a) -> type);
            }
            default -> null;
        });
        Server server = stub(Server.class, (name,args) -> switch (name) {
            case "getWorld" -> world;
            case "getWorlds" -> List.of(world);
            case "getEntity" -> loaded.get(args[0]);
            case "getPlayer" -> {playerLookups++; yield players.get(args[0]);}
            case "getOnlinePlayers" -> List.copyOf(players.values());
            case "getPluginManager" -> stub(org.bukkit.plugin.PluginManager.class,(m,a) -> null);
            case "getScheduler" -> stub(org.bukkit.scheduler.BukkitScheduler.class,(m,a) -> null);
            case "getTag" -> stub(Tag.class,(m,a) -> false);
            default -> null;
        });
        var serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        serverField.set(null,server);
        materialType(Material.EMERALD,"itemType",stub(ItemType.class,(m,a) -> 64));
        materialType(Material.EMERALD,"blockType",null);
        materialType(Material.STONE,"blockType",stub(BlockType.class,(m,a) -> !m.equals("isAir")));
        materialType(Material.AIR,"blockType",stub(BlockType.class,(m,a) -> m.equals("isAir")));
    }

    private static Contract contract(boolean pack) {
        var config = new YamlConfiguration();
        var s = config.createSection("test");
        s.set("name","Test");
        s.set("clue","Test");
        s.set("mob","HUSK");
        s.set("rewards",List.of("EMERALD 1"));
        s.set("combat.ranged-multiplier",5);
        if (pack) {
            s.set("companions.second.name","Companion");
            s.set("companions.second.mob","STRAY");
            s.set("companions.second.combat.ranged-multiplier",5);
            s.set("companions.second.count",2);
        }
        s.set("min-party-size",1.5);
        invalid(() -> Contract.read(s,"test",Rank.A),"min-party-size");
        s.set("min-party-size",2);
        s.set("combat.ranged-multiplier","1");
        invalid(() -> Contract.read(s,"test",Rank.A),"ranged-multiplier");
        s.set("combat.ranged-multiplier",5.5);
        invalid(() -> Contract.read(s,"test",Rank.A),"ranged-multiplier");
        s.set("combat.ranged-multiplier",5);
        var base = Contract.read(s,"test",Rank.A);
        var scaled = base.scaled(Rank.A,1.5,pack ? 3 : 1.1);
        var saved = config.createSection("snapshot");
        scaled.write(saved);
        var copy = Contract.read(saved);
        require(copy.equals(scaled),"issued loadout round trip");
        require(copy.combat().rangedMultiplier() == (pack ? 15 : 5.5),"primary damage");
        if (pack) {
            require(copy.companions().stream().allMatch(m -> m.combat().rangedMultiplier() == 15),"scaled companions");
            saved.set("companions.member-1.combat.ranged-multiplier",15.01);
            invalid(() -> Contract.read(saved),"ranged-multiplier");
        }
        return scaled;
    }

    private static Entity entity(UUID id, Map<NamespacedKey,Object> values) {
        var pdc = stub(PersistentDataContainer.class, (m,a) -> switch (m) {
            case "get" -> values.get(a[0]);
            case "getOrDefault" -> values.getOrDefault(a[0],a[2]);
            case "set" -> values.put((NamespacedKey)a[0],a[2]);
            case "has" -> values.containsKey(a[0]);
            default -> null;
        });
        return stub(Entity.class,(m,a) -> switch (m) {
            case "getPersistentDataContainer" -> pdc;
            case "getUniqueId" -> id;
            case "remove" -> { onDisk.remove(id); yield loaded.remove(id); }
            default -> null;
        });
    }

    private static void recovery(boolean pack, Path file) throws Exception {
        var profiles = Map.<String,Map<Rank,List<Contract>>>of("frontier",Map.of());
        var data = new GuildData(file,profiles);
        var hall = new Hall("home","Hall","frontier",WORLD,0,64,0,HallBuilder.Facing.SOUTH,HallLayout.STONEWATCH);
        data.addHall(hall);
        data.setParty(OWNER,Set.of(OWNER,ALLY));
        var hunt = new Hunt(UUID.randomUUID(),hall.id(),Rank.A,contract(pack),0,0,80,1,ANCHOR,null,ANCHOR,false,false);
        UUID living = UUID.randomUUID();
        int slot = pack ? 1 : 0;
        if (pack) {
            hunt = hunt.withMember(0,new MemberState(null,null,true),ANCHOR,Set.of(OWNER));
            hunt = hunt.withMember(slot,new MemberState(living,ANCHOR,false),ANCHOR,Set.of());
        } else hunt = hunt.withTarget(ANCHOR,living);
        data.setHunt(OWNER,hunt);
        var keys = new HashMap<NamespacedKey,Object>();
        var eligible = MarkAndMantle.guildKey("loot-contributors");
        var damage = MarkAndMantle.guildKey("contribution-" + OWNER);
        keys.put(eligible,ALLY.toString());
        keys.put(damage,1.25d);
        (pack ? onDisk : loaded).put(living,entity(living,keys));
        var encounters = new Encounters(null,data,20,null,null);
        require(encounters.recover(ALLY),"recovery by party member");
        require(loaded.isEmpty() && onDisk.isEmpty(),"old entity removed");
        data = new GuildData(file,profiles);
        Hunt reset = data.hunts.get(OWNER);
        require(reset.entities().isEmpty() && reset.defeatedCount() == (pack ? 1 : 0),"required targets after restart");
        require(reset.participants().equals(pack ? Set.of(OWNER) : Set.of()),"defeated-member credit");
        require(reset.contributions().equals(Map.of(slot,new Contributions(Set.of(ALLY),Map.of(OWNER,1.25d)))),"per-slot credit");
        Point safe = Encounters.nearbySite(Bukkit.getWorld(WORLD),ANCHOR);
        require(new Point(13,64,1).equals(safe),"obstructed anchor at an unloaded chunk boundary");
        UUID replacement = UUID.randomUUID();
        Hunt respawn = pack ? reset.withMember(slot,new MemberState(replacement,safe,false),ANCHOR,Set.of())
                : reset.withTarget(safe,replacement);
        require(pack || respawn.site().equals(safe),"replacement anchor");
        data.setHunt(OWNER,respawn);
        var restored = new HashMap<NamespacedKey,Object>();
        restored.put(MarkAndMantle.guildKey("owner"),OWNER.toString());
        restored.put(MarkAndMantle.guildKey("hunt"),reset.id().toString());
        loaded.put(replacement,entity(replacement,restored));
        new Encounters(null,data,20,null,null).reconcileLoaded();
        require(ALLY.toString().equals(restored.get(eligible)) && Double.valueOf(1.25).equals(restored.get(damage)),
                "PDC restored on loaded replacement");
        var uncredited = pack ? respawn.withMember(slot,new MemberState(null,null,false),ANCHOR,Set.of())
                : respawn.withTarget(null,null);
        require(uncredited.contributions().isEmpty(),"uncredited death must clear that slot");
        loaded.clear();
    }

    public static void main(String[] args) throws Exception {
        bootstrap();
        var dir = Files.createTempDirectory("encounter-check-");
        try {
            recovery(false,dir.resolve("shared-single.yml"));
            recovery(true,dir.resolve("pack.yml"));
            rejectedSearch(dir.resolve("offshore.yml"));
            ordinaryTerrain(dir.resolve("island.yml"));
            batch(dir.resolve("batch.yml"));
            simultaneousHunts(dir.resolve("simultaneous.yml"));
        } finally {
            Files.deleteIfExists(dir.resolve("shared-single.yml"));
            Files.deleteIfExists(dir.resolve("pack.yml"));
            Files.deleteIfExists(dir.resolve("island.yml"));
            Files.deleteIfExists(dir.resolve("offshore.yml"));
            Files.deleteIfExists(dir.resolve("batch.yml"));
            Files.deleteIfExists(dir.resolve("simultaneous.yml"));
            Files.delete(dir);
        }
        var config = new YamlConfiguration();
        var rolls = config.createSection("equipment-rolls");
        rolls.set("guaranteed",1);
        rolls.set("bonus.rolls",Integer.MAX_VALUE);
        invalid(() -> BountyLoot.Rolls.read(rolls),"bonus.rolls");
        rolls.set("bonus.rolls",26);
        require(BountyLoot.Rolls.read(rolls).bonus()==26,"27 total rolls");
        rolls.set("guaranteed",Integer.MAX_VALUE);
        invalid(() -> BountyLoot.Rolls.read(rolls),"guaranteed");
        int first = 0;
        for (int expected : List.of(0,2,3,0,2,3)) {
            int caster = Encounters.selectCaster(4,first,i -> i != 1);
            require(caster == expected,"shared ability rotation skipped an eligible member");
            first = (caster + 1) % 4;
        }
        require(Encounters.selectCaster(4,first,i -> false) == -1,"no eligible ability");
        System.out.println("PASS cross-world hunt isolation, recovery, replacement anchors, scaled snapshots, loot bounds, spawn batches and ability rotation");
    }

    @SuppressWarnings("unchecked")
    private static void rejectedSearch(Path file) throws Exception {
        // Run locate's real chunk-completion callbacks with a dry center chunk surrounded by water.
        var profiles = Map.<String,Map<Rank,List<Contract>>>of("frontier",Map.of());
        var data = new GuildData(file,profiles);
        var hall = new Hall("home","Hall","frontier",WORLD,0,64,0,HallBuilder.Facing.SOUTH,HallLayout.STONEWATCH);
        data.addHall(hall);
        data.setParty(OWNER,Set.of(OWNER,ALLY));
        var plugin = new MarkAndMantle();
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled",false);
        for (var entry : Map.of("data",(Object)data,"bountyStructures",new BountyStructures(plugin,data),
                "searchRadius",100,"minDistance",600,"maxDistance",600).entrySet()) {
            var field = MarkAndMantle.class.getDeclaredField(entry.getKey());
            field.setAccessible(true);
            field.set(plugin,entry.getValue());
        }
        var stationType = Class.forName(MarkAndMantle.class.getName()+"$Station");
        var stationConstructor = stationType.getDeclaredConstructor(Hall.class,Rank.class);
        stationConstructor.setAccessible(true);
        var offerType = Class.forName(MarkAndMantle.class.getName()+"$Offer");
        var offerConstructor = offerType.getDeclaredConstructor(UUID.class,stationType,Contract.class,BountyRotation.Round.class,long.class,UUID.class);
        offerConstructor.setAccessible(true);
        var locate = MarkAndMantle.class.getDeclaredMethod("locate",Player.class,offerType,int.class,boolean.class);
        locate.setAccessible(true);
        var accepting = MarkAndMantle.class.getDeclaredField("accepting");
        accepting.setAccessible(true);
        var pending = (Map<UUID,UUID>) accepting.get(plugin);
        Point board = hall.lectern(Rank.A);
        int[] probes = {0}, centerChunk = {0,0};
        var world = stub(World.class,(m,a) -> switch(m) {
            case "getUID" -> WORLD;
            case "getWorldBorder" -> stub(WorldBorder.class,(call,args) -> true);
            case "getChunkAtAsync" -> {
                if (probes[0]++%2==0) { centerChunk[0]=(int)a[0]; centerChunk[1]=(int)a[1]; }
                yield java.util.concurrent.CompletableFuture.completedFuture(null);
            }
            case "isChunkLoaded" -> true;
            case "getMinHeight" -> -64;
            case "getMaxHeight" -> 320;
            case "getHighestBlockYAt" -> 63;
            case "getBlockAt" -> {
                int x=(int)a[0], y=(int)a[1], z=(int)a[2];
                Material type = board.equals(new Point(x,y,z)) ? Material.LECTERN :
                        y>63 ? Material.AIR : x>>4==centerChunk[0] && z>>4==centerChunk[1] ? Material.STONE : Material.WATER;
                yield stub(Block.class,(call,args) -> type);
            }
            default -> throw new AssertionError(m);
        });
        materialType(Material.WATER,"blockType",stub(BlockType.class,(m,a) -> false));
        var player = stub(Player.class,(m,a) -> switch(m) {
            case "getUniqueId" -> OWNER;
            case "isOnline" -> true;
            case "getWorld" -> world;
            case "getLocation" -> Encounters.pointLocation(world,board);
            case "sendMessage" -> null;
            default -> throw new AssertionError(m);
        });
        var tasks = new java.util.ArrayDeque<Runnable>();
        var scheduler = stub(org.bukkit.scheduler.BukkitScheduler.class,(m,a) -> {
            require(m.equals("runTask"),m); tasks.add((Runnable)a[1]); return null;
        });
        var absentProviders = stub(org.bukkit.plugin.PluginManager.class, (m,a) -> {
            require(m.equals("getPlugin") && Set.of("WorldGuard","LWC").contains(a[0]), "Unexpected provider lookup "+m);
            return null;
        });
        var singleton = Bukkit.class.getDeclaredField("server");
        singleton.setAccessible(true);
        var previous = Bukkit.getServer();
        singleton.set(null,stub(Server.class,(m,a) -> switch(m) {
            case "getScheduler" -> scheduler;
            case "getPluginManager" -> absentProviders;
            case "getTag" -> stub(Tag.class,(call,args) -> false);
            default -> throw new AssertionError("rejected site reached " + m);
        }));
        try {
            for (boolean pack : List.of(false,true)) {
                UUID token = UUID.randomUUID();
                pending.put(OWNER,token);
                Object offer = offerConstructor.newInstance(token,stationConstructor.newInstance(hall,Rank.A),
                        contract(pack),new BountyRotation.Round("frontier:A",1,-1,42),Long.MAX_VALUE,null);
                byte[] bytes = Files.readAllBytes(file);
                probes[0]=0;
                locate.invoke(plugin,player,offer,0,false);
                while (!tasks.isEmpty()) tasks.remove().run();
                require(probes[0]==24 && pending.isEmpty() && data.hunts.isEmpty(),"bounded ordinary rejection");
                require(java.util.Arrays.equals(bytes,Files.readAllBytes(file)), "failed search changed guild state");
                for (UUID member : List.of(OWNER,ALLY))
                    require(data.cooldownRemaining(member,Rank.A,0)==0,"failed search charged a party member");
            }
        } finally {
            singleton.set(null,previous);
        }
    }

    private static void ordinaryTerrain(Path file) throws Exception {
        World world = Bukkit.getWorld(WORLD);
        var profiles = Map.<String,Map<Rank,List<Contract>>>of("frontier",Map.of());
        GuildData data = new GuildData(file,profiles);
        data.addHall(new Hall("home","Hall","frontier",WORLD,600,64,0,HallBuilder.Facing.SOUTH,HallLayout.STONEWATCH));
        data.setParty(OWNER, Set.of(OWNER, ALLY));
        var plugin = new MarkAndMantle();
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled",false);
        var structures = MarkAndMantle.class.getDeclaredField("bountyStructures");
        structures.setAccessible(true);
        structures.set(plugin, new BountyStructures(plugin,data));
        players.put(OWNER, player(OWNER, new Point(0,64,0)));
        var random = new java.util.Random(17);
        long expires = 1_900_000_000_000L;
        for (boolean pack : List.of(false,true)) {
            dry = (x,z) -> x*x + z*z <= 400;
            for (int i = 0; i < 100; i++) {
                Point sample = Encounters.bandColumn(0,0,100,random);
                require(Encounters.ordinarySite(world,0,0,sample) == null, "island passed issuance");
            }
            for (boolean legacy : List.of(true,false)) {
                Point site = null;
                if (!legacy) {
                    dry = (x,z) -> true;
                    site = Encounters.ordinarySite(world,0,0,new Point(52,0,0));
                    require(new Point(52,64,0).equals(site),"dry mainland rejected");
                }
                var issued = new Hunt(UUID.randomUUID(),"home",Rank.A,contract(pack),0,0,100,24,site,null,null,false,false);
                data.acceptHunt(OWNER,issued,expires,new BountyRotation.Round("frontier:" + issued.rank(),1,-1,42));
                data = new GuildData(file,profiles);
                require(data.hunts.get(OWNER).equals(issued),"issued anchor after reopen");
                spawns = new SpawnFixture(data,null);
                new Encounters(plugin,data,20,null,null).tick();
                var reopened = new GuildData(file,profiles);
                var found = reopened.hunts.get(OWNER);
                require(found.entities().size() == issued.contract().count() && found.site() != null
                        && found.id().equals(issued.id()) && found.mapId() == issued.mapId(),"ordinary encounter did not spawn");
                require(legacy ? dry.test(found.site().x(),found.site().z()) : found.site().equals(site),"wrong ordinary anchor");
                for (UUID id : List.of(OWNER,ALLY)) require(reopened.cooldownRemaining(id,Rank.A,expires-100)==100,
                        "island recovery changed party cooldown");
                data.setHunt(OWNER,null);
            }
        }
        dry = (x,z) -> x == 0 && z == 0;
        // On a single safe block, surviving pack slots can use the same column in sequence.
        var anchor = new Point(0,64,0);
        var pack = new Hunt(UUID.randomUUID(),"home",Rank.A,contract(true),0,0,100,24,anchor,null,null,false,false)
                .withMember(0,new MemberState(null,null,true),anchor,Set.of(OWNER));
        data.setHunt(OWNER,pack);
        players.remove(OWNER);
        players.put(ALLY, player(ALLY, anchor));
        spawns = new SpawnFixture(data,pack);
        new Encounters(plugin,data,20,null,null).tick();
        require(data.hunts.get(OWNER).entities().size()==1 && data.hunts.get(OWNER).defeatedCount()==1,
                "online guest unable to advance a shared pack without the leader on the only safe column");
        dry = null;
        spawns = null;
        players.clear();
        System.out.println("PASS ordinary island rejection, saved single/pack recovery, mainland issuance anchors, cooldowns, leader offline and narrow pack terrain");
    }

    private static void batch(Path file) throws Exception {
        var profiles = Map.<String,Map<Rank,List<Contract>>>of("frontier",Map.of());
        var data = new GuildData(file,profiles);
        data.addHall(new Hall("home","Hall","frontier",WORLD,0,64,0,HallBuilder.Facing.SOUTH,HallLayout.STONEWATCH));
        var sample = contract(true);
        var config = new YamlConfiguration();
        sample.write(config);
        config.set("companions.member-1.count",10);
        var contract = Contract.read(config);
        require(contract.count() == 12,"full pack fixture");
        var anchor = new Point(8,64,8);
        var hunt = new Hunt(UUID.randomUUID(),"home",Rank.A,contract,8,8,80,1,anchor,null,null,false,false);
        data.setHunt(OWNER,hunt);
        World world = Bukkit.getWorld(WORLD);
        Player player = player(OWNER,anchor);
        var encounters = new Encounters(new MarkAndMantle(),data,20,null,null);
        spawns = new SpawnFixture(data,hunt);
        spawns.failAt = 3;
        try {
            encounters.spawnPackBatch(player,hunt,anchor,world,new HashMap<>());
            throw new AssertionError("expected interrupted spawn");
        } catch (IllegalStateException expected) {
            require("cancel batch".equals(expected.getMessage()),"unexpected failure");
        }
        require(spawns.mobs.isEmpty() && data.hunts.get(OWNER).entities().isEmpty(),"batch rollback");
        // Reject the atomic move of the new YAML file after the entities have spawned.
        spawns = new SpawnFixture(data,hunt);
        var previous = file.resolveSibling("previous.yml");
        Files.move(file,previous);
        Files.createDirectory(file);
        try {
            require(encounters.spawnPackBatch(player,hunt,anchor,world,new HashMap<>()) == hunt,"accepted a failed write");
            require(spawns.attempted == 4 && spawns.mobs.isEmpty(),"staged mobs survived a failed save");
            require(data.hunts.get(OWNER) == hunt,"previous state after a failed save");
        } finally {
            Files.delete(file);
            Files.move(previous,file);
        }
        Map<Integer,Mob> existing = new HashMap<>();
        for (int expected : List.of(4,8,12)) {
            spawns = new SpawnFixture(data,hunt);
            hunt = encounters.spawnPackBatch(player,hunt,anchor,world,existing);
            require(hunt.entities().size() == expected && spawns.attempted == 4,"bounded spawn pass");
            require(new GuildData(file,profiles).hunts.get(OWNER).equals(hunt),"batch on disk");
        }
        spawns = null;
    }

    private static Player player(UUID id, Point anchor) {
        World world = Bukkit.getWorld(WORLD);
        return stub(Player.class,(m,a) -> switch (m) {
            case "getUniqueId" -> id;
            case "getWorld" -> world;
            case "getLocation" -> Encounters.pointLocation(world,anchor);
            case "getX" -> (double)anchor.x();
            case "getZ" -> (double)anchor.z();
            case "hasPermission", "isOnline" -> true;
            case "isDead" -> false;
            default -> null;
        });
    }

    private static void simultaneousHunts(Path file) throws Exception {
        var profiles = Map.<String,Map<Rank,List<Contract>>>of("frontier",Map.of());
        var data = new GuildData(file,profiles);
        var hall = new Hall("home","Hall","frontier",WORLD,0,64,0,HallBuilder.Facing.SOUTH,HallLayout.STONEWATCH);
        data.addHall(hall);
        var plugin = new MarkAndMantle();
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled",false);
        var structures = MarkAndMantle.class.getDeclaredField("bountyStructures");
        structures.setAccessible(true);
        structures.set(plugin,new BountyStructures(plugin,data));
        var encounters = new Encounters(plugin,data,20,null,null);
        var foreign = stub(World.class,(m,a) -> new UUID(0,0));
        var id = UUID.randomUUID();
        var ledger = new HashMap<NamespacedKey,Object>();
        ledger.put(MarkAndMantle.guildKey("loot-contributors"),OWNER.toString());
        var pdc = entity(id,ledger).getPersistentDataContainer();
        loaded.put(id,stub(Mob.class,(m,a) -> switch (m) {
            case "getUniqueId" -> id;
            case "getWorld" -> foreign;
            case "getLocation" -> Encounters.pointLocation(foreign,ANCHOR);
            case "isValid" -> true;
            case "isDead" -> false;
            case "getPersistentDataContainer" -> pdc;
            case "remove" -> loaded.remove(id);
            default -> throw new AssertionError("foreign mob received combat update " + m);
        }));
        for (UUID owner : List.of(OWNER,ALLY)) {
            players.put(owner,player(owner,ANCHOR));
            data.setHunt(owner,new Hunt(UUID.randomUUID(),hall.id(),Rank.A,contract(false),0,0,80,1,ANCHOR,
                    owner.equals(OWNER) ? id : null,ANCHOR,false,false));
        }
        spawns = new SpawnFixture(data,null);
        encounters.tick();
        require(spawns.attempted == 2 && loaded.isEmpty(),"both hunts advanced and displaced target retired");
        require(data.hunts.get(OWNER).contributions().get(0).qualified().equals(Set.of(OWNER)),"displaced target credit");
        for (Hunt hunt : data.hunts.values()) require(spawns.mobs.containsKey(hunt.target()),"replacement in home world");
        players.clear();
        spawns = null;
        playerLookups=0;
        encounters.tick();
        require(playerLookups==0,"offline hunts caused "+playerLookups+" player lookups during an idle tick");
        var broken=entity(UUID.randomUUID(),Map.of(MarkAndMantle.guildKey("owner"),"invalid-owner"));
        loaded.put(broken.getUniqueId(),broken);
        encounters.reconcileLoaded();
        require(loaded.containsKey(broken.getUniqueId()),"invalid marker caused removal of an unknown entity");
        loaded.clear();
        System.out.println("PASS offline hunts cause no roster lookups and malformed markers do not interrupt entity loading");
    }
}
