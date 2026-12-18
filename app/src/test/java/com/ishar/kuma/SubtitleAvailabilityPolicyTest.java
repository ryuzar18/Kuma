package com.ishar.kuma;

import org.junit.Test;

import java.util.Arrays;
import java.util.Map;
import java.util.NavigableSet;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SubtitleAvailabilityPolicyTest {
    @Test public void exactStemMatchIsCaseInsensitive() {
        Map<String, NavigableSet<String>> index = SubtitleAvailabilityPolicy.index(Arrays.asList(
            new LibraryRules.SidecarEntry("s", "Movie.SRT", "dir")));

        assertTrue(SubtitleAvailabilityPolicy.available(video("movie.MKV", "dir"), index, false));
    }

    @Test public void languageVariantMatchIsCaseInsensitive() {
        Map<String, NavigableSet<String>> index = SubtitleAvailabilityPolicy.index(Arrays.asList(
            new LibraryRules.SidecarEntry("s", "movie.EN.ass", "dir")));

        assertTrue(SubtitleAvailabilityPolicy.available(video("MOVIE.mkv", "dir"), index, false));
    }

    @Test public void wrongParentAndUnrelatedStemDoNotMatch() {
        Map<String, NavigableSet<String>> index = SubtitleAvailabilityPolicy.index(Arrays.asList(
            new LibraryRules.SidecarEntry("wrong-parent", "movie.srt", "other"),
            new LibraryRules.SidecarEntry("unrelated", "mov.srt", "dir")));

        assertFalse(SubtitleAvailabilityPolicy.available(video("movie.mkv", "dir"), index, false));
    }

    @Test public void rememberedPrivateFileMakesVideoAvailable() {
        Map<String, NavigableSet<String>> index = SubtitleAvailabilityPolicy.index(null);

        assertTrue(SubtitleAvailabilityPolicy.available(video("movie.mkv", "dir"), index, true));
    }

    @Test public void unrelatedRememberedFileDoesNotMakeVideoAvailable() {
        Map<String, NavigableSet<String>> index = SubtitleAvailabilityPolicy.index(null);

        assertFalse(SubtitleAvailabilityPolicy.available(video("movie.mkv", "dir"), index, false));
    }

    private static LibraryRules.VideoEntry video(String name, String parent) {
        return new LibraryRules.VideoEntry("video", name, parent, parent, 1, 1);
    }
}
