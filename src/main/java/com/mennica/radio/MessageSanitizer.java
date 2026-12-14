/*
 * Adapted from the MessageSanitizer approach in Clan Chat Webhook.
 * Copyright (c) 2023, Joshua Blackman.
 * Licensed under the BSD 2-Clause License; see THIRD_PARTY_NOTICES.md.
 */
package com.mennica.radio;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.api.ChatMessageType;

final class MessageSanitizer
{
    private static final Pattern VALUE_TAG =
        Pattern.compile("<(?<name>[a-z_]+_\\d+)(=(?<value>[^>]*)|:(?<format>\\w+))?>");

    private MessageSanitizer() {}

    static String sanitize(String message, ChatMessageType messageType)
    {
        if (message == null) return "";
        String normalized = message.replace((char) 160, ' ')
            .replace("<lt>", "<")
            .replace("<gt>", ">");
        if (messageType == ChatMessageType.CLAN_MESSAGE)
        {
            normalized = resolveVariables(normalized);
        }
        return normalized.replaceAll("<img=\\d+>", "");
    }

    private static String resolveVariables(String message)
    {
        Map<String, String> values = new HashMap<>();
        Matcher tag = VALUE_TAG.matcher(message);
        StringBuffer result = new StringBuffer();
        while (tag.find())
        {
            String name = tag.group("name");
            String value = tag.group("value");
            String replacement;
            if (value != null)
            {
                values.put(name, value);
                replacement = "";
            }
            else if (values.containsKey(name))
            {
                replacement = formatValue(values.get(name), tag.group("format"));
            }
            else
            {
                replacement = tag.group();
            }
            tag.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        tag.appendTail(result);
        return result.toString();
    }

    private static String formatValue(String value, String format)
    {
        if ("spacer".equals(format) && value.matches("-?\\d+"))
        {
            return String.format(Locale.US, "%,d", new BigInteger(value));
        }
        return value;
    }
}
