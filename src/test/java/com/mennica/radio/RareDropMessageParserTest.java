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
    public void parsesOwnValuableDropGameMessage()
    {
        Optional<RareDropMessageParser.RareDrop> result =
            RareDropMessageParser.parseOwnDrop(
                ChatMessageType.GAMEMESSAGE,
                "<col=ef1020>Valuable drop: Rune scimitar (25,600 coins)</col>"
            );

        assertTrue(result.isPresent());
        assertEquals("Rune scimitar", result.get().getItemDescription());
        assertEquals(25600L, result.get().getValue());
    }

    @Test
    public void rejectsClanMessageAboutAnotherPlayersDrop()
    {
        Optional<RareDropMessageParser.RareDrop> result =
            RareDropMessageParser.parseOwnDrop(
                ChatMessageType.CLAN_MESSAGE,
                "Alice received a drop: Rune scimitar (25,600 coins)."
            );

        assertFalse(result.isPresent());
    }

    @Test
    public void rejectsClanChatPlayerMessage()
    {
        Optional<RareDropMessageParser.RareDrop> result =
            RareDropMessageParser.parseOwnDrop(
                ChatMessageType.CLAN_CHAT,
                "Alice: Valuable drop: Rune scimitar (25,600 coins)"
            );

        assertFalse(result.isPresent());
    }

    @Test
    public void rejectsUnrelatedGameMessage()
    {
        Optional<RareDropMessageParser.RareDrop> result =
            RareDropMessageParser.parseOwnDrop(
                ChatMessageType.GAMEMESSAGE,
                "You have been awarded 25,600 coins."
            );

        assertFalse(result.isPresent());
    }

    @Test
    public void rejectsMalformedDropValue()
    {
        Optional<RareDropMessageParser.RareDrop> result =
            RareDropMessageParser.parseOwnDrop(
                ChatMessageType.GAMEMESSAGE,
                "Valuable drop: Rune scimitar (many coins)"
            );

        assertFalse(result.isPresent());
    }
}
