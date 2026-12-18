package com.ishar.kuma;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Immutable current-list playback navigation data. */
public final class VideoQueue {
    public static final class Entry {
        public final String uri;
        public final List<String> sidecarUris;
        public final List<String> sidecarNames;

        public Entry(String uri, List<String> sidecarUris, List<String> sidecarNames) {
            this.uri = uri;
            ArrayList<String> uris = new ArrayList<>(), names = new ArrayList<>();
            int count = Math.min(sidecarUris == null ? 0 : sidecarUris.size(),
                    sidecarNames == null ? 0 : sidecarNames.size());
            for (int i = 0; i < count; i++) {
                String sideUri = sidecarUris.get(i), sideName = sidecarNames.get(i);
                if (sideUri != null && sideName != null) { uris.add(sideUri); names.add(sideName); }
            }
            this.sidecarUris = Collections.unmodifiableList(uris);
            this.sidecarNames = Collections.unmodifiableList(names);
        }
    }

    private final List<Entry> entries;

    public VideoQueue(List<Entry> source) {
        ArrayList<Entry> copy = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (source != null) for (Entry entry : source) {
            if (entry == null || entry.uri == null || !seen.add(entry.uri)) continue;
            copy.add(new Entry(entry.uri, entry.sidecarUris, entry.sidecarNames));
        }
        entries = Collections.unmodifiableList(copy);
    }

    public Entry entry(String uri) {
        if (uri == null) return null;
        for (Entry entry : entries) if (uri.equals(entry.uri)) return entry;
        return null;
    }

    public Entry adjacent(String uri, int delta) {
        if (delta != -1 && delta != 1 || uri == null) return null;
        for (int i = 0; i < entries.size(); i++) if (uri.equals(entries.get(i).uri)) {
            int next = i + delta;
            return next >= 0 && next < entries.size() ? entries.get(next) : null;
        }
        return null;
    }

    public List<Entry> entries() { return entries; }
}
