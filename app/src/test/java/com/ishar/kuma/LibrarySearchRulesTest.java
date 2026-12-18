package com.ishar.kuma;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class LibrarySearchRulesTest {
    private LibraryRules.FolderEntry folder(String key, String name, String video, long date) {
        LibraryRules.FolderEntry f = new LibraryRules.FolderEntry(key, name);
        if (video != null) {
            f.videos.add(new LibraryRules.VideoEntry(key + "/" + video, video, key, name, 10, date));
            f.directCount = 1; f.totalBytes = 10; f.newestDirectDate = date;
        }
        return f;
    }

    @Test public void folderAndVideoMatchingIsCaseInsensitive() {
        LibraryRules.FolderEntry f = folder("a", "Holiday Films", "Beach.MP4", 2);
        assertTrue(LibrarySearchRules.folderMatches(f, "HOLIDAY"));
        assertTrue(LibrarySearchRules.folderMatches(f, "beach"));
        assertEquals(1, LibrarySearchRules.videos(Collections.singletonList(f), "MP4",
                LibraryViewRules.Criterion.NAME, false).size());
    }

    @Test public void directVideoKeepsItsParentAssociation() {
        LibraryRules.FolderEntry one = folder("one", "One", "match.mp4", 1);
        LibraryRules.FolderEntry two = folder("two", "Two", "other.mp4", 9);
        List<LibraryRules.VideoEntry> hits = LibrarySearchRules.videos(Arrays.asList(one, two), "match",
                LibraryViewRules.Criterion.NAME, false);
        assertEquals(1, hits.size());
        assertEquals("one", hits.get(0).parentKey);
    }

    @Test public void sortDirectionIsHonored() {
        LibraryRules.FolderEntry old = folder("old", "Old", "x.mp4", 1);
        LibraryRules.FolderEntry recent = folder("new", "New", "x.mp4", 9);
        assertEquals("new", LibrarySearchRules.folders(Arrays.asList(old, recent), "x",
                LibraryViewRules.Criterion.LAST_MODIFIED, true).get(0).key);
        assertEquals("old", LibrarySearchRules.folders(Arrays.asList(old, recent), "x",
                LibraryViewRules.Criterion.LAST_MODIFIED, false).get(0).key);
    }

    @Test public void emptyQueryDoesNotInventVideoHits() {
        LibraryRules.FolderEntry f = folder("films", "Films", "unrelated.mp4", 1);
        assertEquals(1, LibrarySearchRules.folders(Collections.singletonList(f), "", LibraryViewRules.Criterion.NAME, false).size());
        assertEquals(1, LibrarySearchRules.videos(Collections.singletonList(f), "", LibraryViewRules.Criterion.NAME, false).size());
        assertFalse(LibrarySearchRules.videoMatches(f.videos.get(0), "different"));
    }

    @Test public void matchingFolderNameDoesNotInventVideoHits() {
        LibraryRules.FolderEntry f = folder("films", "Match Folder", "unrelated.mp4", 1);
        assertEquals(1, LibrarySearchRules.folders(Collections.singletonList(f), "match",
                LibraryViewRules.Criterion.NAME, false).size());
        assertTrue(LibrarySearchRules.videos(Collections.singletonList(f), "match",
                LibraryViewRules.Criterion.NAME, false).isEmpty());
    }
    @Test public void everySortCriterionMatchesExistingLibraryRules() {
        LibraryRules.FolderEntry a=folder("z", "Alpha", "b.MP4", 9);
        LibraryRules.FolderEntry b=folder("a", "Beta", "a.mkv", 1);
        List<LibraryRules.FolderEntry> input=Arrays.asList(a,b);
        List<LibraryRules.VideoEntry> videos=Arrays.asList(a.videos.get(0),b.videos.get(0));
        for(LibraryViewRules.Criterion c:LibraryViewRules.Criterion.values())for(boolean desc:new boolean[]{false,true}){
            assertEquals(LibraryViewRules.filterFolders(input,"",false,c,desc),LibrarySearchRules.folders(input,"",c,desc));
            assertEquals(LibraryViewRules.filterAndSort(videos,"",false,c,desc),LibrarySearchRules.videos(input,"",c,desc));
        }
    }
}
