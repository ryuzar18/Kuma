package com.ishar.kuma;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Pure policy for keeping SAF observers aligned with indexed directory ownership. */
final class ObserverPolicy {
    private ObserverPolicy() {}

    static String directoryKey(String root, String directory) {
        return root + "\n" + directory + "\n";
    }

    static List<String> staleObserverKeys(Collection<String> observerKeys,
                                          Collection<String> activeDirectoryKeys) {
        Set<String> active = new HashSet<>();
        if (activeDirectoryKeys != null) active.addAll(activeDirectoryKeys);
        List<String> stale = new ArrayList<>();
        if (observerKeys == null) return stale;
        for (String key : observerKeys) {
            int rootEnd = key == null ? -1 : key.indexOf('\n');
            int directoryEnd = rootEnd < 0 ? -1 : key.indexOf('\n', rootEnd + 1);
            if (directoryEnd < 0 || !active.contains(key.substring(0, directoryEnd + 1))) {
                stale.add(key);
            }
        }
        return stale;
    }
}
