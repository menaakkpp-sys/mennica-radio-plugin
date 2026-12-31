package com.mennica.radio;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;

/** Pure reporter election; callers pin the roster at event arrival. */
final class AchievementReporterElection
{
    static final int MAX_MEMBERS = 500;
    static final long OWNER_GRACE_MS = 1500;
    static final long WITNESS_STEP_MS = 750;
    static final long MAX_DELAY_MS = 30000;

    private AchievementReporterElection() {}

    static boolean validId(String id)
    {
        return id != null && id.matches("[0-9a-f]{32}");
    }

    static boolean validKey(String key)
    {
        return key != null && key.matches("[0-9a-f]{64}");
    }

    /** Zero for owners or unavailable registry; never suppress a report here. */
    static long delayMillis(String eventKey, boolean owner, String self, Collection<String> members)
    {
        if (owner || !validKey(eventKey) || !validId(self) || members == null
            || members.isEmpty() || members.size() > MAX_MEMBERS) return 0;
        List<String> snapshot = new ArrayList<>(members);
        if (!snapshot.contains(self) || new HashSet<>(snapshot).size() != snapshot.size()) return 0;
        for (String id : snapshot) if (!validId(id)) return 0;
        byte[] ownScore = score(eventKey, self);
        int rank = 0;
        for (String id : snapshot)
        {
            int order = compareUnsigned(score(eventKey, id), ownScore);
            if (order > 0 || (order == 0 && id.compareTo(self) < 0)) rank++;
        }
        // Keep all ranks distinct while bounding the maximum fallback delay.
        long step = Math.min(WITNESS_STEP_MS, (MAX_DELAY_MS - OWNER_GRACE_MS) / Math.max(1, snapshot.size() - 1));
        return OWNER_GRACE_MS + rank * step;
    }

    private static byte[] score(String key, String id)
    {
        try
        {
            return MessageDigest.getInstance("SHA-256").digest((key + ":" + id).getBytes(StandardCharsets.UTF_8));
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException(e);
        }
    }

    private static int compareUnsigned(byte[] a, byte[] b)
    {
        for (int i = 0; i < a.length; i++)
        {
            int c = Integer.compare(a[i] & 255, b[i] & 255);
            if (c != 0) return c;
        }
        return 0;
    }
}
