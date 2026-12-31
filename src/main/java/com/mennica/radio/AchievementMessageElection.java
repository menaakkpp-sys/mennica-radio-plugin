package com.mennica.radio;

import java.util.Collection;

/** Optional message protocol only; legacy election remains unchanged. */
final class AchievementMessageElection {
    static final long WINDOW_MS = 5000;
    static final long OWNER_GRACE_MS = 1000;
    static final long LAST_WITNESS_MS = 3500;
    private AchievementMessageElection() {}

    static long delayMillis(String messageKey, boolean owner, String self, Collection<String> members) {
        long legacy = AchievementReporterElection.delayMillis(messageKey, owner, self, members);
        if (legacy == 0) return 0;
        long legacyStep = Math.min(AchievementReporterElection.WITNESS_STEP_MS,
            (AchievementReporterElection.MAX_DELAY_MS - AchievementReporterElection.OWNER_GRACE_MS)
                / Math.max(1, members.size() - 1));
        long rank = (legacy - AchievementReporterElection.OWNER_GRACE_MS) / legacyStep;
        long step = Math.min(750, (LAST_WITNESS_MS - OWNER_GRACE_MS) / Math.max(1, members.size() - 1));
        return OWNER_GRACE_MS + rank * step;
    }
}
