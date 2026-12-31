package com.mennica.radio;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.mennica.radio.AchievementPendingReports.Decision.*;

public class AchievementPendingReportsTest {
    private static String key(int i){return String.format("%064x",i);}
    @Test public void exactAckSuppressesWitnessButNotOwner(){
        AchievementPendingReports p=new AchievementPendingReports();
        long g=p.generation();
        assertEquals(WAIT,p.offer(g,key(1),false,1500,100));
        p.acknowledge(g,key(1),200);
        assertFalse(p.claim(g,key(1),1600));
        assertEquals(SUPPRESS,p.offer(g,key(1),false,1500,300));
        assertEquals(SEND_NOW,p.offer(g,key(1),true,1500,300));
        assertEquals(WAIT,p.offer(g,key(2),false,1500,300));
        assertTrue(p.claim(g,key(2),1800));
    }
    @Test public void missingAckClaimsOnce(){
        AchievementPendingReports p=new AchievementPendingReports();
        long g=p.generation();
        assertEquals(WAIT,p.offer(g,key(1),false,1500,100));
        assertFalse(p.claim(g,key(1),1599));
        assertTrue(p.claim(g,key(1),1600));
        assertFalse(p.claim(g,key(1),1601));
    }
    @Test public void resetRejectsStaleAck(){
        AchievementPendingReports p=new AchievementPendingReports();
        long old=p.generation();
        p.offer(old,key(1),false,1500,100);
        p.reset();
        long current=p.generation();
        p.acknowledge(old,key(1),200);
        assertFalse(p.claim(old,key(1),1600));
        assertEquals(WAIT,p.offer(current,key(1),false,1500,200));
        assertTrue(p.claim(current,key(1),1700));
    }
    @Test public void capacityAndSchedulerFallback(){
        AchievementPendingReports p=new AchievementPendingReports();
        long g=p.generation();
        for(int i=1;i<=AchievementPendingReports.LIMIT;i++)
            assertEquals(WAIT,p.offer(g,key(i),false,1500,100));
        assertEquals(SEND_NOW,p.offer(g,key(999),false,1500,100));
        assertTrue(p.release(g,key(1)));
        assertFalse(p.release(g,key(1)));
        assertEquals(WAIT,p.offer(g,key(999),false,1500,100));
    }
    @Test public void cachedAckExpires(){
        AchievementPendingReports p=new AchievementPendingReports();
        long g=p.generation();
        p.acknowledge(g,key(1),100);
        assertEquals(SUPPRESS,p.offer(g,key(1),false,1500,101));
        assertEquals(WAIT,p.offer(g,key(1),false,1500,100+AchievementPendingReports.ACK_TTL_MS));
    }
}
