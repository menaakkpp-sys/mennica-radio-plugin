package com.mennica.radio;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import javax.inject.Inject;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.events.ScreenshotTaken;
import net.runelite.client.input.MouseAdapter;
import net.runelite.client.input.MouseManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.util.ImageCapture;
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
    @Inject private Gson gson;
    @Inject private ImageCapture imageCapture;

    private final Deque<PendingDrop> pendingDrops = new ArrayDeque<>();
    private final Set<String> simulatedMessages = ConcurrentHashMap.newKeySet();
    private DropShareOverlay overlay;
    private MouseAdapter mouseListener;

    @Inject
    private ClanAchievementManager()
    {
    }

    void startUp()
    {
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
        synchronized (pendingDrops)
        {
            pendingDrops.clear();
        }
    }

    void markSimulatedMessage(String message)
    {
        if (message != null && !message.isEmpty())
        {
            simulatedMessages.add(message);
        }
    }

    void onChatMessage(ChatMessage event)
    {
        if (event == null || event.getType() != ChatMessageType.CLAN_MESSAGE)
        {
            return;
        }
        if (event.getMessage() != null && simulatedMessages.remove(event.getMessage()))
        {
            log.debug("Skipping backend submission for a local Clan Chat diagnostic simulation.");
            return;
        }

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
            && category != ClanSystemMessageClassifier.SystemMessageType.PET_DROP)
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
        else
        {
            playerName = extractPlayerName(message, " has a funny feeling like");
            if (playerName.isEmpty())
            {
                playerName = extractPlayerName(message, " received a pet:");
            }
        }

        if (playerName.isEmpty())
        {
            log.debug("Skipping Clan achievement without a parsed player name: {}", message);
            return;
        }

        String localPlayerName = client.getLocalPlayer() == null
            ? "" : client.getLocalPlayer().getName();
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
        Request request = new Request.Builder()
            .url(base + "/api/clan/achievements/events")
            .header("Accept", "application/json")
            .post(RequestBody.create(JSON, gson.toJson(body)))
            .build();
        httpClient.newCall(request).enqueue(new Callback()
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
                    if (payload == null || !payload.has("canShare") || !payload.get("canShare").getAsBoolean()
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
                        boolean queued = pendingDrops.stream().anyMatch(drop -> drop.achievementId == achievementId);
                        if (!queued)
                        {
                            pendingDrops.addLast(new PendingDrop(achievementId, shareToken, shareItemName, shareValueGp));
                        }
                    }
                }
                catch (RuntimeException exception)
                {
                    log.debug("Invalid Clan achievement response", exception);
                }
            }
        });
    }

    void onScreenshotTaken(ScreenshotTaken event)
    {
        PendingDrop pending = peekPendingDrop();
        if (pending == null || !pending.screenshotInProgress || event == null || event.getPath() == null
            || !event.getPath().getName().startsWith("MennicaDrop-" + pending.achievementId))
        {
            return;
        }
        BufferedImage screenshot = event.getScreenshot();
        if (screenshot == null)
        {
            pending.screenshotInProgress = false;
            return;
        }

        try (ByteArrayOutputStream output = new ByteArrayOutputStream())
        {
            ImageIO.write(screenshot, "png", output);
            JsonObject body = new JsonObject();
            body.addProperty("token", configManager.getConfiguration("mennica-radio", "skipPairingToken"));
            body.addProperty("achievementId", pending.achievementId);
            body.addProperty("shareToken", pending.shareToken);
            body.addProperty("imageBase64", Base64.getEncoder().encodeToString(output.toByteArray()));

            String base = getServerBase();
            if (base.isEmpty())
            {
                pending.screenshotInProgress = false;
                return;
            }
            Request request = new Request.Builder()
                .url(base + "/api/clan/drops/share")
                .header("Accept", "application/json")
                .post(RequestBody.create(JSON, gson.toJson(body)))
                .build();
            httpClient.newCall(request).enqueue(new Callback()
            {
                @Override
                public void onFailure(Call call, IOException exception)
                {
                    pending.screenshotInProgress = false;
                    log.warn("Could not upload Clan drop screenshot", exception);
                    notifyUser("Drop screenshot upload failed. You can try sharing again.");
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException
                {
                    try (Response closeable = response)
                    {
                        if (!closeable.isSuccessful())
                        {
                            pending.screenshotInProgress = false;
                            notifyUser("Drop screenshot upload failed. HTTP " + closeable.code());
                            return;
                        }
                        synchronized (pendingDrops)
                        {
                            pendingDrops.removeIf(drop -> drop.achievementId == pending.achievementId);
                        }
                        notifyUser("Drop screenshot shared with the clan gallery.");
                    }
                }
            });
        }
        catch (IOException | RuntimeException exception)
        {
            pending.screenshotInProgress = false;
            log.warn("Could not prepare Clan drop screenshot", exception);
            notifyUser("Could not prepare drop screenshot for upload.");
        }
    }

    private void captureNextDrop()
    {
        PendingDrop pending = peekPendingDrop();
        if (pending == null || pending.screenshotInProgress)
        {
            return;
        }
        String token = configManager.getConfiguration("mennica-radio", "skipPairingToken");
        if (token == null || token.isEmpty())
        {
            notifyUser("Pair RuneLite with the Mennica website before sharing a drop.");
            return;
        }
        pending.screenshotInProgress = true;
        try
        {
            imageCapture.takeScreenshot("Mennica Drops", "MennicaDrop-" + pending.achievementId,
                false, false, false);
        }
        catch (RuntimeException exception)
        {
            pending.screenshotInProgress = false;
            log.warn("Could not capture Clan drop screenshot", exception);
            notifyUser("Could not capture drop screenshot.");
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
        String base = config.serverUrl() == null ? "" : config.serverUrl().trim();
        while (base.endsWith("/"))
        {
            base = base.substring(0, base.length() - 1);
        }
        return base.startsWith("https://") && base.length() <= 200 ? base : "";
    }

    private void notifyUser(String message)
    {
        clientThread.invoke(() -> client.addChatMessage(ChatMessageType.CONSOLE, "", message, null));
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
            setPosition(OverlayPosition.TOP_RIGHT);
            setLayer(OverlayLayer.ABOVE_WIDGETS);
            setMovable(true);
            setPreferredSize(new Dimension(360, 70));
        }

        @Override
        public Dimension render(Graphics2D graphics)
        {
            PendingDrop pending = peekPendingDrop();
            if (pending == null || pending.screenshotInProgress)
            {
                shareButton = new Rectangle();
                return null;
            }
            Rectangle bounds = getBounds();
            int width = Math.max(300, bounds.width);
            int height = 68;
            Graphics2D g = (Graphics2D) graphics.create();
            g.setColor(new Color(18, 15, 12, 225));
            g.fillRoundRect(0, 0, width, height, 8, 8);
            g.setColor(new Color(190, 135, 65));
            g.drawRoundRect(0, 0, width - 1, height - 1, 8, 8);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
            g.setColor(new Color(255, 205, 125));
            g.drawString("MENNICA - DROP READY TO SHARE", 10, 18);
            shareButton = new Rectangle(10, 28, width - 20, 27);
            g.setColor(pending.screenshotInProgress ? new Color(65, 65, 65) : new Color(48, 86, 43));
            g.fillRoundRect(shareButton.x, shareButton.y, shareButton.width, shareButton.height, 6, 6);
            g.setColor(new Color(155, 220, 125));
            g.drawRoundRect(shareButton.x, shareButton.y, shareButton.width, shareButton.height, 6, 6);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
            g.setColor(Color.WHITE);
            String label = pending.screenshotInProgress
                ? "CAPTURING / UPLOADING..."
                : "UDOSTEPNIJ DROP: " + pending.itemName;
            FontMetrics metrics = g.getFontMetrics();
            while (label.length() > 4 && metrics.stringWidth(label) > shareButton.width - 14)
            {
                label = label.substring(0, label.length() - 4) + "...";
            }
            g.drawString(label, shareButton.x + 7, shareButton.y + 18);
            g.dispose();
            return new Dimension(width, height);
        }

        private boolean isShareButtonAtCanvasPoint(java.awt.Point point)
        {
            PendingDrop pending = peekPendingDrop();
            if (point == null || pending == null || pending.screenshotInProgress || shareButton.isEmpty())
            {
                return false;
            }

            // RuneLite mouse events use canvas coordinates, while the button
            // rectangle is stored in overlay-local coordinates.
            Rectangle overlayBounds = getBounds();
            java.awt.Point localPoint = new java.awt.Point(
                point.x - overlayBounds.x,
                point.y - overlayBounds.y);
            return shareButton.contains(localPoint);
        }
    }

    private static final class PendingDrop
    {
        private final long achievementId;
        private final String shareToken;
        private final String itemName;
        @SuppressWarnings("unused")
        private final long valueGp;
        private volatile boolean screenshotInProgress;

        private PendingDrop(long achievementId, String shareToken, String itemName, long valueGp)
        {
            this.achievementId = achievementId;
            this.shareToken = shareToken;
            this.itemName = itemName == null || itemName.isEmpty() ? "Drop" : itemName;
            this.valueGp = valueGp;
        }
    }
}
