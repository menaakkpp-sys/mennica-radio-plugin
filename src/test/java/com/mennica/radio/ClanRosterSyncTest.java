package com.mennica.radio;

import static org.junit.Assert.*;
import com.google.gson.JsonParser;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import net.runelite.api.clan.ClanMember;
import net.runelite.api.clan.ClanRank;
import net.runelite.api.clan.ClanSettings;
import net.runelite.api.clan.ClanTitle;
import org.junit.Test;

public class ClanRosterSyncTest
{
    private static ClanMember member(String name, ClanRank rank)
    {
        return (ClanMember) Proxy.newProxyInstance(ClanMember.class.getClassLoader(), new Class<?>[]{ClanMember.class},
            (obj, method, args) -> "getName".equals(method.getName()) ? name : "getRank".equals(method.getName()) ? rank : null);
    }

    private static ClanSettings settings(String name, ClanMember... members)
    {
        List<ClanMember> rows = Arrays.asList(members);
        return (ClanSettings) Proxy.newProxyInstance(ClanSettings.class.getClassLoader(), new Class<?>[]{ClanSettings.class},
            (obj, method, args) -> {
                switch (method.getName())
                {
                    case "getName": return name;
                    case "getMembers": return rows;
                    case "titleForRank": return new ClanTitle(1, "Captain");
                    default: return null;
                }
            });
    }

    @Test public void capturesOnlyNameAndRankAndCanonicalOrder()
    {
        ClanMember owner = member("Leader", ClanRank.OWNER);
        ClanMember me = member("A B", new ClanRank(10));
        String first = ClanRosterSync.snapshot(settings("Polska", owner, me), "leader");
        assertNotNull(first);
        assertEquals(first, ClanRosterSync.snapshot(settings("Polska", me, owner), "Leader"));
        assertEquals(2, new JsonParser().parse(first).getAsJsonObject().getAsJsonArray("members").size());
        assertFalse(first.contains("world"));
        assertFalse(first.contains("online"));
        assertTrue(first.contains("\"rank\":\"Captain\""));
    }

    @Test public void rejectsWrongClanDuplicateOrMissingMemberOrOwner()
    {
        ClanMember owner = member("Leader", ClanRank.OWNER);
        ClanMember me = member("A B", new ClanRank(10));
        assertNull(ClanRosterSync.snapshot(settings("Guest", owner, me), "Leader"));
        assertNull(ClanRosterSync.snapshot(settings("Polska", owner, me), "Unknown"));
        assertNull(ClanRosterSync.snapshot(settings("Polska", me), "A B"));
        assertNull(ClanRosterSync.snapshot(settings("Polska", owner, me, member("a_b", new ClanRank(10))), "A B"));
    }
    @Test public void onlyOwnerAndDeputyCanExportRoster()
    {
        ClanMember owner = member("Leader", ClanRank.OWNER);
        ClanMember deputy = member("A B", ClanRank.DEPUTY_OWNER);
        ClanMember admin = member("Admin", ClanRank.ADMINISTRATOR);
        ClanMember ordinary = member("Member", new ClanRank(10));
        ClanSettings clan = settings("Polska", owner, deputy, admin, ordinary);
        assertTrue(ClanRosterSync.canSyncRoster(clan, "Leader"));
        assertTrue(ClanRosterSync.canSyncRoster(clan, "a_b"));
        assertFalse(ClanRosterSync.canSyncRoster(clan, "Admin"));
        assertFalse(ClanRosterSync.canSyncRoster(clan, "Member"));
        assertFalse(ClanRosterSync.canSyncRoster(clan, "Unknown"));
        assertFalse(ClanRosterSync.canSyncRoster(settings("Guest", owner), "Leader"));
        assertNotNull(ClanRosterSync.snapshot(clan, "A B"));
        assertNull(ClanRosterSync.snapshot(clan, "Member"));
        assertNull(ClanRosterSync.snapshot(clan, "Admin"));
    }
}
