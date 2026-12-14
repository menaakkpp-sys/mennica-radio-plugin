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
    public void parsesClanRareDropBroadcast()
    {
        Optional<RareDropMessageParser.RareDrop> result =
            RareDropMessageParser.parseClanDrop(
                ChatMessageType.CLAN_MESSAGE,
                "DebowyJacek received a drop Hallowfell 1,746,417 coins from Mad Angel."
            );

        assertTrue(result.isPresent());
        assertEquals("DebowyJacek", result.get().getPlayerName());
        assertEquals("Hallowfell", result.get().getItemName());
        assertEquals(1746417L, result.get().getValue());
        assertEquals("Mad Angel", result.get().getSourceName());
    }

    @Test
    public void parsesMultiWordItemAndSource()
    {
        Optional<RareDropMessageParser.RareDrop> result =
            RareDropMessageParser.parseClanDrop(
                ChatMessageType.CLAN_MESSAGE,
                "<col=ff0000>Alice received a drop Twisted bow 1,000,000 coins from The Great Olm.</col>"
            );

        assertTrue(result.isPresent());
        assertEquals("Alice", result.get().getPlayerName());
        assertEquals("Twisted bow", result.get().getItemName());
        assertEquals(1000000L, result.get().getValue());
        assertEquals("The Great Olm", result.get().getSourceName());
    }

    @Test
    public void rejectsGuestClanMessage()
    {
        assertFalse(RareDropMessageParser.parseClanDrop(
            ChatMessageType.CLAN_GUEST_MESSAGE,
            "DebowyJacek received a drop Hallowfell 1,746,417 coins from Mad Angel."
        ).isPresent());
    }

    @Test
    public void rejectsPlayerAuthoredClanChatMessage()
    {
        assertFalse(RareDropMessageParser.parseClanDrop(
            ChatMessageType.CLAN_CHAT,
            "DebowyJacek received a drop Hallowfell 1,746,417 coins from Mad Angel."
        ).isPresent());
    }

    @Test
    public void rejectsGameMessage()
    {
        assertFalse(RareDropMessageParser.parseClanDrop(
            ChatMessageType.GAMEMESSAGE,
            "DebowyJacek received a drop Hallowfell 1,746,417 coins from Mad Angel."
        ).isPresent());
    }

    @Test
    public void rejectsUnrelatedClanSystemMessage()
    {
        assertFalse(RareDropMessageParser.parseClanDrop(
            ChatMessageType.CLAN_MESSAGE,
            "A new clan member has joined."
        ).isPresent());
    }

    @Test
    public void rejectsMalformedDropValue()
    {
        assertFalse(RareDropMessageParser.parseClanDrop(
            ChatMessageType.CLAN_MESSAGE,
            "DebowyJacek received a drop Hallowfell many coins from Mad Angel."
        ).isPresent());
    }
}
