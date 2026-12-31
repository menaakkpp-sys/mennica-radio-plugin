package com.mennica.radio;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class AchievementReporterElectionTest {
    private static final String KEY = String.format("%064x", 1);
    private static List<String> roster(int n) {
        List<String> ids = new ArrayList<>();
        for(int i=1;i<=n;i++) ids.add(String.format("%032x",i));
        return ids;
    }
    @Test public void ranksAreUniqueAndBounded() {
        for(int n:new int[]{1,5,10,25,50,100,500}) {
            List<String> ids=roster(n);
            Set<Long> delays=new HashSet<>();
            for(String id:ids) {
                long d=AchievementReporterElection.delayMillis(KEY,false,id,ids);
                assertTrue(d>=1500 && d<=30000);
                assertTrue(delays.add(d));
                assertEquals(0,AchievementReporterElection.delayMillis(KEY,true,id,ids));
            }
            assertEquals(1500L,(long)Collections.min(delays));
        }
    }
    @Test public void crossLanguageReferenceVector() {
        List<String> ids=roster(5);
        int[] order={5,3,1,4,2};
        for(int rank=0;rank<order.length;rank++)
            assertEquals(1500L+750L*rank,AchievementReporterElection.delayMillis(KEY,false,ids.get(order[rank]-1),ids));
    }
    @Test public void orderIndependent() {
        List<String> ids=roster(25), reversed=new ArrayList<>(ids);
        Collections.reverse(reversed);
        for(String id:ids) assertEquals(
            AchievementReporterElection.delayMillis(KEY,false,id,ids),
            AchievementReporterElection.delayMillis(KEY,false,id,reversed));
    }
    @Test public void invalidRosterFallsBack() {
        List<String> ids=roster(501);
        assertEquals(0,AchievementReporterElection.delayMillis(KEY,false,ids.get(0),ids));
        ids=roster(2); ids.add(ids.get(0));
        assertEquals(0,AchievementReporterElection.delayMillis(KEY,false,ids.get(0),ids));
        assertEquals(0,AchievementReporterElection.delayMillis("bad",false,ids.get(0),ids));
    }
}
