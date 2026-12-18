package com.ishar.kuma;

import java.net.URI;
import java.util.*;

/** Deterministic policy shared by the Android repository and JVM tests. */
public final class LibraryReconcilePolicy {
    private LibraryReconcilePolicy() {}
    public static final int DEFAULT_BATCH = 4;

    public static final class DirectoryState {
        public final String key; public final long lastAttempt; public final boolean indexed;
        public DirectoryState(String key, long lastAttempt, boolean indexed) { this.key=key; this.lastAttempt=lastAttempt; this.indexed=indexed; }
    }
    /** Selects the oldest attempted directories, round-robin by persisted attempt time. */
    public static List<String> selectBatch(Collection<DirectoryState> dirs, long now, long interval, int limit) {
        List<DirectoryState> a = new ArrayList<>();
        for (DirectoryState d : dirs) if (d.lastAttempt==0 || d.lastAttempt <= now - interval) a.add(d);
        Collections.sort(a, (x,y)-> { int c=Long.compare(x.lastAttempt,y.lastAttempt); return c!=0?c:x.key.compareTo(y.key); });
        List<String> out=new ArrayList<>(); for(int i=0;i<a.size()&&i<Math.max(0,limit);i++) out.add(a.get(i).key); return out;
    }
    /** A newly discovered child is work; an already indexed child is not re-enqueued by its parent. */
    public static boolean shouldEnqueueChild(boolean childWasIndexed, boolean childWasSeenThisListing) { return childWasSeenThisListing && !childWasIndexed; }
    public static boolean mayPrune(boolean listingComplete, boolean cancelled, boolean providerLoading, boolean limitReached, boolean cursorNull) {
        return listingComplete && !cancelled && !providerLoading && !limitReached && !cursorNull;
    }
    /** Provider identity intentionally ignores tree URI so overlapping grants cannot duplicate a file. */
    public static String identity(String authority, String documentId) {
        return (authority == null ? "" : authority) + "\u0000" + (documentId == null ? "" : documentId);
    }
    public static String identityFromUri(String uri) {
        if (uri == null) return "";
        try { URI u=URI.create(uri); String p=u.getRawPath();int marker=p==null?-1:p.lastIndexOf("/document/");if(marker<0)return uri;String encoded=p.substring(marker+10).split("/",2)[0];String id=java.net.URLDecoder.decode(encoded.replace("+","%2B"),"UTF-8");return identity(u.getRawAuthority(),id); }
        catch (Exception e) { return uri; }
    }
    public static String fingerprint(Collection<LibraryRules.VideoEntry> videos, Collection<LibraryRules.SidecarEntry> sidecars, Collection<String> warnings) {
        // Streaming SHA-256 in the caller's (database) order: the old version sorted and
        // stringified every entry, building one giant string per publish. Callers publish in
        // a deterministic order, so an order-sensitive digest is equivalent for change checks.
        try {
            java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
            for (LibraryRules.VideoEntry v: videos) digest.update(("v|"+identityFromUri(v.uri)+"|"+v.name+"|"+v.parentKey+"|"+v.sizeBytes+"|"+v.lastModified+"|"+v.durationMs+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            for (LibraryRules.SidecarEntry s: sidecars) digest.update(("s|"+identityFromUri(s.uri)+"|"+s.name+"|"+s.parentKey+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (warnings!=null) for(String w:warnings) digest.update(("w|"+w+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder(64);
            for (byte b: digest.digest()) out.append(String.format("%02x", b));
            return out.toString();
        } catch (Exception e) {
            return videos.size()+":"+sidecars.size();
        }
    }
}
