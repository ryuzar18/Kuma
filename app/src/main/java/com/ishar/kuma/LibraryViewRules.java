package com.ishar.kuma;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Pure display rules used by the library screen and unit tests. */
public final class LibraryViewRules {
    public enum Sort { NEWEST, OLDEST, NAME }
    public enum Criterion { LAST_MODIFIED, NAME, SIZE, PATH, TYPE }
    private LibraryViewRules() { }

    /** Case-insensitive contains matching after trimming both operands. */
    public static boolean matchesName(String name, String query) {
        String n = name == null ? "" : name.trim();
        String q = query == null ? "" : query.trim();
        return n.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT));
    }

    public static List<LibraryRules.VideoEntry> filterAndSort(List<LibraryRules.VideoEntry> input,
            String query, boolean hideSmall, Sort sort) {
        Criterion criterion = sort == Sort.NAME ? Criterion.NAME : Criterion.LAST_MODIFIED;
        boolean descending = sort == null || sort == Sort.NEWEST;
        return filterAndSort(input, query, hideSmall, criterion, descending);
    }

    public static List<LibraryRules.VideoEntry> filterAndSort(List<LibraryRules.VideoEntry> input,
            String query, boolean hideUnknown, Criterion criterion, boolean descending) {
        List<LibraryRules.VideoEntry> out = new ArrayList<>();
        if (input != null) for (LibraryRules.VideoEntry v : input) {
            if (v == null || !matchesName(v.name, query)) continue;
            if (hideUnknown && v.sizeBytes <= 0) continue;
            out.add(v);
        }
        final Criterion mode = criterion == null ? Criterion.LAST_MODIFIED : criterion;
        Collections.sort(out, new Comparator<LibraryRules.VideoEntry>() {
            @Override public int compare(LibraryRules.VideoEntry a, LibraryRules.VideoEntry b) {
                int c;
                switch (mode) {
                    case NAME: c = compareText(a.name, b.name); break;
                    case SIZE: c = Long.compare(a.sizeBytes, b.sizeBytes); break;
                    case PATH: c = compareText(a.uri, b.uri); break;
                    case TYPE: c = compareText(extension(a.name), extension(b.name)); break;
                    case LAST_MODIFIED:
                    default: c = Long.compare(a.lastModified, b.lastModified); break;
                }
                if (descending) c = -c;
                if (c != 0) return c;
                c = compareText(a.name, b.name);
                return c != 0 ? c : compareText(a.uri, b.uri);
            }
        });
        return out;
    }

    /** Counts visible query matches without allocating or sorting. */
    public static int countMatchingVideos(List<LibraryRules.VideoEntry> input,
            String query, boolean hideUnknown) {
        int count = 0;
        if (input != null) for (LibraryRules.VideoEntry v : input) {
            if (v != null && matchesName(v.name, query) && (!hideUnknown || v.sizeBytes > 0)) count++;
        }
        return count;
    }

    /** Returns folders matching their name or containing a matching visible video. */
    public static List<LibraryRules.FolderEntry> filterFolders(List<LibraryRules.FolderEntry> input,
            String query, boolean hideSmall, Sort sort) {
        Criterion criterion = sort == Sort.NAME ? Criterion.NAME : Criterion.LAST_MODIFIED;
        boolean descending = sort == null || sort == Sort.NEWEST;
        return filterFolders(input, query, hideSmall, criterion, descending);
    }

    public static List<LibraryRules.FolderEntry> filterFolders(List<LibraryRules.FolderEntry> input,
            String query, boolean hideUnknown, Criterion criterion, boolean descending) {
        List<LibraryRules.FolderEntry> out = new ArrayList<>();
        if (input != null) for (LibraryRules.FolderEntry f : input) {
            if (f == null) continue;
            boolean folderMatches = matchesName(f.displayName, query);
            boolean videoMatches = countMatchingVideos(f.videos, query, hideUnknown) != 0;
            if (folderMatches || videoMatches) out.add(f);
        }
        final Criterion mode = criterion == null ? Criterion.LAST_MODIFIED : criterion;
        Collections.sort(out, new Comparator<LibraryRules.FolderEntry>() {
            @Override public int compare(LibraryRules.FolderEntry a, LibraryRules.FolderEntry b) {
                int c;
                switch (mode) {
                    case NAME: c = compareText(a.displayName, b.displayName); break;
                    case SIZE: c = Long.compare(a.totalBytes, b.totalBytes); break;
                    case PATH: c = compareText(a.key, b.key); break;
                    case TYPE: c = 0; break;
                    case LAST_MODIFIED:
                    default: c = Long.compare(a.newestDirectDate, b.newestDirectDate); break;
                }
                if (descending) c = -c;
                if (c != 0) return c;
                c = compareText(a.displayName, b.displayName);
                return c != 0 ? c : compareText(a.key, b.key);
            }
        });
        return out;
    }

    private static String extension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 && dot + 1 < name.length()
                ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    private static int compareText(String a, String b) {
        String left = a == null ? "" : a;
        String right = b == null ? "" : b;
        int c = left.compareToIgnoreCase(right);
        return c != 0 ? c : left.compareTo(right);
    }
}
