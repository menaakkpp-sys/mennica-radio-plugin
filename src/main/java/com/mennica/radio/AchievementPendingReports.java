package com.mennica.radio;

import java.util.LinkedHashMap;
import java.util.Map;

/** Session-scoped bookkeeping. No callbacks or network calls under the lock. */
final class AchievementPendingReports
{
    static final int LIMIT = 256;
    static final long ACK_TTL_MS = 60000;
    enum Decision { SEND_NOW, WAIT, SUPPRESS }
    private final Map<String, Long> pending = new LinkedHashMap<>();
    private final Map<String, Long> acknowledged = new LinkedHashMap<>();
    private long generation;

    synchronized long generation() { return generation; }

    synchronized void reset()
    {
        generation++;
        pending.clear();
        acknowledged.clear();
    }

    synchronized Decision offer(long session, String key, boolean owner, long delay, long now)
    {
        if (owner || session != generation || !AchievementReporterElection.validKey(key))
            return Decision.SEND_NOW;
        expire(now);
        if (acknowledged.containsKey(key) || pending.containsKey(key)) return Decision.SUPPRESS;
        if (delay <= 0 || pending.size() >= LIMIT) return Decision.SEND_NOW;
        pending.put(key, now + Math.min(delay, AchievementReporterElection.MAX_DELAY_MS));
        return Decision.WAIT;
    }

    synchronized void acknowledge(long session, String key, long now)
    {
        if (session != generation || !AchievementReporterElection.validKey(key)) return;
        expire(now);
        pending.remove(key);
        acknowledged.remove(key);
        if (acknowledged.size() >= LIMIT)
            acknowledged.remove(acknowledged.keySet().iterator().next());
        acknowledged.put(key, now + ACK_TTL_MS);
    }

    /** Claim once, immediately before dispatch; stale sessions cannot dispatch. */
    synchronized boolean claim(long session, String key, long now)
    {
        if (session != generation) return false;
        Long deadline = pending.get(key);
        if (deadline == null || deadline > now) return false;
        pending.remove(key);
        return true;
    }

    /** On scheduler rejection, release the reservation for immediate fallback. */
    synchronized boolean release(long session, String key)
    {
        return session == generation && pending.remove(key) != null;
    }

    private void expire(long now)
    {
        acknowledged.values().removeIf(deadline -> deadline <= now);
    }
}
