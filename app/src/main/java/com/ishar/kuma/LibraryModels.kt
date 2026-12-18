package com.ishar.kuma

import android.content.Context
import androidx.annotation.StringRes
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import java.text.DateFormat
import java.util.Date

enum class AppScreen { LIBRARY, SETTINGS }

enum class MutationAction { RENAME, DELETE, MOVE }

/** Why a folder cannot be a move destination; the UI maps each to a localized label. */
enum class MoveReason { OUTSIDE_ROOTS, DIFFERENT_PROVIDER, SOURCE, CONFLICT }

/** What the library list currently shows. Computed off the main thread by the ViewModel. */
sealed interface LibraryContent {
    data object Loading : LibraryContent
    data object NoRoots : LibraryContent
    data object FolderMissing : LibraryContent
    data class Folders(val items: List<LibraryRules.FolderEntry>) : LibraryContent
    data class FolderVideos(
        val folder: LibraryRules.FolderEntry,
        val videos: List<LibraryRules.VideoEntry>,
    ) : LibraryContent
    data class Search(
        val folders: List<LibraryRules.FolderEntry>,
        val videos: List<LibraryRules.VideoEntry>,
        val matchCounts: Map<String, Int>,
    ) : LibraryContent
}

data class MoveUiState(
    val videos: List<LibraryRules.VideoEntry>,
    val directories: List<VideoRepository.DirectorySnapshot> = emptyList(),
    val loading: Boolean = true,
    val current: String? = null,
    val checking: Boolean = false,
    val status: String? = null,
    val needsAccess: Boolean = false,
    val accessRoot: String? = null,
    val confirm: VideoRepository.DirectorySnapshot? = null,
)

sealed interface UiDialog {
    data object SortSheet : UiDialog
    data object Move : UiDialog
    data class VideoMenu(val video: LibraryRules.VideoEntry) : UiDialog
    data class Rename(val video: LibraryRules.VideoEntry) : UiDialog
    data class Details(val video: LibraryRules.VideoEntry, val text: String?) : UiDialog
    data class ConfirmDelete(val videos: List<LibraryRules.VideoEntry>) : UiDialog
    data class ConfirmRemoveRoot(val root: String) : UiDialog
    data class ChooseAccessRoot(val roots: List<String>) : UiDialog
    data class Message(val title: String, val text: String) : UiDialog
    data class Notice(val title: String, val asset: String) : UiDialog
    data class OperationErrors(
        val summary: String,
        val errors: List<String>,
        val rootsToEnable: List<String>,
        val uncertain: Boolean,
        val truncated: Boolean,
    ) : UiDialog
}

/** One-shot things only an Activity can do. */
sealed interface UiEffect {
    data object PickFolder : UiEffect
    data class PickUpgrade(val root: String) : UiEffect
    data class PickSubtitle(val video: LibraryRules.VideoEntry) : UiEffect
    data class LaunchSubtitleHunter(val video: LibraryRules.VideoEntry) : UiEffect
    data class OpenPlayer(
        val video: LibraryRules.VideoEntry,
        val sidecarUris: ArrayList<String>,
        val sidecarNames: ArrayList<String>,
        val queueId: String?,
    ) : UiEffect
    data class Toast(val text: String) : UiEffect
}

data class LibraryUiState(
    val screen: AppScreen = AppScreen.LIBRARY,
    val roots: List<String> = emptyList(),
    val folders: List<LibraryRules.FolderEntry> = emptyList(),
    val warnings: List<String> = emptyList(),
    val loading: Boolean = true,
    val folderKey: String? = null,
    val searchActive: Boolean = false,
    val query: String = "",
    val criterion: LibraryViewRules.Criterion = LibraryViewRules.Criterion.LAST_MODIFIED,
    val descending: Boolean = true,
    val grid: Boolean = false,
    val selection: Set<String> = emptySet(),
    val fileBusy: Boolean = false,
    val progress: String = "",
    val subtitleUris: Set<String> = emptySet(),
    val statusVersion: Int = 0,
    val dialog: UiDialog? = null,
    val move: MoveUiState? = null,
) {
    val selectionMode: Boolean get() = selection.isNotEmpty()
}

/** Pure list-building rules, kept free of Android types so they are unit-testable. */
object ContentRules {
    fun compute(
        roots: List<String>,
        folders: List<LibraryRules.FolderEntry>,
        loading: Boolean,
        folderKey: String?,
        searchActive: Boolean,
        query: String,
        criterion: LibraryViewRules.Criterion,
        descending: Boolean,
    ): LibraryContent {
        if (roots.isEmpty()) return LibraryContent.NoRoots
        if (searchActive) {
            val q = query.trim()
            if (q.isEmpty()) return LibraryContent.Search(emptyList(), emptyList(), emptyMap())
            val foundFolders = LibrarySearchRules.folders(folders, q, criterion, descending)
            val foundVideos = LibrarySearchRules.videos(folders, q, criterion, descending)
            // Counts derive from the already-computed matches instead of a third full scan:
            // a name-matched folder counts all its videos, any other folder counts its hits.
            val hitsByFolder = HashMap<String, Int>()
            for (v in foundVideos) hitsByFolder[v.parentKey] = (hitsByFolder[v.parentKey] ?: 0) + 1
            val counts = HashMap<String, Int>()
            for (f in foundFolders) {
                counts[f.key] = if (LibraryViewRules.matchesName(f.displayName, q)) f.videos.size else (hitsByFolder[f.key] ?: 0)
            }
            return LibraryContent.Search(foundFolders, foundVideos, counts)
        }
        if (folderKey != null) {
            val folder = folders.firstOrNull { it.key == folderKey }
                ?: return if (loading) LibraryContent.Loading else LibraryContent.FolderMissing
            return LibraryContent.FolderVideos(
                folder,
                LibraryViewRules.filterAndSort(folder.videos, "", false, criterion, descending),
            )
        }
        if (folders.isEmpty() && loading) return LibraryContent.Loading
        return LibraryContent.Folders(LibraryViewRules.filterFolders(folders, "", false, criterion, descending))
    }
}

object Formats {
    fun size(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes.coerceAtLeast(0))

    fun date(formatter: DateFormat, millis: Long): String = if (millis <= 0) "" else formatter.format(Date(millis))

    fun duration(ms: Long): String {
        val seconds = ms / 1000
        return String.format(java.util.Locale.ROOT, "%d:%02d:%02d", seconds / 3600, (seconds / 60) % 60, seconds % 60)
    }

    @StringRes
    fun criterionTitleRes(value: LibraryViewRules.Criterion): Int = when (value) {
        LibraryViewRules.Criterion.NAME -> R.string.criterion_name
        LibraryViewRules.Criterion.SIZE -> R.string.criterion_size
        LibraryViewRules.Criterion.PATH -> R.string.criterion_path
        LibraryViewRules.Criterion.TYPE -> R.string.criterion_type
        else -> R.string.criterion_last_modified
    }

    @StringRes
    fun directionRes(value: LibraryViewRules.Criterion, descending: Boolean): Int = when (value) {
        LibraryViewRules.Criterion.LAST_MODIFIED -> if (descending) R.string.dir_newest else R.string.dir_oldest
        LibraryViewRules.Criterion.SIZE -> if (descending) R.string.dir_largest else R.string.dir_smallest
        else -> if (descending) R.string.dir_za else R.string.dir_az
    }

    /** "primary:Movies/Anime" becomes title "Movies/Anime", subtitle "Internal storage". */
    fun rootTitle(context: Context, root: String): String {
        val id = documentId(root) ?: return context.getString(R.string.library_folder)
        val path = id.substringAfter(':', "")
        return if (path.isEmpty()) storageLabel(context, id.substringBefore(':')) else path
    }

    fun rootSubtitle(context: Context, root: String): String {
        val id = documentId(root) ?: return ""
        return storageLabel(context, id.substringBefore(':'))
    }

    private fun storageLabel(context: Context, volume: String): String =
        if (volume == "primary" || volume.isEmpty()) context.getString(R.string.internal_storage)
        else context.getString(R.string.storage_volume, volume)

    private fun documentId(root: String): String? = try {
        DocumentsContract.getTreeDocumentId(Uri.parse(root))
    } catch (_: Exception) {
        null
    }
}
