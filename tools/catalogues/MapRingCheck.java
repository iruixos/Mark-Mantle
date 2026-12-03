package com.iruixos.markandmantle;

import java.util.*;
import static com.iruixos.markandmantle.FixtureServer.*;
import static com.iruixos.markandmantle.GuildData.*;

public final class MapRingCheck {
    public static void main(String[] arguments) throws Exception {
        var server = new FixtureServer();
        var contract = new Contract("Map check", "Clue", org.bukkit.entity.EntityType.HUSK, List.of(new Prize(org.bukkit.Material.EMERALD, 1)),
                new CombatLoadout(null, null, null, null, Map.of()), "frontier/map-check", List.of(), 1, 1);
        var renderers = new ArrayList<org.bukkit.map.MapRenderer>();
        var view = stub(org.bukkit.map.MapView.class, (method, args) -> switch (method) {
            case "getId" -> 42;
            case "getCenterX", "getCenterZ" -> 0;
            case "setTrackingPosition", "setUnlimitedTracking" -> null;
            case "getRenderers" -> List.copyOf(renderers);
            case "addRenderer" -> renderers.add((org.bukkit.map.MapRenderer) args[0]);
            case "removeRenderer" -> renderers.remove(args[0]);
            default -> unexpected(method);
        });
        var hunt = new Hunt(UUID.randomUUID(), "fixture", Rank.B, contract, 1200, 300, 100, 42,
                null, null, null, false, false);
        server.maps.put(hunt.mapId(), view);
        BountyMap.mark(view, hunt);
        for (int pass = 0; pass < 2; pass++) {
            var pixels = new HashMap<java.awt.Point, java.awt.Color>();
            var cursors = new org.bukkit.map.MapCursorCollection();
            var canvas = stub(org.bukkit.map.MapCanvas.class, (method, args) -> switch (method) {
                case "getCursors" -> cursors;
                case "setPixelColor" -> pixels.put(new java.awt.Point((int)args[0], (int)args[1]), (java.awt.Color)args[2]);
                default -> unexpected(method);
            });
            check(renderers.size() == 1, "expected one search overlay");
            renderers.getFirst().render(view, canvas, null);
            check(cursors.size() == 1 && cursors.getCursor(0).getType() == org.bukkit.map.MapCursor.Type.TARGET_POINT, "centre marker");
            check(pixels.size() > 128 && pixels.values().stream().allMatch(java.awt.Color.RED::equals), "ring colour");
            for (var p : List.of(new java.awt.Point(39,64), new java.awt.Point(89,64),
                    new java.awt.Point(64,39), new java.awt.Point(64,89))) check(pixels.containsKey(p), "ring radius");
            check(pixels.keySet().stream().allMatch(p -> Math.abs(p.distance(64,64) - 25) <= 0.71), "ring footprint");
            renderers.clear();
            check(BountyMap.restore(hunt) == view, "saved map ID");
        }
        System.out.println("PASS fresh and restored bounty maps paint the same search circle in pure red");
        var guild = new GuildData(java.nio.file.Path.of("map-index-state.yml"), Map.of());
        var owner = UUID.randomUUID();
        guild.hunts.put(owner,hunt);
        var index = new BountyMap.Index(guild);
        var foreign = new org.bukkit.map.MapRenderer() {
            public void render(org.bukkit.map.MapView map,org.bukkit.map.MapCanvas canvas,org.bukkit.entity.Player player) {}
        };
        renderers.clear();
        renderers.add(foreign);
        server.maps.clear(); // An initialization callback must use the supplied view.
        index.initialize(view);
        var ring = renderers.getLast();
        index.initialize(view);
        check(renderers.equals(List.of(foreign,ring)),"one active renderer across repeated initialization");
        var site = new Point(12,0,24);
        guild.hunts.clear();
        index.historical(42,site);
        index.initialize(view);
        var completed = renderers.getLast();
        check(completed!=ring && renderers.size()==2,"archive replaces the search renderer");
        index.initialize(view);
        check(renderers.equals(List.of(foreign,completed)),"one completion renderer and original third-party renderer");
        guild.hunts.put(owner,hunt);
        guild.forfeitHunt(owner,hunt,0,UUID.randomUUID());
        index.initialize(view);
        var retired = renderers.getLast();
        index.initialize(view);
        check(completed!=retired && renderers.equals(List.of(foreign,retired)),"retirement wins over archived history");
        System.out.println("PASS repeated map initialization, active and archived maps, retirement precedence and foreign renderers");
    }

}
