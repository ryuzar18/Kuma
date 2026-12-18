package com.ishar.kuma;

import java.util.LinkedHashMap;
import java.util.Map;

/** Plans release calls for persisted grants that identify exactly the selected SAF root. */
final class PersistedGrantCleanupPolicy {
    private PersistedGrantCleanupPolicy() {}

    static Map<String, Integer> releasePlan(String selectedRoot,
                                            Map<String, Integer> persistedFlags,
                                            int readFlag,
                                            int writeFlag) {
        Map<String, Integer> releases = new LinkedHashMap<>();
        if (selectedRoot == null || persistedFlags == null) return releases;
        int validFlags = readFlag | writeFlag;
        for (Map.Entry<String, Integer> entry : persistedFlags.entrySet()) {
            String persistedUri = entry.getKey();
            Integer flags = entry.getValue();
            if (persistedUri == null || flags == null || !SafDocumentIdentity.equivalent(selectedRoot, persistedUri)) continue;
            int matchingFlags = flags & validFlags;
            if (matchingFlags != 0) releases.put(persistedUri, matchingFlags);
        }
        return releases;
    }
}
