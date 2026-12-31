package com.mennica.radio;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class AchievementMultiClientTest {
    private static final String KEY=String.format("%064x",1);
    private int simulate(int count, boolean ownerPresent, boolean ackDelivered) {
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
        if(posts>0 && ackDelivered) ackAt=100;
        for(Map.Entry<Long,Integer> e:deadlines.entrySet()){
            if(ackAt<=e.getKey())
                for(AchievementPendingReports q:queues)q.acknowledge(q.generation(),KEY,ackAt);
            AchievementPendingReports p=queues.get(e.getValue());
            if(p.claim(p.generation(),KEY,e.getKey())){
                posts++;
                if(ackDelivered && ackAt==Long.MAX_VALUE) ackAt=e.getKey()+100;
            }
        }
        return posts;
    }
    @Test public void healthyAckReducesToOnePost(){
        for(int n:new int[]{1,5,10,25,50,100}){
            assertEquals(1,simulate(n,true,true));
            assertEquals(1,simulate(n,false,true));
        }
    }
    @Test public void missingAckPreservesReports(){
        for(int n:new int[]{1,5,10,25,50,100}){
            assertEquals(n,simulate(n,true,false));
            assertEquals(n,simulate(n,false,false));
        }
    }
}
