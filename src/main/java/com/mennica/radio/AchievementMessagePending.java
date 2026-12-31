package com.mennica.radio;

import java.util.LinkedHashMap;
import java.util.Map;

/** Monotonic local deadlines; no client wall-clock synchronization. */
final class AchievementMessagePending {
    private static final int LIMIT = 256;
    private final Map<String, Long> pending = new LinkedHashMap<>();
    private final Map<String, Long> acknowledged = new LinkedHashMap<>();
    private long generation;
    synchronized long generation() { return generation; }
    synchronized void reset() { generation++; pending.clear(); acknowledged.clear(); }
    private void expire(long now) {
        acknowledged.values().removeIf(until -> until <= now);
        pending.values().removeIf(until -> until + 5000 <= now);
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
        return AchievementPendingReports.Decision.WAIT;
    }
    synchronized void acknowledge(String key,long remaining,long now) {
        if(!AchievementReporterElection.validKey(key)||remaining<=0||remaining>5000)return;
        expire(now);
        pending.remove(key);
        if(!acknowledged.containsKey(key)&&acknowledged.size()>=LIMIT)
            acknowledged.remove(acknowledged.keySet().iterator().next());
        // Never extend a cached ACK on repeat delivery.
        acknowledged.merge(key,now+remaining,Math::min);
    }
    synchronized boolean claim(long session,String key,long now) {
        if(session!=generation)return false;
        Long deadline=pending.get(key);
        if(deadline==null||deadline>now)return false;
        pending.remove(key);return true;
    }
    synchronized boolean release(long session,String key) {
        return session==generation&&pending.remove(key)!=null;
    }
}
