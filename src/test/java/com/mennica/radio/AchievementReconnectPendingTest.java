package com.mennica.radio;

import org.junit.Test;
import static org.junit.Assert.*;

public class AchievementReconnectPendingTest {
    private static final String KEY = String.format("%064x", 1);

    @Test public void noAckAllowsExactlyOneFallback() {
        AchievementMessagePending p = new AchievementMessagePending();
        long g = p.generation();
        assertEquals(AchievementPendingReports.Decision.WAIT, p.offer(g, KEY, 1000, 100));
        assertFalse(p.claim(g, KEY, 1099));
        assertTrue(p.claim(g, KEY, 1100));
        assertFalse(p.claim(g, KEY, 1101));
        assertEquals(-1L, p.acknowledge(KEY, 3000, 1102));
    }

    @Test public void ackBeforeFallbackCancelsReservation() {
        AchievementMessagePending p = new AchievementMessagePending();
        long g = p.generation();
        p.offer(g, KEY, 1000, 100);
        assertEquals(500L, p.acknowledge(KEY, 4500, 600));
        assertFalse(p.claim(g, KEY, 1100));
        assertEquals(AchievementPendingReports.Decision.SUPPRESS, p.offer(g, KEY, 1000, 1200));
        assertEquals(AchievementPendingReports.Decision.WAIT, p.offer(g, KEY, 1000, 5100));
    }

    @Test public void identityResetRejectsOldCallback() {
        AchievementMessagePending p = new AchievementMessagePending();
        long g = p.generation();
        p.offer(g, KEY, 1000, 100);
        p.reset();
        assertFalse(p.claim(g, KEY, 1100));
        assertEquals(AchievementPendingReports.Decision.WAIT, p.offer(p.generation(), KEY, 1000, 1200));
    }

    @Test public void stalledCallbackStillClaimsUnconfirmedReport() {
        AchievementMessagePending p = new AchievementMessagePending();
        long g = p.generation();
        p.offer(g, KEY, 1000, 100);
        assertEquals(-1L, p.acknowledge(KEY, 1000, 5200));
        assertTrue(p.claim(g, KEY, 5300));
    }
}
