package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One main-thread operation and at most one pending protection retry per key. */
final class HallEditChecks {
    private record Key(UUID world, String operation) {}
    private final Map<Key, Check> pending = new HashMap<>();
    private final MarkAndMantle plugin;

    HallEditChecks(MarkAndMantle plugin) { this.plugin = plugin; }

    static String describeHall(Hall hall) {
        return "hall \"" + hall.name() + "\" (id=" + hall.id() + ", layout=" + hall.layout().id
                + ", anchor=" + HallSiteChecks.coordinates(hall.x(), hall.floor(), hall.z()) + ")";
    }

    void run(World world, String operation, BooleanSupplier current, Consumer<Check> work) {
        Key key = new Key(world.getUID(), operation);
        Check previous = pending.get(key);
        if (previous != null && previous.current()) return;
        if (previous != null) pending.remove(key, previous);
        if (!current.getAsBoolean()) return;
        var check = new Check(world, key, current, work);
        pending.put(key, check);
        check.apply();
    }

    // Ends this synchronous pass before the first unapproved write. The callback runs the
    // normal preflight again after the active protection clears.
    static final class Waiting extends RuntimeException {
        private Waiting() { super(null, null, false, false); }
    }
    private static final Waiting WAITING = new Waiting();

    final class Check {
        private final World world;
        private final Key key;
        private final BooleanSupplier identity;
        private final Consumer<Check> work;
        private BoundingBox footprint;
        private boolean fixedFootprint;
        private String lastLocation;
        private long delay = 20;
        private final EditDeferral deferral = new EditDeferral();

        Check(World world, Key key, BooleanSupplier identity, Consumer<Check> work) {
            this.world = world;
            this.key = key;
            this.identity = identity;
            this.work = work;
        }

        private StructureProtection protection() { return plugin.bountyStructures().protection(); }

        private boolean current() {
            return plugin.isEnabled() && Bukkit.getWorld(key.world()) == world && identity.getAsBoolean();
        }

        private boolean alive() {
            if (pending.get(key) != this) return false;
            if (current()) return true;
            pending.remove(key, this);
            return false;
        }

        private void apply() {
            if (!alive()) return;
            try {
                work.accept(this);
                if (deferral.wasAnnounced()) plugin.getLogger().info("Released hall operation " + lastLocation);
                pending.remove(key, this);
            } catch (Waiting suspended) {
                // Exactly one retry is outstanding.
            } catch (RuntimeException | Error failure) {
                pending.remove(key, this);
                throw failure;
            }
        }

        void require(BoundingBox box, Hall hall) {
            require(box, () -> describeHall(hall), true);
        }

        void requireFixtures(BoundingBox box, Supplier<String> context) {
            require(box, context, false);
        }

        private void require(BoundingBox box, Supplier<String> context, boolean fixed) {
            if (!alive()) throw WAITING;
            String reason = protection().registeredRegion(world, box);
            if (reason != null || deferral.wasAnnounced()) {
                lastLocation = key.operation() + " in " + world.getName() + " | " + context.get()
                        + " | checked blocks " + HallSiteChecks.blockRange(box);
            }
            if (reason != null) {
                footprint = box.clone();
                fixedFootprint = fixed;
                defer(reason);
                throw WAITING;
            }
        }

        private void defer(String reason) {
            if (deferral.shouldAnnounce(reason, System.nanoTime()))
                plugin.getLogger().warning("Deferred hall operation " + lastLocation + " | "
                        + protection().describeHallDenial(world, footprint, reason));
            Bukkit.getScheduler().runTaskLater(plugin, this::resume, delay);
            delay = Math.min(1200, delay * 2);
        }

        private void resume() {
            if (!alive()) return;
            // Check inexpensive denials first, avoiding a full terrain/template read on every
            // occupied region poll. apply() still checks the exact recomputed footprint.
            // Halls sharing a fixture chunk can be removed while a retry is pending.
            String reason = fixedFootprint ? protection().registeredRegion(world, footprint) : null;
            if (reason != null) defer(reason);
            else apply();
        }
    }
}
