package com.mennica.radio;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Inject;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.config.ConfigManager;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sends only the local player's cumulative KC from official game messages.
 * Reporting is opt-in and gated by an active paired session.
 */
final class BossWeekManager
{
    private static final Logger log = LoggerFactory.getLogger(BossWeekManager.class);
    private static final Pattern KC = Pattern.compile(
        "(?i)^Your (Scurrius|Zulrah|Vorkath) kill count is:\\s*([0-9][0-9,]*)\\.?$");
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final int MAX_PENDING = 32;

    @Inject private Client client;
    @Inject private MennicaRadioConfig config;
    @Inject private ConfigManager configManager;
    @Inject private OkHttpClient injectedHttpClient;
    @Inject private Gson gson;

    private final Deque<KillEvent> pending = new ArrayDeque<>();
    private OkHttpClient serviceHttp;
    private boolean running;
    private boolean requestInFlight;

    synchronized void start()
    {
        serviceHttp = MennicaNetwork.client(injectedHttpClient);
        running = true;
    }

    synchronized void stop()
    {
        running = false;
        pending.clear();
        requestInFlight = false;
        if (serviceHttp != null)
        {
            MennicaNetwork.cancelCalls(serviceHttp, this);
            serviceHttp = null;
        }
    }

    void onChatMessage(ChatMessage event)
    {
        if (event == null || event.getType() != ChatMessageType.GAMEMESSAGE
            || !config.enabled() || !config.connectToWebsite() || !config.bossWeekTrackingEnabled())
        {
            return;
        }

        String message = event.getMessage();
        if (message == null) return;
        Matcher matcher = KC.matcher(net.runelite.client.util.Text.removeTags(message).trim());
        if (!matcher.matches()) return;
        String nick = client.getLocalPlayer() == null ? null : client.getLocalPlayer().getName();

        int kc;
        try
        {
            kc = Integer.parseInt(matcher.group(2).replace(",", ""));
        }
        catch (NumberFormatException exception)
        {
            return;
        }
        if (kc < 1) return;

        String token = configManager.getConfiguration("mennica-radio", "skipPairingToken");
        if (token == null || !token.matches("[A-Za-z0-9_-]{40,60}")
            || nick == null || nick.trim().isEmpty())
        {
            return;
        }

        KillEvent kill = new KillEvent(token, nick.trim(), matcher.group(1), kc, System.currentTimeMillis());
        synchronized (this)
        {
            if (!running || pending.size() >= MAX_PENDING) return;
            for (KillEvent queued : pending)
            {
                if (queued.sameKill(kill)) return;
            }
            pending.addLast(kill);
            drain();
        }
    }

    private JsonObject statusPayload(String token, String nick)
    {
        JsonObject session = new JsonObject();
        session.addProperty("token", token);
        session.addProperty("player", nick);
        return session;
    }

    private synchronized void drain()
    {
        if (!running || requestInFlight || pending.isEmpty()) return;
        requestInFlight = true;
        KillEvent kill = pending.peekFirst();
        if (!config.enabled() || !config.connectToWebsite() || !config.bossWeekTrackingEnabled())
        {
            finish(kill);
            return;
        }

        JsonObject session = statusPayload(kill.token, kill.player);
        Request request = MennicaNetwork.request(this)
            .url(MennicaNetwork.BASE + "/api/boss-week/session")
            .header("Content-Type", "application/json")
            .post(RequestBody.create(JSON, gson.toJson(session)))
            .build();

        serviceHttp.newCall(request).enqueue(new okhttp3.Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                log.debug("Boss week status request failed", exception);
                finish(kill);
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException
            {
                JsonObject payload;
                try (Response closeable = response)
                {
                    if (!closeable.isSuccessful() || closeable.body() == null)
                    {
                        String detail = closeable.body() == null ? "" : closeable.body().string();
                        log.debug("Boss week session rejected with HTTP {}: {}", closeable.code(), detail);
                        finish(kill);
                        return;
                    }
                    payload = gson.fromJson(closeable.body().charStream(), JsonObject.class);
                }
                catch (RuntimeException exception)
                {
                    log.debug("Could not parse boss week status", exception);
                    finish(kill);
                    return;
                }

                JsonObject round = payload != null && payload.has("round")
                    && payload.get("round").isJsonObject() ? payload.getAsJsonObject("round") : null;
                if (round == null || !round.has("phase") || !"active".equals(round.get("phase").getAsString())
                    || !round.has("id") || !round.has("goals") || !round.get("goals").isJsonObject()
                    || !round.getAsJsonObject("goals").has(kill.boss))
                {
                    finish(kill);
                    return;
                }

                JsonObject body = new JsonObject();
                body.addProperty("token", kill.token);
                body.addProperty("player", kill.player);
                body.addProperty("contest", round.get("id").getAsString());
                body.addProperty("boss", kill.boss);
                body.addProperty("kc", kill.kc);
                body.addProperty("ts", kill.timestamp);

                Request post = MennicaNetwork.request(BossWeekManager.this)
                    .url(MennicaNetwork.BASE + "/api/boss-week/kc")
                    .header("Content-Type", "application/json")
                    .post(RequestBody.create(JSON, gson.toJson(body)))
                    .build();
                OkHttpClient clientForPost;
                synchronized (BossWeekManager.this)
                {
                    if (!running || serviceHttp == null)
                    {
                        finish(kill);
                        return;
                    }
                    clientForPost = serviceHttp;
                    clientForPost.newCall(post).enqueue(new okhttp3.Callback()
                {
                    @Override
                    public void onFailure(Call call, IOException exception)
                    {
                        log.debug("Boss week KC submission failed", exception);
                        finish(kill);
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException
                    {
                        try (Response closeable = response)
                        {
                            String detail = closeable.body() == null ? "" : closeable.body().string();
                            if (!closeable.isSuccessful())
                            {
                                log.debug("Boss week KC rejected with HTTP {}: {}", closeable.code(), detail);
                            }
                            else
                            {
                                JsonObject result = gson.fromJson(detail, JsonObject.class);
                                boolean credited = result != null && result.has("credited")
                                    && result.get("credited").getAsBoolean();
                                log.debug("Boss week KC response for {} {}: credited={}", kill.player, kill.boss, credited);
                            }
                        }
                        finally
                        {
                            finish(kill);
                        }
                    }
                    });
                }
            }
        });
    }

    private synchronized void finish(KillEvent completed)
    {
        if (!pending.isEmpty() && pending.peekFirst() == completed) pending.removeFirst();
        requestInFlight = false;
        drain();
    }

    private static final class KillEvent
    {
        private final String token;
        private final String player;
        private final String boss;
        private final int kc;
        private final long timestamp;

        private KillEvent(String token, String player, String boss, int kc, long timestamp)
        {
            this.token = token;
            this.player = player;
            this.boss = boss;
            this.kc = kc;
            this.timestamp = timestamp;
        }

        private boolean sameKill(KillEvent other)
        {
            return player.equalsIgnoreCase(other.player) && boss.equalsIgnoreCase(other.boss) && kc == other.kc;
        }
    }
}
