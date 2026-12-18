package com.ishar.kuma;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Pure, Android-free rules for deciding what the library displays. */
public final class LibraryRules {
    private LibraryRules() { }

    private static final Set<String> VIDEO_EXTENSIONS = new HashSet<>();
    private static final Set<String> SIDECAR_EXTENSIONS = new HashSet<>();
    private static final Set<String> LANGUAGE_CODES = new HashSet<>();
    private static final Set<String> REGION_CODES = new HashSet<>();
    private static final Set<String> NUMERIC_REGIONS = new HashSet<>(java.util.Arrays.asList(
            "001", "002", "003", "005", "009", "011", "013", "014", "015", "017", "018", "019",
            "021", "029", "030", "034", "035", "039", "053", "054", "057", "061", "142", "143",
            "145", "150", "151", "154", "155", "202", "419"));
    private static final Set<String> SIDECAR_FLAGS = new HashSet<>();
    static {
        Collections.addAll(VIDEO_EXTENSIONS, "mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "m2ts", "mts", "flv", "wmv", "ogv", "mpeg", "mpg");
        Collections.addAll(SIDECAR_EXTENSIONS, "srt", "ass", "ssa", "vtt");
        for (String language : Locale.getISOLanguages()) LANGUAGE_CODES.add(language.toLowerCase(Locale.ROOT));
        for (Locale locale : Locale.getAvailableLocales()) {
            String language = locale.getLanguage();
            if (language != null && language.length() == 3) LANGUAGE_CODES.add(language.toLowerCase(Locale.ROOT));
            try {
                String iso3 = locale.getISO3Language();
                if (iso3 != null && iso3.length() == 3) LANGUAGE_CODES.add(iso3.toLowerCase(Locale.ROOT));
            } catch (java.util.MissingResourceException ignored) { }
        }
        for (String region : Locale.getISOCountries()) REGION_CODES.add(region.toLowerCase(Locale.ROOT));
        Collections.addAll(SIDECAR_FLAGS, "forced", "sdh", "cc", "hi", "default", "signs", "songs");
    }

    public static boolean isVideoName(String name) { return hasExtension(name, VIDEO_EXTENSIONS); }
    public static boolean isSidecarName(String name) { return hasExtension(name, SIDECAR_EXTENSIONS); }

    private static boolean hasExtension(String name, Set<String> extensions) {
        if (name == null) return false;
        int dot = name.lastIndexOf('.');
        return dot > 0 && extensions.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    public static String stem(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return (dot > 0 ? name.substring(0, dot) : name).trim();
    }

    /** Groups only already-direct files by parent folder key. */
    public static List<FolderEntry> groupDirectFolders(List<VideoEntry> videos) {
        Map<String, FolderEntry> map = new HashMap<>();
        if (videos != null) for (VideoEntry v : videos) {
            if (v == null || !isVideoName(v.name)) continue;
            String key = v.parentKey == null ? "" : v.parentKey;
            FolderEntry f = map.get(key);
            if (f == null) { f = new FolderEntry(key, v.parentName); map.put(key, f); }
            f.videos.add(v); f.directCount++; f.totalBytes += Math.max(0L, v.sizeBytes);
            f.newestDirectDate = Math.max(f.newestDirectDate, v.lastModified);
        }
        for (FolderEntry folder : map.values()) {
            Collections.sort(folder.videos, (a,b) -> {
                int c=Long.compare(b.lastModified,a.lastModified);
                return c!=0?c:a.name.compareToIgnoreCase(b.name);
            });
        }
        List<FolderEntry> result = new ArrayList<>(map.values());
        sortFoldersNewestFirst(result);
        return result;
    }

    public static void sortFoldersNewestFirst(List<FolderEntry> folders) {
        if (folders == null) return;
        Collections.sort(folders, new Comparator<FolderEntry>() {
            @Override public int compare(FolderEntry a, FolderEntry b) {
                int c = Long.compare(b.newestDirectDate, a.newestDirectDate);
                return c != 0 ? c : a.displayName.compareToIgnoreCase(b.displayName);
            }
        });
    }

    /** Matching is same directory, same stem, or a common language suffix (movie.en.srt). */
    public static List<SidecarEntry> matchingSidecars(VideoEntry video, List<SidecarEntry> candidates) {
        List<SidecarEntry> out = new ArrayList<>();
        if (video == null || candidates == null) return out;
        String videoStem = stem(video.name).toLowerCase(Locale.ROOT);
        for (SidecarEntry s : candidates) {
            if (s == null || !isSidecarName(s.name)) continue;
            if (!safe(video.parentKey).equals(safe(s.parentKey))) continue;
            String sideStem = stem(s.name).toLowerCase(Locale.ROOT);
            if (sideStem.equals(videoStem) || isLanguageVariant(sideStem, videoStem)) out.add(s);
        }
        return out;
    }

    private static boolean isLanguageVariant(String side, String video) {
        if (!side.startsWith(video + ".")) return false;
        String[] parts = side.substring(video.length() + 1).split("\\.", -1);
        boolean hasLanguage = false;
        Set<String> flags = new HashSet<>();
        for (String part : parts) {
            if (part.isEmpty()) return false;
            if (SIDECAR_FLAGS.contains(part)) {
                if (!flags.add(part)) return false;
            } else if (!hasLanguage && isLanguageRegion(part)) {
                hasLanguage = true;
            } else {
                return false;
            }
        }
        return hasLanguage || !flags.isEmpty();
    }

    private static boolean isLanguageRegion(String value) {
        String[] parts = value.split("[-_]", -1);
        if (parts.length < 1 || parts.length > 2 || !LANGUAGE_CODES.contains(parts[0])) return false;
        if (parts.length == 1) return true;
        String region = parts[1];
        return REGION_CODES.contains(region) || NUMERIC_REGIONS.contains(region);
    }
    private static String safe(String s) { return s == null ? "" : s; }

    public static class VideoEntry {
        public final String uri, name, parentKey, parentName;
        public final long sizeBytes, lastModified, durationMs;
        public VideoEntry(String uri, String name, String parentKey, String parentName, long sizeBytes, long lastModified) {
            this(uri, name, parentKey, parentName, sizeBytes, lastModified, 0);
        }
        public VideoEntry(String uri, String name, String parentKey, String parentName, long sizeBytes, long lastModified, long durationMs) {
            this.uri = uri; this.name = name == null ? "" : name; this.parentKey = parentKey; this.parentName = parentName == null ? "" : parentName;
            this.sizeBytes = sizeBytes; this.lastModified = lastModified; this.durationMs = Math.max(0, durationMs);
        }
    }
    public static class SidecarEntry {
        public final String uri, name, parentKey;
        public SidecarEntry(String uri, String name, String parentKey) { this.uri = uri; this.name = name == null ? "" : name; this.parentKey = parentKey; }
    }
    public static class FolderEntry {
        public final String key, displayName; public final List<VideoEntry> videos = new ArrayList<>();
        public int directCount; public long totalBytes, newestDirectDate;
        FolderEntry(String key, String name) { this.key = key; this.displayName = name == null || name.isEmpty() ? "Videos" : name; }
    }
}
