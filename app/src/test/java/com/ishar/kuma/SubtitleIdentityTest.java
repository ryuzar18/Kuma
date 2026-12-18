package com.ishar.kuma;
import org.junit.Test;
import static org.junit.Assert.*;
public class SubtitleIdentityTest {
    @Test public void sameVideoKeepsStableKey() { assertEquals(SubtitleIdentity.key("content://local/tree/a/video.mkv"), SubtitleIdentity.key("content://local/tree/a/video.mkv")); }
    @Test public void identicalNamesInDifferentFoldersDoNotShareChoice() { assertNotEquals(SubtitleIdentity.key("content://local/a/video.mkv"), SubtitleIdentity.key("content://local/b/video.mkv")); }
    @Test public void unicodeIdentityIsStableAndSafe() { String key=SubtitleIdentity.key("content://local/日本/🎬.mkv"); assertTrue(key.matches("[0-9a-f]{64}")); }
    @Test public void keysDoNotContainPrivatePaths() { assertFalse(SubtitleIdentity.key("content://local/private-name.mkv").contains("private-name")); }
    @Test(expected=IllegalArgumentException.class) public void emptyIdentityRejected() { SubtitleIdentity.key(""); }
    @Test public void manualTrackIdMatchesExactOrMergedPrefix() { assertTrue(SubtitleIdentity.matchesTrack("kuma-sub-123.srt","kuma-sub-123.srt"));assertTrue(SubtitleIdentity.matchesTrack("kuma-sub-123.srt","1:kuma-sub-123.srt")); }
    @Test public void labelsAndDifferentFilesDoNotMatchManualId() { assertFalse(SubtitleIdentity.matchesTrack("kuma-sub-123.srt","English"));assertFalse(SubtitleIdentity.matchesTrack("kuma-sub-123.srt","kuma-sub-456.srt"));assertFalse(SubtitleIdentity.matchesTrack("kuma-sub-123.srt",null)); }
}
