package com.mennica.radio;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.mennica.radio.AchievementPendingReports.Decision.*;

public class AchievementMessagePendingTest {
    private static final String KEY=String.format("%064x",1);
    @Test public void unmatchedAckDoesNotSuppressFutureEvent() {
        AchievementMessagePending p=new AchievementMessagePending();
        p.acknowledge(KEY,5000,100);
        assertEquals(WAIT,p.offer(p.generation(),KEY,1000,200));
    }
    @Test public void matchedAckCancelsAndExpires() {
        AchievementMessagePending p=new AchievementMessagePending();
        long g=p.generation();
        assertEquals(WAIT,p.offer(g,KEY,1000,100));
        p.acknowledge(KEY,4500,600);
        assertFalse(p.claim(g,KEY,1100));
        assertEquals(SUPPRESS,p.offer(g,KEY,1000,2000));
        p.acknowledge(KEY,5000,4000);
        assertEquals(WAIT,p.offer(g,KEY,1000,5100));
    }
    @Test public void noAckAllowsScheduledFallback() {
        AchievementMessagePending p=new AchievementMessagePending();
        long g=p.generation();
        assertEquals(WAIT,p.offer(g,KEY,3500,100));
        assertFalse(p.claim(g,KEY,3599));
        assertTrue(p.claim(g,KEY,3600));
        assertFalse(p.claim(g,KEY,3601));
    }
    @Test public void identityChangeCancelsOldPending() {
        AchievementMessagePending p=new AchievementMessagePending();
        long g=p.generation();
        p.offer(g,KEY,1000,100);
        p.reset();
        assertFalse(p.claim(g,KEY,1200));
        assertEquals(WAIT,p.offer(p.generation(),KEY,1000,1200));
    }
    @Test public void stalledClientThreadDoesNotDiscardUnconfirmedReport() {
        AchievementMessagePending p=new AchievementMessagePending();
        long g=p.generation();
        assertEquals(WAIT,p.offer(g,KEY,1000,100));
        String other=String.format("%064x",2);
        assertEquals(WAIT,p.offer(g,other,1000,20000));
        assertTrue(p.claim(g,KEY,20000));
    }
    @Test public void ackCannotExtendBeyondLocalOccurrenceWindow() {
        AchievementMessagePending p=new AchievementMessagePending();
        long g=p.generation();
        p.offer(g,KEY,3500,100);
        p.acknowledge(KEY,5000,3000);
        assertEquals(WAIT,p.offer(g,KEY,1000,5100));
    }
}
