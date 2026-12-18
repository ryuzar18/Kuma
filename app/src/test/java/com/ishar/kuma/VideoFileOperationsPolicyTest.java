package com.ishar.kuma;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Pure policy tests only; no device/provider deletion or mutation is exercised. */
public class VideoFileOperationsPolicyTest {
    @Test public void acceptsNormalFileName() {
        assertNull(VideoFileOperations.Policy.validateRename("episode 01.mkv"));
    }

    @Test public void rejectsEmptyWhitespaceAndPathNames() {
        assertEquals("Name cannot be empty", VideoFileOperations.Policy.validateRename("  "));
        assertEquals("Name cannot start or end with whitespace", VideoFileOperations.Policy.validateRename(" clip.mp4"));
        assertEquals("Name cannot contain path separators", VideoFileOperations.Policy.validateRename("folder/clip.mp4"));
        assertEquals("Name cannot contain path separators", VideoFileOperations.Policy.validateRename(".."));
    }

    @Test public void rejectsNullAndBackslashNames() {
        assertEquals("Name cannot be empty", VideoFileOperations.Policy.validateRename(null));
        assertEquals("Name cannot contain path separators", VideoFileOperations.Policy.validateRename("folder\\clip.mp4"));
    }

    @Test public void returnedDocumentRequiresNameTypeScopeAndParentProof() {
        assertTrue(VideoFileOperations.Policy.confirmReturnedDocument("clip.mkv", "clip.mkv", false, true, true));
        assertFalse(VideoFileOperations.Policy.confirmReturnedDocument("clip.mkv", "other.mkv", false, true, true));
        assertFalse(VideoFileOperations.Policy.confirmReturnedDocument("clip.mkv", "clip.mkv", true, true, true));
        assertFalse(VideoFileOperations.Policy.confirmReturnedDocument("clip.mkv", "clip.mkv", false, false, true));
        assertFalse(VideoFileOperations.Policy.confirmReturnedDocument("clip.mkv", "clip.mkv", false, true, false));
        assertFalse(VideoFileOperations.Policy.confirmReturnedDocument("clip.mkv", "clip.txt", false, true, true));
    }

    @Test public void moveRequiresFreshProofThatSourceLeftItsOldParent() {
        assertTrue(VideoFileOperations.Policy.confirmMoveOutcome("clip.mkv", "clip.mkv", false, true, true, false));
        assertFalse(VideoFileOperations.Policy.confirmMoveOutcome("clip.mkv", "clip.mkv", false, true, true, true));
    }
}
