package com.mennica.radio;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class AchievementMultiClientTest {
    private static final String KEY=String.format("%064x",1);
    private int simulate(int count, boolean ownerPresent, boolean ackDelivered, long latencyMs) {
        List<String> ids=new ArrayList<>();
        for(int i=1;i<=count;i++) ids.add(String.format("%032x",i));
        List<AchievementPendingReports> queues=new ArrayList<>();
        TreeMap<Long,Integer> deadlines=new TreeMap<>();
        int posts=0;
        long ackAt=Long.MAX_VALUE;
        for(int i=0;i<count;i++){
            AchievementPendingReports p=new AchievementPendingReports();
            queues.add(p);
            boolean owner=ownerPresent && i==0;
            long delay=AchievementReporterElection.delayMillis(KEY,owner,ids.get(i),ids);
            AchievementPendingReports.Decision d=p.offer(p.generation(),KEY,owner,delay,0);
            if(d==AchievementPendingReports.Decision.SEND_NOW) posts++;
            else if(d==AchievementPendingReports.Decision.WAIT) deadlines.put(delay,i);
        }
        if(posts>0 && ackDelivered) ackAt=latencyMs;
        for(Map.Entry<Long,Integer> e:deadlines.entrySet()){
            if(ackAt<=e.getKey())
                for(AchievementPendingReports q:queues)q.acknowledge(q.generation(),KEY,ackAt);
            AchievementPendingReports p=queues.get(e.getValue());
            if(p.claim(p.generation(),KEY,e.getKey())){
                posts++;
                if(ackDelivered && ackAt==Long.MAX_VALUE) ackAt=e.getKey()+latencyMs;
            }
        }
        return posts;
    }
    @Test public void healthyAckReducesToOnePost(){
        for(int n:new int[]{1,5,10,25,50,100}){
            assertEquals(1,simulate(n,true,true,100));
            assertEquals(1,simulate(n,false,true,100));
        }
    }
    @Test public void missingAckPreservesReports(){
        for(int n:new int[]{1,5,10,25,50,100}){
            assertEquals(n,simulate(n,true,false,100));
            assertEquals(n,simulate(n,false,false,100));
        }
    }
    @Test public void latencySweep(){
        for(int n:new int[]{1,5,10,25,50,100}){
            long step=Math.min(750,28500/Math.max(1,n-1));
            int previous=0;
            for(long latency:new long[]{100,250,500,1000,2000}){
                int actual=simulate(n,false,true,latency);
                int expected=(int)Math.min(n,(latency+step-1)/step);
                assertEquals(expected,actual);
                assertTrue(actual>=previous);
                previous=actual;
                int withOwner=simulate(n,true,true,latency);
                assertTrue(withOwner>=1 && withOwner<=n);
                if(latency<=1500)assertEquals(1,withOwner);
            }
        }
    }
}
