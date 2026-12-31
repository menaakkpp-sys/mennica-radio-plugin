package com.mennica.radio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class AchievementMessageElectionTest {
    @Test public void boundedUniqueDelays() {
        String key=String.format("%064x",1);
        for(int n:new int[]{1,5,10,25,50,100,500}) {
            List<String> ids=new ArrayList<>();
            for(int i=1;i<=n;i++)ids.add(String.format("%032x",i));
            Set<Long> delays=new HashSet<>();
            for(String id:ids) {
                long delay=AchievementMessageElection.delayMillis(key,false,id,ids);
                assertTrue(delay>=1000 && delay<=3500);
                assertTrue(delays.add(delay));
                assertEquals(0,AchievementMessageElection.delayMillis(key,true,id,ids));
            }
            assertEquals(1000L,(long)Collections.min(delays));
        }
    }
    @Test public void invalidRosterFallsBackImmediately() {
        assertEquals(0,AchievementMessageElection.delayMillis("bad",false,null,Collections.emptyList()));
    }
}
