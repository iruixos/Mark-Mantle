package com.iruixos.markandmantle;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import static com.iruixos.markandmantle.FixtureServer.check;

final class RetryLogCheck {
    private static final String PENDING = "CoreProtect placement queue unavailable or pending";
    private static final String BUSY = "CoreProtect history workers busy";
    private static final String STALE = "CoreProtect queue or database changed since lookup";
    static final String PLACEMENT = "CoreProtect recorded block placement inside safety buffer";

    static final class Notices extends Handler implements AutoCloseable {
        private final Logger logger;
        final List<String> messages = new ArrayList<>();
        final List<String> releases = new ArrayList<>();

        Notices(Logger logger) {
            this.logger = logger;
            logger.addHandler(this);
        }

        @Override public void publish(LogRecord record) {
            String text = record.getMessage();
            if (text.startsWith("Bounty structure ") && text.contains(" restoration deferred: ")
                    || text.startsWith("Deferred hall operation ")) messages.add(text);
            if (text.startsWith("Released hall operation ")) releases.add(text);
        }
        @Override public void flush() {}
        @Override public void close() { logger.removeHandler(this); }
    }

    private record Attempt(int second, int site, String reason) {}

    // The reported sequence, retaining the order and timing for each of the four structures.
    private static final List<Attempt> ATTEMPTS = List.of(
            new Attempt(0, 0, PENDING), new Attempt(7, 1, PENDING), new Attempt(12, 0, PLACEMENT),
            new Attempt(13, 2, PENDING), new Attempt(18, 1, BUSY), new Attempt(19, 2, STALE),
            new Attempt(25, 1, STALE), new Attempt(37, 0, PENDING), new Attempt(37, 3, PENDING),
            new Attempt(43, 0, PLACEMENT), new Attempt(43, 3, STALE), new Attempt(62, 0, PENDING),
            new Attempt(62, 3, PENDING));

    private static void timing() {
        var site = new EditDeferral();
        check(site.shouldAnnounce("site occupied", 0) && !site.shouldAnnounce("site occupied", 1),
                "repeated occupancy notice");
        check(site.shouldAnnounce("WorldGuard claimed site", 2) && site.description().equals("WorldGuard claimed site"),
                "active protection reason was hidden");
        var changing = new EditDeferral();
        for (int i = 0; i < 100; i++) {
            String reason = "unrecognised terrain at " + i;
            check(changing.shouldAnnounce(reason, 0) == (i < 4), "rapidly changing errors exceeded the notice budget");
            check(changing.description().equals(reason), "inspection lost a rate-limited reason");
        }
        check(changing.shouldAnnounce("unrecognised terrain at 99", TimeUnit.MINUTES.toNanos(1)), "ongoing new blocker lost");
        check(!changing.shouldAnnounce("another blocker", TimeUnit.MINUTES.toNanos(1)), "notice budget failed to renew");
        System.out.println("PASS bounded notices and per-site inspection for active protections");
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) { timing(); return; }
        new BoardWorld();
        var plugin = new MarkAndMantle();
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled", false);
        var service = new BountyStructures(plugin, new GuildData(Path.of("guild-state.yml"), Map.of()));
        var defer = BountyStructures.class.getDeclaredMethod("defer", UUID.class, String.class);
        defer.setAccessible(true);
        try (var notices = new Notices(plugin.getLogger())) {
            for (var attempt : ATTEMPTS)
                defer.invoke(service, new UUID(0, attempt.site()), attempt.reason());
            check(notices.messages.size() == 13, "expected the original 13 notices: " + notices.messages);
            System.out.println("PASS " + plugin.getPluginMeta().getVersion() + " console lines for 13 reported deferrals = "
                    + notices.messages.size());
        }
    }
}
