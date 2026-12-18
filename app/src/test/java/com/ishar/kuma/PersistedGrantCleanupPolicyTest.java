package com.ishar.kuma;

import org.junit.Test;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PersistedGrantCleanupPolicyTest {
    private static final int READ = 1;
    private static final int WRITE = 2;

    @Test public void releasesEveryPersistedAliasForSelectedRootUsingItsOwnUri() {
        Map<String, Integer> persisted = new LinkedHashMap<>();
        persisted.put("content://p/tree/root", READ);
        persisted.put("content://p/document/root", WRITE);
        persisted.put("content://p/tree/root/document/root%2Fchild", READ | WRITE);

        Map<String, Integer> releases = PersistedGrantCleanupPolicy.releasePlan(
                "content://p/tree/root", persisted, READ, WRITE);

        assertEquals(2, releases.size());
        assertEquals(Integer.valueOf(READ), releases.get("content://p/tree/root"));
        assertEquals(Integer.valueOf(WRITE), releases.get("content://p/document/root"));
        assertFalse(releases.containsKey("content://p/tree/root/document/root%2Fchild"));
    }

    @Test public void ignoresUnrelatedProvidersAndInvalidFlags() {
        Map<String, Integer> persisted = new LinkedHashMap<>();
        persisted.put("content://other/tree/root", READ | WRITE);
        persisted.put("content://p/tree/root/document/child", READ | WRITE);
        persisted.put("content://p/tree/root", 0);

        assertTrue(PersistedGrantCleanupPolicy.releasePlan(
                "content://p/tree/root", persisted, READ, WRITE).isEmpty());
    }
}
