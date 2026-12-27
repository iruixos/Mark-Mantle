package com.iruixos.markandmantle;

import com.iruixos.markandmantle.BountyStructures.SearchArea;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.bukkit.block.Block;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;

import static com.iruixos.markandmantle.FixtureServer.check;
import static com.iruixos.markandmantle.FixtureServer.stub;
import static com.iruixos.markandmantle.FixtureServer.unexpected;

final class PlacementSearchCheck {
    private static void queuedEdits() throws Exception {
        var server = new FixtureServer();
        var plugin = new MarkAndMantle();
        var config = plugin.getConfig();
        config.set("bounties.structures.max-pending-searches", 2);
        config.set("bounties.structures.barrel-loot.enabled", false);
        config.set("bounties.structures.show-progress-bar", false);
        config.set("bounties.structures.search-expansion-blocks", 0);
        var path = java.nio.file.Path.of("validated-structure-sites.yml");
        var rows = new java.util.ArrayList<Object>();
        String prefix = UUID.randomUUID() + "|15|";
        for (int i = 0; i < 100; i++) rows.add(prefix + i + "|1");
        rows.add(prefix + "70|1");
        rows.add(prefix + "2|1|ignored");
        rows.add("damaged");
        rows.add(java.util.Map.of("bad", "mapping"));
        var sites = new org.bukkit.configuration.file.YamlConfiguration();
        sites.set("sites", rows);
        sites.save(path.toFile());
        var structures = new BountyStructures(plugin, null);
        var loadPool = BountyStructures.class.getDeclaredMethod("loadPool");
        loadPool.setAccessible(true);
        loadPool.invoke(structures);
        var pool = BountyStructures.class.getDeclaredField("pool");
        pool.setAccessible(true);
        var cached = (java.util.SequencedCollection<?>) pool.get(structures);
        check(cached.size() == 64, "respect the 64-site limit on disk reload, got " + cached.size());
        var accessor = cached.getFirst().getClass().getDeclaredMethod("point");
        accessor.setAccessible(true);
        check(accessor.invoke(cached.getFirst()).equals(new Point(36, 0, 1))
                && accessor.invoke(cached.getLast()).equals(new Point(70, 0, 1)), "keep the most recent distinct valid sites");
        java.nio.file.Files.delete(path);
        config.set("bounties.structures.barrel-loot.items", List.of(java.util.Map.of("not", "an item")));
        try {
            new BountyStructures(plugin, null);
            throw new AssertionError("barrel loot silently dropped an invalid list entry");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("barrel-loot.items"), "barrel loot validation identifies the setting");
        }
        config.set("bounties.structures.barrel-loot.items", null);
        var contract = new GuildData.Contract("Test", "Clue", EntityType.HUSK,
                List.of(), null, "test", List.of(), 1, 1);
        var rejected = new java.util.ArrayList<UUID>();
        var hunts = new java.util.ArrayList<GuildData.Hunt>();
        for (int i = 0; i < 2; i++) {
            var hunt = new GuildData.Hunt(UUID.randomUUID(), "hall", Rank.A, contract,
                    0, 0, 60, -1, null, null, null, false, false);
            hunts.add(hunt);
            structures.select(UUID.randomUUID(), server.world, hunt, 0, 0, 0, false,
                    () -> true, point -> rejected.add(hunt.id()));
        }
        // Both single-site surveys target 0,0. Skip hall storage and claims in this queue-only fixture.
        var queue = BountyStructures.class.getDeclaredField("surveys");
        queue.setAccessible(true);
        for (var survey : ((java.util.Map<?, ?>) queue.get(structures)).values()) {
            var bounds = survey.getClass().getDeclaredField("boundsChecked");
            bounds.setAccessible(true);
            bounds.setBoolean(survey, true);
        }
        server.tick();
        check(server.probes.size() == 1 && rejected.isEmpty(), "first survey began reading the shared site");
        Block block = stub(Block.class, (name, args) -> switch (name) {
            case "getWorld" -> server.world;
            case "getX", "getZ" -> 0;
            default -> unexpected(name);
        });
        structures.broken(new BlockBreakEvent(block, stub(Player.class, (name, args) -> unexpected(name))));
        server.tick();
        check(rejected.equals(List.of(hunts.getFirst().id())) && structures.pending(hunts.getLast()),
                "a block edit invalidates the active survey and preserves the queued candidate");
    }

    public static void main(String[] args) throws Exception {
        var cache = new Point(-500, 0, 0);
        var area = new SearchArea(0, 0, 500, 800, 1200, 2000);
        for (int seed = 1; seed <= 32; seed++) {
            var points = BountyStructures.candidateSites(0, 0, 500, 800, 1200, 2000, 81,
                    List.of(cache, cache, new Point(2001, 0, 0)), new Random(seed));
            check(points.size() == 81 && new HashSet<>(points).size() == 81, "site budget and uniqueness");
            check(points.getFirst().equals(cache), "reuse a validated site first");
            for (int i = 0; i < points.size(); i++) {
                check(area.band(points.get(i)) == (i < 36 ? 0 : i < 64 ? 1 : 2), "near-first distance bands");
            }
        }
        for (int preferred : List.of(500, 900)) {
            var sites = BountyStructures.candidateSites(0, 0, 500, preferred, 900, 900, 81,
                    List.of(), new Random(42));
            check(sites.size() == 81, "preserve budget when a distance band collapses");
        }
        var thin = BountyStructures.candidateSites(0, 0, 500, 500, 500, 500, 9, List.of(), new Random(7));
        check(!thin.isEmpty() && thin.size() <= 9 && thin.stream().allMatch(p -> Math.hypot(p.x(), p.z()) == 500),
                "respect an exact distance");
        for (Rank rank : List.of(Rank.A, Rank.S)) {
            var seed = new Point(-604, 0, -7);
            var better = BountyStructures.choosePad(seed, rank, area, 4, 20, (x, z) -> {
                check(Math.abs(x - seed.x()) <= 20 && Math.abs(z - seed.z()) <= 20, "ticketed footprint only");
                return x >= seed.x() - 4 ? 83 : Integer.MIN_VALUE;
            });
            check(!better.equals(seed) && better.x() > seed.x() && area.band(better) == area.band(seed), "find inland pad");
            check(BountyStructures.choosePad(seed, rank, area, 4, 20, (x, z) -> 72).equals(seed), "keep flat seed");
            check(BountyStructures.choosePad(seed, rank, area, 4, 20, (x, z) -> Integer.MIN_VALUE).equals(seed),
                    "keep seed for ordinary rejection when every probe fails");
            var boundary = new Point(-500, 0, 0);
            var edge = BountyStructures.choosePad(boundary, rank, area, 4, 13,
                    (x, z) -> x < -505 ? Integer.MIN_VALUE : 70);
            check(area.band(edge) == area.band(boundary), "shift stays inside original distance band");
        }
        queuedEdits();
        System.out.println("PASS search coverage, cached priority, collapsed bands, bounded A/S pad selection, bounded site reload, barrel loot validation, queued edits");
    }
}
