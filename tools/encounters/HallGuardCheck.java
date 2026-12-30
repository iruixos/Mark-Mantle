package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.destroystokyo.paper.entity.Pathfinder;
import com.destroystokyo.paper.entity.ai.*;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ItemType;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.iruixos.markandmantle.FixtureServer.*;

public final class HallGuardCheck {
    private final GuildData guild;
    private final Set<String> busy = new HashSet<>();
    private final HallGuards service;
    private final List<Sentinel> guards = new ArrayList<>();
    private final List<LivingEntity> neighbours = new ArrayList<>();
    private final UUID worldId = UUID.randomUUID();
    private boolean loaded = true, blocked, sight = true, canPath = true, denyCreeper;
    private int tick, rolls, flowers;
    private long time;
    private boolean full;
    private Player passerby;
    private final List<EntityEffect> gestures = new ArrayList<>();
    private Runnable nextSpawnEvent;
    private boolean invalidateNextSpawn;
    private boolean fireEntityAdd;
    private boolean failNextGoal;
    private final Set<Long> pendingChunks = new HashSet<>();
    private final Map<IronGolem,Goal<IronGolem>> goals = new HashMap<>();
    private final Map<IronGolem,Goal<IronGolem>> entrances = new HashMap<>();
    private final Set<Location> invisible = new HashSet<>();
    private Predicate<org.bukkit.util.BoundingBox> obstructed = ignored -> false;
    private final World world = stub(World.class, this::worldCall);

    private final class Sentinel {
        Location at;
        LivingEntity target;
        Entity path, lookedAt, attacked;
        Location walkingTo;
        final Set<Entity> hidden = new HashSet<>();
        int strikes;
        final UUID id = UUID.randomUUID();
        boolean valid = true, removed;
        final Map<String,Object> settings = new HashMap<>();
        final PersistentDataContainer tags = BoardWorld.tags();
        final IronGolem entity = stub(IronGolem.class, (m,a) -> switch (m) {
            case "getPersistentDataContainer" -> tags;
            case "getLocation" -> at.clone();
            case "getWorld" -> world;
            case "getUniqueId" -> id;
            case "isValid" -> valid;
            case "isDead" -> removed;
            case "getTicksLived" -> tick;
            case "hasLineOfSight" -> sight && !hidden.contains(a[0]);
            case "lookAt" -> { lookedAt=(Entity)a[0]; yield null; }
            case "attack" -> { attacked=(Entity)a[0]; strikes++; yield null; }
            case "getPathfinder" -> stub(Pathfinder.class,(call,args) -> switch (call) {
                case "moveTo" -> {
                    if (args[0] instanceof Location post) walkingTo=post.clone(); else path=(Entity)args[0];
                    yield canPath;
                }
                case "hasPath" -> walkingTo!=null || path!=null;
                case "stopPathfinding" -> { path=null; walkingTo=null; yield null; }
                default -> unexpected(call);
            });
            case "remove" -> { valid = false; removed = true; yield null; }
            case "getTarget" -> target;
            case "setTarget" -> { check(!(a[0] instanceof Creeper),"used vanilla creeper targeting"); target = (LivingEntity)a[0]; yield null; }
            case "customName", "setPlayerCreated", "setInvulnerable", "setPersistent",
                 "setPersistenceRequired", "setCanPickupItems", "setCollidable" -> settings.put(m,a[0]);
            default -> unexpected(m);
        });
        Sentinel(Location at) { this.at = at.clone(); }
    }

    @SuppressWarnings("unchecked")
    HallGuardCheck(String file) throws Exception {
        guild = new GuildData(Path.of(file), Map.of("frontier", Map.of()));
        service = new HallGuards(guild, hall -> !busy.contains(hall.id()), () -> ++rolls > 1);
        var field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        field.set(null, stub(Server.class, (m,a) -> switch (m) {
            case "getWorld" -> worldId.equals(a[0]) ? world : null;
            case "getWorlds" -> List.of(world);
            case "getMobGoals" -> stub(MobGoals.class,(method,args) -> {
                check(method.equals("addGoal") && Set.of(0,1).contains(args[1]),"guard goal priority");
                if (failNextGoal) { failNextGoal=false; throw new IllegalStateException("goal fixture veto"); }
                ((int)args[1]==0 ? goals : entrances).put((IronGolem)args[0],(Goal<IronGolem>)args[2]); return null;
            });
            case "getPluginManager" -> stub(org.bukkit.plugin.PluginManager.class,(method,args) -> {
                var event=(EntityTargetLivingEntityEvent)args[0];
                service.target(event);
                if (denyCreeper) event.setCancelled(true);
                return null;
            });
            case "getMinecraftVersion" -> "26.4.1";
            case "getBukkitVersion", "getVersion" -> "26.4.1-fixture";
            default -> unexpected(m);
        }));
    }

    @SuppressWarnings("unchecked")
    private Object worldCall(String m,Object[] a) {
        return switch (m) {
            case "getUID" -> worldId;
            case "isChunkLoaded" -> loaded;
            case "getChunkAt" -> {
                check(loaded, "guard force-loaded a chunk");
                int x=(int)a[0], z=(int)a[1];
                yield chunk(x,z);
            }
            case "getMinHeight" -> -64;
            case "getMaxHeight" -> 320;
            case "getFullTime" -> time;
            case "getNearbyPlayers" -> passerby == null ? List.of() : List.of(passerby);
            case "getNearbyLivingEntities" -> neighbours.stream().filter((Predicate<LivingEntity>)a[2]).toList();
            case "getNearbyEntitiesByType" -> neighbours.stream().filter(Creeper.class::isInstance)
                    .map(Creeper.class::cast).filter((Predicate<Creeper>)a[3]).toList();
            case "getNearbyEntities" -> {
                var box=(BoundingBox)a[0];
                var filter=(Predicate<Entity>)a[1];
                yield guards.stream().filter(g -> g.valid && box.contains(g.at.toVector()))
                        .map(g -> (Entity)g.entity).filter(filter).toList();
            }
            case "getEntitiesByClass" -> guards.stream().filter(g -> g.valid && ((Class<?>)a[0]).isInstance(g.entity))
                    .map(g -> g.entity).toList();
            case "getWorldBorder" -> stub(WorldBorder.class,(call,args) -> call.equals("isInside") ? true : unexpected(call));
            case "hasCollisionsIn" -> blocked || obstructed.test((org.bukkit.util.BoundingBox)a[0]);
            case "getBlockAt" -> {
                int y = a[0] instanceof Location l ? l.getBlockY() : (int)a[1];
                yield stub(Block.class,(call,args) -> switch (call) {
                    case "getBlockData" -> stub(BlockData.class,(method,p) -> method.equals("isFaceSturdy") && y == 67);
                    case "isLiquid" -> false;
                    default -> unexpected(call);
                });
            }
            case "spawn" -> {
                check(a[1] == IronGolem.class, "unexpected guard type");
                var guard = new Sentinel((Location)a[0]);
                ((Consumer<IronGolem>)a[2]).accept(guard.entity);
                guards.add(guard);
                if (fireEntityAdd) service.added(new EntityAddToWorldEvent(guard.entity, world));
                if (invalidateNextSpawn) { invalidateNextSpawn=false; guard.valid=false; }
                if (nextSpawnEvent != null) {
                    var callback=nextSpawnEvent; nextSpawnEvent=null; callback.run();
                }
                yield guard.entity;
            }
            default -> unexpected(m);
        };
    }

    private Chunk chunk(int x, int z) {
        return stub(Chunk.class,(m,a) -> switch (m) {
            case "getWorld" -> world;
            case "getX" -> x;
            case "getZ" -> z;
            case "isEntitiesLoaded" -> loaded && !pendingChunks.contains(Chunk.getChunkKey(x,z));
            case "getEntities" -> {
                check(loaded && !pendingChunks.contains(Chunk.getChunkKey(x,z)), "queried entities in an unready chunk");
                yield guards.stream().filter(g -> g.valid && (g.at.getBlockX()>>4)==x && (g.at.getBlockZ()>>4)==z)
                        .map(g -> g.entity).toArray(Entity[]::new);
            }
            default -> unexpected(m);
        });
    }

    private Hall add(String id,int x) throws Exception {
        var hall = new Hall(id,id,"frontier",worldId,x,68,0,HallBuilder.Facing.SOUTH,HallLayout.STONEWATCH);
        guild.addHall(hall);
        return hall;
    }

    private int count() { return (int)guards.stream().filter(g -> g.valid).count(); }

    private <T extends LivingEntity> T mob(Class<T> type, Location at) {
        return stub(type,(m,a) -> switch(m) {
            case "getLocation" -> at.clone(); case "getWorld" -> world;
            case "isInvisible" -> invisible.contains(at); case "isValid" -> true; case "isDead" -> false;
            default -> unexpected(m);
        });
    }

    @SuppressWarnings("removal")
    private EntityDamageByEntityEvent hit(Entity actor, Entity target) {
        var source = stub(DamageSource.class,(m,a) -> actor);
        var event = new EntityDamageByEntityEvent(actor,target,EntityDamageEvent.DamageCause.ENTITY_ATTACK,source,4);
        service.damage(event);
        return event;
    }

    private void creepers(Sentinel guard) {
        Location at = guard.at.clone().add(5,0,0);
        var creeper = mob(Creeper.class,at);
        neighbours.add(creeper);
        service.patrol();
        var goal = goals.get(guard.entity);
        check(goal.getTypes().containsAll(EnumSet.of(GoalType.MOVE,GoalType.LOOK)),"guard needs control of navigation");
        denyCreeper=true; check(!goal.shouldActivate(),"bypassed a cancelled target event");
        denyCreeper=false; tick+=5; sight=false; check(!goal.shouldActivate(),"acquired through a wall");
        sight=true; tick+=5; check(goal.shouldActivate(),"did not select a visible creeper beside the hall");
        goal.start(); goal.tick();
        check(guard.path==creeper && guard.lookedAt==creeper && guard.strikes==0,"no pursuit or struck at a distance");
        at.setX(guard.at.getX()+2);
        goal.tick(); goal.tick();
        check(guard.attacked==creeper && guard.strikes==1 && hit(guard.entity,creeper).getDamage()==100,"melee or cooldown");
        tick+=20; sight=false; goal.tick(); check(guard.strikes==1 && !goal.shouldStayActive(),"attacked through a wall");
        sight=true; at.setX(100); check(goal.shouldStayActive(),"visible creeper was abandoned at the perimeter");
        goal.stop(); check(guard.path==null && !goal.shouldActivate(),"did not release the distant creeper");
        at.setX(guard.at.getX()+5); tick+=5; canPath=false;
        check(goal.shouldActivate(),"lost reachable scan after disengagement");
        goal.start(); goal.tick();
        check(!goal.shouldStayActive(),"an impassable route monopolized the guard");
        goal.stop(); tick+=5; check(!goal.shouldActivate(),"immediate retry of an impassable route");
        canPath=true; tick+=40; check(goal.shouldActivate(),"failed route never reconsidered");
        goal.stop();
        neighbours.remove(creeper);
        System.out.println("PASS visible creeper selection, target cancellation, pathfinding, 100-damage melee, cooldown, line of sight and disengagement");
    }

    private void visibility(LivingEntity visible) {
        var first=guards.get(0);
        var second=guards.get(1);
        var cave=first.at.clone().add(0,-3,0);
        var buried=mob(Zombie.class,cave);
        neighbours.add(buried);
        first.hidden.add(buried);
        second.hidden.add(visible);
        first.target=null; second.target=null;
        service.patrol();
        check(first.target==visible && second.target==buried,"sight must be per guard, including open paths to lower elevations");
        var retaliation=new EntityTargetLivingEntityEvent(first.entity,buried,EntityTargetEvent.TargetReason.TARGET_ATTACKED_ENTITY);
        service.target(retaliation);
        check(retaliation.isCancelled() && hit(first.entity,buried).isCancelled(),"native unseen target or blind melee");
        first.hidden.add(visible); first.path=visible;
        service.checkSight();
        check(first.target==null && first.path==null && second.target==buried,"occlusion did not clear target and path");
        service.patrol();
        check(first.target==null,"guard retargeted a hidden mob");
        first.hidden.clear(); second.hidden.clear(); invisible.add(cave);
        service.checkSight(); service.patrol();
        check(first.target==visible && second.target==visible,"invisible target retained");
        invisible.clear(); neighbours.remove(buried);
        System.out.println("PASS hidden cave mobs, visible lower targets, per-guard sight, vanilla retaliation, blind melee and immediate path cancellation");
    }

    private void tideglass() throws Exception {
        var docks=new GuildData(Path.of("tideglass.yml"),Map.of("coast",Map.of()));
        var patrol=new HallGuards(docks,h->true);
        neighbours.clear();
        for (var facing:HallBuilder.Facing.values()) {
            var hall=new Hall("dock-"+facing.name().toLowerCase(Locale.ROOT),"Tideglass","coast",worldId,
                    800+100*facing.ordinal(),68,400,facing,HallLayout.TIDEGLASS);
            docks.addHall(hall);
            var middle=hall.at(new GuildData.Point(0,0,20));
            var landing=new Location(world,middle.x()+.5,68,middle.z()+.5);
            obstructed=box -> box.getCenter().distanceSquared(landing.toVector())<90;
            int before=guards.size();
            patrol.patrol();
            check(guards.size()==before+1,"obstructed rear landing doubled up at the front");
            obstructed=ignored->false;
            patrol.patrol();
            check(guards.size()==before+2,"rear slot did not fill when the landing cleared");
            var front=guards.get(before); var aft=guards.get(before+1);
            var frontTile=hall.at(new GuildData.Point(-3,0,-2)); var aftTile=hall.at(new GuildData.Point(3,0,20));
            check(front.at.getBlockX()==frontTile.x() && front.at.getBlockZ()==frontTile.z()
                    && aft.at.getBlockX()==aftTile.x() && aft.at.getBlockZ()==aftTile.z(),"posts on wrong entrances in "+facing);
            for (var guard:List.of(front,aft)) {
                var goal=entrances.get(guard.entity);
                var post=guard.at.clone(); guard.at.add(19,0,0); tick+=20;
                check(!goal.shouldActivate(),"a short idle patrol triggered a return");
                guard.at.add(1,0,0);
                check(goal.shouldActivate(),"idle guard forgot its entrance");
                goal.start(); check(post.equals(guard.walkingTo) && goal.shouldStayActive(),"wrong return route");
                guard.target=mob(Zombie.class,guard.at.clone().add(1,0,0));
                check(!goal.shouldStayActive(),"return goal blocked combat");
                guard.target=null; guard.at=post; goal.stop();
                check(!goal.shouldActivate(),"guard kept trying to return after reaching its post");
            }
        }
        patrol.stop();
        System.out.println("PASS one front and one rear Tideglass post in four orientations, obstructed landing, idle return and combat interruption");
    }

    private static class Poppy extends ItemStack {
        public Material getType() { return Material.POPPY; }
        public int getAmount() { return 1; }
    }

    private void watch(int ticks) {
        for (int i=0; i<ticks; i++) service.checkSight();
    }

    private void greetings(Sentinel guard) throws Exception {
        var items = Material.class.getDeclaredField("itemType");
        items.setAccessible(true);
        var poppy = stub(ItemType.class, (m,a) -> m.equals("createItemStack") ? new Poppy() : unexpected(m));
        items.set(Material.POPPY, (java.util.function.Supplier<?>) () -> poppy);
        var tags = BoardWorld.tags();
        var bag = stub(PlayerInventory.class, (m,a) -> {
            check(m.equals("addItem"),"unexpected inventory change");
            var stack = (ItemStack[])a[0];
            check(stack.length==1 && stack[0].getType()==Material.POPPY && stack[0].getAmount()==1,"wrong gift");
            if (full) return new HashMap<>(Map.of(0,stack[0]));
            flowers++;
            return new HashMap<>();
        });
        var id = UUID.randomUUID();
        var position = guard.at.clone();
        var player = stub(Player.class, (m,a) -> switch (m) {
            case "getUniqueId" -> id;
            case "getLocation" -> position.clone();
            case "getWorld" -> world;
            case "getPersistentDataContainer" -> tags;
            case "getInventory" -> bag;
            case "getGameMode" -> GameMode.SURVIVAL;
            case "isOnline", "hasPermission", "canSee" -> true;
            case "isInvisible", "isDead" -> false;
            case "sendEntityEffect" -> gestures.add((EntityEffect)a[0]);
            case "sendActionBar" -> null;
            default -> unexpected(m);
        });
        var post = (GuardPost)entrances.get(guard.entity);
        passerby = player;
        watch(60);
        check(rolls==1 && gestures.isEmpty(),"stationary visitor rerolled after a miss");
        passerby=null; watch(10);
        passerby=player; watch(20);
        check(rolls==2 && gestures.equals(List.of(EntityEffect.IRON_GOLEM_ROSE)),"missing private offer");
        service.interact(new PlayerInteractEntityEvent(player,guard.entity,EquipmentSlot.OFF_HAND));
        check(flowers==0,"offhand accepted gift");
        full=true;
        check(post.accept(player) && flowers==0,"full inventory lost item");
        full=false;
        service.interact(new PlayerInteractEntityEvent(player,guard.entity,EquipmentSlot.HAND));
        check(flowers==1 && !post.accept(player),"duplicate or missing poppy");
        passerby=null;
        var second=guards.get(2);
        second.target=null;
        position.setX(second.at.getX()); position.setY(second.at.getY()); position.setZ(second.at.getZ());
        var other=(GuardPost)entrances.get(second.entity);
        time=23999;
        other.greet(player);
        check(!other.accept(player),"same day second hall");
        time++;
        other.greet(player);
        check(other.accept(player) && flowers==2,"next day");
        time+=24000;
        other.greet(player);
        watch(200);
        check(!other.accept(player),"expired poppy");
        other.greet(player);
        other.fight();
        check(!other.accept(player) && flowers==2,"combat failed to cancel");
        System.out.println("PASS one greeting roll per approach, main hand, full bag, cross-hall daily cap, expiry and combat");
    }

    private void walksHome(Sentinel guard) {
        var post=guard.at.clone();
        var home=entrances.get(guard.entity);
        check(home!=null, "ordinary hall has no return goal");
        var hostile=mob(Husk.class,post.clone().add(41,0,0));
        guard.at=post.clone().add(37,0,0);
        guard.target=hostile;
        service.patrol();
        tick+=20;
        check(guard.valid && guard.target==hostile && !home.shouldActivate(),"leash ended a visible chase");
        guard.target=null;
        check(home.shouldActivate(),"lost return after a long chase");
        home.start();
        check(home.shouldStayActive() && guard.walkingTo.equals(post),"wrong home after a long chase");
        guard.at=post.clone().add(7,0,0);
        check(home.shouldStayActive(),"return stopped at the idle threshold");
        guard.target=mob(Husk.class,guard.at.clone().add(1,0,0));
        service.checkSight();
        check(!home.shouldStayActive(),"return blocked a new target");
        home.stop(); guard.target=null; tick+=20;
        canPath=false;
        check(home.shouldActivate(),"short chase did not return");
        home.start(); home.stop();
        check(!home.shouldActivate() && guard.at.distanceSquared(post)==49,"blocked route teleported or retried immediately");
        canPath=true; tick+=20;
        check(home.shouldActivate(),"no retry after the path cleared");
        home.start(); guard.at=post;
        check(!home.shouldStayActive(),"guard did not settle at home");
        home.stop();
        check(guard.valid && guard.walkingTo==null,"lost guard or path after arrival");
        System.out.println("PASS short and long chases, continuous walk to the original post, combat priority and bounded retries");
    }

    private void run() throws Exception {
        add("first",0);
        var player = stub(Player.class,(m,a) -> unexpected(m));
        var sheep = stub(Sheep.class,(m,a) -> unexpected(m));
        var monster = mob(Zombie.class,new Location(world,0,69,-7));
        neighbours.addAll(List.of(player,sheep,monster));
        service.patrol();
        check(count() == 2, "existing hall pair");
        check(!guards.get(0).at.equals(guards.get(1).at), "overlapping posts");
        for (var guard : guards) {
            check(guard.settings.get("setInvulnerable").equals(true) && guard.settings.get("setPlayerCreated").equals(true)
                    && guard.settings.get("setPersistent").equals(false) && guard.settings.get("setCollidable").equals(false)
                    && Boolean.TRUE.equals(guard.settings.get("setPersistenceRequired")),
                    "unsafe guard settings");
            check(guard.target == monster, "patrol selected a friendly creature");
            for (LivingEntity friendly : List.of(player,sheep)) {
                var target = new EntityTargetLivingEntityEvent(guard.entity,friendly,EntityTargetEvent.TargetReason.TARGET_ATTACKED_ENTITY);
                service.target(target);
                check(target.isCancelled(), "guard retaliated");
                check(hit(guard.entity,friendly).isCancelled(), "friendly fire");
                var push = new EntityPushedByEntityAttackEvent(friendly,EntityKnockbackEvent.Cause.ENTITY_ATTACK,guard.entity,new Vector(0,1,0));
                service.knockback(push);
                check(push.isCancelled(), "guard knocked back a friendly creature");
            }
            check(hit(player,guard.entity).isCancelled(), "player hurt guard");
            var strike = hit(guard.entity,monster);
            check(!strike.isCancelled() && strike.getDamage() == 100, "guard damage");
        }
        var arrow = stub(Arrow.class, (m,a) -> unexpected(m));
        var guardSource = stub(DamageSource.class,(m,a) -> m.equals("getCausingEntity") ? guards.getFirst().entity : arrow);
        var indirect = new EntityDamageByEntityEvent(arrow,player,EntityDamageEvent.DamageCause.PROJECTILE,guardSource,4);
        service.damage(indirect);
        check(indirect.isCancelled(), "guard-attributed indirect damage reached a player");
        var ordinary = stub(IronGolem.class,(m,a) -> m.equals("getPersistentDataContainer") ? BoardWorld.tags() : unexpected(m));
        check(!hit(ordinary,player).isCancelled() && hit(ordinary,monster).getDamage() == 4, "ordinary golem was changed");
        visibility(monster);
        creepers(guards.getFirst());
        var newer = add("second",160);
        service.patrol();
        service.patrol();
        check(count() == 4 && guards.size() == 4, "fresh hall or repeated patrol");
        walksHome(guards.getFirst());
        greetings(guards.getFirst());
        check(count() == 4, "patrol duplicated a returning guard");
        loaded = false;
        service.patrol();
        check(count() == 0, "unloaded hall retained guards");
        loaded = true;
        blocked = true;
        service.patrol();
        check(count() == 0, "guard spawned through a modified entrance");
        blocked = false;
        service.patrol();
        check(count() == 4, "chunk reload");
        busy.add(newer.id());
        service.patrol();
        check(count() == 2, "pending removal left guards");
        guild.unregisterHall(newer);
        service.stop();
        check(count() == 0, "shutdown leaked guards");
        new HallGuards(new GuildData(Path.of("guards.yml"),Map.of("frontier",Map.of())), h -> true).patrol();
        check(count() == 2, "restart duplicated guards or revived removed hall");
        System.out.println("PASS pairs on existing and new halls, reload, restart, obstructions, pursuit, removal, invulnerability, hostile damage and friendly-fire/knockback protection");
        tideglass();
    }

    private Sentinel resident(String hall, Location location) {
        var guard=new Sentinel(location);
        if (hall != null) guard.tags.set(MarkAndMantle.guildKey("hall-guard"), PersistentDataType.STRING, hall);
        guard.settings.put("customName", net.kyori.adventure.text.Component.text("Guild Guard"));
        guards.add(guard);
        return guard;
    }

    private List<Sentinel> owned(String hall) {
        return guards.stream().filter(g -> g.valid && hall.equals(g.tags.get(MarkAndMantle.guildKey("hall-guard"),
                PersistentDataType.STRING))).toList();
    }

    private void duplicateLifecycle() throws Exception {
        Hall mesa=new Hall("mesa","Mesa","badlands",worldId,0,68,0,HallBuilder.Facing.SOUTH,HallLayout.RED_MESA);
        guild.addHall(mesa);
        var at=new Location(world,5.5,68,4.5);
        var vanilla=resident(null,at);
        var old=List.of(resident(mesa.id(),at), resident(mesa.id(),at.clone().add(2,0,0)),
                resident(mesa.id(),at.clone().add(82,-10,0)), resident("demolished",at));
        service.sweepLoadedGuards();
        service.checkSight();
        check(old.stream().allMatch(g -> g.removed) && vanilla.valid, "startup did not clear only stale tagged guards");

        // The left post's fallback rows straddle a chunk boundary.
        pendingChunks.add(Chunk.getChunkKey(-1,0));
        pendingChunks.add(Chunk.getChunkKey(-1,-1));
        fireEntityAdd=true;
        nextSpawnEvent=service::patrol;
        service.patrol();
        service.checkSight();
        check(owned(mesa.id()).size()==1,"partial load or re-entrant spawn created an extra guard");
        pendingChunks.clear();
        service.patrol();
        var pair=owned(mesa.id());
        check(pair.size()==2 && !pair.get(0).at.equals(pair.get(1).at),"did not fill both posts after loading");

        var other=add("second",160);
        service.patrol();
        var otherPair=owned(other.id());
        var distant=resident(mesa.id(),at.clone().add(100,0,-90));
        service.added(new EntityAddToWorldEvent(distant.entity, world));
        service.added(new EntityAddToWorldEvent(vanilla.entity, world));
        for (var member:pair) service.added(new EntityAddToWorldEvent(member.entity,world));
        service.checkSight();
        check(distant.removed && vanilla.valid && owned(mesa.id()).equals(pair) && owned(other.id()).equals(otherPair),
                "deferred cleanup did not distinguish both canonical guards, vanilla and a distant duplicate");

        var unavailable=pair.getFirst();
        unavailable.valid=false; // World.remove() must retire the handle even while tracking is unavailable.
        service.patrol();
        check(unavailable.removed && owned(mesa.id()).size()==2,"an invalid retired guard could reappear");
        var dead=owned(mesa.id()).getFirst();
        dead.entity.remove();
        invalidateNextSpawn=true;
        int start=guards.size();
        service.patrol();
        check(guards.size()==start+1 && guards.getLast().removed && owned(mesa.id()).size()==1,
                "a rejected spawn retained an unowned entity");
        service.patrol();
        check(owned(mesa.id()).size()==2 && owned(other.id()).equals(otherPair),"normal patrol did not restore one post");

        owned(mesa.id()).getFirst().entity.remove();
        failNextGoal=true;
        try {
            service.patrol();
            throw new AssertionError("goal fixture failure was not triggered");
        } catch (IllegalStateException expected) {
            check("goal fixture veto".equals(expected.getMessage()),"unexpected initialization error");
        }
        service.checkSight();
        check(guards.getLast().removed && owned(mesa.id()).size()==1,"failed AI setup left a live untracked guard");
        nextSpawnEvent=() -> { busy.add(mesa.id()); service.retire(mesa.id()); };
        service.patrol();
        check(owned(mesa.id()).isEmpty() && owned(other.id()).equals(otherPair),"retirement during spawn lost ownership");

        service.retire(mesa.id());
        guild.unregisterHall(mesa);
        var late=resident(mesa.id(),at);
        service.added(new EntityAddToWorldEvent(late.entity,world));
        service.checkSight();
        service.patrol();
        check(late.removed && owned(mesa.id()).isEmpty() && owned(other.id()).equals(otherPair),"removed hall or cross-hall cleanup");
        owned(other.id()).getFirst().entity.remove();
        nextSpawnEvent=service::stop;
        service.patrol();
        service.patrol();
        check(vanilla.valid && count()==1,"shutdown touched ordinary golem or leaked a tagged guard");
        System.out.println("PASS legacy duplicates at startup, partial chunk load, re-entrant patrol, late entity arrivals, invalid handles, vetoed spawns, AI setup failure, retirement and shutdown during spawn");
    }

    public static void main(String[] args) throws Exception {
        new HallGuardCheck("guards.yml").run();
        new HallGuardCheck("guard-lifecycle.yml").duplicateLifecycle();
    }
}
