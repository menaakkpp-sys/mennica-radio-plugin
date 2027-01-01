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

    private static String hash(String value) throws Exception {
        byte[] bytes=java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder out=new StringBuilder();
        for(byte v:bytes) out.append(String.format("%02x",v & 255));
        return out.toString();
    }

    @Test public void timestampSkewUsesSharedMessageKey() throws Exception {
        String message="Example Player received a drop: Twisted bow";
        String messageKey=hash(message);
        for(int n:COUNTS) {
            Set<String> eventKeys=new HashSet<>();
            List<AchievementMessagePending> witnesses=new ArrayList<>();
            for(int i=0;i<n;i++) {
                eventKeys.add(hash((1700000000L+i)+"|"+message));
                AchievementMessagePending p=new AchievementMessagePending();
                assertEquals(WAIT,p.offer(p.generation(),messageKey,1500,0));
                witnesses.add(p);
            }
            assertEquals(n,eventKeys.size());
            for(AchievementMessagePending p:witnesses) {
                p.acknowledge(messageKey,4900,100);
                assertFalse(p.claim(p.generation(),messageKey,1500));
            }
        }
    }

    @Test public void distinctMessagesRemainIndependent() throws Exception {
        String first=hash("Example Player received a drop: Twisted bow");
        String second=hash("Another Player received a drop: Twisted bow");
        assertNotEquals(first,second);
        AchievementMessagePending p=new AchievementMessagePending();
        long g=p.generation();
        assertEquals(WAIT,p.offer(g,first,1500,0));
        assertEquals(WAIT,p.offer(g,second,1500,0));
        p.acknowledge(first,4900,100);
        assertFalse(p.claim(g,first,1500));
        assertTrue(p.claim(g,second,1500));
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
