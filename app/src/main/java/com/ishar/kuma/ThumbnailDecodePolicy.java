package com.ishar.kuma;

import java.util.concurrent.Semaphore;

/** Memory policy for API 26 thumbnail decoding, where scaled frame extraction is unavailable. */
final class ThumbnailDecodePolicy {
    static final long MAX_LEGACY_PIXELS = 1920L * 1080L;

    private ThumbnailDecodePolicy() {}

    static boolean acceptsLegacyFrame(int width, int height) {
        return width > 0 && height > 0 && (long) width * height <= MAX_LEGACY_PIXELS;
    }

    static final class Gate {
        private final Semaphore permits;

        Gate(int maximumConcurrentDecodes) {
            if (maximumConcurrentDecodes < 1) throw new IllegalArgumentException("At least one decode permit is required");
            permits = new Semaphore(maximumConcurrentDecodes, true);
        }

        void acquire() throws InterruptedException { permits.acquire(); }
        void release() { permits.release(); }
    }
}
