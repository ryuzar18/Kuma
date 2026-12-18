package com.ishar.kuma;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class LibraryViewRulesTest {
    private List<LibraryRules.VideoEntry> videos() { return Arrays.asList(
        new LibraryRules.VideoEntry("b", "Zebra.mp4", "d", "D", 100, 10),
        new LibraryRules.VideoEntry("a", "alpha.mkv", "d", "D", 0, 30),
        new LibraryRules.VideoEntry("c", "Beach.mp4", "d", "D", 200, 20)); }

    @Test public void queryIsCaseInsensitiveAndUnknownSizeCanBeHidden() {
        assertEquals(1, LibraryViewRules.filterAndSort(videos(), "BEA", false, LibraryViewRules.Sort.NEWEST).size());
        assertEquals(2, LibraryViewRules.filterAndSort(videos(), "", true, LibraryViewRules.Sort.NEWEST).size());
        assertTrue(LibraryViewRules.matchesName("  My Movie.MP4 ", " movie."));
        assertFalse(LibraryViewRules.matchesName(null, "x"));
    }

    @Test public void countMatchingVideosMatchesFilterSemanticsWithoutSorting() {
        assertEquals(3, LibraryViewRules.countMatchingVideos(videos(), "", false));
        assertEquals(2, LibraryViewRules.countMatchingVideos(videos(), "", true));
        assertEquals(1, LibraryViewRules.countMatchingVideos(videos(), "BEA", true));
        assertEquals(0, LibraryViewRules.countMatchingVideos(videos(), "alpha", true));
        assertEquals(0, LibraryViewRules.countMatchingVideos(null, "", false));
    }

    @Test public void sortModesAreDeterministic() {
        List<LibraryRules.VideoEntry> newest=LibraryViewRules.filterAndSort(videos(), "", false, LibraryViewRules.Sort.NEWEST);
        assertEquals("alpha.mkv", newest.get(0).name);
        assertEquals("alpha.mkv", LibraryViewRules.filterAndSort(videos(), "", false, LibraryViewRules.Sort.NAME).get(0).name);
        assertEquals("Zebra.mp4", LibraryViewRules.filterAndSort(videos(), "", false, LibraryViewRules.Sort.OLDEST).get(0).name);
    }

    @Test public void foldersAreFilteredAndSortedWithoutChangingDirectCounts() {
        LibraryRules.FolderEntry old = new LibraryRules.FolderEntry("old", "Old");
        old.videos.add(new LibraryRules.VideoEntry("1", "alpha.mp4", "old", "Old", 10, 10));
        old.directCount = 1; old.newestDirectDate = 10;
        LibraryRules.FolderEntry recent = new LibraryRules.FolderEntry("recent", "Recent");
        recent.videos.add(new LibraryRules.VideoEntry("2", "match.mp4", "recent", "Recent", 20, 20));
        recent.videos.add(new LibraryRules.VideoEntry("3", "other.mp4", "recent", "Recent", 20, 30));
        recent.directCount = 2; recent.newestDirectDate = 30;
        List<LibraryRules.FolderEntry> shown = LibraryViewRules.filterFolders(Arrays.asList(old, recent), "match", false, LibraryViewRules.Sort.NEWEST);
        assertEquals(1, shown.size());
        assertEquals("recent", shown.get(0).key);
        assertEquals(2, shown.get(0).directCount);
    }

    @Test public void folderNameSearchIncludesFolderEvenWhenVideosDoNotMatch() {
        LibraryRules.FolderEntry folder = new LibraryRules.FolderEntry("films", "My Films");
        folder.videos.add(new LibraryRules.VideoEntry("u", "unrelated.mp4", "films", "My Films", 10, 1));
        assertEquals(1, LibraryViewRules.filterFolders(Collections.singletonList(folder), " FILMS ", true,
                LibraryViewRules.Criterion.NAME, false).size());
    }

    @Test public void everyVideoCriterionSupportsBothDirectionsAndDateDefaultsNewest() {
        List<LibraryRules.VideoEntry> input = Arrays.asList(
                new LibraryRules.VideoEntry("z", "b.mp4", "p", "P", 20, 10),
                new LibraryRules.VideoEntry("a", "a.mkv", "p", "P", 10, 30));
        assertEquals("a.mkv", LibraryViewRules.filterAndSort(input, "", false, LibraryViewRules.Criterion.LAST_MODIFIED, true).get(0).name);
        assertEquals("b.mp4", LibraryViewRules.filterAndSort(input, "", false, LibraryViewRules.Criterion.LAST_MODIFIED, false).get(0).name);
        assertEquals("a.mkv", LibraryViewRules.filterAndSort(input, "", false, LibraryViewRules.Criterion.NAME, false).get(0).name);
        assertEquals("b.mp4", LibraryViewRules.filterAndSort(input, "", false, LibraryViewRules.Criterion.NAME, true).get(0).name);
        assertEquals("a.mkv", LibraryViewRules.filterAndSort(input, "", false, LibraryViewRules.Criterion.SIZE, false).get(0).name);
        assertEquals("b.mp4", LibraryViewRules.filterAndSort(input, "", false, LibraryViewRules.Criterion.SIZE, true).get(0).name);
        assertEquals("a.mkv", LibraryViewRules.filterAndSort(input, "", false, LibraryViewRules.Criterion.PATH, false).get(0).name);
        assertEquals("b.mp4", LibraryViewRules.filterAndSort(input, "", false, LibraryViewRules.Criterion.PATH, true).get(0).name);
        assertEquals("a.mkv", LibraryViewRules.filterAndSort(input, "", false, LibraryViewRules.Criterion.TYPE, false).get(0).name);
        assertEquals("b.mp4", LibraryViewRules.filterAndSort(input, "", false, LibraryViewRules.Criterion.TYPE, true).get(0).name);
    }

    @Test public void folderCriteriaDirectionsAndTypeAreDeterministic() {
        LibraryRules.FolderEntry a = new LibraryRules.FolderEntry("a", "Alpha");
        LibraryRules.FolderEntry b = new LibraryRules.FolderEntry("b", "Beta");
        a.totalBytes = 10; a.newestDirectDate = 5;
        b.totalBytes = 20; b.newestDirectDate = 10;
        List<LibraryRules.FolderEntry> all = Arrays.asList(a, b);
        assertEquals("Beta", LibraryViewRules.filterFolders(all, "", false, LibraryViewRules.Criterion.LAST_MODIFIED, true).get(0).displayName);
        assertEquals("Alpha", LibraryViewRules.filterFolders(all, "", false, LibraryViewRules.Criterion.LAST_MODIFIED, false).get(0).displayName);
        assertEquals("Alpha", LibraryViewRules.filterFolders(all, "", false, LibraryViewRules.Criterion.NAME, false).get(0).displayName);
        assertEquals("Beta", LibraryViewRules.filterFolders(all, "", false, LibraryViewRules.Criterion.NAME, true).get(0).displayName);
        assertEquals("Alpha", LibraryViewRules.filterFolders(all, "", false, LibraryViewRules.Criterion.SIZE, false).get(0).displayName);
        assertEquals("Beta", LibraryViewRules.filterFolders(all, "", false, LibraryViewRules.Criterion.SIZE, true).get(0).displayName);
        assertEquals("Alpha", LibraryViewRules.filterFolders(all, "", false, LibraryViewRules.Criterion.PATH, false).get(0).displayName);
        assertEquals("Beta", LibraryViewRules.filterFolders(all, "", false, LibraryViewRules.Criterion.PATH, true).get(0).displayName);
        assertEquals("Alpha", LibraryViewRules.filterFolders(all, "", false, LibraryViewRules.Criterion.TYPE, true).get(0).displayName);
    }

    @Test public void nullInputAndTiesAreSafeAndDeterministic() {
        assertTrue(LibraryViewRules.filterAndSort(null, null, false, LibraryViewRules.Criterion.NAME, false).isEmpty());
        assertTrue(LibraryViewRules.filterFolders(null, null, false, LibraryViewRules.Criterion.TYPE, false).isEmpty());
        LibraryRules.VideoEntry z = new LibraryRules.VideoEntry("z", "same.mp4", "p", "P", 1, 1);
        LibraryRules.VideoEntry a = new LibraryRules.VideoEntry("a", "same.mp4", "p", "P", 1, 1);
        assertEquals("a", LibraryViewRules.filterAndSort(Arrays.asList(z, a), "", false,
                LibraryViewRules.Criterion.LAST_MODIFIED, true).get(0).uri);
    }
}
