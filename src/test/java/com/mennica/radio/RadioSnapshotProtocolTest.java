package com.mennica.radio;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;
import static org.junit.Assert.*;

public class RadioSnapshotProtocolTest
{
    @Test public void anonymousRequestDoesNotSendIdentityAndOnlyRequestsEnabledFeeds()
    {
        JsonObject body = RadioSnapshotProtocol.request(true, "", "Private Nick", -1, 3L, null);
        assertFalse(body.has("token"));
        assertFalse(body.has("nick"));
        assertTrue(body.get("includeTrack").getAsBoolean());
        assertEquals(-1, body.getAsJsonObject("cursors").get("events").getAsLong());
        assertEquals(3L, body.getAsJsonObject("cursors").get("listenerEvents").getAsLong());
        assertFalse(body.getAsJsonObject("cursors").has("discordEvents"));
    }
    @Test public void pairingStillChecksWithNotificationsDisabled()
    {
        JsonObject body = RadioSnapshotProtocol.request(false, "token", "Nickname", 1, 2L, 3L);
        assertFalse(body.get("includeTrack").getAsBoolean());
        assertEquals("token", body.get("token").getAsString());
        assertEquals("Nickname", body.get("nick").getAsString());
        assertEquals(0, body.getAsJsonObject("cursors").entrySet().size());
        assertFalse(RadioSnapshotProtocol.request(false,"token","",1,null,null).has("nick"));
    }
    @Test public void sectionsFailIndependentlyAndOnlyExplicitUnsupportedStatusEnablesFallback()
    {
        JsonObject payload = new JsonParser().parse("{\"version\":1,\"track\":{\"status\":200,\"data\":{\"title\":\"Song\"}},\"pairing\":{\"status\":500,\"data\":{}},\"skip\":null,\"streams\":{}}").getAsJsonObject();
        assertTrue(RadioSnapshotProtocol.supported(payload));
        assertEquals("Song", RadioSnapshotProtocol.section(payload,"track").get("title").getAsString());
        assertNull(RadioSnapshotProtocol.section(payload,"pairing"));
        assertNull(RadioSnapshotProtocol.section(payload,"skip"));
        assertNull(RadioSnapshotProtocol.section(payload,"missing"));
        assertFalse(RadioSnapshotProtocol.supported(new JsonObject()));
        assertTrue(RadioSnapshotProtocol.unsupportedStatus(404));
        assertTrue(RadioSnapshotProtocol.unsupportedStatus(405));
        assertTrue(RadioSnapshotProtocol.unsupportedStatus(501));
        assertFalse(RadioSnapshotProtocol.unsupportedStatus(429));
        assertFalse(RadioSnapshotProtocol.unsupportedStatus(503));
    }
}
