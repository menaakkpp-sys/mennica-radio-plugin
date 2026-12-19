package com.mennica.radio;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
public class RadioRetryAfterTest {
    @Test public void seconds() {
        assertEquals(121000L, MennicaRadioPlugin.retryAfterDeadline("120",1000L));
    }
    @Test public void httpDate() {
        assertEquals(1445412480000L, MennicaRadioPlugin.retryAfterDeadline("Wed, 21 Oct 2015 07:28:00 GMT",1000L));
    }
    @Test public void invalidAndExpired() {
        for (String value : new String[]{null,"","invalid","-1","Thu, 01 Jan 1970 00:00:00 GMT"})
            assertEquals(1000L,MennicaRadioPlugin.retryAfterDeadline(value,1000L));
    }
    @Test public void overflow() {
        assertEquals(Long.MAX_VALUE,MennicaRadioPlugin.retryAfterDeadline("999999999999999999999999",1000L));
    }
}
