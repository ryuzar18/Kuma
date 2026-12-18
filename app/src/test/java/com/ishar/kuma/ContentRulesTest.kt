package com.ishar.kuma

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentRulesTest {
    private fun video(uri: String, name: String, parent: String, parentName: String, size: Long = 10, modified: Long = 1) =
        LibraryRules.VideoEntry(uri, name, parent, parentName, size, modified)

    private fun library(): List<LibraryRules.FolderEntry> = LibraryRules.groupDirectFolders(
        listOf(
            video("v1", "Zebra.mp4", "zoo", "Zoo"),
            video("v2", "alpha.mkv", "anime", "Anime"),
            video("v3", "Beach.mp4", "anime", "Anime"),
        ),
    )

    private fun compute(
        roots: List<String> = listOf("root"),
        folders: List<LibraryRules.FolderEntry> = library(),
        loading: Boolean = false,
        folderKey: String? = null,
        search: Boolean = false,
        query: String = "",
        criterion: LibraryViewRules.Criterion = LibraryViewRules.Criterion.NAME,
        descending: Boolean = false,
    ) = ContentRules.compute(roots, folders, loading, folderKey, search, query, criterion, descending)

    @Test fun noRootsMeansNoRootsEvenWithCachedFolders() {
        assertTrue(compute(roots = emptyList()) is LibraryContent.NoRoots)
    }

    @Test fun emptyLibraryWhileLoadingShowsLoadingButWhenDoneShowsEmptyFolders() {
        assertTrue(compute(folders = emptyList(), loading = true) is LibraryContent.Loading)
        val done = compute(folders = emptyList(), loading = false)
        assertTrue(done is LibraryContent.Folders && done.items.isEmpty())
    }

    @Test fun foldersAreSortedByName() {
        val content = compute() as LibraryContent.Folders
        assertEquals(listOf("Anime", "Zoo"), content.items.map { it.displayName })
        val reversed = compute(descending = true) as LibraryContent.Folders
        assertEquals(listOf("Zoo", "Anime"), reversed.items.map { it.displayName })
    }

    @Test fun openFolderListsItsVideosSortedCaseInsensitively() {
        val content = compute(folderKey = "anime") as LibraryContent.FolderVideos
        assertEquals("Anime", content.folder.displayName)
        assertEquals(listOf("alpha.mkv", "Beach.mp4"), content.videos.map { it.name })
    }

    @Test fun missingFolderIsLoadingUntilTheScanFinishes() {
        assertTrue(compute(folderKey = "gone", loading = true) is LibraryContent.Loading)
        assertTrue(compute(folderKey = "gone", loading = false) is LibraryContent.FolderMissing)
    }

    @Test fun blankSearchShowsNothingYet() {
        val content = compute(search = true, query = "   ") as LibraryContent.Search
        assertTrue(content.folders.isEmpty() && content.videos.isEmpty())
    }

    @Test fun searchFindsVideosAcrossFoldersAndIgnoresCase() {
        val content = compute(search = true, query = "BEACH") as LibraryContent.Search
        assertEquals(listOf("Beach.mp4"), content.videos.map { it.name })
    }

    @Test fun searchWithNoMatchIsEmpty() {
        val content = compute(search = true, query = "zzz-nothing") as LibraryContent.Search
        assertTrue(content.folders.isEmpty() && content.videos.isEmpty())
    }

    @Test fun searchByFolderNameFindsTheFolder() {
        val content = compute(search = true, query = "anime") as LibraryContent.Search
        assertTrue(content.folders.any { it.displayName == "Anime" })
    }
}
