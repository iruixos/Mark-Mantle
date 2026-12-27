package com.iruixos.markandmantle;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Worker jobs own only immutable data. Publication and gameplay callbacks run on the server thread. */
final class GuildWrites implements AutoCloseable {
    interface Write { void run() throws IOException; }
    private final ExecutorService writer = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("Mark and Mantle file writer").factory());
    private final ArrayDeque<Pending> pending = new ArrayDeque<>();
    private final Logger log;

    GuildWrites(Logger log) { this.log = log; }

    final class Pending {
        private final Future<?> file;
        private final Runnable committed;
        private final Consumer<Exception> failed;
        private boolean published;

        Pending(Write write, Runnable committed, Consumer<Exception> failed) {
            this.committed = committed;
            this.failed = failed;
            file = writer.submit(() -> { write.run(); return null; });
        }

        void publish() {
            if (published) return;
            boolean interrupted = false;
            Exception error = null;
            for (;;) {
                try {
                    file.get();
                    break;
                } catch (InterruptedException wait) {
                    interrupted = true;
                } catch (ExecutionException problem) {
                    error = new IOException("Could not persist guild records", problem.getCause());
                    break;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
            published = true;
            try {
                if (error == null) committed.run();
                else failed.accept(error);
            } catch (RuntimeException failure) {
                log.log(Level.SEVERE, "Could not finish a guild operation after its write", failure);
            }
        }
    }

    Pending submit(Write write, Runnable committed, Consumer<Exception> failed) {
        Pending job = new Pending(write, committed, failed);
        pending.addLast(job);
        return job;
    }

    void notifySafely(Runnable callback) {
        try { callback.run(); }
        catch (RuntimeException failure) { log.log(Level.SEVERE, "Could not finish a guild operation", failure); }
    }

    boolean hasPending() { return !pending.isEmpty(); }

    void tick() {
        long start = System.nanoTime();
        while (!pending.isEmpty() && pending.getFirst().file.isDone()) {
            pending.removeFirst().publish();
            if (System.nanoTime() - start >= 2_000_000L) break;
        }
    }

    void drain() {
        while (!pending.isEmpty()) pending.removeFirst().publish();
    }

    @Override public void close() {
        try { drain(); } finally { writer.shutdown(); }
    }
}
