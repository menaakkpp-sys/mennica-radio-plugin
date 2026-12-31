package com.mennica.radio;

import java.util.LinkedHashMap;
import java.util.Map;

/** Monotonic local deadlines; no client wall-clock synchronization. */
final class AchievementMessagePending {
    private static final int LIMIT = 256;
    private final Map<String, Long> pending = new LinkedHashMap<>();
    private final Map<String, Long> observed = new LinkedHashMap<>();
    private final Map<String, Long> acknowledged = new LinkedHashMap<>();
    private long generation;
    synchronized long generation() { return generation; }
    synchronized void reset() { generation++; pending.clear(); observed.clear(); acknowledged.clear(); }
    private void expire(long now) {
        acknowledged.values().removeIf(until -> until <= now);
        // Pending reports are owned by their scheduled callbacks. Never evict an\n        // unconfirmed report merely because the client thread was stalled.
    }
    synchronized AchievementPendingReports.Decision offer(long session,String key,long delay,long now) {
        if(session!=generation || !AchievementReporterElection.validKey(key))
            return AchievementPendingReports.Decision.SEND_NOW;
        expire(now);
        if(acknowledged.containsKey(key)||pending.containsKey(key))
            return AchievementPendingReports.Decision.SUPPRESS;
        if(delay<=0||delay>3500||pending.size()>=LIMIT)
            return AchievementPendingReports.Decision.SEND_NOW;
        pending.put(key,now+delay);
        observed.put(key,now);
        return AchievementPendingReports.Decision.WAIT;
    }
    synchronized long acknowledge(String key,long remaining,long now) {
        if(!AchievementReporterElection.validKey(key)||remaining<=0||remaining>5000)return -1;
        expire(now);
        Long seen=observed.get(key);
        // A message ACK can only cancel an occurrence already observed locally.
        // Never pre-cache an unmatched ACK for a future identical CC message.
        if(seen==null || now-seen>=5000)return -1;
        pending.remove(key); observed.remove(key);
        if(!acknowledged.containsKey(key)&&acknowledged.size()>=LIMIT)
            acknowledged.remove(acknowledged.keySet().iterator().next());
        // Never extend a cached ACK on repeat delivery.
        acknowledged.merge(key,Math.min(now+remaining,seen+5000),Math::min);
        return now-seen;
    }
    synchronized boolean claim(long session,String key,long now) {
        if(session!=generation)return false;
        Long deadline=pending.get(key);
        if(deadline==null||deadline>now)return false;
        pending.remove(key);observed.remove(key);return true;
    }
    synchronized boolean release(long session,String key) {
        if(session!=generation)return false;
        observed.remove(key);return pending.remove(key)!=null;
    }
}
