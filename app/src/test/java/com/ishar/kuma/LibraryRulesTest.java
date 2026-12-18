package com.ishar.kuma;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class LibraryRulesTest {
    @Test public void videoExtensionsAndDirectGrouping() {
        assertTrue(LibraryRules.isVideoName("clip.MKV")); assertFalse(LibraryRules.isVideoName("clip.txt"));
        List<LibraryRules.FolderEntry> fs = LibraryRules.groupDirectFolders(Arrays.asList(
            new LibraryRules.VideoEntry("u1", "old.mp4", "a", "A", 10, 100),
            new LibraryRules.VideoEntry("u2", "new.mp4", "b", "B", 20, 200),
            new LibraryRules.VideoEntry("u3", "note.txt", "a", "A", 50, 300)));
        assertEquals(2, fs.size()); assertEquals("B", fs.get(0).displayName); assertEquals(1, fs.get(0).directCount); assertEquals(20, fs.get(0).totalBytes);
    }
    @Test public void sidecarsMatchSameStemAndLanguageSuffixOnly() {
        LibraryRules.VideoEntry video = new LibraryRules.VideoEntry("v", "movie.mkv", "dir", "Dir", 1, 1);
        List<LibraryRules.SidecarEntry> found = LibraryRules.matchingSidecars(video, Arrays.asList(
            new LibraryRules.SidecarEntry("a", "movie.srt", "dir"),
            new LibraryRules.SidecarEntry("b", "movie.en.ass", "dir"),
            new LibraryRules.SidecarEntry("c", "movie.en.ssa", "other"),
            new LibraryRules.SidecarEntry("d", "other.vtt", "dir")));
        assertEquals(2, found.size()); assertEquals("movie.srt", found.get(0).name); assertEquals("movie.en.ass", found.get(1).name);
    }
    @Test public void sidecarsAcceptDefinedLanguageRegionAndIntentionalFlagsOnly() {
        LibraryRules.VideoEntry video = new LibraryRules.VideoEntry("v", "movie.mkv", "dir", "Dir", 1, 1);
        List<LibraryRules.SidecarEntry> found = LibraryRules.matchingSidecars(video, Arrays.asList(
            new LibraryRules.SidecarEntry("a", "movie.id.srt", "dir"),
            new LibraryRules.SidecarEntry("b", "movie.en-US.srt", "dir"),
            new LibraryRules.SidecarEntry("c", "movie.pt-BR.srt", "dir"),
            new LibraryRules.SidecarEntry("d", "movie.forced.srt", "dir"),
            new LibraryRules.SidecarEntry("e", "movie.sdh.en-US.forced.srt", "dir"),
            new LibraryRules.SidecarEntry("f", "movie.commentary.srt", "dir"),
            new LibraryRules.SidecarEntry("g", "movie.en.release.srt", "dir"),
            new LibraryRules.SidecarEntry("h", "movie.en-999.srt", "dir"),
            new LibraryRules.SidecarEntry("i", "movie.en-United.srt", "dir"),
            new LibraryRules.SidecarEntry("j", "movie.v2.srt", "dir")));
        assertEquals(Arrays.asList("movie.id.srt", "movie.en-US.srt", "movie.pt-BR.srt", "movie.forced.srt", "movie.sdh.en-US.forced.srt"), names(found));
    }
    private static List<String> names(List<LibraryRules.SidecarEntry> sidecars) {
        java.util.ArrayList<String> names = new java.util.ArrayList<>();
        for (LibraryRules.SidecarEntry sidecar : sidecars) names.add(sidecar.name);
        return names;
    }
    @Test public void parentDoesNotIncludeNestedFilesAndVideosSortNewest() {
        List<LibraryRules.FolderEntry> folders=LibraryRules.groupDirectFolders(Arrays.asList(
            new LibraryRules.VideoEntry("a","old.mp4","p","Parent",10,1),
            new LibraryRules.VideoEntry("b","new.mp4","p","Parent",20,3),
            new LibraryRules.VideoEntry("c","child.mkv","p/c","Child",100,2)));
        assertEquals("Parent",folders.get(0).displayName);assertEquals(2,folders.get(0).directCount);
        assertEquals(30,folders.get(0).totalBytes);assertEquals("new.mp4",folders.get(0).videos.get(0).name);
        assertEquals(1,folders.get(1).directCount);assertEquals(100,folders.get(1).totalBytes);
    }
    @Test public void noPhantomParentAndNoShorterUnrelatedSidecarStem() {
        List<LibraryRules.FolderEntry> folders=LibraryRules.groupDirectFolders(Arrays.asList(
            new LibraryRules.VideoEntry("a","clip.mkv","p/c","Child",10,1)));
        assertEquals(1,folders.size());assertEquals("Child",folders.get(0).displayName);
        LibraryRules.VideoEntry v=new LibraryRules.VideoEntry("v","movie.part2.mkv","d","D",1,1);
        assertTrue(LibraryRules.matchingSidecars(v,Arrays.asList(new LibraryRules.SidecarEntry("s","movie.srt","d"))).isEmpty());
    }
}
