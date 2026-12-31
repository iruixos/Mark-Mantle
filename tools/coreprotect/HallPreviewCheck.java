package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Contract;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import net.coreprotect.config.ConfigHandler;
import net.coreprotect.consumer.Consumer;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.block.Banner;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static com.iruixos.markandmantle.FixtureServer.check;
import static com.iruixos.markandmantle.FixtureServer.stub;
import static com.iruixos.markandmantle.FixtureServer.unexpected;

/** Run the actual guildhall commands with a vendor history database and a simulated Paper world. */
final class HallPreviewCheck {
    public interface ProtectedBlocks extends Plugin {
        boolean hasProtectedBlocks(World world, BoundingBox box);
    }

    private final BoardWorld world;
    private final MarkAndMantle plugin = new MarkAndMantle();
    private final Map<String, Map<Rank, List<Contract>>> profiles = new HashMap<>();
    private final Path registry = Path.of("preview-guild.yml");
    private final GuildData guild;
    private final Player operator;
    private final ArrayList<String> messages = new ArrayList<>();
    private boolean permitted = true;
    private int playerZ = 235;
    private int particles;

    HallPreviewCheck(BoardWorld world) throws Exception {
        WillowmereCheck.field("hallWork").set(plugin, HallWork.INLINE);
        this.world = world;
        world.flatTerrain = true;
        for (var layout : HallLayout.values()) profiles.put(layout.defaultProfile, Map.of());
        guild = new GuildData(registry, profiles);
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled", false);
        var structures = new BountyStructures(plugin, guild);
        if (Files.notExists(Path.of("config.yml"))) Files.writeString(Path.of("config.yml"), "{}\n");
        set("data", guild);
        set("bountyStructures", structures);
        set("lootCaches", new LootCaches(plugin, structures.protection()));
        set("hallProtection", new HallProtection(false, inventory -> false));
        var id = UUID.randomUUID();
        operator = stub(Player.class, (method, args) -> switch (method) {
            case "getUniqueId" -> id;
            case "getWorld" -> world.world;
            case "getLocation" -> new Location(world.world, 151.5, 128, playerZ + 0.5);
            case "getBoundingBox" -> new BoundingBox(151.2, 128, playerZ + 0.2, 151.8, 129.8, playerZ + 0.8);
            case "getType" -> org.bukkit.entity.EntityType.PLAYER;
            case "isOnline" -> true;
            case "hasPermission" -> permitted;
            case "sendMessage" -> messages.add(((TextComponent)args[0]).content());
            case "spawnParticle" -> { particles++; yield null; }
            default -> unexpected(method);
        });
        world.players.add(operator);
        world.occupants.add(operator);
    }

    private void set(String name, Object value) throws Exception {
        var field = MarkAndMantle.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(plugin, value);
    }

    private void command(String args) {
        messages.clear();
        plugin.onCommand(operator, null, "mam", ("guildhall " + args).split(" "));
        check(messages.stream().noneMatch(line -> line.contains("CoreProtect")), "unexpected history message: " + messages);
    }

    private void expect(String part) {
        check(messages.stream().anyMatch(line -> line.contains(part)), "expected '" + part + "', got " + messages);
    }

    private static void queue(int size) { Consumer.consumer_id.put(0, new Integer[]{size, size}); }

    @SuppressWarnings("unchecked")
    private void expirePreview() throws Exception {
        var field = MarkAndMantle.class.getDeclaredField("previews");
        field.setAccessible(true);
        var previews = (Map<UUID, Object>) field.get(plugin);
        var current = previews.get(operator.getUniqueId());
        var type = current.getClass();
        var constructor = type.getDeclaredConstructor(HallBuilder.Site.class, HallBuilder.Plan.class, long.class);
        constructor.setAccessible(true);
        var site = type.getDeclaredMethod("site");
        var plan = type.getDeclaredMethod("plan");
        site.setAccessible(true);
        plan.setAccessible(true);
        previews.put(operator.getUniqueId(), constructor.newInstance(site.invoke(current), plan.invoke(current), 0L));
    }

    private void pendingSurvey(String preview) {
        world.chunkLoad = new CompletableFuture<>();
        command(preview);
        expect("Surveying");
    }

    private void cancelledSurveys(String preview, String create) {
        pendingSurvey(preview);
        permitted = false;
        world.chunkLoad.complete(null);
        permitted = true;
        command(create);
        expect("fresh preview");

        pendingSurvey(preview);
        plugin.leavePreviewWorld(new org.bukkit.event.player.PlayerChangedWorldEvent(operator, world.world));
        world.chunkLoad.complete(null);
        command(create);
        expect("fresh preview");

        pendingSurvey(preview);
        var obsolete = world.chunkLoad;
        world.chunkLoad = CompletableFuture.completedFuture(null);
        command("preview second south 254 235 --layout willowmere");
        expect("create second");
        obsolete.complete(null);
        command(create);
        expect("fresh preview");
    }

    private static Plugin claimed() {
        return stub(ProtectedBlocks.class, (method, args) -> switch (method) {
            case "isEnabled", "hasProtectedBlocks" -> true;
            default -> unexpected(method);
        });
    }

    private void validateSite(String preview, String create) throws Exception {
        world.plugins.put("WorldGuard", stub(Plugin.class, (method, args) ->
                method.equals("isEnabled") ? false : unexpected(method)));
        command(preview);
        expect("WorldGuard");
        world.plugins.remove("WorldGuard");
        command(create);
        expect("fresh preview");

        command(preview);
        expect("within two minutes");
        var show = MarkAndMantle.class.getDeclaredMethod("showPreviews");
        show.setAccessible(true);
        show.invoke(plugin);
        check(particles > 0 && world.writes == 0, "the outline must be visible and read-only");
        command(create);
        expect("occupies the planned edit");
        playerZ += 3;

        world.plugins.put("WayBridge", claimed());
        command(create);
        expect("WayBridge registered infrastructure");
        world.plugins.remove("WayBridge");
        permitted = false;
        command(create);
        expect("permission");
        permitted = true;

        var step = new Point(151, 128, 235);
        world.cells.put(step, world.new Cell(world.data(Material.DIRT)));
        command(create);
        expect("site changed after previewing");
        world.cells.remove(step);
        expirePreview();
        command(create);
        expect("fresh preview");
        check(guild.halls.isEmpty() && world.writes == 0 && world.delayed.isEmpty(), "a refused create placed or scheduled a hall");
    }

    private void build(String id) throws Exception {
        int writes = world.writes;
        command("create " + id);
        expect("generated.");
        check(world.writes > writes && world.delayed.isEmpty() && world.fromWorker.isEmpty(), "build scheduled a history retry");
        var hall = guild.halls.get(id);
        check(hall != null && hall.equals(new GuildData(registry, profiles).halls.get(id)), "hall registration was not saved");
        HallRemoval.verifyRecord(Path.of("hall-blocks", id + ".dat.gz"), hall);
        check(Files.notExists(Path.of("hall-blocks", id + ".pending")), "completed build left a pending transaction");
        for (var rank : Rank.values()) {
            check(world.block(hall.lectern(rank)).getType() == Material.LECTERN, "missing " + rank + " lectern");
        }
        command("create " + id);
        expect("fresh preview");
    }

    private void reloadFixtures(Statement sql) throws Exception {
        queue(1);
        int writes = world.writes;
        var restarted = WillowmereCheck.start(new GuildData(registry, profiles));
        var hall = guild.halls.get("red-mesa");
        check(WillowmereCheck.station(restarted, world, hall.lectern(Rank.D)) != null
                        && world.writes == writes && world.delayed.isEmpty() && world.fromWorker.isEmpty(),
                "new halls scheduled legacy terrain work on reload");

        // An intentionally empty rooftop stays empty, even with no old migration marker.
        var roof = hall.at(new Point(-7, 17, 9)); // Bell tower roof
        check(world.block(roof).getType() == Material.LANTERN, "roof lantern missing from new construction");
        world.block(roof).getChunk().getPersistentDataContainer().remove(MarkAndMantle.guildKey("red_mesa_roof/red-mesa/5_6"));
        world.cells.remove(roof);
        WillowmereCheck.load(restarted, world, roof);
        check(world.writes == writes && world.delayed.isEmpty() && world.fromWorker.isEmpty(), "roof retrofit was scheduled");

        // Reopen an uninstalled lobby fixture with a real prior placement in its column.
        var lobby = hall.at(new Point(-10, 4, 5));
        var markers = world.block(lobby).getChunk().getPersistentDataContainer();
        var key = MarkAndMantle.guildKey("red_mesa_lobby/red-mesa/4_4_5");
        check(markers.has(key) && world.block(lobby).getType() == Material.LANTERN, "lobby template or marker missing");
        markers.remove(key);
        world.cells.remove(lobby);
        String table = ConfigHandler.prefix + "block";
        sql.executeUpdate("INSERT INTO " + table + "(wid,action,x,y,z) VALUES(1,1," + lobby.x() + ",5," + lobby.z() + ")");
        WillowmereCheck.load(restarted, world, lobby);
        check(world.block(lobby).getType() == Material.LANTERN && markers.has(key) && world.delayed.isEmpty(),
                "committed placement or busy queue held up a lobby fixture");
        check(world.block(roof).getType().isAir(), "lobby work altered the existing roof");

        var points = new ArrayList<Point>();
        var custom = guild.halls.get("stonewatch").at(new Point(-4, 3, 16));
        var removed = guild.halls.get("sunspire").at(new Point(2, 4, 20));
        var tagged = hall.at(new Point(-10, 2, 15));
        var owner = new NamespacedKey("fixture", "owner");
        for (var existing : guild.halls.values()) {
            var style = existing.layout().style;
            for (var fixture : style.fixtures) {
                if (fixture.material() != style.banner) continue;
                var p = existing.at(fixture.position());
                world.block(p).getChunk().getPersistentDataContainer().remove(HallStyle.marker(existing, fixture.position()));
                world.cells.remove(p);
                sql.executeUpdate("INSERT INTO " + table + "(wid,action,x,y,z) VALUES(1,1," + p.x() + "," + p.y() + "," + p.z() + ")");
                points.add(p);
            }
            for (var stock : style.stockStandards()) {
                var p = existing.at(stock.position());
                world.block(p).getChunk().getPersistentDataContainer().remove(HallStyle.marker(existing, stock.position()));
                if (p.equals(removed)) world.cells.remove(p);
                else world.cell(p).patterns = p.equals(custom) ? style.patterns().reversed() : List.of();
                points.add(p);
            }
        }
        world.cell(tagged).tags.set(owner, PersistentDataType.STRING, "builder");
        int requests = world.coreProtectRequests;
        for (var p : points) WillowmereCheck.load(restarted, world, p);
        for (var existing : guild.halls.values()) {
            var style = existing.layout().style;
            for (var p : style.standards(existing)) {
                if (p.equals(removed)) check(world.block(p).getType().isAir(), "player removal was overwritten");
                else if (p.equals(tagged)) check(world.cell(p).patterns.isEmpty()
                        && "builder".equals(world.cell(p).tags.get(owner, PersistentDataType.STRING)), "tagged banner altered");
                else check(world.block(p).getState() instanceof Banner applied && applied.getPatterns().equals(
                        p.equals(custom) ? style.patterns().reversed() : style.patterns()), "incorrect crest in " + existing.id());
            }
        }
        int upgraded = world.writes;
        for (var p : points) WillowmereCheck.load(restarted, world, p);
        check(world.writes == upgraded && world.coreProtectRequests == requests
                && world.delayed.isEmpty() && world.fromWorker.isEmpty(), "fixture work repeated or consulted CoreProtect");
        System.out.println("PASS indoor, outdoor and stock standards across six registered halls during a busy queue, including edited and removed banners");
    }

    private void interruptedBuild() throws Exception {
        String id = "interrupted";
        command("preview " + id + " south 854 235 --layout red-mesa");
        expect("within two minutes");
        world.afterSave = () -> world.plugins.put("WayBridge", claimed());
        command("create " + id);
        expect("WayBridge registered infrastructure");
        Path pending = Path.of("hall-blocks", id + ".pending");
        check(!guild.halls.containsKey(id) && HallJournal.read(pending).action() == HallJournal.Action.CREATE,
                "claim acquired during the world save allowed registration or lost the terrain journal");

        world.afterSave = () -> {};
        world.plugins.remove("WayBridge");
        queue(0);
        world.delayed.removeFirst().run();
        check(Files.notExists(pending), "cleared claim did not release the transaction");
        check(Files.notExists(Path.of("hall-blocks", id + ".dat.gz")) && world.delayed.isEmpty()
                        && world.block(new Point(854, 128, 235)).getType().isAir()
                        && world.chunkTags.values().stream().flatMap(tags -> tags.getKeys().stream())
                                .noneMatch(key -> key.getKey().contains("/" + id + "/")),
                "rollback left terrain, journals or fixture markers");
    }

    void run(Statement sql) throws Exception {
        String preview = "preview red-mesa south 151 235";
        String create = "create red-mesa";
        sql.executeUpdate("INSERT INTO " + ConfigHandler.prefix + "block(wid,action,x,y,z) VALUES(1,1,151,5,234)");
        var protection = plugin.bountyStructures().protection();
        check(protection.recordedPlacement(world.world, 151, 234, 0).join().isPresent(), "test site must have confirmed placement history");
        int baseline = world.coreProtectRequests;
        command(preview);
        expect("within two minutes");
        queue(1);
        cancelledSurveys(preview, create);
        validateSite(preview, create);
        command(preview);
        expect("within two minutes");
        build("red-mesa");

        command("preview overlap south 151 235 --layout red-mesa");
        expect("overlaps");
        queue(0);
        ConfigHandler.databaseReachable = false;
        try {
            int x = 204;
            for (var layout : HallLayout.values()) {
                if (layout == HallLayout.RED_MESA) continue;
                command("preview " + layout.id + " south " + x + " 235");
                expect("within two minutes");
                build(layout.id);
                x += 65;
            }
        } finally {
            ConfigHandler.databaseReachable = true;
        }
        check(world.coreProtectRequests == baseline, "manual commands or fresh fixtures looked up CoreProtect");
        System.out.println("PASS all six manual halls, a busy queue with real recorded placement, database outage, saved registrations and zero CoreProtect requests");
        System.out.println("PASS particles, survey cancellation, permission, expiry, occupied site, changed terrain, regions and hall overlap");

        reloadFixtures(sql);
        queue(1);
        interruptedBuild();
        protection.quarantine(BoardWorld.ID);
        command("preview quarantined south 954 235 --layout willowmere");
        expect("unreadable");
        System.out.println("PASS late claim preserves the journal, automatic recovery clears terrain and new fixture markers, and quarantined worlds reject placement");
    }
}
