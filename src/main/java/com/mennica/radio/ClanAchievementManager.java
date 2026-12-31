package com.mennica.radio;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.inject.Inject;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.events.ScreenshotTaken;
import net.runelite.client.input.MouseAdapter;
import net.runelite.client.input.MouseManager;
import net.runelite.client.ui.DrawManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.util.ImageCapture;
import net.runelite.client.util.ImageUtil;
import net.runelite.client.util.Text;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Clan achievement event transport and owner-only screenshot sharing.
 * The manager is started/stopped by MennicaRadioPlugin and receives its
 * ChatMessage and ScreenshotTaken events through explicit delegation.
 */
final class ClanAchievementManager
{
    private static final Logger log = LoggerFactory.getLogger(ClanAchievementManager.class);
    private static final MediaType JSON = MediaType.parse("application/json");

    @Inject private Client client;
    @Inject private ClientThread clientThread;
    @Inject private MennicaRadioConfig config;
    @Inject private ConfigManager configManager;
    @Inject private OverlayManager overlayManager;
    @Inject private MouseManager mouseManager;
    @Inject private OkHttpClient httpClient;
    // Reuse the restricted client throughout this module's active lifecycle.
    private OkHttpClient serviceHttp;
    @Inject private Gson gson;
    @Inject private ImageCapture imageCapture;
    @Inject private DrawManager drawManager;
    @Inject private ScheduledExecutorService executor;

    private final Deque<PendingDrop> pendingDrops = new ArrayDeque<>();
    private volatile boolean running;
    private PluginNotificationSocket reporterSocket;
    private volatile ShareSession reporterIdentity;
    void setReporterSocket(PluginNotificationSocket socket) { reporterSocket=socket; }

    private void clearReporterIdentity()
    {
        reporterIdentity=null;
        if(reporterSocket!=null) reporterSocket.configureAchievements(null,null);
    }

    private void refreshReporterIdentity()
    {
        if(reporterSocket==null)return;
        reporterSocket.setAchievementDiagnostics(config.rareDropDiagnosticsEnabled());
        if(!running||!config.connectToWebsite()||!config.clanAchievementsEnabled()
            ||!"https://miednica.site".equals(getServerBase()))
        { clearReporterIdentity(); return; }
        GameState state=client.getGameState();
        // Preserve already accepted reports during transient world/region loading.
        // Never register a new identity until the game is logged in again.
        if(state==GameState.HOPPING||state==GameState.LOADING)return;
        if(state!=GameState.LOGGED_IN){clearReporterIdentity();return;}
        String token=configManager.getConfiguration("mennica-radio","skipPairingToken");
        String player=client.getLocalPlayer()==null?"":normalizeName(client.getLocalPlayer().getName());
        String clan=client.getClanChannel()==null?"":normalizeName(client.getClanChannel().getName());
        if(token==null||token.isEmpty()||player.isEmpty()||clan.isEmpty()||!clan.equals(normalizeName(config.achievementClanName())))
        { clearReporterIdentity(); return; }
        if(reporterIdentity==null||!reporterIdentity.matches(player,clan,token))
        {
            clearReporterIdentity();
            reporterIdentity=new ShareSession(player,clan,token);
        }
        reporterSocket.configureAchievements(token,clan);
    }

    private boolean reporterCurrent(ShareSession identity)
    {
        return identity!=null&&identity==reporterIdentity&&running&&config.connectToWebsite()
            &&config.clanAchievementsEnabled()&&identity.clan.equals(normalizeName(config.achievementClanName()))
            &&identity.token.equals(configManager.getConfiguration("mennica-radio","skipPairingToken"))
            &&"https://miednica.site".equals(getServerBase());
    }
    private volatile ShareSession shareSession;
    private final Object shareRequestOwner = new Object();
    private static final long CAPTURE_TIMEOUT_SECONDS = 10;
    private DropShareOverlay overlay;
    private MouseAdapter mouseListener;

    @Inject
    private ClanAchievementManager()
    {
    }

    void startUp()
    {
        serviceHttp = MennicaNetwork.client(httpClient);
        running = true;
        overlay = new DropShareOverlay();
        overlayManager.add(overlay);
        mouseListener = new MouseAdapter()
        {
            private boolean pressed;

            @Override
            public MouseEvent mousePressed(MouseEvent event)
            {
                if (overlay != null && overlay.isShareButtonAtCanvasPoint(event.getPoint()))
                {
                    pressed = true;
                    event.consume();
                }
                return event;
            }

            @Override
            public MouseEvent mouseReleased(MouseEvent event)
            {
                if (pressed)
                {
                    pressed = false;
                    event.consume();
                    if (event.getButton() == MouseEvent.BUTTON1 && overlay != null
                        && overlay.isShareButtonAtCanvasPoint(event.getPoint()))
                    {
                        clientThread.invoke(ClanAchievementManager.this::captureNextDrop);
                    }
                }
                return event;
            }

            @Override
            public MouseEvent mouseClicked(MouseEvent event)
            {
                if (overlay != null && overlay.isShareButtonAtCanvasPoint(event.getPoint()))
                {
                    event.consume();
                }
                return event;
            }
        };
        mouseManager.registerMouseListener(mouseListener);
    }

    void shutDown()
    {
        running = false;
        clearReporterIdentity();
        invalidateShareSession();
        MennicaNetwork.cancelCalls(httpClient, this);
        if (overlay != null)
        {
            overlayManager.remove(overlay);
            overlay = null;
        }
        if (mouseListener != null)
        {
            mouseManager.unregisterMouseListener(mouseListener);
            mouseListener = null;
        }
    }

    /** Privacy changes invalidate old replies even if all feature toggles remain enabled. */
    void onPrivacySettingsChanged()
    {
        clearReporterIdentity();
        invalidateShareSession();
        MennicaNetwork.cancelCalls(httpClient, this);
    }

    void onGameStateChanged(GameState state)
    {
        if (state != GameState.LOGGED_IN)
        {
            if(state!=GameState.HOPPING&&state!=GameState.LOADING)clearReporterIdentity();
            invalidateShareSession();
        }
    }

    void onGameTick()
    {
        refreshReporterIdentity();
        refreshShareSession();
    }

    private void invalidateShareSession()
    {
        synchronized (pendingDrops)
        {
            shareSession = null;
            pendingDrops.clear();
            MennicaNetwork.cancelCalls(httpClient, shareRequestOwner);
        }
    }

    /** Read game identity on the client thread only. The session object is a generation marker. */
    private ShareSession refreshShareSession()
    {
        if (!running || !config.connectToWebsite() || !config.clanAchievementsEnabled()
            || !config.dropShareButtonEnabled() || client.getGameState() != GameState.LOGGED_IN)
        {
            if (shareSession != null) invalidateShareSession();
            return null;
        }
        String token = configManager.getConfiguration("mennica-radio", "skipPairingToken");
        String player = client.getLocalPlayer() == null ? "" : normalizeName(client.getLocalPlayer().getName());
        String clan = client.getClanChannel() == null ? "" : normalizeName(client.getClanChannel().getName());
        synchronized (pendingDrops)
        {
            boolean eligible = running && config.connectToWebsite() && config.clanAchievementsEnabled()
                && config.dropShareButtonEnabled() && client.getGameState() == GameState.LOGGED_IN
                && token != null && !token.isEmpty() && !player.isEmpty() && !clan.isEmpty()
                && clan.equals(normalizeName(config.achievementClanName()));
            if (shareSession != null && (!eligible || !shareSession.matches(player, clan, token)))
            {
                invalidateShareSession();
            }
            if (eligible && shareSession == null)
            {
                shareSession = new ShareSession(player, clan, token);
            }
            return shareSession;
        }
    }

    private boolean isSessionCurrent(ShareSession session)
    {
        return session != null && shareSession == session && running && config.connectToWebsite()
            && config.clanAchievementsEnabled() && config.dropShareButtonEnabled()
            && session.clan.equals(normalizeName(config.achievementClanName()))
            && session.token.equals(configManager.getConfiguration("mennica-radio", "skipPairingToken"));
    }

    /** Gate the selected clan and consent, classify the system event and send the parsed payload. */
    void onChatMessage(ChatMessage event)
    {
        if (!running || !config.clanAchievementsEnabled() || event == null || event.getType() != ChatMessageType.CLAN_MESSAGE)
        {
            return;
        }
        if (!config.connectToWebsite() || normalizeName(config.achievementClanName()).isEmpty() || client.getClanChannel() == null
            || !normalizeName(config.achievementClanName()).equals(normalizeName(client.getClanChannel().getName()))) return;
        String token = configManager.getConfiguration("mennica-radio", "skipPairingToken");
        if (token == null || token.isEmpty())
        {
            return;
        }
        String rawMessage = event.getMessage();
        if (rawMessage == null || rawMessage.isEmpty())
        {
            return;
        }

        ClanSystemMessageClassifier.SystemMessageType category =
            ClanSystemMessageClassifier.classify(rawMessage);
        if (category != ClanSystemMessageClassifier.SystemMessageType.DROP
            && category != ClanSystemMessageClassifier.SystemMessageType.RAID_DROP
            && category != ClanSystemMessageClassifier.SystemMessageType.PET_DROP
            && category != ClanSystemMessageClassifier.SystemMessageType.COLLECTION_LOG)
        {
            return;
        }

        String message = Text.removeTags(MessageSanitizer.sanitize(rawMessage, event.getType())).trim();
        if (message.isEmpty())
        {
            return;
        }

        String playerName = "";
        String itemName = "";
        String sourceName = "Clan Chat";
        long valueGp = 0L;
        if (category == ClanSystemMessageClassifier.SystemMessageType.DROP)
        {
            Optional<RareDropMessageParser.RareDrop> parsed =
                RareDropMessageParser.parseClanDrop(event.getType(), rawMessage);
            if (parsed.isPresent())
            {
                RareDropMessageParser.RareDrop drop = parsed.get();
                playerName = drop.getPlayerName();
                itemName = drop.getItemName();
                sourceName = drop.getSourceName();
                valueGp = drop.getValue();
            }
            else
            {
                playerName = extractPlayerName(message, " received a drop:");
            }
        }
        else if (category == ClanSystemMessageClassifier.SystemMessageType.RAID_DROP)
        {
            Optional<RareDropMessageParser.RareDrop> parsed =
                RareDropMessageParser.parseClanRaidDrop(event.getType(), rawMessage);
            if (parsed.isPresent())
            {
                RareDropMessageParser.RareDrop drop = parsed.get();
                playerName = drop.getPlayerName();
                itemName = drop.getItemName();
                sourceName = drop.getSourceName();
                valueGp = drop.getValue();
            }
            else
            {
                playerName = extractPlayerName(message, " received special loot from a raid:");
                sourceName = "Raid";
            }
        }
        else if (category == ClanSystemMessageClassifier.SystemMessageType.COLLECTION_LOG)
        {
            String marker = " received a new collection log item:";
            playerName = extractPlayerName(message, marker);
            int markerIndex = message.indexOf(marker);
            if (markerIndex >= 0)
            {
                itemName = message.substring(markerIndex + marker.length()).trim()
                    .replaceFirst("\\s*\\(\\d+\\s*/\\s*\\d+\\)$", "")
                    .replaceFirst("\\.$", "").trim();
            }
            sourceName = "Collection Log";
        }
        else
        {
            playerName = extractPlayerName(message, " has a funny feeling like");
            if (playerName.isEmpty())
            {
                playerName = extractPlayerName(message, " received a pet:");
            }
            if (playerName.isEmpty())
            {
                playerName = extractPlayerName(message, " has a pet:");
            }

            // OSRS pet-drop broadcast: "Player has a funny feeling like
            // they're being followed: Heron". The switch tag around the
            // pronoun is removed by Text.removeTags; the pet name remains.
            itemName = extractPetName(message);
            if (itemName.isEmpty())
            {
                itemName = "Pet";
            }
        }

        if (playerName.isEmpty())
        {
            log.debug("Skipping Clan achievement without a parsed player name: {}", message);
            return;
        }

        String localPlayerName = client.getLocalPlayer() == null
            ? "" : client.getLocalPlayer().getName();
        if (localPlayerName == null || localPlayerName.isEmpty()) return;
        final boolean ownAchievement = normalizeName(localPlayerName).equals(normalizeName(playerName));
        final ShareSession eventSession = refreshShareSession();
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        body.addProperty("eventKey", sha256Hex(event.getTimestamp() + "|" + message));
        body.addProperty("category", category.name());
        body.addProperty("playerName", playerName);
        body.addProperty("localPlayerName", localPlayerName);
        body.addProperty("itemName", itemName);
        body.addProperty("valueGp", valueGp);
        body.addProperty("sourceName", sourceName);
        body.addProperty("rawMessage", message);
        body.addProperty("sourceTimestamp", Math.max(0, event.getTimestamp()));

        String base = getServerBase();
        if (base.isEmpty())
        {
            return;
        }
        final String shareItemName = itemName;
        final long shareValueGp = valueGp;
        Request request = MennicaNetwork.request(this)
            .url(base + "/api/clan/achievements/events")
            .header("Accept", "application/json")
            .post(RequestBody.create(JSON, gson.toJson(body)))
            .build();
        final String diagnosticKey=body.get("eventKey").getAsString();
        final long diagnosticTime=event.getTimestamp();
        Runnable dispatch = () -> {
            reporterDiagnostic(diagnosticKey,diagnosticTime,"POST",0);
            serviceHttp.newCall(request).enqueue(new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                log.debug("Could not send Clan achievement event", exception);
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException
            {
                try (Response closeable = response)
                {
                    if (!closeable.isSuccessful() || closeable.body() == null)
                    {
                        log.debug("Clan achievement API returned HTTP {}", closeable.code());
                        return;
                    }
                    JsonObject payload = gson.fromJson(closeable.body().charStream(), JsonObject.class);
                    if (!ownAchievement || !isSessionCurrent(eventSession)
                        || !eventSession.token.equals(token) || payload == null || !payload.has("canShare") || !payload.get("canShare").getAsBoolean()
                        || !payload.has("shareToken") || !payload.has("achievementId"))
                    {
                        return;
                    }
                    String shareToken = payload.get("shareToken").getAsString();
                    long achievementId = payload.get("achievementId").getAsLong();
                    if (shareToken.isEmpty() || achievementId <= 0L)
                    {
                        return;
                    }
                    synchronized (pendingDrops)
                    {
                        if (!isSessionCurrent(eventSession)) return;
                        boolean queued = pendingDrops.stream().anyMatch(drop -> drop.achievementId == achievementId);
                        if (!queued)
                        {
                            pendingDrops.addLast(new PendingDrop(achievementId, shareToken, shareItemName, shareValueGp, config.dropShareDurationSeconds(), eventSession));
                        }
                    }
                }
                catch (RuntimeException exception)
                {
                    log.debug("Invalid Clan achievement response", exception);
                }
            }
        });
        };
        refreshReporterIdentity();
        ShareSession identity=reporterIdentity;
        if(ownAchievement||reporterSocket==null||!reporterCurrent(identity)){dispatch.run();return;}
        if(reporterSocket.achievementMessageAck()) {
            String messageKey=sha256Hex(body.get("rawMessage").getAsString().trim());
            AchievementMessagePending messages=reporterSocket.achievementMessagePending();
            long session=messages.generation();
            long wait=reporterSocket.achievementMessageDelay(messageKey);
            AchievementPendingReports.Decision choice=messages.offer(session,messageKey,wait,System.nanoTime()/1000000);
            reporterDiagnostic(messageKey,diagnosticTime,"MESSAGE_"+choice.name(),wait);
            if(choice==AchievementPendingReports.Decision.SEND_NOW){dispatch.run();return;}
            if(choice==AchievementPendingReports.Decision.SUPPRESS)return;
            try {
                executor.schedule(() -> clientThread.invoke(() -> {
                    refreshReporterIdentity();
                    if(!reporterCurrent(identity)){reporterDiagnostic(messageKey,diagnosticTime,"MESSAGE_IDENTITY_CHANGED",wait);return;}
                    if(messages.claim(session,messageKey,System.nanoTime()/1000000)){reporterDiagnostic(messageKey,diagnosticTime,"MESSAGE_FALLBACK_POST",wait);dispatch.run();}
                    else reporterDiagnostic(messageKey,diagnosticTime,"MESSAGE_NOT_CLAIMED",wait);
                }),wait+2,TimeUnit.MILLISECONDS);
            } catch(java.util.concurrent.RejectedExecutionException e) {
                if(messages.release(session,messageKey)&&reporterCurrent(identity))dispatch.run();
            }
            return;
        }
        String key=body.get("eventKey").getAsString();
        AchievementPendingReports pending=reporterSocket.achievementPending();
        long generation=pending.generation();
        long delay=reporterSocket.achievementDelay(key,false);
        AchievementPendingReports.Decision decision=pending.offer(generation,key,false,delay,System.nanoTime()/1000000);
        reporterDiagnostic(key,diagnosticTime,decision.name(),delay);
        if(decision==AchievementPendingReports.Decision.SEND_NOW){dispatch.run();return;}
        if(decision==AchievementPendingReports.Decision.SUPPRESS)return;
        try {
            executor.schedule(() -> clientThread.invoke(() -> {
                refreshReporterIdentity();
                if(!reporterCurrent(identity)){reporterDiagnostic(key,diagnosticTime,"IDENTITY_CHANGED",delay);return;}
                if(pending.claim(generation,key,System.nanoTime()/1000000))dispatch.run();
                else reporterDiagnostic(key,diagnosticTime,"NOT_CLAIMED",delay);
            }),delay+2,TimeUnit.MILLISECONDS);
        } catch(java.util.concurrent.RejectedExecutionException e){
            if(pending.release(generation,key)&&reporterCurrent(identity))dispatch.run();
        }
    }

    private void reporterDiagnostic(String key,long timestamp,String state,long delay)
    {
        if(config.rareDropDiagnosticsEnabled())
            log.info("MENNICA reporter key={} timestamp={} state={} delayMs={}",key,timestamp,state,delay);
    }

    /** Upload only the exact in-memory screenshot from the current manual capture attempt. */
    void onScreenshotTaken(ScreenshotTaken event)
    {
        if (event == null || event.getScreenshot() == null) return;
        final PendingDrop pending;
        final CaptureAttempt attempt;
        BufferedImage screenshot = event.getScreenshot();
        synchronized (pendingDrops)
        {
            pending = pendingDrops.peekFirst();
            attempt = pending == null ? null : pending.attempt;
            if (!canContinueCapture(pending, attempt) || attempt.expectedScreenshot != screenshot) return;
            attempt.expectedScreenshot = null;
        }

        try (ByteArrayOutputStream output = new ByteArrayOutputStream())
        {
            try (MemoryCacheImageOutputStream imageOutput = new MemoryCacheImageOutputStream(output))
            {
                if (!ImageIO.write(screenshot, "png", imageOutput))
                {
                    throw new IOException("PNG writer unavailable");
                }
            }
            JsonObject body = new JsonObject();
            body.addProperty("token", pending.session.token);
            body.addProperty("achievementId", pending.achievementId);
            body.addProperty("shareToken", pending.shareToken);
            body.addProperty("imageBase64", Base64.getEncoder().encodeToString(output.toByteArray()));
            String base = getServerBase();
            if (base.isEmpty())
            {
                finishAttempt(pending, attempt, false, "Could not share drop screenshot.");
                return;
            }
            Request request = MennicaNetwork.request(shareRequestOwner)
                .url(base + "/api/clan/drops/share")
                .header("Accept", "application/json")
                .post(RequestBody.create(JSON, gson.toJson(body)))
                .build();
            synchronized (pendingDrops)
            {
                if (!canContinueCapture(pending, attempt)) return;
                attempt.uploadStarted = true;
                serviceHttp.newCall(request).enqueue(new Callback()
                {
                    @Override public void onFailure(Call call, IOException exception)
                    {
                        if (!call.isCanceled())
                        {
                            log.warn("Could not upload Clan drop screenshot", exception);
                            finishAttempt(pending, attempt, false, "Drop screenshot upload failed. You can try sharing again.");
                        }
                    }

                    @Override public void onResponse(Call call, Response response) throws IOException
                    {
                        try (Response closeable = response)
                        {
                            if (!call.isCanceled())
                            {
                                finishAttempt(pending, attempt, closeable.isSuccessful(), closeable.isSuccessful()
                                    ? "Drop screenshot shared with the clan gallery."
                                    : "Drop screenshot upload failed. HTTP " + closeable.code());
                            }
                        }
                    }
                });
            }
        }
        catch (IOException | RuntimeException exception)
        {
            log.warn("Could not prepare Clan drop screenshot", exception);
            finishAttempt(pending, attempt, false, "Could not prepare drop screenshot for upload.");
        }
    }

    /** Start capture only after an eligible user click and current consent checks. */
    private void captureNextDrop()
    {
        refreshShareSession();
        final PendingDrop pending;
        final CaptureAttempt attempt = new CaptureAttempt();
        synchronized (pendingDrops)
        {
            pending = pendingDrops.peekFirst();
            if (pending == null || !isSessionCurrent(pending.session) || pending.attempt != null
                || pending.expiresAt <= System.currentTimeMillis()) return;
            pending.attempt = attempt;
        }
        try
        {
            // A missing frame or stalled pre-upload operation must not hold the queue indefinitely.
            executor.schedule(() ->
            {
                synchronized (pendingDrops)
                {
                    if (isShareActive(pending, attempt) && !attempt.uploadStarted)
                    {
                        finishAttempt(pending, attempt, false, "Drop screenshot capture timed out. You can try sharing again.");
                    }
                }
            }, CAPTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            drawManager.requestNextFrameListener(image ->
            {
                refreshShareSession();
                if (!canContinueCapture(pending, attempt)) return;
                try
                {
                    // DrawManager may share a frame with other listeners; copy it to a unique image.
                    BufferedImage frame = ImageUtil.bufferedImageFromImage(image);
                    BufferedImage screenshot = new BufferedImage(frame.getColorModel(),
                        frame.copyData(null), frame.isAlphaPremultiplied(), null);
                    executor.submit(() -> saveSharedScreenshot(pending, attempt, screenshot));
                }
                catch (RuntimeException exception)
                {
                    log.warn("Could not capture Clan drop screenshot", exception);
                    finishAttempt(pending, attempt, false, "Could not capture drop screenshot.");
                }
            });
        }
        catch (RuntimeException exception)
        {
            log.warn("Could not capture Clan drop screenshot", exception);
            finishAttempt(pending, attempt, false, "Could not capture drop screenshot.");
        }
    }

    private boolean isShareActive(PendingDrop pending, CaptureAttempt attempt)
    {
        synchronized (pendingDrops)
        {
            return pending != null && attempt != null && pendingDrops.peekFirst() == pending
                && pending.attempt == attempt && isSessionCurrent(pending.session);
        }
    }

    /** The monotonic deadline also protects against delays on the shared executor. */
    private boolean canContinueCapture(PendingDrop pending, CaptureAttempt attempt)
    {
        synchronized (pendingDrops)
        {
            if (!isShareActive(pending, attempt) || attempt.uploadStarted) return false;
            if (System.nanoTime() - attempt.deadlineNanos >= 0)
            {
                finishAttempt(pending, attempt, false, "Drop screenshot capture timed out. You can try sharing again.");
                return false;
            }
            return true;
        }
    }

    private void finishAttempt(PendingDrop pending, CaptureAttempt attempt, boolean success, String message)
    {
        synchronized (pendingDrops)
        {
            if (!isShareActive(pending, attempt)) return;
            attempt.expectedScreenshot = null;
            pending.attempt = null;
            if (success || pending.expiresAt <= System.currentTimeMillis()) pendingDrops.removeFirst();
        }
        clientThread.invoke(() -> { if (isSessionCurrent(pending.session)) notifyUser(message); });
    }

    private void saveSharedScreenshot(PendingDrop pending, CaptureAttempt attempt, BufferedImage screenshot)
    {
        synchronized (pendingDrops)
        {
            if (!canContinueCapture(pending, attempt)) return;
            attempt.expectedScreenshot = screenshot;
        }
        try
        {
            // RuneLite owns the file write and posts ScreenshotTaken synchronously on success.
            imageCapture.saveScreenshot(screenshot, "MennicaDrop-" + pending.achievementId,
                "Mennica Drops", false, false);
        }
        catch (RuntimeException exception)
        {
            log.warn("Could not save Clan drop screenshot", exception);
        }
        finally
        {
            synchronized (pendingDrops)
            {
                if (attempt.expectedScreenshot == screenshot)
                {
                    attempt.expectedScreenshot = null;
                    finishAttempt(pending, attempt, false, "Could not save drop screenshot. You can try sharing again.");
                }
            }
        }
    }

    private PendingDrop peekPendingDrop()
    {
        synchronized (pendingDrops)
        {
            return pendingDrops.peekFirst();
        }
    }

    private String getServerBase()
    {
        return MennicaNetwork.serverBase(config.serverUrl());
    }

    private static String normalizeName(String name)
    {
        return (name == null ? "" : name).replace('_', ' ').replace('\u00a0', ' ').trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private void notifyUser(String message)
    {
        clientThread.invoke(() -> { if (running) client.addChatMessage(ChatMessageType.CONSOLE, "", message, null); });
    }

    static String extractPetName(String message)
    {
        if (message == null)
        {
            return "";
        }
        String[] markers = { " being followed:", " received a pet:", " has a pet:" };
        for (String marker : markers)
        {
            int markerIndex = message.indexOf(marker);
            if (markerIndex >= 0)
            {
                int start = markerIndex + marker.length();
                int end = message.indexOf('.', start);
                String name = message.substring(start, end < 0 ? message.length() : end).trim();
                if (!name.isEmpty())
                {
                    return name;
                }
            }
        }
        return "";
    }

    private static String extractPlayerName(String message, String marker)
    {
        int markerIndex = message.indexOf(marker);
        return markerIndex <= 0 ? "" : message.substring(0, markerIndex).trim();
    }

    private static String sha256Hex(String value)
    {
        try
        {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest)
            {
                result.append(String.format(Locale.ROOT, "%02x", item & 0xff));
            }
            return result.toString();
        }
        catch (Exception exception)
        {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private final class DropShareOverlay extends Overlay
    {
        private Rectangle shareButton = new Rectangle();

        private DropShareOverlay()
        {
            super();
            setPosition(OverlayPosition.BOTTOM_LEFT);
            setLayer(OverlayLayer.ABOVE_WIDGETS);
            setMovable(true);
            setPreferredSize(new Dimension(92, 30));
        }

        @Override
        public Dimension render(Graphics2D graphics)
        {
            PendingDrop pending = peekPendingDrop();
            if (!running || !config.connectToWebsite() || !config.clanAchievementsEnabled() || pending == null || !isSessionCurrent(pending.session) || pending.attempt != null || !config.dropShareButtonEnabled())
            {
                shareButton = new Rectangle();
                return null;
            }

            long remainingMs = pending.expiresAt - System.currentTimeMillis();
            if (remainingMs <= 0L)
            {
                synchronized (pendingDrops)
                {
                    if (pendingDrops.peekFirst() == pending && pending.attempt == null) pendingDrops.removeFirst();
                }
                shareButton = new Rectangle();
                return null;
            }

            int width = 92;
            int height = 30;
            shareButton = new Rectangle(0, 2, 58, 25);
            Graphics2D g = (Graphics2D) graphics.create();
            float hue = (System.currentTimeMillis() % 3600L) / 3600.0f;
            Color accent = Color.getHSBColor(hue, 0.72f, 1.0f);
            g.setColor(new Color(20, 20, 20, 220));
            g.fillRoundRect(shareButton.x, shareButton.y, shareButton.width, shareButton.height, 5, 5);
            g.setStroke(new BasicStroke(1.6f));
            g.setColor(accent);
            g.drawRoundRect(shareButton.x, shareButton.y, shareButton.width, shareButton.height, 5, 5);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
            g.setColor(Color.WHITE);
            g.drawString("Share", 14, 19);

            int seconds = (int) Math.ceil(remainingMs / 1000.0);
            int diameter = 22;
            int circleX = 66;
            int circleY = 3;
            g.setColor(new Color(25, 25, 25, 220));
            g.fillOval(circleX, circleY, diameter, diameter);
            g.setStroke(new BasicStroke(2.0f));
            g.setColor(accent);
            g.drawOval(circleX, circleY, diameter, diameter);
            String countdown = Integer.toString(Math.max(0, seconds));
            FontMetrics metrics = g.getFontMetrics();
            g.setColor(Color.WHITE);
            g.drawString(countdown, circleX + (diameter - metrics.stringWidth(countdown)) / 2,
                circleY + 15);
            g.dispose();
            return new Dimension(width, height);
        }

        private boolean isShareButtonAtCanvasPoint(java.awt.Point point)
        {
            PendingDrop pending = peekPendingDrop();
            if (!running || !config.connectToWebsite() || !config.clanAchievementsEnabled() || point == null || pending == null || !isSessionCurrent(pending.session) || pending.attempt != null
                || !config.dropShareButtonEnabled() || pending.expiresAt <= System.currentTimeMillis()
                || shareButton.isEmpty())
            {
                return false;
            }
            Rectangle overlayBounds = getBounds();
            java.awt.Point localPoint = new java.awt.Point(
                point.x - overlayBounds.x,
                point.y - overlayBounds.y);
            return shareButton.contains(localPoint);
        }
    }

    private static final class ShareSession
    {
        private final String player;
        private final String clan;
        private final String token;

        private ShareSession(String player, String clan, String token)
        {
            this.player = player;
            this.clan = clan;
            this.token = token;
        }

        private boolean matches(String player, String clan, String token)
        {
            return this.player.equals(player) && this.clan.equals(clan) && this.token.equals(token);
        }
    }

    private static final class CaptureAttempt
    {
        private final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(CAPTURE_TIMEOUT_SECONDS);
        private BufferedImage expectedScreenshot;
        private boolean uploadStarted;
    }

    private static final class PendingDrop
    {
        private final long achievementId;
        private final String shareToken;
        private final String itemName;
        @SuppressWarnings("unused")
        private final long valueGp;
        private final long expiresAt;
        private final ShareSession session;
        private volatile CaptureAttempt attempt;

        private PendingDrop(long achievementId, String shareToken, String itemName, long valueGp, int durationSeconds, ShareSession session)
        {
            this.achievementId = achievementId;
            this.shareToken = shareToken;
            this.session = session;
            this.itemName = itemName == null || itemName.isEmpty() ? "Drop" : itemName;
            this.valueGp = valueGp;
            this.expiresAt = System.currentTimeMillis() + Math.max(10, Math.min(120, durationSeconds)) * 1000L;
        }
    }
}
