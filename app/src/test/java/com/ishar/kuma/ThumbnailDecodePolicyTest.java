package com.ishar.kuma;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ThumbnailDecodePolicyTest {
    @Test public void legacyFrameDimensionsMustBePositiveAndWithinBound() {
        assertTrue(ThumbnailDecodePolicy.acceptsLegacyFrame(1920, 1080));
        assertFalse(ThumbnailDecodePolicy.acceptsLegacyFrame(1921, 1080));
        assertFalse(ThumbnailDecodePolicy.acceptsLegacyFrame(0, 1080));
        assertFalse(ThumbnailDecodePolicy.acceptsLegacyFrame(1920, -1));
    }

    @Test public void legacyDecodeGateSerializesConcurrentFrameAllocations() throws Exception {
        ThumbnailDecodePolicy.Gate gate = new ThumbnailDecodePolicy.Gate(1);
        CountDownLatch secondEntered = new CountDownLatch(1);
        gate.acquire();
        Thread second = new Thread(() -> {
            try {
                gate.acquire();
                secondEntered.countDown();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                if (secondEntered.getCount() == 0) gate.release();
            }
        });
        second.start();
        assertFalse(secondEntered.await(75, TimeUnit.MILLISECONDS));
        gate.release();
        assertTrue(secondEntered.await(2, TimeUnit.SECONDS));
        second.join(2000);
        assertFalse(second.isAlive());
    }
}
