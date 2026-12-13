package com.mennica.radio;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.inject.Provides;
import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.inject.Inject;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.MenuAction;
import net.runelite.api.events.MenuEntryAdded;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetUtil;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.runelite.client.util.Text;

@PluginDescriptor(
    name = "Mennica Radio",
    description = "Shows MENNICA website radio announcements in the RuneLite chatbox."
)
public class MennicaRadioPlugin extends Plugin
{
    private static final Logger log = LoggerFactory.getLogger(MennicaRadioPlugin.class);
    private static final long POLL_INTERVAL_SECONDS = 15L;
    private static final String CHAT_SENDER = "Radio Mennica";
    private static final String OPEN_WEBSITE_OPTION = "~Otworz strone Mennicy~";
    private static final String WEBSITE_URL = "https://miednica.site";

    @Inject private Client client;
    @Inject private ClientThread clientThread;
    @Inject private MennicaRadioConfig config;
    @Inject private OkHttpClient httpClient;
    @Inject private Gson gson;

    private ScheduledExecutorService scheduler;
    private final AtomicBoolean requestInFlight = new AtomicBoolean(false);
    private volatile long lastEventId = -1L;
    private volatile long lastListenerEventId = -1L;
    private final AtomicBoolean listenerRequestInFlight = new AtomicBoolean(false);
    private volatile long lastDiscordEventId = -1L;
    private final AtomicBoolean discordRequestInFlight = new AtomicBoolean(false);
    private volatile String lastTrackKey = null;
    private final AtomicBoolean trackRequestInFlight = new AtomicBoolean(false);

    @Override
    protected void startUp()
    {
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "mennica-radio-poller");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleWithFixedDelay(this::pollIfEnabled, 3L,
            POLL_INTERVAL_SECONDS, TimeUnit.SECONDS);
        scheduler.scheduleWithFixedDelay(this::pollListenerCountIfEnabled, 5L,
            POLL_INTERVAL_SECONDS, TimeUnit.SECONDS);
        scheduler.scheduleWithFixedDelay(this::pollCurrentTrackIfEnabled, 7L,
            POLL_INTERVAL_SECONDS, TimeUnit.SECONDS);
        scheduler.scheduleWithFixedDelay(this::pollDiscordAnnouncementsIfEnabled, 9L,
            POLL_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    @Override
    protected void shutDown()
    {
        if (scheduler != null)
        {
            scheduler.shutdownNow();
            scheduler = null;
        }
        requestInFlight.set(false);
        listenerRequestInFlight.set(false);
        trackRequestInFlight.set(false);
        discordRequestInFlight.set(false);
    }

    private void pollIfEnabled()
    {
        if (!config.enabled() || requestInFlight.get())
        {
            return;
        }

        String base = config.serverUrl() == null ? "" : config.serverUrl().trim();
        while (base.endsWith("/"))
        {
            base = base.substring(0, base.length() - 1);
        }
        if (!base.startsWith("https://") || base.length() > 200)
        {
            return;
        }

        HttpUrl url = HttpUrl.parse(base + "/api/radio/plugin/events");
        if (url == null)
        {
            return;
        }
        url = url.newBuilder().addQueryParameter("after", Long.toString(lastEventId)).build();

        Request request = new Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build();

        if (!requestInFlight.compareAndSet(false, true))
        {
            return;
        }

        httpClient.newCall(request).enqueue(new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                requestInFlight.set(false);
                log.debug("MENNICA Radio request failed", exception);
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException
            {
                try (Response closeable = response)
                {
                    if (!closeable.isSuccessful() || closeable.body() == null)
                    {
                        return;
                    }

                    JsonObject payload = gson.fromJson(closeable.body().charStream(), JsonObject.class);
                    if (payload == null || !payload.has("events") || !payload.get("events").isJsonArray())
                    {
                        return;
                    }

                    if (lastEventId < 0 && payload.has("cursor"))
                    {
                        lastEventId = payload.get("cursor").getAsLong();
                        return;
                    }

                    JsonArray events = payload.getAsJsonArray("events");
                    for (JsonElement element : events)
                    {
                        if (!element.isJsonObject())
                        {
                            continue;
                        }
                        JsonObject event = element.getAsJsonObject();
                        if (!event.has("id") || !event.has("message"))
                        {
                            continue;
                        }
                        long id = event.get("id").getAsLong();
                        String message = event.get("message").getAsString();
                        if (id <= lastEventId || message.trim().isEmpty() || message.length() > 160)
                        {
                            continue;
                        }

                        lastEventId = id;
                        String chatMessage = toRuneLiteText(message);
                        if (chatMessage.isEmpty())
                        {
                            continue;
                        }

                        clientThread.invoke(() -> {
                            // Route announcements only to the chat tabs selected in the plugin configuration.
                            if (config.publicChatEnabled())
                            {
                                client.addChatMessage(ChatMessageType.PUBLICCHAT, CHAT_SENDER, chatMessage, null);
                            }
                            if (config.privateChatEnabled())
                            {
                                client.addChatMessage(ChatMessageType.PRIVATECHAT, CHAT_SENDER, chatMessage, null);
                            }
                            if (config.clanChatEnabled())
                            {
                                client.addChatMessage(ChatMessageType.CLAN_MESSAGE, "", chatMessage, "");
                            }
                        });
                    }
                }
                catch (RuntimeException exception)
                {
                    log.debug("Invalid MENNICA Radio response", exception);
                }
                finally
                {
                    requestInFlight.set(false);
                }
            }
        });
    }

    private void pollListenerCountIfEnabled()
    {
        if (!config.enabled() || !config.listenerCountAnnouncementsEnabled())
        {
            // Start from the current server cursor when the option is enabled again.
            lastListenerEventId = -1L;
            return;
        }
        if (listenerRequestInFlight.get())
        {
            return;
        }

        String base = config.serverUrl() == null ? "" : config.serverUrl().trim();
        while (base.endsWith("/"))
        {
            base = base.substring(0, base.length() - 1);
        }
        if (!base.startsWith("https://") || base.length() > 200)
        {
            return;
        }

        HttpUrl url = HttpUrl.parse(base + "/api/radio/plugin/listener-events");
        if (url == null)
        {
            return;
        }
        url = url.newBuilder()
            .addQueryParameter("after", Long.toString(lastListenerEventId))
            .build();

        Request request = new Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build();

        if (!listenerRequestInFlight.compareAndSet(false, true))
        {
            return;
        }

        httpClient.newCall(request).enqueue(new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                listenerRequestInFlight.set(false);
                log.debug("MENNICA Radio listener-count request failed", exception);
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException
            {
                try (Response closeable = response)
                {
                    if (!closeable.isSuccessful() || closeable.body() == null)
                    {
                        return;
                    }

                    JsonObject payload = gson.fromJson(closeable.body().charStream(), JsonObject.class);
                    if (payload == null || !payload.has("events") || !payload.get("events").isJsonArray())
                    {
                        return;
                    }

                    if (lastListenerEventId < 0 && payload.has("cursor"))
                    {
                        lastListenerEventId = payload.get("cursor").getAsLong();
                        return;
                    }

                    JsonArray events = payload.getAsJsonArray("events");
                    for (JsonElement element : events)
                    {
                        if (!element.isJsonObject())
                        {
                            continue;
                        }
                        JsonObject event = element.getAsJsonObject();
                        if (!event.has("id") || !event.has("message"))
                        {
                            continue;
                        }

                        long id = event.get("id").getAsLong();
                        String message = event.get("message").getAsString();
                        if (id <= lastListenerEventId)
                        {
                            continue;
                        }
                        lastListenerEventId = id;

                        String chatMessage = toRuneLiteText(message);
                        if (!chatMessage.isEmpty())
                        {
                            // The first listener gets a short Clan message and a longer private invite.
                            if ("Ktos rozkreca imprezke na Miednicy! Kliknij na mnie ppm i wbijaj sluchac razem!".equals(chatMessage))
                            {
                                clientThread.invoke(() -> {
                                    if (config.privateChatEnabled())
                                    {
                                        client.addChatMessage(ChatMessageType.PRIVATECHAT, CHAT_SENDER, chatMessage, null);
                                    }
                                    if (config.clanChatEnabled())
                                    {
                                        client.addChatMessage(ChatMessageType.CLAN_MESSAGE, "", "Ktos rozkreca imprezke na Miednicy!", "");
                                    }
                                });
                            }
                            else
                            {
                                clientThread.invoke(() ->
                                    client.addChatMessage(ChatMessageType.CLAN_MESSAGE, "", chatMessage, ""));
                            }
                        }
                    }
                }
                catch (RuntimeException exception)
                {
                    log.debug("Invalid MENNICA Radio listener-count response", exception);
                }
                finally
                {
                    listenerRequestInFlight.set(false);
                }
            }
        });
    }

    private void pollDiscordAnnouncementsIfEnabled()
    {
        if (!config.enabled() || !config.discordAnnouncementsEnabled()
            || (!config.privateChatEnabled() && !config.clanChatEnabled()))
        {
            lastDiscordEventId = -1L;
            return;
        }
        if (discordRequestInFlight.get())
        {
            return;
        }

        String base = config.serverUrl() == null ? "" : config.serverUrl().trim();
        while (base.endsWith("/"))
        {
            base = base.substring(0, base.length() - 1);
        }
        if (!base.startsWith("https://") || base.length() > 200)
        {
            return;
        }

        HttpUrl url = HttpUrl.parse(base + "/api/radio/plugin/discord-events");
        if (url == null)
        {
            return;
        }
        url = url.newBuilder()
            .addQueryParameter("after", Long.toString(lastDiscordEventId))
            .build();

        Request request = new Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build();

        if (!discordRequestInFlight.compareAndSet(false, true))
        {
            return;
        }

        httpClient.newCall(request).enqueue(new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                discordRequestInFlight.set(false);
                log.debug("MENNICA Radio Discord announcement request failed", exception);
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException
            {
                try (Response closeable = response)
                {
                    if (!closeable.isSuccessful() || closeable.body() == null)
                    {
                        return;
                    }

                    JsonObject payload = gson.fromJson(closeable.body().charStream(), JsonObject.class);
                    if (payload == null || !payload.has("events") || !payload.get("events").isJsonArray())
                    {
                        return;
                    }

                    if (lastDiscordEventId < 0 && payload.has("cursor"))
                    {
                        lastDiscordEventId = payload.get("cursor").getAsLong();
                        return;
                    }

                    JsonArray events = payload.getAsJsonArray("events");
                    for (JsonElement element : events)
                    {
                        if (!element.isJsonObject())
                        {
                            continue;
                        }
                        JsonObject event = element.getAsJsonObject();
                        if (!event.has("id"))
                        {
                            continue;
                        }

                        long id = event.get("id").getAsLong();
                        if (id <= lastDiscordEventId)
                        {
                            continue;
                        }
                        lastDiscordEventId = id;

                        String chatMessage = "Na Mennicy dodano nowy post w dziale Ogloszenia! Zapraszam do sprawdzenia!";
                        clientThread.invoke(() -> {
                            if (config.privateChatEnabled())
                            {
                                client.addChatMessage(ChatMessageType.PRIVATECHAT, CHAT_SENDER, chatMessage, null);
                            }
                            if (config.clanChatEnabled())
                            {
                                client.addChatMessage(ChatMessageType.CLAN_MESSAGE, "", chatMessage, "");
                            }
                        });
                    }
                }
                catch (RuntimeException exception)
                {
                    log.debug("Invalid MENNICA Radio Discord announcement response", exception);
                }
                finally
                {
                    discordRequestInFlight.set(false);
                }
            }
        });
    }

    private void pollCurrentTrackIfEnabled()
    {
        if (!config.enabled() || !config.trackTitleAnnouncementsEnabled())
        {
            lastTrackKey = null;
            return;
        }
        if (trackRequestInFlight.get())
        {
            return;
        }

        String base = config.serverUrl() == null ? "" : config.serverUrl().trim();
        while (base.endsWith("/"))
        {
            base = base.substring(0, base.length() - 1);
        }
        if (!base.startsWith("https://") || base.length() > 200)
        {
            return;
        }

        HttpUrl url = HttpUrl.parse(base + "/api/radio/plugin/current-track");
        if (url == null || !trackRequestInFlight.compareAndSet(false, true))
        {
            return;
        }

        Request request = new Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build();

        httpClient.newCall(request).enqueue(new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                trackRequestInFlight.set(false);
                log.debug("MENNICA Radio current-track request failed", exception);
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException
            {
                try (Response closeable = response)
                {
                    if (!closeable.isSuccessful() || closeable.body() == null)
                    {
                        return;
                    }

                    JsonObject payload = gson.fromJson(closeable.body().charStream(), JsonObject.class);
                    if (payload == null || !payload.has("videoId") || payload.get("videoId").isJsonNull()
                        || !payload.has("title") || payload.get("title").isJsonNull())
                    {
                        lastTrackKey = null;
                        return;
                    }

                    String videoId = payload.get("videoId").getAsString();
                    String title = toRuneLiteText(payload.get("title").getAsString());
                    String trackKey = videoId + ":" + (payload.has("startedAt") ? payload.get("startedAt").getAsString() : "");

                    if (videoId.isEmpty() || title.isEmpty())
                    {
                        lastTrackKey = trackKey;
                        return;
                    }

                    if (lastTrackKey == null)
                    {
                        // Do not announce the track already playing when the plugin starts or the option is enabled.
                        lastTrackKey = trackKey;
                        return;
                    }

                    if (!trackKey.equals(lastTrackKey))
                    {
                        lastTrackKey = trackKey;
                        String chatMessage = "Aktualnie gramy: " + title;
                        clientThread.invoke(() ->
                            client.addChatMessage(ChatMessageType.CLAN_MESSAGE, "", chatMessage, ""));
                    }
                }
                catch (RuntimeException exception)
                {
                    log.debug("Invalid MENNICA Radio current-track response", exception);
                }
                finally
                {
                    trackRequestInFlight.set(false);
                }
            }
        });
    }

    @Subscribe
    public void onMenuEntryAdded(MenuEntryAdded event)
    {
        int groupId = WidgetUtil.componentToInterface(event.getActionParam1());
        int childId = WidgetUtil.componentToId(event.getActionParam1());

        // In the split private-message interface, keep only the MENNICA website action.
        if (groupId == InterfaceID.PM_CHAT
            && CHAT_SENDER.equals(Text.removeTags(event.getTarget())))
        {
            if ("Report".equals(event.getOption()))
            {
                client.createMenuEntry(1)
                    .setOption(OPEN_WEBSITE_OPTION)
                    .setTarget("")
                    .setType(MenuAction.RUNELITE)
                    .onClick(entry -> CompletableFuture.runAsync(this::openWebsite));
            }

            client.setMenuEntries(Arrays.stream(client.getMenuEntries())
                .filter(menuEntry -> OPEN_WEBSITE_OPTION.equals(menuEntry.getOption()))
                .toArray(net.runelite.api.MenuEntry[]::new));
            return;
        }

        // Keep the existing context-menu behavior for announcements in the main chatbox.
        if (!"Report".equals(event.getOption())
            || groupId != InterfaceID.CHATBOX
            || !CHAT_SENDER.equals(Text.removeTags(event.getTarget())))
        {
            return;
        }

        Widget senderWidget = client.getWidget(InterfaceID.CHATBOX, childId);
        if (senderWidget == null || senderWidget.getParent() == null
            || senderWidget.getParent().getId() != InterfaceID.Chatbox.SCROLLAREA)
        {
            return;
        }

        int firstLine = WidgetUtil.componentToId(InterfaceID.Chatbox.LINE0);
        int messageChildId = (childId - firstLine) * 4 + 1;
        Widget messageWidget = senderWidget.getParent().getChild(messageChildId);
        if (messageWidget == null || messageWidget.getText() == null
            || messageWidget.getText().trim().isEmpty())
        {
            return;
        }

        client.createMenuEntry(1)
            .setOption(OPEN_WEBSITE_OPTION)
            .setTarget("")
            .setType(MenuAction.RUNELITE)
            .onClick(entry -> CompletableFuture.runAsync(this::openWebsite));
    }

    private void openWebsite()
    {
        try
        {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
            {
                log.warn("Opening the MENNICA website is not supported on this system");
                return;
            }
            Desktop.getDesktop().browse(URI.create(WEBSITE_URL));
        }
        catch (Exception exception)
        {
            log.warn("Could not open the MENNICA website", exception);
        }
    }

    private static String toRuneLiteText(String message)
    {
        String ascii = message
            .replace("Ł", "L")
            .replace("ł", "l");
        ascii = Normalizer.normalize(ascii, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "");
        // RuneLite's chat font does not reliably support emoji or other non-ASCII glyphs.
        return ascii.replaceAll("[^\\x20-\\x7E]", "").trim();
    }

    @Provides
    MennicaRadioConfig provideConfig(ConfigManager configManager)
    {
        return configManager.getConfig(MennicaRadioConfig.class);
    }
}
