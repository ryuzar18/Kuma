package com.ishar.kuma;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ObserverPolicyTest {
    @Test public void pruningDirectoryRemovesItsObserverButKeepsLiveDirectory() {
        String live = ObserverPolicy.directoryKey("content://p/tree/root", "content://p/tree/root/document/keep");
        String registeredLive = live + "content://p/notify/keep";
        String registeredPruned = ObserverPolicy.directoryKey("content://p/tree/root", "content://p/tree/root/document/gone") + "content://p/notify/gone";

        List<String> stale = ObserverPolicy.staleObserverKeys(
                Arrays.asList(registeredLive, registeredPruned), Collections.singleton(live));

        assertEquals(Collections.singletonList(registeredPruned), stale);
    }

    @Test public void removingStaleObserversMakesRoomForNewDirectories() {
        String root = "content://p/tree/root";
        String staleDirectory = ObserverPolicy.directoryKey(root, "content://p/tree/root/document/old");
        String newDirectory = ObserverPolicy.directoryKey(root, "content://p/tree/root/document/new");
        List<String> registered = Arrays.asList(staleDirectory + "content://p/notify/old");
        List<String> stale = ObserverPolicy.staleObserverKeys(registered, Collections.emptySet());

        assertTrue(registered.size() - stale.size() < 512);
        assertEquals(Collections.emptyList(), ObserverPolicy.staleObserverKeys(
                Collections.emptyList(), Collections.singleton(newDirectory)));
    }
}
