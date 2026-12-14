package com.mennica.radio;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class ClanSystemMessageClassifierTest
{
    @Test
    public void recognizesBothDropPhraseVariants()
    {
        assertEquals(ClanSystemMessageClassifier.SystemMessageType.DROP,
            ClanSystemMessageClassifier.classify("Player received a drop: item (100 coins) from boss."));
        assertEquals(ClanSystemMessageClassifier.SystemMessageType.DROP,
            ClanSystemMessageClassifier.classify("Player received a drop item 100 coins from boss."));
    }

    @Test
    public void recognizesClanMemberLeaveEvent()
    {
        assertEquals(ClanSystemMessageClassifier.SystemMessageType.ATTENDANCE,
            ClanSystemMessageClassifier.classify("KAROL has left."));
    }

    @Test
    public void classifiesKnownClanSystemMessages()
    {
        assertEquals(ClanSystemMessageClassifier.SystemMessageType.COLLECTION_LOG,
            ClanSystemMessageClassifier.classify("Player received a new collection log item: item"));
        assertEquals(ClanSystemMessageClassifier.SystemMessageType.UNKNOWN,
            ClanSystemMessageClassifier.classify("Some future system notification"));
    }
}
