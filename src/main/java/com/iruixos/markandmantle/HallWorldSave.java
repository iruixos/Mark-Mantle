package com.iruixos.markandmantle;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.bukkit.World;
import org.bukkit.block.Block;

/**
 * Paper schedules snapshots on the tick thread. Its separate region IO barrier waits for chunk,
 * entity and POI writes and forces all region storage files.
 */
final class HallWorldSave {
  private record Barrier(Object level, Method drain, Method force) {}

  // A stop can save a newly installed fixture and its marker ahead of Paper's
  // asynchronous light propagation. Ask the engine to check just that source.
  // There is no block mutation or whole-chunk relight.
  static void recheckLight(Block block) throws ReflectiveOperationException {
    World world = block.getWorld();
    Object level = world.getClass().getMethod("getHandle").invoke(world);
    Object engine = level.getClass().getMethod("getLightEngine").invoke(level);
    Method position = block.getClass().getMethod("getPosition");
    engine
        .getClass()
        .getMethod("checkBlock", position.getReturnType())
        .invoke(engine, position.invoke(block));
  }

  static void flush(World world, HallWork work) throws IOException {
    Barrier barrier =
        work.main(
            () -> {
              try {
                Method handle = world.getClass().getMethod("getHandle");
                Class<?> level = handle.getReturnType();
                Class<?> io =
                    Class.forName(
                        "ca.spottedleaf.moonrise.patches.chunk_system.io.MoonriseRegionFileIO",
                        false,
                        world.getClass().getClassLoader());
                return new Barrier(
                    handle.invoke(world),
                    io.getMethod("flush", level),
                    io.getMethod("flushRegionStorages", level));
              } catch (ReflectiveOperationException | LinkageError unavailable) {
                world.save(true);
                return null;
              }
            });
    if (barrier == null) return;
    work.step(() -> world.save(false));
    try {
      barrier.drain.invoke(null, barrier.level);
      barrier.force.invoke(null, barrier.level);
    } catch (ReflectiveOperationException failure) {
      throw new IOException(
          "Could not confirm durable hall terrain",
          failure instanceof InvocationTargetException ? failure.getCause() : failure);
    }
  }
}
