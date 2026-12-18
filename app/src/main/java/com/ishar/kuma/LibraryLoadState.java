package com.ishar.kuma;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Main-thread library state. Navigation never invalidates a scan or its snapshot. */
public final class LibraryLoadState {
    private List<String> roots = Collections.emptyList();
    private boolean scanning, complete;
    private long generation;

    public boolean rootsMatch(List<String> chosen) { return roots.equals(normalized(chosen)); }
    public boolean needsScan(List<String> chosen) {
        return !rootsMatch(chosen) || (!scanning && !complete);
    }
    public long begin(List<String> chosen) {
        roots = normalized(chosen);
        scanning = true;
        complete = false;
        return ++generation;
    }
    public boolean accept(long token, boolean finished) {
        if (token != generation) return false;
        if (finished) { scanning = false; complete = true; }
        return true;
    }
    public boolean isScanning() { return scanning; }
    public boolean hasCompleteSnapshot() { return complete; }
    private static List<String> normalized(List<String> values) {
        List<String> copy = new ArrayList<>();
        if (values != null) copy.addAll(values);
        Collections.sort(copy);
        return copy;
    }
}
