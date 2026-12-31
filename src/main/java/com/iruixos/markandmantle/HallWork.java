package com.iruixos.markandmantle;

import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.World;

/** Serial hall transactions with bounded world access on Paper's main thread. */
final class HallWork {
  @FunctionalInterface
  interface Call<T> {
    T run() throws IOException;
  }

  @FunctionalInterface
  interface Action {
    void run() throws IOException;
  }

  @FunctionalInterface
  interface Step<T> {
    void run(T item) throws IOException;
  }

  static final HallWork INLINE = new HallWork(null);
  private final MarkAndMantle plugin;
  private final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          Thread.ofPlatform().daemon().name("MarkAndMantle-halls").factory());
  private final Map<World, Integer> jobs = new HashMap<>(); // main thread only
  private volatile boolean closing;
  private CompletableFuture<?> waiting;

  HallWork(MarkAndMantle plugin) {
    this.plugin = plugin;
  }

  boolean active(World world) {
    return jobs.containsKey(world);
  }

  void submit(
      World world,
      BooleanSupplier valid,
      Step<HallWork> work,
      Consumer<Exception> failed,
      Runnable done) {
    if (this == INLINE) {
      Exception problem = null;
      try {
        if (valid.getAsBoolean()) work.run(this);
      } catch (Exception failure) {
        problem = failure;
      }
      done.run();
      if (problem != null) failed.accept(problem);
      return;
    }
    jobs.merge(world, 1, Integer::sum);
    worker.execute(
        () -> {
          Exception problem = null;
          try {
            if (main(valid::getAsBoolean)) work.run(this);
          } catch (Exception failure) {
            problem = failure;
          } finally {
            Exception outcome = problem;
            if (!closing)
              Bukkit.getScheduler()
                  .runTask(
                      plugin,
                      () -> {
                        jobs.computeIfPresent(
                            world, (unused, count) -> count == 1 ? null : count - 1);
                        done.run();
                        if (outcome != null) failed.accept(outcome);
                      });
          }
        });
  }

  void registry(GuildData data, GuildData.Mutation change) throws IOException {
    var ack = new CompletableFuture<Void>();
    step(() -> data.submit(change, () -> ack.complete(null), ack::completeExceptionally));
    await(ack);
  }

  /** Pin just this site between the survey and the final verification. */
  void atSite(World world, org.bukkit.util.BoundingBox bounds, Action action) throws IOException {
    if (this == INLINE) {
      action.run();
      return;
    }
    var held = new java.util.ArrayList<org.bukkit.Chunk>();
    try {
      // Each completion runs on Paper's main thread. Pin it immediately: with no visitors,
      // the first chunk can otherwise unload before the last one arrives.
      var requests =
          main(
              () -> {
                var tasks = new java.util.ArrayList<CompletableFuture<Void>>();
                for (int x = bounds.getMin().getBlockX() >> 4;
                    x <= ((int) bounds.getMaxX() - 1) >> 4;
                    x++)
                  for (int z = bounds.getMin().getBlockZ() >> 4;
                      z <= ((int) bounds.getMaxZ() - 1) >> 4;
                      z++) {
                    try {
                      tasks.add(
                          world
                              .getChunkAtAsync(x, z)
                              .thenAccept(
                                  chunk -> {
                                    if (closing) return;
                                    if (!Bukkit.isPrimaryThread())
                                      throw new IllegalStateException(
                                          "Invalid chunk callback thread");
                                    if (chunk == null)
                                      throw new CompletionException(
                                          new IOException("Could not load a hall chunk."));
                                    if (chunk.addPluginChunkTicket(plugin)) held.add(chunk);
                                  }));
                    } catch (RuntimeException failure) {
                      tasks.add(CompletableFuture.failedFuture(failure));
                      return tasks;
                    }
                  }
                return tasks;
              });
      await(CompletableFuture.allOf(requests.toArray(CompletableFuture<?>[]::new)));
      action.run();
    } finally {
      // Paper also drops the plugin's tickets during shutdown.
      if (!closing) step(() -> held.forEach(chunk -> chunk.removePluginChunkTicket(plugin)));
    }
  }

  private void await(CompletableFuture<Void> ack) throws IOException {
    synchronized (this) {
      if (closing) throw new IOException("The server is stopping.");
      waiting = ack;
    }
    try {
      ack.join();
    } catch (CompletionException failure) {
      Throwable cause = failure.getCause();
      if (cause instanceof IOException io) throw io;
      if (cause instanceof RuntimeException runtime) throw runtime;
      if (cause instanceof Error error) throw error;
      throw new IOException("Could not complete the hall operation", cause);
    } finally {
      synchronized (this) {
        if (waiting == ack) waiting = null;
      }
    }
  }

  <T> T main(Call<T> task) throws IOException {
    if (plugin == null) return task.run();
    var result = new CompletableFuture<T>();
    synchronized (this) {
      if (closing) throw new IOException("The server is stopping.");
      waiting = result;
      // A delayed task enforces an actual tick boundary even while Paper drains its task queue.
      Bukkit.getScheduler()
          .runTaskLater(
              plugin,
              () -> {
                try {
                  result.complete(task.run());
                } catch (Throwable failure) {
                  result.completeExceptionally(failure);
                }
              },
              1);
    }
    try {
      return result.join();
    } catch (CompletionException wrapped) {
      Throwable cause = wrapped.getCause();
      if (cause instanceof IOException io) throw io;
      if (cause instanceof RuntimeException runtime) throw runtime;
      if (cause instanceof Error error) throw error;
      throw new IOException(cause);
    } finally {
      synchronized (this) {
        if (waiting == result) waiting = null;
      }
    }
  }

  void step(Action action) throws IOException {
    main(
        () -> {
          action.run();
          return null;
        });
  }

  <T> void each(Collection<T> items, Action guard, Step<T> step) throws IOException {
    var iter = items.iterator();
    while (iter.hasNext()) {
      this.step(
          () -> {
            long deadline = System.nanoTime() + 2_000_000;
            guard.run();
            int count = 0;
            do {
              step.run(iter.next());
            } while (++count < 256 && iter.hasNext() && System.nanoTime() < deadline);
          });
    }
  }

  void close() {
    synchronized (this) {
      closing = true;
      if (waiting != null)
        waiting.completeExceptionally(new IOException("The server is stopping."));
    }
    // Disk publication already in progress must reach a definite outcome before plugin reload.
    worker.close();
  }
}
