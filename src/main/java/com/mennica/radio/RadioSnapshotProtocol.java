package com.mennica.radio;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Wire format only. No RuneLite state, network, or game access. */
final class RadioSnapshotProtocol
{
    private RadioSnapshotProtocol() {}

    static JsonObject request(boolean enabled, String token, String nick, long events, Long listeners, Long discord)
    {
        JsonObject body = new JsonObject();
        body.addProperty("includeTrack", enabled);
        if (token != null && !token.isEmpty())
        {
            body.addProperty("token", token);
            if (nick != null && !nick.isEmpty()) body.addProperty("nick", nick);
        }
        JsonObject cursors = new JsonObject();
        if (enabled)
        {
            cursors.addProperty("events", events);
            if (listeners != null) cursors.addProperty("listenerEvents", listeners);
            if (discord != null) cursors.addProperty("discordEvents", discord);
        }
        body.add("cursors", cursors);
        return body;
    }

    static boolean unsupportedStatus(int status)
    {
        return status == 404 || status == 405 || status == 501;
    }

    static boolean supported(JsonObject body)
    {
        try
        {
            return body != null && body.has("version") && body.get("version").getAsInt() == 1
                && body.has("streams") && body.get("streams").isJsonObject();
        }
        catch (RuntimeException invalid) { return false; }
    }

    static JsonObject section(JsonObject body, String key)
    {
        try
        {
            JsonElement value = body == null ? null : body.get(key);
            if (value == null || !value.isJsonObject()) return null;
            JsonObject section = value.getAsJsonObject();
            return section.get("status").getAsInt() == 200 && section.get("data").isJsonObject()
                ? section.getAsJsonObject("data") : null;
        }
        catch (RuntimeException invalid) { return null; }
    }
}
