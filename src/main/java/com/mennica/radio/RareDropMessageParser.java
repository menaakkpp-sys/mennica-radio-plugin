package com.mennica.radio;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.api.ChatMessageType;

/**
 * Parses rare-drop broadcasts delivered to the clan chat.
 *
 * Only CLAN_MESSAGE is accepted. Guest-clan and player-authored messages
 * are intentionally ignored.
 */
final class RareDropMessageParser
{
    private static final Pattern CLAN_DROP = Pattern.compile(
        "^(.+?) received a drop (.+?) ([0-9][0-9,]*) coins from (.+?)\\.?$"
    );

    private RareDropMessageParser()
    {
    }

    static Optional<RareDrop> parseClanDrop(ChatMessageType type, String rawMessage)
    {
        if (type != ChatMessageType.CLAN_MESSAGE || rawMessage == null)
        {
            return Optional.empty();
        }

        String message = rawMessage.replaceAll("<[^>]*>", "").trim();
        Matcher matcher = CLAN_DROP.matcher(message);
        if (!matcher.matches())
        {
            return Optional.empty();
        }

        try
        {
            String playerName = matcher.group(1).trim();
            String itemName = matcher.group(2).trim();
            long value = Long.parseLong(matcher.group(3).replace(",", ""));
            String sourceName = matcher.group(4).trim();

            if (playerName.isEmpty() || itemName.isEmpty() || sourceName.isEmpty() || value <= 0L)
            {
                return Optional.empty();
            }

            return Optional.of(new RareDrop(playerName, itemName, value, sourceName));
        }
        catch (NumberFormatException exception)
        {
            return Optional.empty();
        }
    }

    static final class RareDrop
    {
        private final String playerName;
        private final String itemName;
        private final long value;
        private final String sourceName;

        RareDrop(String playerName, String itemName, long value, String sourceName)
        {
            this.playerName = playerName;
            this.itemName = itemName;
            this.value = value;
            this.sourceName = sourceName;
        }

        String getPlayerName()
        {
            return playerName;
        }

        String getItemName()
        {
            return itemName;
        }

        long getValue()
        {
            return value;
        }

        String getSourceName()
        {
            return sourceName;
        }
    }
}
