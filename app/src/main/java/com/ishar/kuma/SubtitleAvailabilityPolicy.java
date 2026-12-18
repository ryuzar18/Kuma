package com.ishar.kuma;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeSet;

/** Pure JVM policy for indexed subtitle availability; it never probes or mutates files. */
public final class SubtitleAvailabilityPolicy {
    private SubtitleAvailabilityPolicy() { }

    /**
     * Builds a per-parent index of normalized sidecar stems in one pass.
     * The returned map and sets are immutable snapshots.
     */
    public static Map<String, NavigableSet<String>> index(List<LibraryRules.SidecarEntry> sidecars) {
        Map<String, NavigableSet<String>> mutable = new HashMap<>();
        if (sidecars != null) {
            for (LibraryRules.SidecarEntry sidecar : sidecars) {
                if (sidecar == null || !LibraryRules.isSidecarName(sidecar.name)) continue;
                String parent = safe(sidecar.parentKey);
                NavigableSet<String> stems = mutable.get(parent);
                if (stems == null) {
                    stems = new TreeSet<>();
                    mutable.put(parent, stems);
                }
                stems.add(normalize(LibraryRules.stem(sidecar.name)));
            }
        }
        Map<String, NavigableSet<String>> snapshot = new HashMap<>();
        for (Map.Entry<String, NavigableSet<String>> entry : mutable.entrySet()) {
            snapshot.put(entry.getKey(), Collections.unmodifiableNavigableSet(new TreeSet<>(entry.getValue())));
        }
        return Collections.unmodifiableMap(snapshot);
    }

    /** Returns true for a matching same-parent sidecar or an actual remembered private file. */
    public static boolean available(LibraryRules.VideoEntry video,
                                    Map<String, NavigableSet<String>> sidecarsByParent,
                                    boolean rememberedFileExists) {
        if (rememberedFileExists) return true;
        if (video == null || sidecarsByParent == null || !LibraryRules.isVideoName(video.name)) return false;
        NavigableSet<String> stems = sidecarsByParent.get(safe(video.parentKey));
        if (stems == null) return false;
        String videoStem = normalize(LibraryRules.stem(video.name));
        if (stems.contains(videoStem)) return true;
        String languagePrefix = videoStem + ".";
        String candidate = stems.ceiling(languagePrefix);
        return candidate != null && candidate.startsWith(languagePrefix);
    }

    private static String normalize(String value) { return value.toLowerCase(Locale.ROOT); }
    private static String safe(String value) { return value == null ? "" : value; }
}
