package com.mennica.radio;

import java.util.Optional;
import net.runelite.api.ChatMessageType;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RareDropMessageParserTest
{
    @Test
    public void parsesCurrentColonAndParenthesizedClanDrop()
    {
        Optional<RareDropMessageParser.RareDrop> result = RareDropMessageParser.parseClanDrop(
            ChatMessageType.CLAN_MESSAGE,
            "DebowyJacek received a drop: Hallowfell (1,746,417 coins) from Mad Angel."
        );
        assertTrue(result.isPresent());
        assertEquals("DebowyJacek", result.get().getPlayerName());
        assertEquals("Hallowfell", result.get().getItemName());
        assertEquals(1746417L, result.get().getValue());
        assertEquals("Mad Angel", result.get().getSourceName());
    }

    @Test
    public void parsesLegacyClanDropFormat()
    {
        Optional<RareDropMessageParser.RareDrop> result = RareDropMessageParser.parseClanDrop(
            ChatMessageType.CLAN_MESSAGE,
            "DebowyJacek received a drop Hallowfell 1,746,417 coins from Mad Angel."
        );
        assertTrue(result.isPresent());
        assertEquals("Hallowfell", result.get().getItemName());
        assertEquals(1746417L, result.get().getValue());
    }

    @Test
    public void parsesMultiWordItemAndSourceWithRuneLiteTags()
    {
        Optional<RareDropMessageParser.RareDrop> result = RareDropMessageParser.parseClanDrop(
            ChatMessageType.CLAN_MESSAGE,
            "<col=ff0000>Alice received a drop: Twisted bow (1,000,000 coins) from The Great Olm.</col>"
        );
        assertTrue(result.isPresent());
        assertEquals("Alice", result.get().getPlayerName());
        assertEquals("Twisted bow", result.get().getItemName());
        assertEquals(1000000L, result.get().getValue());
        assertEquals("The Great Olm", result.get().getSourceName());
    }

    @Test
    public void resolvesClanMessageVariablesBeforeParsing()
    {
        String raw = "Alice received a drop: <str_item_0=Hallowfell><str_item_0> "
            + "(<int_value_0=1746417:spacer><int_value_0> coins) from Mad Angel.";
        String sanitized = MessageSanitizer.sanitize(raw, ChatMessageType.CLAN_MESSAGE);
        assertEquals("Alice received a drop: Hallowfell (1,746,417 coins) from Mad Angel.", sanitized);

        Optional<RareDropMessageParser.RareDrop> result =
            RareDropMessageParser.parseClanDrop(ChatMessageType.CLAN_MESSAGE, raw);
        assertTrue(result.isPresent());
        assertEquals("Hallowfell", result.get().getItemName());
        assertEquals(1746417L, result.get().getValue());
        assertEquals("Mad Angel", result.get().getSourceName());
    }

    @Test
    public void rejectsGuestClanMessage()
    {
        assertFalse(RareDropMessageParser.parseClanDrop(ChatMessageType.CLAN_GUEST_MESSAGE,
            "DebowyJacek received a drop: Hallowfell (1,746,417 coins) from Mad Angel.").isPresent());
    }

    @Test
    public void rejectsPlayerAuthoredClanChatMessage()
    {
        assertFalse(RareDropMessageParser.parseClanDrop(ChatMessageType.CLAN_CHAT,
            "DebowyJacek received a drop: Hallowfell (1,746,417 coins) from Mad Angel.").isPresent());
    }

    @Test
    public void rejectsGameMessage()
    {
        assertFalse(RareDropMessageParser.parseClanDrop(ChatMessageType.GAMEMESSAGE,
            "DebowyJacek received a drop: Hallowfell (1,746,417 coins) from Mad Angel.").isPresent());
    }

    @Test
    public void rejectsMalformedDropValue()
    {
        assertFalse(RareDropMessageParser.parseClanDrop(ChatMessageType.CLAN_MESSAGE,
            "DebowyJacek received a drop: Hallowfell (many coins) from Mad Angel.").isPresent());
    }
}
