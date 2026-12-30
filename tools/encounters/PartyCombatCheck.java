package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.bukkit.inventory.ItemType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitScheduler;

import static com.iruixos.markandmantle.FixtureServer.*;

public final class PartyCombatCheck {
    @org.bukkit.configuration.serialization.SerializableAs("FixtureEmerald")
    public static final class Emerald extends ItemStack {
        public Material getType() { return Material.EMERALD; }
        public int getAmount() { return 1; }
        public boolean isEmpty() { return false; }
        public Emerald clone() { return new Emerald(); }
        public boolean equals(Object other) { return other instanceof Emerald; }
        public int hashCode() { return 1; }
        public Map<String,Object> serialize() { return Map.of("amount",1); }
        public static Emerald deserialize(Map<String,Object> values) { return new Emerald(); }
    }

    private final UUID worldId = UUID.randomUUID(), owner = UUID.randomUUID(), ally = UUID.randomUUID(),
            visitor = UUID.randomUUID(), late = UUID.randomUUID();
    private final Map<UUID,Player> online = new HashMap<>();
    private final Map<UUID,Location> positions = new HashMap<>();
    private final Map<UUID,Integer> warnings = new HashMap<>(), strikes = new HashMap<>(), messages = new HashMap<>();
    private final List<Runnable> tasks = new ArrayList<>();
    private final Map<UUID, Double> impactDamage = new HashMap<>();
    private boolean sight = true, cancelTarget;
    private UUID invisible;
    private GameMode ownerMode = GameMode.SURVIVAL;
    private final List<Long> delays = new ArrayList<>();
    private final World world = stub(World.class, (m,a) -> switch (m) {
        case "getUID" -> worldId;
        case "getNearbyPlayers" -> online.values().stream()
                .filter(p -> p.getLocation().distanceSquared((Location)a[0]) <= Math.pow((double)a[1],2)).toList();
        case "spawnParticle", "playSound" -> null;
        default -> unexpected(m);
    });
    private final Point home = new Point(0,64,0);
    private final Map<String,Map<Rank,List<Contract>>> profiles = Map.of("frontier",Map.of());
    private final Path file = Path.of(".","party-combat.yml");
    private final BountyRotation rotation;
    private final Set<UUID> roster = Set.of(owner,ally,late);
    private final MarkAndMantle plugin;
    private final GuildData data;
    private final BountyLoot loot;
    private final Encounters encounters;
    private Hunt hunt;
    private final Set<UUID> slain = new HashSet<>();
    private final Map<UUID, LivingEntity> currentTargets = new HashMap<>();

    private static void field(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target,value);
    }

    PartyCombatCheck() throws Exception {
        var scheduler = stub(BukkitScheduler.class,(m,a) -> {
            if (m.equals("runTaskLater")) delays.add((long)a[2]);
            if (m.equals("runTask") || m.equals("runTaskLater")) tasks.add((Runnable)a[1]);
            else unexpected(m);
            return null;
        });
        var manager = stub(PluginManager.class,(m,a) -> {
            if (m.equals("callEvent") && cancelTarget && a[0] instanceof EntityTargetLivingEntityEvent event)
                event.setCancelled(true);
            return null;
        });
        var server = stub(Server.class,(m,a) -> switch (m) {
            case "getPlayer" -> online.get(a[0]);
            case "getPluginManager" -> manager;
            case "getScheduler" -> scheduler;
            case "isPrimaryThread" -> true;
            default -> unexpected(m);
        });
        var singleton = Bukkit.class.getDeclaredField("server");
        singleton.setAccessible(true);
        singleton.set(null,server);
        ConfigurationSerialization.registerClass(Emerald.class);
        field(Material.EMERALD,"itemType",(Supplier<?>)() -> stub(ItemType.class,(m,a) -> switch (m) {
            case "createItemStack" -> new Emerald();
            case "getMaxStackSize" -> 64;
            default -> unexpected(m);
        }));
        field(Material.EMERALD,"blockType",(Supplier<?>)() -> null);
        field(Material.IRON_INGOT,"itemType",(Supplier<?>)() -> stub(ItemType.class,(m,a) -> m.equals("getMaxStackSize") ? 64 : unexpected(m)));
        field(Material.IRON_INGOT,"blockType",(Supplier<?>)() -> null);
        for (UUID id : Set.of(owner,ally,late,visitor)) {
            positions.put(id,new Location(world,id.equals(late)?25:id.equals(ally)?1:0,64,0));
            online.put(id,player(id));
        }
        plugin = new MarkAndMantle();
        plugin.saveResource("config.yml", false);
        var settings = YamlConfiguration.loadConfiguration(Path.of("config.yml").toFile());
        settings.set("bounty-rotation.enabled", false);
        settings.save("config.yml");
        plugin.getConfig().setDefaults(settings);
        rotation = new BountyRotation(plugin);
        field(plugin,"bountyRotation",rotation);
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled",false);
        plugin.getConfig().set("bounties.structures.barrel-loot.items",List.of());
        data = new GuildData(file,profiles);
        data.addHall(new Hall("hall","Hall","frontier",worldId,0,64,0,HallBuilder.Facing.SOUTH,HallLayout.STONEWATCH));
        data.setParty(owner,roster);
        loot = BountyLoot.load(catalogue());
        field(plugin,"bountyStructures",new BountyStructures(plugin,data));
        encounters = new Encounters(plugin,data,20,loot,null);
        tasks.clear();
    }

    private UUID permissionRemoved;
    private Player player(UUID id) {
        return stub(Player.class,(m,a) -> switch (m) {
            case "getUniqueId" -> id;
            case "getLocation" -> positions.get(id).clone();
            case "getWorld" -> world;
            case "isOnline" -> true;
            case "hasPermission" -> !id.equals(permissionRemoved);
            case "isInvisible" -> id.equals(invisible);
            case "isDead", "isMarkedInvulnerable" -> false;
            case "getGameMode" -> id.equals(owner) ? ownerMode : GameMode.SURVIVAL;
            case "sendActionBar" -> warnings.merge(id,1,Integer::sum);
            case "damage" -> {
                impactDamage.put(id, (double)a[0]);
                yield strikes.merge(id,1,Integer::sum);
            }
            case "sendMessage" -> messages.merge(id,1,Integer::sum);
            default -> unexpected(m);
        });
    }

    private static YamlConfiguration catalogue() {
        var yaml = new YamlConfiguration();
        yaml.set("rarities.plain.label","Plain");
        // Identical definitions, including the same local ID in different pools.
        for (String path : List.of("first.items.a","first.items.b","second.items.a")) {
            String item = "pools."+path+".";
            yaml.set(item+"chance",path.startsWith("first")?50:100);
            yaml.set(item+"material","EMERALD");
            yaml.set(item+"rarity","plain");
        }
        for (Rank rank : Rank.values()) {
            for (String family : List.of("ranks","multi-target-ranks")) {
                yaml.set(family+"."+rank+".first",50);
                yaml.set(family+"."+rank+".second",50);
            }
            for (String family : List.of("single-target","multi-target"))
                yaml.set("equipment-rolls."+family+"."+rank+".guaranteed",4);
        }
        return yaml;
    }

    private static Contract contract(boolean pack) {
        var loadout = CombatLoadout.read(new YamlConfiguration(),false);
        return new Contract("Test","Track",EntityType.HUSK,List.of(new Prize(Material.EMERALD,1)),loadout,
                "frontier/test",pack?List.of(new MemberSpec("Other",EntityType.HUSK,loadout)):List.of(),1,1);
    }

    private static PersistentDataContainer tags(Map<Object,Object> values) {
        return stub(PersistentDataContainer.class,(m,a) -> switch (m) {
            case "has" -> values.containsKey(a[0]);
            case "get" -> values.get(a[0]);
            case "set" -> values.put(a[0],a[2]);
            case "getOrDefault" -> values.getOrDefault(a[0],a[2]);
            default -> unexpected(m);
        });
    }

    private Mob marked(boolean helper) {
        return marked(Mob.class, hunt.id(), helper);
    }

    private Mob marked(Class<? extends Mob> species, UUID huntId, boolean helper) {
        UUID id = UUID.randomUUID();
        var values = new HashMap<Object,Object>();
        if (huntId != null) {
            values.put(MarkAndMantle.guildKey("owner"), owner.toString());
            values.put(MarkAndMantle.guildKey("hunt"), huntId.toString());
        }
        if (helper) values.put(MarkAndMantle.guildKey("reinforcement"),(byte)1);
        var pdc = tags(values);
        return stub(species,(m,a) -> switch (m) {
            case "getUniqueId" -> id;
            case "getWorld" -> world;
            case "getLocation" -> Encounters.pointLocation(world,home);
            case "getPersistentDataContainer" -> pdc;
            case "isValid", "hasAI", "isAware" -> true;
            case "hasLineOfSight" -> sight;
            case "setVelocity" -> null;
            case "isDead" -> slain.contains(id);
            case "getHealth" -> slain.contains(id)?0d:20d;
            case "getKiller" -> null;
            case "setCanJoinRaid" -> { check(!(boolean)a[0], "Marked raider joined a raid"); yield null; }
            case "getTarget" -> currentTargets.get(id);
            case "setTarget" -> currentTargets.put(id, (LivingEntity) a[0]);
            default -> unexpected(m);
        });
    }

    private static Wolf pet(UUID owner) {
        var pdc = tags(Map.of());
        return stub(Wolf.class,(m,a) -> switch (m) {
            case "isTamed" -> true;
            case "getOwnerUniqueId" -> owner;
            case "getPersistentDataContainer" -> pdc;
            default -> unexpected(m);
        });
    }

    private static Projectile arrow(Entity shooter) {
        return stub(Projectile.class,(m,a) -> m.equals("getShooter")?shooter:unexpected(m));
    }

    private static DamageSource source(Entity direct, Entity causing) {
        return stub(DamageSource.class,(m,a) -> switch (m) {
            case "getDirectEntity" -> direct;
            case "getCausingEntity" -> causing;
            default -> unexpected(m);
        });
    }

    @SuppressWarnings("removal")
    private EntityDamageByEntityEvent hit(Entity actor, Entity target, boolean allowed) {
        var cause = EntityDamageEvent.DamageCause.ENTITY_ATTACK;
        Entity causing = actor;
        if (actor instanceof Projectile shot) {
            cause = EntityDamageEvent.DamageCause.PROJECTILE;
            causing = shot.getShooter() instanceof Entity shooter ? shooter : null;
        }
        var event = new EntityDamageByEntityEvent(actor, target, cause, source(actor, causing), 3);
        encounters.protectPartyTarget(event);
        check(event.isCancelled()!=allowed,"Damage gate "+actor+" -> "+target);
        return event;
    }

    private void targeting(Mob mob, LivingEntity opponent, boolean allowed) {
        var reason = opponent instanceof Mob ? EntityTargetEvent.TargetReason.TARGET_ATTACKED_ENTITY : EntityTargetEvent.TargetReason.CLOSEST_PLAYER;
        var event = new EntityTargetLivingEntityEvent(mob,opponent,reason);
        encounters.target(event);
        if (allowed) check(event.getTarget()==opponent,"Eligible native target replaced");
        else check(event.getTarget() instanceof Player p && roster.contains(p.getUniqueId()),
                "Forbidden target did not redirect to a hunter");
    }

    private void runTasks() {
        var batch = List.copyOf(tasks);
        tasks.clear();
        batch.forEach(Runnable::run);
    }

    private static final class Shot {
        Entity shooter;
        boolean removed;
        final Arrow arrow;

        Shot(Entity shooter) {
            this.shooter = shooter;
            var pdc = tags(new HashMap<>());
            arrow = stub(Arrow.class, (method, args) -> switch (method) {
                case "getShooter" -> this.shooter;
                case "getPersistentDataContainer" -> pdc;
                case "remove" -> { removed = true; yield null; }
                default -> unexpected(method);
            });
        }
        void impact(Encounters fights, Entity target, boolean friendly) {
            var event = new ProjectileHitEvent(arrow, target, null, null);
            fights.protectProjectileImpact(event);
            check(event.isCancelled() == friendly && removed == friendly, "Wrong allied arrow impact");
        }
    }

    private void capEvokers() throws Exception {
        var y = new YamlConfiguration();
        y.set("name","Host"); y.set("clue","Six guards"); y.set("mob","HUSK");
        y.set("rewards",List.of("EMERALD 1"));
        y.set("companions.caster.name","Hexer"); y.set("companions.caster.mob","EVOKER");
        Contract host = Contract.read(y, "frontier/host", Rank.S);
        for (var rank : List.of(Rank.A, Rank.B, Rank.C, Rank.D))
            expectInvalid(() -> Contract.read(y, "frontier/host", rank));
        y.set("companions.caster.count",2);
        expectInvalid(() -> Contract.read(y, "frontier/host", Rank.S));
        y.set("companions.caster.count",1);
        y.set("companions.other.name","Another"); y.set("companions.other.mob","EVOKER");
        expectInvalid(() -> Contract.read(y, "frontier/host", Rank.S));
        y.set("companions",null); y.set("mob","EVOKER");
        expectInvalid(() -> Contract.read(y, "frontier/host", Rank.S));
        check(data.encounterFor(visitor,host).companions().getFirst().mob()==EntityType.WITCH,"solo reserve");
        check(data.encounterFor(owner,host) == host,"first party should get the Evoker");
        var first = new Hunt(UUID.randomUUID(),"hall",Rank.S,host,0,0,100,12,home,null,null,false,false);
        UUID next = UUID.randomUUID();
        data.setParty(next,Set.of(next,UUID.randomUUID()));
        var round = plugin.currentRound(data.halls.get("hall"),Rank.S);
        data.acceptHunt(owner,first,1L,round);
        var other = new GuildData(file,profiles);
        var reserve = other.encounterFor(next,host);
        check(reserve.evokerSlot()<0 && reserve.companions().getFirst().mob()==EntityType.WITCH
                && reserve.prizes().equals(host.prizes()) && reserve.count()==host.count(),"reload reservation");
        try {
            other.acceptHunt(next,first,1L,round);
            throw new AssertionError("second live Evoker was allowed");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("Evoker"),expected.toString());
        }
        Hunt killed = first.withMember(1,new MemberState(null,null,true),home,Set.of());
        data.setHunt(owner,killed);
        check(new GuildData(file,profiles).encounterFor(next,host)==host,"defeated Evoker kept the slot");
        data.setHunt(owner,null);
        data.setParty(next,Set.of());
        System.out.println("PASS Evoker rank, counts, solo fallback, parallel reservations, reload and defeat");
    }

    private static void expectInvalid(Runnable check) {
        try { check.run(); throw new AssertionError("forbidden Evoker layout accepted"); }
        catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("Evoker"),expected.toString());
        }
    }


    private IceBall ice(Mob shooter) {
        var values = tags(new HashMap<>());
        var ball = stub(IceBall.class,(m,a) -> switch (m) {
            case "getShooter" -> shooter;
            case "getPersistentDataContainer" -> values;
            default -> unexpected(m);
        });
        encounters.rememberShooterHunt(new ProjectileLaunchEvent(ball));
        return ball;
    }

    private void iceAndAwareness() throws Exception {
        hunt = new Hunt(UUID.randomUUID(),"hall",Rank.S,contract(false),0,0,100,16,home,null,null,false,false);
        var frost = marked(Frostbite.class,hunt.id(),false);
        hunt = hunt.withTarget(home,frost.getUniqueId());
        data.setHunt(owner,hunt);
        var player = online.get(owner);
        var team = online.get(ally);
        var shot = ice(frost);
        var hit = hit(shot,team,true);
        check(encounters.freezingVictim(hit) == team,"active Frostbite ice ball missed party member");
        hit.setCancelled(true);
        check(encounters.freezingVictim(hit) == null,"cancelled hit froze player");
        hit.setCancelled(false);
        hit.setDamage(0);
        check(encounters.freezingVictim(hit) == null,"zero damage froze player");
        var stranger = hit(shot,online.get(visitor),false);
        stranger.setCancelled(false);
        check(encounters.freezingVictim(stranger) == null,"bystander frozen");
        for (var shooter : List.of(marked(Frostbite.class,null,false),
                marked(Frostbite.class,hunt.id(),false), marked(false))) {
            check(encounters.freezingVictim(hit(ice(shooter),player,true)) == null,"untracked shooter froze player");
        }
        var stale = hit(shot,player,true);
        shot.getPersistentDataContainer().set(MarkAndMantle.guildKey("hunt"),
                org.bukkit.persistence.PersistentDataType.STRING, UUID.randomUUID().toString());
        check(encounters.freezingVictim(stale) == null,"wrong hunt projectile froze player");

        var old = positions.get(owner);
        var allyPos = positions.get(ally);
        var origin = frost.getLocation();
        positions.put(owner,origin.clone().add(20.01,0,0));
        positions.put(ally,origin.clone().add(22,0,0));
        encounters.alertDefender(frost,hunt);
        check(frost.getTarget() == null,"ignored 20 block server setting");
        positions.put(owner,origin.clone().add(20,0,0));
        for (var mode : List.of(GameMode.SPECTATOR, GameMode.CREATIVE)) {
            ownerMode = mode;
            encounters.alertDefender(frost,hunt);
            check(frost.getTarget() == null,"acquired " + mode);
        }
        ownerMode = GameMode.SURVIVAL;
        invisible = owner;
        encounters.alertDefender(frost,hunt);
        check(frost.getTarget() == null,"acquired invisible hunter");
        invisible = null;
        permissionRemoved = owner;
        encounters.alertDefender(frost,hunt);
        check(frost.getTarget() == null,"acquired ineligible hunter");
        permissionRemoved = null;
        sight = false;
        encounters.alertDefender(frost,hunt);
        check(frost.getTarget() == null,"acquired through cover");
        sight = true;
        cancelTarget = true;
        encounters.alertDefender(frost,hunt);
        check(frost.getTarget() == null,"ignored target event veto");
        cancelTarget = false;
        encounters.alertDefender(frost,hunt);
        check(frost.getTarget() == player,"missed player at exact range");
        positions.put(ally,allyPos);
        encounters.alertDefender(frost,hunt);
        check(frost.getTarget() == player,"interrupted active pursuit");
        frost.setTarget(null);
        encounters.alertDefender(frost,hunt);
        check(frost.getTarget() == team,"missed closer party member");
        positions.put(owner,old);
        frost.setTarget(null);
        var expired = hit(ice(frost),player,true);
        data.setHunt(owner,null);
        encounters.alertDefender(frost,hunt);
        check(frost.getTarget() == null && encounters.freezingVictim(expired) == null,"stale bounty active");
        System.out.println("PASS Ice Ball ownership, hit gating, custom aggro boundary, eligibility, target veto and pursuit");
    }

    private void nativeEffects() throws Exception {
        var party = online.get(ally);
        var stranger = online.get(visitor);
        hunt = new Hunt(UUID.randomUUID(),"hall",Rank.S,contract(true),0,0,100,15,home,null,null,false,false);
        var witch = marked(Witch.class,hunt.id(),false);
        var caster = (Evoker)marked(Evoker.class,hunt.id(),false);
        var friend = marked(true);
        hunt = hunt.withMember(0,new MemberState(witch.getUniqueId(),home,false),home,Set.of())
                .withMember(1,new MemberState(caster.getUniqueId(),home,false),home,Set.of());
        data.setHunt(owner,hunt);
        for (var spell : List.of(Spellcaster.Spell.SUMMON_VEX, Spellcaster.Spell.WOLOLO, Spellcaster.Spell.FANGS)) {
            var cast = new EntitySpellCastEvent(caster,spell);
            encounters.restrictSpells(cast);
            check(cast.isCancelled()==(spell!=Spellcaster.Spell.FANGS), "marked Evoker " + spell);
            var wild = new EntitySpellCastEvent((Evoker)marked(Evoker.class,null,false),spell);
            encounters.restrictSpells(wild);
            check(!wild.isCancelled(),"interfered with wild Evoker");
        }
        var fangs = stub(EvokerFangs.class,(m,a) -> m.equals("getOwner")?caster:unexpected(m));
        hit(fangs,party,true);
        hit(fangs,stranger,false);
        hit(fangs,friend,false);
        var pdc = tags(new HashMap<>());
        var potion = stub(SplashPotion.class,(m,a) -> switch(m) {
            case "getShooter" -> witch;
            case "getPersistentDataContainer" -> pdc;
            default -> unexpected(m);
        });
        var victims = new HashMap<LivingEntity,Double>();
        for (var target : List.of(party,stranger,caster,friend)) victims.put(target,0.8);
        var splash = new PotionSplashEvent(potion,party,null,null,victims);
        encounters.protectFromSplash(splash);
        check(splash.getIntensity(party)==0.8 && splash.getIntensity(stranger)==0
                && splash.getIntensity(friend)==0 && splash.getIntensity(caster)==0,"leaking potion effect");
        for (var target : List.of(party,stranger,friend)) {
            var ice = stub(IceBall.class,(m,a) -> switch (m) {
                case "getShooter" -> witch;
                case "remove" -> null;
                default -> unexpected(m);
            });
            var impact = new ProjectileHitEvent(ice,target,null,null);
            encounters.protectProjectileImpact(impact);
            check(impact.isCancelled() == (target != party),"ice splash hit disallowed target");
        }
        new Shot(witch).impact(encounters,stranger,true);
        data.setHunt(owner,null);
        encounters.protectFromSplash(splash);
        check(splash.isCancelled(),"potion active after retirement");
        System.out.println("PASS Witch effects, fangs, Vex prevention, friendly ice and arrows, visitors and unmarked casters");
    }


    private void specialAttacks() throws Exception {
        hunt = new Hunt(UUID.randomUUID(),"hall",Rank.S,contract(false),0,0,100,14,home,null,null,false,false);
        var boss = marked(false);
        hunt = hunt.withTarget(home,boss.getUniqueId());
        data.setHunt(owner,hunt);
        var cast = Encounters.class.getDeclaredMethod("castAttack",Player.class,Hunt.class,Mob.class,CombatLoadout.class,long.class);
        cast.setAccessible(true);
        var ready = Encounters.class.getDeclaredMethod("attackReady",Hunt.class,long.class);
        ready.setAccessible(true);
        var config = new YamlConfiguration();
        var start = positions.get(ally);
        config.set("combat.ability-cooldown-seconds",11);
        config.set("combat.heavy-attack-damage",30);
        config.set("combat.ground-slam-damage",16);
        config.set("combat.charge-damage",13);
        for (String choice : List.of("heavy","ground-slam","charge")) {
            config.set("combat.abilities",choice.equals("heavy")?List.of():List.of(choice));
            var combat = CombatLoadout.read(config,false);
            long at = 100L;
            delays.clear();
            check((boolean)cast.invoke(encounters,online.get(owner),hunt,boss,combat,at),choice);
            check(!(boolean)ready.invoke(encounters,hunt,at+10_999_999_999L)
                    && (boolean)ready.invoke(encounters,hunt,at+11_000_000_000L), "cooldown " + choice);
            check(impactDamage.isEmpty(),"no wind-up");
            check(delays.getLast() == (choice.equals("heavy") ? 40L : 30L), "wrong warning time for " + choice);
            // The owner stays on the mark. An ally sidesteps. A visitor and a late party
            // member step inside the area without ever seeing the initial warning.
            positions.put(ally,start.clone().add(5,0,0));
            positions.put(late,start);
            runTasks();
            if (choice.equals("charge")) {
                check(impactDamage.isEmpty(),"charge did not wait for movement");
                runTasks();
            }
            double damage = choice.equals("charge") ? 13 : choice.equals("heavy") ? 30 : 16;
            check(impactDamage.equals(Map.of(owner,damage)),choice+" wrong recipients or damage "+impactDamage);
            impactDamage.clear();
            positions.put(ally,start);
            positions.put(late,start.clone().add(24,0,0));
        }
        cast.invoke(encounters,online.get(owner),hunt,boss,CombatLoadout.read(config,false),100L);
        sight = false;
        runTasks(); runTasks();
        sight = true;
        check(impactDamage.isEmpty(),"charge hit through a wall");
        config.set("combat.abilities",List.of());
        var heavy = CombatLoadout.read(config,false);
        sight = false;
        check(!(boolean)cast.invoke(encounters,online.get(owner),hunt,boss,heavy,100L),"cast from cover");
        sight = true;
        check((boolean)cast.invoke(encounters,online.get(owner),hunt,boss,heavy,100L),"no visible cast");
        sight = false;
        runTasks();
        check(impactDamage.isEmpty(),"heavy hit a hunter behind cover");
        sight = true;
        cast.invoke(encounters,online.get(owner),hunt,boss,CombatLoadout.read(config,false),100L);
        data.setHunt(owner,null);
        runTasks(); runTasks();
        check(impactDamage.isEmpty(),"retired hunt hit a player");
        strikes.clear();
        warnings.clear();
        System.out.println("PASS heavy, slam and charge damage, shared cooldown, sidestep, late entry, cover and cancellation");
    }


    private void dustroadSkirmishers() throws Exception {
        var yaml = new YamlConfiguration();
        try (var reader = new java.io.InputStreamReader(plugin.getResource("encounter-dev9.yml"), java.nio.charset.StandardCharsets.UTF_8)) {
            yaml.load(reader);
        }
        Contract contract = Contract.read(yaml.getConfigurationSection("badlands.dev9-skirmishers"), "badlands/dev9-skirmishers", Rank.C);
        hunt = new Hunt(UUID.randomUUID(),"hall",Rank.C,contract,0,0,100,11,home,null,null,false,false);
        var pack = new ArrayList<Mob>();
        for (MemberSpec spec : contract.members()) {
            Mob mob = marked(spec.mob().getEntityClass().asSubclass(Mob.class), hunt.id(), false);
            hunt = hunt.withMember(pack.size(), new MemberState(mob.getUniqueId(), home, false), home, Set.of());
            pack.add(mob);
        }
        data.setHunt(owner, hunt);
        Mob leader = pack.getFirst(), guard = pack.get(1), marksman = pack.get(2);
        check(leader instanceof Pillager && guard instanceof Husk && marksman instanceof Skeleton, "Unexpected skirmisher catalogue");
        pack.add(marked(true));
        for (Mob mob : pack) {
            for (Mob friend : pack) {
                if (mob == friend) continue;
                hit(mob, friend, false);
                hit(arrow(mob), friend, false);
                targeting(mob, friend, false);
            }
            targeting(mob, online.get(owner), true);
        }

        Mob anotherHunt = marked(Skeleton.class, UUID.randomUUID(), false);
        Mob wild = marked(Skeleton.class, null, false);
        for (Mob stranger : List.of(anotherHunt, wild)) {
            targeting(marksman, stranger, true);
            hit(stranger, guard, true);
            new Shot(marksman).impact(encounters, stranger, false);
        }
        var unaffiliated = new Shot(online.get(owner));
        encounters.rememberShooterHunt(new ProjectileLaunchEvent(unaffiliated.arrow));
        unaffiliated.impact(encounters, guard, false);
        new Shot(marksman).impact(encounters, guard, true); // Already in flight at upgrade.
        var shot = new Shot(marksman);
        encounters.rememberShooterHunt(new ProjectileLaunchEvent(shot.arrow));
        var playerHit = hit(shot.arrow, online.get(owner), true);
        encounters.rangedDamage(playerHit);
        check(playerHit.getDamage() == 4, "Veteran Marksman lost its configured damage");
        shot.impact(encounters, online.get(owner), false);
        shot.shooter = null;
        hit(shot.arrow, guard, false);
        var ignition = new EntityCombustByEntityEvent(shot.arrow, guard, 5f);
        encounters.protectFromFire(ignition);
        check(ignition.isCancelled(), "Ally ignited after shooter unloaded");
        shot.impact(encounters, guard, true);

        leader.setTarget(marksman);
        marksman.setTarget(leader);
        var chunk = stub(Chunk.class, (m,a) -> m.equals("getWorld") ? world : unexpected(m));
        encounters.loaded(new org.bukkit.event.world.EntitiesLoadEvent(chunk, List.of(leader, marksman)));
        for (Mob mob : List.of(leader, marksman)) {
            check(mob.getTarget() instanceof Player p && data.roster(owner).contains(p.getUniqueId()), "Persisted allied target survived reload");
        }
        var present = Map.copyOf(online);
        online.clear();
        var isolated = new EntityTargetLivingEntityEvent(guard, marksman, EntityTargetEvent.TargetReason.TARGET_ATTACKED_ENTITY);
        encounters.target(isolated);
        check(isolated.getTarget() == null, "Guard pursued ally with no eligible hunter");
        online.putAll(present);
        data.setHunt(owner, null);
        System.out.println("PASS Dustroad Skirmishers with " + data.roster(owner).size()
                + " hunter(s), marked allies and helpers, melee and arrows, eligibility, ignition and reload");
    }

    private void run() throws Exception {
        capEvokers();
        iceAndAwareness();
        nativeEffects();
        specialAttacks();
        var parties = new Parties(plugin,data,ignored -> false);
        for (var command : List.of("leave","disband","kick","status","menu")) {
            UUID actor = command.equals("leave")?ally:owner;
            int before = messages.getOrDefault(actor,0);
            parties.command(online.get(actor),new String[]{command,ally.toString(),"extra"});
            check(messages.getOrDefault(actor,0)==before+1 && new GuildData(file,profiles).roster(owner).equals(roster),
                    "Malformed party command changed membership or gave no error");
        }
        for (boolean pack : List.of(true,false)) {
            var picks = loot.roll(Rank.S, contract(pack), new Random(8));
            check(picks.size()==3 && picks.get(0)!=picks.get(1),"Equal catalogue entries collapsed");
        }
        parties.command(online.get(ally),new String[]{"leave"});
        check(data.roster(owner).equals(Set.of(owner,late)),"Valid leave rejected");
        parties.command(online.get(owner),new String[]{"disband"});
        check(data.roster(owner).equals(Set.of(owner)),"Valid disband rejected");
        hunt = new Hunt(UUID.randomUUID(),"hall",Rank.S,contract(false),0,0,100,11,home,null,null,false,false);
        Mob solo = marked(false);
        data.setHunt(owner,hunt.withTarget(home,solo.getUniqueId()));
        hit(solo,online.get(visitor),false);
        encounters.recordContribution(hit(pet(visitor),solo,true));
        hit(solo,online.get(visitor),true);
        data.setHunt(owner,null);
        dustroadSkirmishers();
        data.setParty(owner,roster);
        dustroadSkirmishers();
        hunt = new Hunt(UUID.randomUUID(),"hall",Rank.S,contract(true),0,0,100,11,home,null,null,false,false);
        Mob primary = marked(false), companion = marked(false), helper = marked(true);
        hunt = hunt.withMember(0,new MemberState(primary.getUniqueId(),home,false),home,Set.of())
                .withMember(1,new MemberState(companion.getUniqueId(),home,false),home,Set.of());
        data.setHunt(owner,hunt);
        Wolf alliedPet = pet(ally), outsiderPet = pet(visitor);
        for (Mob mob : List.of(primary,companion,helper)) {
            for (Entity outsider : List.of(online.get(visitor),outsiderPet)) {
                hit(outsider,mob,false);
                hit(arrow(outsider),mob,false);
                hit(mob,outsider,false);
                hit(arrow(mob),outsider,false);
                targeting(mob,(LivingEntity)outsider,false);
            }
            targeting(mob,online.get(ally),true);
            hit(arrow(mob),alliedPet,true);
            hit(online.get(owner),mob,true);
            hit(pet(UUID.randomUUID()),mob,false);
        }
        encounters.recordContribution(hit(arrow(alliedPet),primary,true));
        check(ally.toString().equals(primary.getPersistentDataContainer().get(MarkAndMantle.guildKey("loot-contributors"),
                org.bukkit.persistence.PersistentDataType.STRING)),"Missing tame-owner contribution");
        var cast = Encounters.class.getDeclaredMethod("castAttack",Player.class,Hunt.class,Mob.class,CombatLoadout.class,long.class);
        cast.setAccessible(true);
        check((boolean)cast.invoke(encounters,online.get(owner),hunt,primary,hunt.contract().combat(),1L),"Heavy strike not cast");
        check(warnings.equals(Map.of(owner,1,ally,1)),"Wrong strike warnings");
        positions.put(late,positions.get(ally));
        runTasks();
        check(strikes.equals(Map.of(owner,1,ally,1)),"Unwarned late entrant or visitor struck");
        check((boolean)cast.invoke(encounters,online.get(owner),hunt,primary,hunt.contract().combat(),2L),"Second warning missing");
        permissionRemoved = owner;
        runTasks();
        permissionRemoved = null;
        check(strikes.equals(Map.of(owner,1,ally,1)),"Delayed attack ignored a driver losing permission");

        var death = new EntityDeathEvent(primary,source(alliedPet,alliedPet),new ArrayList<>(),4);
        encounters.suppressDrops(death);
        check(death.getDroppedExp()==0,"Tagged target dropped experience");
        byte[] before = Files.readAllBytes(file);
        encounters.death(death);
        death.setCancelled(true); // Listener later in the same dispatch revives the target.
        runTasks();
        check(Arrays.equals(before,Files.readAllBytes(file)) && data.hunts.get(owner)==hunt,"Cancelled death advanced the hunt");
        death.setCancelled(false);
        encounters.death(death);
        runTasks();
        check(Arrays.equals(before,Files.readAllBytes(file)),"Live target was credited");

        var issuedRound = plugin.currentRound(data.halls.get(hunt.hall()), hunt.rank());
        rotation.refresh("frontier", List.of(hunt.rank()));
        slain.add(primary.getUniqueId());
        slain.add(companion.getUniqueId());
        encounters.death(death);
        encounters.death(new EntityDeathEvent(companion,source(online.get(owner),online.get(owner)),new ArrayList<>()));
        check(data.hunts.get(owner)==hunt,"Death published before final dispatch");
        online.clear(); // Capture eligibility at the kill. No online recipient to place a chest for.
        runTasks();
        GuildData disk = new GuildData(file,profiles);
        var round = plugin.currentRound(data.halls.get(hunt.hall()), hunt.rank());
        check(!round.equals(issuedRound) && disk.completion(owner,hunt.contract().id(),issuedRound) == null,
                "party lock used the rotation at issuance");
        for (UUID id : roster)
            check(disk.completion(id,hunt.contract().id(),round) == Completion.PARTY, "Missing party lock for " + id);
        check(disk.completion(visitor,hunt.contract().id(),round) == null, "A bystander received a party lock");
        for (UUID id : List.of(owner,ally))
            check(disk.hunts.get(id).complete() && disk.pendingGear(id).size()==3,"Missing party payout for "+id);
        check(disk.hunts.get(late)==null && disk.hunts.get(visitor)==null,"Unearned party credit");
        System.out.println("PASS malformed commands, catalogue identity, native targeting and reciprocal player/projectile/pet damage, "
                +"strike warnings, cancelled/revived deaths, same-tick kills and persisted owner credit");
    }

    public static void main(String[] args) throws Exception {
        new PartyCombatCheck().run();
    }
}
