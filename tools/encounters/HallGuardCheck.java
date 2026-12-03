package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.destroystokyo.paper.entity.Pathfinder;
import com.destroystokyo.paper.entity.ai.*;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.util.Vector;

import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.iruixos.markandmantle.FixtureServer.*;

public final class HallGuardCheck {
    private final GuildData guild = new GuildData(Path.of("guards.yml"), Map.of("frontier", Map.of()));
    private final Set<String> busy = new HashSet<>();
    private final HallGuards service = new HallGuards(guild, hall -> !busy.contains(hall.id()));
    private final List<Sentinel> guards = new ArrayList<>();
    private final List<LivingEntity> neighbours = new ArrayList<>();
    private final UUID worldId = UUID.randomUUID();
    private boolean loaded = true, blocked, sight = true, canPath = true, denyCreeper;
    private int tick;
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
        boolean valid = true;
        final Map<String,Object> settings = new HashMap<>();
        final PersistentDataContainer tags = BoardWorld.tags();
        final IronGolem entity = stub(IronGolem.class, (m,a) -> switch (m) {
            case "getPersistentDataContainer" -> tags;
            case "getLocation" -> at.clone();
            case "getWorld" -> world;
            case "isValid" -> valid;
            case "isDead" -> !valid;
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
            case "remove" -> { valid = false; yield null; }
            case "getTarget" -> target;
            case "setTarget" -> { check(!(a[0] instanceof Creeper),"used vanilla creeper targeting"); target = (LivingEntity)a[0]; yield null; }
            case "customName", "setPlayerCreated", "setInvulnerable", "setPersistent",
                 "setPersistenceRequired", "setCanPickupItems", "setCollidable" -> settings.put(m,a[0]);
            default -> unexpected(m);
        });
        Sentinel(Location at) { this.at = at.clone(); }
    }

    @SuppressWarnings("unchecked")
    HallGuardCheck() throws Exception {
        var field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        field.set(null, stub(Server.class, (m,a) -> switch (m) {
            case "getWorld" -> worldId.equals(a[0]) ? world : null;
            case "getMobGoals" -> stub(MobGoals.class,(method,args) -> {
                check(method.equals("addGoal") && Set.of(0,1).contains(args[1]),"guard goal priority");
                ((int)args[1]==0 ? goals : entrances).put((IronGolem)args[0],(Goal<IronGolem>)args[2]); return null;
            });
            case "getPluginManager" -> stub(org.bukkit.plugin.PluginManager.class,(method,args) -> {
                var event=(EntityTargetLivingEntityEvent)args[0];
                service.target(event);
                if (denyCreeper) event.setCancelled(true);
                return null;
            });
            case "getMinecraftVersion" -> "26.3";
            case "getBukkitVersion", "getVersion" -> "26.3-fixture";
            default -> unexpected(m);
        }));
    }

    @SuppressWarnings("unchecked")
    private Object worldCall(String m,Object[] a) {
        return switch (m) {
            case "isChunkLoaded" -> loaded;
            case "getChunkAt" -> {
                check(loaded, "guard force-loaded a chunk");
                yield stub(Chunk.class,(call,args) -> call.equals("isEntitiesLoaded") ? true : unexpected(call));
            }
            case "getMinHeight" -> -64;
            case "getMaxHeight" -> 320;
            case "getNearbyLivingEntities" -> neighbours.stream().filter((Predicate<LivingEntity>)a[2]).toList();
            case "getNearbyEntitiesByType" -> neighbours.stream().filter(Creeper.class::isInstance)
                    .map(Creeper.class::cast).filter((Predicate<Creeper>)a[3]).toList();
            case "getNearbyEntities" -> List.of();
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
                yield guard.entity;
            }
            default -> unexpected(m);
        };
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
        sight=true; at.setX(100); check(!goal.shouldStayActive(),"pursuit left the patrol radius");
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
                var post=guard.at.clone(); guard.at.add(7,0,0); tick+=20;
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
        guards.getFirst().at = new Location(world,500,68,500);
        service.patrol();
        check(count() == 4 && !guards.getFirst().valid, "wandering guard lost its post");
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
        System.out.println("PASS pairs on existing and new halls, reload, restart, obstructions, leash, removal, invulnerability, hostile damage and friendly-fire/knockback protection");
        tideglass();
    }

    public static void main(String[] args) throws Exception { new HallGuardCheck().run(); }
}
