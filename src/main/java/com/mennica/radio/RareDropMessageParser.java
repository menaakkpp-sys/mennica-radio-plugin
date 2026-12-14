package com.mennica.radio;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.api.ChatMessageType;

/**
 * Recognizes the local RuneLite game notification for a valuable drop.
 *
 * Clan chat messages are deliberately rejected: seeing another player's
 * broadcast must never grant permission to publish a screenshot.
 */
final class RareDropMessageParser
{
    private static final Pattern VALUABLE_DROP = Pattern.compile(
        "^Valuable drop: (.+?) \\(([0-9,]+) coins\\)$"
    );

    private RareDropMessageParser()
    {
    }

    static Optional<RareDrop> parseOwnDrop(ChatMessageType type, String rawMessage)
    {
        if (type != ChatMessageType.GAMEMESSAGE || rawMessage == null)
        {
            return Optional.empty();
        }

        String message = rawMessage.replaceAll("<[^>]*>", "").trim();
        Matcher matcher = VALUABLE_DROP.matcher(message);
        if (!matcher.matches())
        {
            return Optional.empty();
        }

        try
        {
            String itemDescription = matcher.group(1).trim();
            long value = Long.parseLong(matcher.group(2).replace(",", ""));
            if (itemDescription.isEmpty() || value < 0)
            {
                return Optional.empty();
            }
            return Optional.of(new RareDrop(itemDescription, value));
        }
        catch (NumberFormatException exception)
        {
            return Optional.empty();
        }
    }

    static final class RareDrop
    {
        private final String itemDescription;
        private final long value;

        RareDrop(String itemDescription, long value)
        {
            this.itemDescription = itemDescription;
            this.value = value;
        }

        String getItemDescription()
        {
            return itemDescription;
        }

        long getValue()
        {
            return value;
        }
    }
}
