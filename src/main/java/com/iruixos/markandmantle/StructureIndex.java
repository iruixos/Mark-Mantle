package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import java.util.*;
import org.bukkit.Chunk;
import org.bukkit.util.BoundingBox;

/** Main-thread index. Block coordinates are inclusive, Bukkit boxes are half-open. */
final class StructureIndex {
    record Area(UUID world, Point spawn, BoundingBox bounds, int radius, Map<Long, List<Point>> blocks) {}
    private final Map<UUID, Area> areas = new HashMap<>();
    private final Map<UUID, Map<Long, Set<UUID>>> worlds = new HashMap<>();

    void add(UUID id, UUID world, Point spawn, Set<Point> points) {
        remove(id);
        BoundingBox bounds = new BoundingBox(spawn.x(), spawn.y(), spawn.z(), spawn.x()+1, spawn.y()+1, spawn.z()+1);
        Map<Long, List<Point>> blocks = new HashMap<>();
        for (Point p : points) {
            bounds.union(p.x(), p.y(), p.z()).union(p.x()+1, p.y()+1, p.z()+1);
            blocks.computeIfAbsent(Chunk.getChunkKey(p.x() >> 4, p.z() >> 4), k -> new ArrayList<>()).add(p);
        }
        int radius = (int)Math.max(Math.max(spawn.x()-bounds.getMinX(), bounds.getMaxX()-1-spawn.x()),
                Math.max(spawn.z()-bounds.getMinZ(), bounds.getMaxZ()-1-spawn.z()));
        Area area = new Area(world, spawn, bounds, radius, blocks);
        areas.put(id, area);
        Map<Long, Set<UUID>> chunks = worlds.computeIfAbsent(world, k -> new HashMap<>());
        for (long key : keys(area)) chunks.computeIfAbsent(key, k -> new HashSet<>()).add(id);
    }

    private static Set<Long> keys(Area area) {
        Set<Long> keys = new HashSet<>(area.blocks.keySet());
        Point p = area.spawn;
        for (int x = (p.x()-12)>>4; x <= (p.x()+12)>>4; x++)
            for (int z = (p.z()-12)>>4; z <= (p.z()+12)>>4; z++) keys.add(Chunk.getChunkKey(x,z));
        return keys;
    }

    Area area(UUID id) { return areas.get(id); }

    void remove(UUID id) {
        Area area = areas.remove(id);
        if (area == null) return;
        var chunks = worlds.get(area.world);
        for (long key : keys(area)) {
            var ids = chunks.get(key);
            ids.remove(id);
            if (ids.isEmpty()) chunks.remove(key);
        }
        if (chunks.isEmpty()) worlds.remove(area.world);
    }

    Set<UUID> at(UUID world, int x, int z) {
        var chunks = worlds.get(world);
        return chunks == null ? Set.of() : chunks.getOrDefault(Chunk.getChunkKey(x>>4,z>>4), Set.of());
    }

    boolean intersects(UUID world, BoundingBox box) {
        var chunks = worlds.get(world);
        if (chunks == null || box.getVolume() == 0) return false;
        int x0 = box.getMin().getBlockX() >> 4, z0 = box.getMin().getBlockZ() >> 4;
        int x1 = (int)Math.floor(Math.nextDown(box.getMaxX())) >> 4;
        int z1 = (int)Math.floor(Math.nextDown(box.getMaxZ())) >> 4;
        if (((long)x1-x0+1)*(z1-z0+1L) > chunks.size()) {
            for (var entry : chunks.entrySet()) {
                long key = entry.getKey();
                int x = (int)key, z = (int)(key >> 32);
                if (x >= x0 && x <= x1 && z >= z0 && z <= z1 && overlaps(key, entry.getValue(), box)) return true;
            }
        } else {
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
                long key = Chunk.getChunkKey(x,z);
                if (overlaps(key, chunks.getOrDefault(key, Set.of()), box)) return true;
            }
        }
        return false;
    }

    private boolean overlaps(long key, Set<UUID> ids, BoundingBox box) {
        for (UUID id : ids) {
            Area area = areas.get(id);
            if (!area.bounds.overlaps(box)) continue;
            for (Point p : area.blocks.getOrDefault(key, List.of())) {
                if (p.x() < box.getMaxX() && p.x()+1 > box.getMinX()
                        && p.y() < box.getMaxY() && p.y()+1 > box.getMinY()
                        && p.z() < box.getMaxZ() && p.z()+1 > box.getMinZ()) return true;
            }
        }
        return false;
    }
}
