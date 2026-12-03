package com.iruixos.markandmantle;

import java.util.LinkedHashSet;
import java.util.concurrent.TimeUnit;

/** Console and inspection state for one deferred edit. Its owner decides when to retry. */
final class EditDeferral {
    private static final long NOTICE_INTERVAL = TimeUnit.MINUTES.toNanos(1);
    private static final int MAX_RECENT_BLOCKERS = 4;
    private final LinkedHashSet<String> announcedBlockers = new LinkedHashSet<>();
    private long lastBlockerNoticeNanos;
    private String latestReason;

    boolean shouldAnnounce(String reason, long nowNanos) {
        latestReason = reason;
        if (announcedBlockers.contains(reason)) return false;
        // Bound both the notices and the strings retained for a site with changing error details.
        if (announcedBlockers.size() == MAX_RECENT_BLOCKERS) {
            if (nowNanos - lastBlockerNoticeNanos < NOTICE_INTERVAL) return false;
            announcedBlockers.removeFirst();
        }
        announcedBlockers.add(reason);
        lastBlockerNoticeNanos = nowNanos;
        return true;
    }

    boolean wasAnnounced() {
        return !announcedBlockers.isEmpty();
    }

    String description() {
        return latestReason;
    }
}
