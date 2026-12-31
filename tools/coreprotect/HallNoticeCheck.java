package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.util.BoundingBox;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.iruixos.markandmantle.FixtureServer.*;

/** Two halls share a fixture chunk. One of the registered signs is just across its north edge. */
public final class HallNoticeCheck {
    public interface WayBridgeSigns extends HallPreviewCheck.ProtectedBlocks {
        boolean isRegisteredSign(Block sign);
    }

    public static void main(String[] args) throws Exception {
        var w = new BoardWorld();
        var west = new Hall("west", "West Hall", "frontier", BoardWorld.ID, -1, 64, -32,
                HallBuilder.Facing.SOUTH, HallLayout.STONEWATCH);
        var east = new Hall("east", "East Hall", "frost", BoardWorld.ID, 23, 70, -32,
                HallBuilder.Facing.SOUTH, HallLayout.STONEWATCH);
        var guild = new GuildData(Path.of("notice-guild.yml"), Map.of("frontier", Map.of(), "frost", Map.of()));
        guild.addHall(west);
        guild.addHall(east);
        var plugin = WillowmereCheck.start(guild);

        var local = new Point(4, 9, 5);
        var beam = west.at(local);
        var marker = StonewatchInterior.marker(west, local);
        var markers = w.block(beam).getChunk().getPersistentDataContainer();
        markers.remove(marker);
        var support = new Point(beam.x(), beam.y()+1, beam.z());
        // The gallery extends this post into timber instead of the old slate roof.
        var backing = HallExpansion.of(west.layout()).edits(west).get(support);
        check(backing.getMaterial() == Material.STRIPPED_DARK_OAK_LOG, "gallery post backing");
        w.block(support).setBlockData(backing, false);
        var acrossEdge = new Point(14, 73, -49);
        var inside = new Point(7, 66, -37);
        var registered = new java.util.ArrayList<>(List.of(acrossEdge, inside));
        for (var p : registered) w.block(p).setType(Material.OAK_SIGN, false);
        w.block(new Point(6, 66, -37)).setType(Material.OAK_SIGN, false);
        var lookups = new AtomicInteger();
        var bridge = stub(WayBridgeSigns.class, (method, a) -> switch (method) {
            case "isEnabled" -> true;
            case "hasProtectedBlocks" -> {
                var area = ((BoundingBox)a[1]).clone().expand(1);
                yield registered.stream().anyMatch(p -> area.contains(p.x(), p.y(), p.z()));
            }
            case "isRegisteredSign" -> {
                lookups.incrementAndGet();
                yield registered.stream().anyMatch(p -> w.block(p).equals(a[0]));
            }
            default -> unexpected(method);
        });
        w.plugins.put("WayBridge", bridge);
        try (var log = new RetryLogCheck.Notices(plugin.getLogger())) {
            WillowmereCheck.load(plugin, w, beam);
            check(log.messages.size() == 1, "expected one deferral: " + log.messages);
            String notice = log.messages.getFirst();
            check(notice.contains("fixtures/0/-3 in willowmere")
                    && notice.contains("hall \"West Hall\" (id=west, layout=stonewatch, anchor=(-1, 64, -32))")
                    && notice.contains("hall \"East Hall\" (id=east, layout=stonewatch, anchor=(23, 70, -32))")
                    && notice.contains("next fixture STRIPPED_DARK_OAK_LOG for west at (3, 73, -37)")
                    && notice.contains("checked blocks (0, 65, -48) to (14, 73, -32)")
                    && notice.endsWith("registered signs found at (7, 66, -37), (14, 73, -49)"), notice);
            int inspected = lookups.get();
            check(inspected > 0 && !markers.has(marker) && w.block(beam).getType().isAir(), "protected edit ran");
            w.delayed.removeFirst().run();
            check(log.messages.size() == 1 && lookups.get() == inspected && w.delayed.size() == 1,
                    "retry repeated the warning or inspected signs again");
            w.plugins.remove("WayBridge");
            w.delayed.removeFirst().run();
            check(markers.has(marker) && w.block(beam).getType() == Material.STRIPPED_DARK_OAK_LOG
                    && w.delayed.isEmpty() && log.releases.size() == 1
                    && log.releases.getFirst().contains("id=west"), "clearance did not resume the fixture");

            markers.remove(marker);
            w.plugins.put("WayBridge", bridge);
            w.unloaded.add(Chunk.getChunkKey(acrossEdge.x() >> 4, acrossEdge.z() >> 4));
            w.block(inside).setType(Material.AIR, false);
            WillowmereCheck.load(plugin, w, beam);
            check(log.messages.size() == 2 && log.messages.getLast().contains("exact sign location unavailable")
                    && !markers.has(marker) && w.delayed.size() == 1, "unloaded sign lost or misreported the denial");
            // Only the removed hall needed the area around acrossEdge. Keep that sign registered.
            registered.remove(inside);
            guild.unregisterHall(east);
            var unindex = MarkAndMantle.class.getDeclaredMethod("unindexHall", Hall.class);
            unindex.setAccessible(true);
            unindex.invoke(plugin, east);
            w.delayed.removeFirst().run();
            check(markers.has(marker) && w.delayed.isEmpty() && log.releases.size() == 2
                    && !log.releases.getLast().contains("id=east"), "retry kept the removed hall's footprint");
        }
        System.out.println("PASS shared hall and support chunks, sign coordinates, quiet retry, clearance, unavailable locations and removal of an adjacent hall during retry");
    }
}
