package com.mennica.radio;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static com.mennica.radio.AchievementPendingReports.Decision.*;

/** Deterministic local simulation; no network, real clocks or production data. */
public class AchievementMultiClientScenarioTest {
    private static final String KEY = String.format("%064x", 42);
    private static final int[] COUNTS = {1, 5, 10, 25, 50, 100};

    private static int simulate(int count, boolean ownerPresent, boolean ackDelivered, long ackLatency) {
        List<String> roster = new ArrayList<>();
        for (int i=1; i<=count; i++) roster.add(String.format("%032x", i));
        List<AchievementMessagePending> clients = new ArrayList<>();
        TreeMap<Long,Integer> deadlines = new TreeMap<>();
        int posts = ownerPresent ? 1 : 0;
        for (int i=0; i<count; i++) {
            AchievementMessagePending pending = new AchievementMessagePending();
            clients.add(pending);
            if (ownerPresent && i==0) continue;
            long delay = AchievementMessageElection.delayMillis(KEY, false, roster.get(i), roster);
            assertEquals(WAIT, pending.offer(pending.generation(), KEY, delay, 0));
            assertNull(deadlines.put(delay, i));
        }
        // Model ACK delivered after all witnesses observed the event, before the next deadline.
        long ackAt = ownerPresent && ackDelivered ? ackLatency : Long.MAX_VALUE;
        boolean delivered = false;
        for (Map.Entry<Long,Integer> e : deadlines.entrySet()) {
            long now=e.getKey();
            if (!delivered && ackAt <= now) {
                for (AchievementMessagePending peer : clients)
                    peer.acknowledge(KEY, 5000-ackLatency, ackAt);
                delivered=true;
            }
            AchievementMessagePending p=clients.get(e.getValue());
            if (!p.claim(p.generation(), KEY, now)) continue;
            posts++;
            if (ackDelivered && ackAt==Long.MAX_VALUE) ackAt=now+ackLatency;
        }
        return posts;
    }

    @Test public void ownerPresentAndPromptAck() {
        for (int n : COUNTS) assertEquals("clients="+n, 1, simulate(n,true,true,1));
    }

    @Test public void absentOwnerAndPromptAck() {
        for (int n : COUNTS) assertEquals("clients="+n, 1, simulate(n,false,true,1));
    }

    @Test public void lostAckPreservesAllFallbacks() {
        for (int n : COUNTS) {
            assertEquals(n, simulate(n,true,false,1));
            assertEquals(n, simulate(n,false,false,1));
        }
    }

    @Test public void delayedAckAllowsOnlyReportsDueBeforeDelivery() {
        for (int n : COUNTS) {
            int posts=simulate(n,false,true,250);
            assertTrue(posts>=1 && posts<=n);
            assertTrue(simulate(n,true,true,500)<=simulate(n,true,true,2000));
        }
        assertEquals(2,simulate(5,false,true,800));
        // Owner occupies one deterministic roster rank; only earlier witnesses can send.
        List<String> roster = new ArrayList<>();
        for (int i=1;i<=5;i++) roster.add(String.format("%032x",i));
        int expected=1;
        for (int i=1;i<5;i++)
            if (AchievementMessageElection.delayMillis(KEY,false,roster.get(i),roster)<2000) expected++;
        assertEquals(expected,simulate(5,true,true,2000));
    }

    @Test public void differentEventKeysAreNotCancelledByExactAck() {
        AchievementPendingReports p = new AchievementPendingReports();
        long g=p.generation();
        String other=String.format("%064x",43);
        assertEquals(WAIT,p.offer(g,KEY,false,1500,0));
        assertEquals(WAIT,p.offer(g,other,false,1500,0));
        p.acknowledge(g,KEY,100);
        assertFalse(p.claim(g,KEY,1500));
        assertTrue(p.claim(g,other,1500));
    }
}
