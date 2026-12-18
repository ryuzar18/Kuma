package com.ishar.kuma;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class VideoQueueTest {
    private VideoQueue.Entry e(String uri, String sideUri, String sideName) {
        return new VideoQueue.Entry(uri, Collections.singletonList(sideUri), Collections.singletonList(sideName));
    }

    @Test public void preservesOrderAndPairedSidecars() {
        VideoQueue q = new VideoQueue(Arrays.asList(e("a", "a.srt", "A"), e("b", "b.srt", "B")));
        assertEquals(Arrays.asList("a", "b"), Arrays.asList(q.entries().get(0).uri, q.entries().get(1).uri));
        assertEquals("b.srt", q.entry("b").sidecarUris.get(0));
        assertEquals("B", q.entry("b").sidecarNames.get(0));
    }

    @Test public void endpointsDoNotWrap() {
        VideoQueue q = new VideoQueue(Arrays.asList(e("a", "a.srt", "A"), e("b", "b.srt", "B")));
        assertNull(q.adjacent("a", -1));
        assertEquals("b", q.adjacent("a", 1).uri);
        assertEquals("a", q.adjacent("b", -1).uri);
        assertNull(q.adjacent("b", 1));
        assertNull(q.adjacent("a", 0));
        assertNull(q.adjacent("missing", 1));
    }

    @Test public void deduplicatesFirstOccurrenceAndCopiesLists() {
        VideoQueue.Entry first = new VideoQueue.Entry("a", Arrays.asList("one", "two"), Arrays.asList("1", "2"));
        VideoQueue q = new VideoQueue(Arrays.asList(first, e("a", "later", "later"), e("b", "b.srt", "B")));
        assertEquals(2, q.entries().size());
        assertEquals(Arrays.asList("one", "two"), q.entry("a").sidecarUris);
        try { q.entries().add(e("c", "c.srt", "C")); fail(); } catch (UnsupportedOperationException expected) { }
        try { q.entry("a").sidecarNames.set(0, "changed"); fail(); } catch (UnsupportedOperationException expected) { }
    }
}
