package com.ishar.kuma;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class LibraryLoadStateTest {
    @Test public void recreatedActivityLoadsSavedRootsWithoutPicker() {
        LibraryLoadState state = new LibraryLoadState();
        assertTrue(state.needsScan(Collections.singletonList("saved-root")));
        long token = state.begin(Collections.singletonList("saved-root"));
        assertTrue(state.isScanning());
        assertFalse(state.needsScan(Collections.singletonList("saved-root")));
        assertTrue(state.accept(token, true));
        assertTrue(state.hasCompleteSnapshot());
        assertFalse(state.needsScan(Collections.singletonList("saved-root")));
    }
    @Test public void navigationDoesNotDiscardRunningOrFinishedResults() {
        LibraryLoadState state = new LibraryLoadState();
        long token = state.begin(Collections.singletonList("root"));
        // Settings, return to library and resume consult the same load state.
        assertFalse(state.needsScan(Collections.singletonList("root")));
        assertTrue(state.accept(token, false));
        assertTrue(state.isScanning());
        assertTrue(state.accept(token, true));
        assertFalse(state.isScanning());
        assertFalse(state.needsScan(Collections.singletonList("root")));
    }
    @Test public void changedRootsReplaceScanAndRejectOldCallbacks() {
        LibraryLoadState state = new LibraryLoadState();
        long old = state.begin(Collections.singletonList("old"));
        assertTrue(state.needsScan(Collections.singletonList("new")));
        long current = state.begin(Collections.singletonList("new"));
        assertFalse(state.accept(old, false));
        assertFalse(state.accept(old, true));
        assertTrue(state.isScanning());
        assertTrue(state.accept(current, true));
    }
    @Test public void completeEmptySnapshotDoesNotLoopScans() {
        LibraryLoadState state = new LibraryLoadState();
        assertTrue(state.needsScan(Collections.emptyList()));
        long token = state.begin(Collections.emptyList());
        assertTrue(state.accept(token, true));
        assertFalse(state.needsScan(Collections.emptyList()));
        assertTrue(state.needsScan(Collections.singletonList("added")));
    }
    @Test public void rootOrderDoesNotCauseDuplicateScans() {
        LibraryLoadState state = new LibraryLoadState();
        state.begin(Arrays.asList("b", "a"));
        assertFalse(state.needsScan(Arrays.asList("a", "b")));
    }
}
