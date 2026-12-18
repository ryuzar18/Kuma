package com.ishar.kuma;

/** Worker-local throttle. The first video must never be hidden by an earlier empty update. */
public final class ScanProgressPolicy {
    private final long intervalMs;
    private boolean published, publishedVideo;
    private long lastTime;
    private int lastVideos, lastSidecars, lastWarnings;
    public ScanProgressPolicy(long intervalMs) { this.intervalMs = intervalMs; }
    public boolean shouldPublish(long now, int videos, int sidecars, int warnings) {
        boolean firstVideo = videos > 0 && !publishedVideo;
        boolean changed = videos != lastVideos || sidecars != lastSidecars || warnings != lastWarnings;
        if (published && !firstVideo && (!changed || now - lastTime < intervalMs)) return false;
        published = true;
        publishedVideo |= videos > 0;
        lastTime = now;
        lastVideos = videos; lastSidecars = sidecars; lastWarnings = warnings;
        return true;
    }
}
