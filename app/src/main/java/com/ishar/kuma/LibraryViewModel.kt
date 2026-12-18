package com.ishar.kuma

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.DateFormat
import java.util.UUID

/**
 * Owns every piece of library state and logic that used to live inside the 76 KB MainActivity.
 * The Java engine (VideoRepository, VideoFileOperations, LibraryAccessManager, policies) is unchanged;
 * this class only drives it and exposes immutable state to Compose.
 */
class LibraryViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val context: Context = app.applicationContext
    private val repo = VideoRepository(context)
    private val accessManager = LibraryAccessManager(context)
    private val fileOperations = VideoFileOperations(context)
    private val subtitleMemory = SubtitleMemory(context)
    private val prefs = context.getSharedPreferences("library_view", Context.MODE_PRIVATE)
    private val loadState = LibraryLoadState()
    val thumbnails = ThumbnailStore(context)

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    private val _content = MutableStateFlow<LibraryContent>(LibraryContent.Loading)
    val content: StateFlow<LibraryContent> = _content.asStateFlow()

    private val _effects = Channel<UiEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    /** Set by the Activity so renames/moves/deletes keep the Subtitle Hunter round trip consistent. */
    var videoChangedHook: ((String, String?) -> Unit)? = null

    private val selected = LinkedHashMap<String, LibraryRules.VideoEntry>()
    private val scrollIndex = HashMap<String, Int>()
    private val scrollOffset = HashMap<String, Int>()

    @Volatile private var subtitleIndex: Map<String, java.util.NavigableSet<String>> = emptyMap()
    @Volatile private var rememberedSubtitles: Set<String> = emptySet()
    private var subtitleJob: Job? = null
    private var subtitleImporting = false
    private var applyJob: Job? = null
    private var latestSnapshot: Snapshot? = null
    private var openJob: Job? = null
    private var mutationJob: Job? = null
    private var moveJob: Job? = null
    private var detailsJob: Job? = null

    private class Snapshot(val folders: List<LibraryRules.FolderEntry>, val notices: List<String>)

    private data class ContentKey(
        val roots: List<String>,
        val folders: List<LibraryRules.FolderEntry>,
        val loading: Boolean,
        val folderKey: String?,
        val searchActive: Boolean,
        val query: String,
        val criterion: LibraryViewRules.Criterion,
        val descending: Boolean,
    )

    private var pendingUpgradeRoot: String?
        get() = saved.get<String>(KEY_UPGRADE_ROOT)
        set(value) { saved[KEY_UPGRADE_ROOT] = value }
    private var pendingSubtitleUri: String?
        get() = saved.get<String>(KEY_SUBTITLE_URI)
        set(value) { saved[KEY_SUBTITLE_URI] = value }
    private var pendingSubtitleName: String?
        get() = saved.get<String>(KEY_SUBTITLE_NAME)
        set(value) { saved[KEY_SUBTITLE_NAME] = value }

    init {
        thumbnails.onDurationLearned = { uri, durationMs -> repo.updateDuration(uri, durationMs) }
        context.getSharedPreferences("pending_move", Context.MODE_PRIVATE).edit().clear().apply()
        viewModelScope.launch {
            _state.map {
                ContentKey(it.roots, it.folders, it.loading, it.folderKey, it.searchActive, it.query, it.criterion, it.descending)
            }.distinctUntilChanged().collectLatest { key ->
                if (key.searchActive && key.query.isNotEmpty()) delay(70)
                _content.value = withContext(Dispatchers.Default) { computeContent(key) }
            }
        }
    }

    /** Selection URIs waiting for the first library snapshot after Android restarted the process. */
    private val restoreSelection = LinkedHashSet<String>()

    init {
        saved.get<ArrayList<String>>(KEY_SELECTED)?.let { restoreSelection.addAll(it) }
        val keys = saved.get<ArrayList<String>>(KEY_SCROLL_KEYS)
        val positions = saved.get<IntArray>(KEY_SCROLL_POS)
        if (keys != null && positions != null && positions.size >= keys.size * 2) {
            for (i in keys.indices) {
                scrollIndex[keys[i]] = positions[i * 2]
                scrollOffset[keys[i]] = positions[i * 2 + 1]
            }
        }
    }

    private fun str(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun initialState(): LibraryUiState {
        val legacy = prefs.getInt("sort", 0)
        val criterion = try {
            LibraryViewRules.Criterion.valueOf(
                prefs.getString("sort_criterion", if (legacy == 2) "NAME" else "LAST_MODIFIED") ?: "LAST_MODIFIED",
            )
        } catch (_: IllegalArgumentException) {
            LibraryViewRules.Criterion.LAST_MODIFIED
        }
        return LibraryUiState(
            roots = repo.roots(),
            criterion = criterion,
            descending = prefs.getBoolean("sort_descending", legacy == 0),
            grid = prefs.getBoolean("grid_mode", false),
            folderKey = saved.get<String>(KEY_FOLDER),
            searchActive = saved.get<Boolean>(KEY_SEARCH_ACTIVE) ?: false,
            query = saved.get<String>(KEY_QUERY) ?: "",
        )
    }

    private fun savePrefs() {
        val s = _state.value
        prefs.edit()
            .putBoolean("grid_mode", s.grid)
            .putString("sort_criterion", s.criterion.name)
            .putBoolean("sort_descending", s.descending)
            .remove("query")
            .remove("hide_unknown")
            .apply()
    }

    // ---------------------------------------------------------------- content (off the main thread)

    private fun computeContent(k: ContentKey): LibraryContent = ContentRules.compute(
        k.roots, k.folders, k.loading, k.folderKey, k.searchActive, k.query, k.criterion, k.descending,
    )

    // ---------------------------------------------------------------- lifecycle & loading

    fun onStart() {
        repo.setForeground(true)
        ensureLibraryLoaded(false)
    }

    fun onStop() {
        repo.setForeground(false)
    }

    fun onResume() {
        scheduleSubtitleRefresh()
    }

    private fun ensureLibraryLoaded(force: Boolean) {
        val chosen = repo.roots()
        if (!force && !loadState.needsScan(chosen)) {
            _state.update { it.copy(roots = chosen) }
            return
        }
        val changed = !loadState.rootsMatch(chosen)
        val token = loadState.begin(chosen)
        _state.update {
            it.copy(roots = chosen, loading = true, warnings = if (changed) emptyList() else it.warnings)
        }
        repo.scan(object : VideoRepository.Callback {
            override fun onProgress(folders: List<LibraryRules.FolderEntry>?, warnings: List<String>?) {
                acceptLibrary(token, folders, warnings, false)
            }

            override fun onLoaded(folders: List<LibraryRules.FolderEntry>?, warnings: List<String>?) {
                acceptLibrary(token, folders, warnings, true)
            }
        })
    }

    private fun acceptLibrary(token: Long, folders: List<LibraryRules.FolderEntry>?, notices: List<String>?, complete: Boolean) {
        if (!loadState.accept(token, complete)) return
        val snapshot = Snapshot(folders?.toList() ?: emptyList(), notices?.toList() ?: emptyList())
        val firstVisible = _state.value.folders.isEmpty() && snapshot.folders.isNotEmpty()
        if (complete || firstVisible) {
            applyJob?.cancel()
            applyJob = null
            latestSnapshot = null
            applySnapshot(snapshot)
            return
        }
        // Providers can report progress many times a second; apply the newest snapshot at most every 400 ms.
        latestSnapshot = snapshot
        if (applyJob == null) {
            applyJob = viewModelScope.launch {
                delay(400)
                applyJob = null
                latestSnapshot?.let { applySnapshot(it) }
                latestSnapshot = null
            }
        }
    }

    private fun applySnapshot(snapshot: Snapshot) {
        val loading = loadState.isScanning || repo.isInitialIndexing
        _state.update { it.copy(folders = snapshot.folders, warnings = snapshot.notices, loading = loading, roots = repo.roots()) }
        if (restoreSelection.isNotEmpty()) {
            for (f in snapshot.folders) for (v in f.videos) {
                if (restoreSelection.remove(v.uri)) selected[v.uri] = v
            }
            if (!loading) restoreSelection.clear()
            publishSelection()
        }
        // Selection may hold entries for videos that are gone after a rescan.
        if (selected.isNotEmpty()) {
            val alive = HashSet<String>()
            for (f in snapshot.folders) for (v in f.videos) alive.add(v.uri)
            if (!loading && selected.keys.retainAll(alive)) publishSelection()
        }
        if (!loading) {
            val s = _state.value
            val key = s.folderKey
            if (key != null && snapshot.folders.none { it.key == key }) _state.update { it.copy(folderKey = null) }
        }
        scheduleSubtitleRefresh()
    }

    private fun scheduleSubtitleRefresh() {
        subtitleJob?.cancel()
        subtitleJob = viewModelScope.launch {
            delay(500)
            val folders = _state.value.folders
            val sidecars = repo.sidecarSnapshot()
            val result = withContext(Dispatchers.Default) {
                val uris = ArrayList<String>()
                for (f in folders) for (v in f.videos) uris.add(v.uri)
                val index = SubtitleAvailabilityPolicy.index(sidecars)
                val remembered = subtitleMemory.availableVideoUris(uris)
                val badged = HashSet<String>()
                for (f in folders) for (v in f.videos) {
                    if (SubtitleAvailabilityPolicy.available(v, index, remembered.contains(v.uri))) badged.add(v.uri)
                }
                Triple(index, remembered, badged)
            }
            subtitleIndex = result.first
            rememberedSubtitles = result.second
            _state.update { it.copy(subtitleUris = result.third) }
        }
    }

    // ---------------------------------------------------------------- navigation

    fun openFolder(key: String) {
        _state.update { it.copy(folderKey = key, searchActive = false, query = "") }
    }

    fun closeFolder() {
        _state.update { it.copy(folderKey = null) }
    }

    fun enterSearch() {
        _state.update { it.copy(searchActive = true) }
    }

    fun exitSearch() {
        scrollIndex.remove(SEARCH_SCROLL_KEY)
        scrollOffset.remove(SEARCH_SCROLL_KEY)
        _state.update { it.copy(searchActive = false, query = "") }
    }

    fun setQuery(value: String) {
        _state.update { it.copy(query = value) }
    }

    fun showSettings() {
        clearSelection()
        _state.update { it.copy(screen = AppScreen.SETTINGS, searchActive = false, query = "") }
        ensureLibraryLoaded(false)
    }

    fun showLibrary() {
        _state.update { it.copy(screen = AppScreen.LIBRARY, statusVersion = it.statusVersion) }
    }

    /** Returns true when the back press was consumed. */
    fun onBack(): Boolean {
        val s = _state.value
        return when {
            s.selectionMode -> { clearSelection(); true }
            s.screen == AppScreen.SETTINGS -> { showLibrary(); true }
            s.searchActive -> { exitSearch(); true }
            s.folderKey != null -> { closeFolder(); true }
            else -> false
        }
    }

    /** Called right before Android saves instance state, so a killed process can come back where it was. */
    fun flushForSave() {
        val s = _state.value
        saved[KEY_FOLDER] = s.folderKey
        saved[KEY_SEARCH_ACTIVE] = s.searchActive
        saved[KEY_QUERY] = s.query
        val uris = ArrayList<String>(selected.keys)
        uris.addAll(restoreSelection)
        saved[KEY_SELECTED] = uris
        val keys = ArrayList<String>(scrollIndex.keys)
        val positions = IntArray(keys.size * 2)
        for (i in keys.indices) {
            positions[i * 2] = scrollIndex[keys[i]] ?: 0
            positions[i * 2 + 1] = scrollOffset[keys[i]] ?: 0
        }
        saved[KEY_SCROLL_KEYS] = keys
        saved[KEY_SCROLL_POS] = positions
    }

    fun saveScroll(key: String, index: Int, offset: Int) {
        scrollIndex[key] = index
        scrollOffset[key] = offset
    }

    fun scrollIndexFor(key: String): Int = scrollIndex[key] ?: 0
    fun scrollOffsetFor(key: String): Int = scrollOffset[key] ?: 0

    // ---------------------------------------------------------------- layout & sort

    fun showSortSheet() = _state.update { it.copy(dialog = UiDialog.SortSheet) }

    /** Settings: thumbnail cache management (library-only, no player connection). */
    suspend fun thumbnailCacheBytes(): Long = thumbnails.diskCacheBytes()

    fun clearThumbnailCache() {
        thumbnails.clearCache()
        toast(str(R.string.thumbnail_cache_cleared))
    }

    fun setLayout(grid: Boolean) {
        _state.update { it.copy(grid = grid) }
        savePrefs()
    }

    fun setCriterion(value: LibraryViewRules.Criterion) {
        _state.update { it.copy(criterion = value) }
        savePrefs()
    }

    fun setDescending(value: Boolean) {
        _state.update { it.copy(descending = value) }
        savePrefs()
    }

    // ---------------------------------------------------------------- dialogs

    fun dismissDialog() {
        detailsJob?.cancel()
        _state.update { it.copy(dialog = null) }
    }

    private fun showMessage(title: String, text: String) {
        _state.update { it.copy(dialog = UiDialog.Message(title, text)) }
    }

    fun showVideoMenu(video: LibraryRules.VideoEntry) {
        val s = _state.value
        if (s.fileBusy) return
        _state.update { it.copy(dialog = UiDialog.VideoMenu(video)) }
    }

    fun showNotice(title: String, asset: String) {
        _state.update { it.copy(dialog = UiDialog.Notice(title, asset)) }
    }

    private fun toast(text: String) {
        _effects.trySend(UiEffect.Toast(text))
    }

    // ---------------------------------------------------------------- selection

    fun toggleSelection(video: LibraryRules.VideoEntry) {
        if (_state.value.fileBusy) return
        if (selected.containsKey(video.uri)) selected.remove(video.uri)
        else if (selected.size < MAX_SELECTION) selected[video.uri] = video
        else {
            toast(str(R.string.select_limit, MAX_SELECTION))
            return
        }
        publishSelection()
    }

    fun selectAll(videos: List<LibraryRules.VideoEntry>) {
        if (_state.value.fileBusy) return
        for (v in videos) {
            if (selected.size >= MAX_SELECTION) {
                toast(str(R.string.select_limit, MAX_SELECTION))
                break
            }
            selected[v.uri] = v
        }
        publishSelection()
    }

    fun clearSelection() {
        if (selected.isEmpty()) return
        selected.clear()
        publishSelection()
    }

    private fun publishSelection() {
        val keys = LinkedHashSet(selected.keys)
        _state.update { it.copy(selection = keys) }
    }

    fun selectedVideos(): List<LibraryRules.VideoEntry> = ArrayList(selected.values)

    // ---------------------------------------------------------------- playback

    /** Plays [video] with [queue] (the list currently shown) as its previous/next sequence. */
    fun openVideo(video: LibraryRules.VideoEntry, queue: List<LibraryRules.VideoEntry>) {
        val s = _state.value
        if (s.fileBusy || subtitleImporting) return
        openJob?.cancel()
        val sidecarSnapshot = repo.sidecarSnapshot()
        val displayed = if (queue.isEmpty()) listOf(video) else queue.toList()
        openJob = viewModelScope.launch {
            val prepared = withContext(Dispatchers.IO) {
                val fallbackUris = ArrayList<String>()
                val fallbackNames = ArrayList<String>()
                for (sidecar in repo.sidecarsFor(video)) {
                    if (sidecar?.uri != null) {
                        fallbackUris.add(sidecar.uri)
                        fallbackNames.add(sidecar.name)
                    }
                }
                var queueId: String? = null
                try {
                    val byParent = HashMap<String, MutableList<LibraryRules.SidecarEntry>>()
                    for (sidecar in sidecarSnapshot) {
                        if (sidecar != null) byParent.getOrPut(sidecar.parentKey ?: "") { ArrayList() }.add(sidecar)
                    }
                    val entries = ArrayList<VideoQueue.Entry>()
                    for (item in displayed) {
                        ensureActive()
                        val candidates = byParent[item.parentKey ?: ""] ?: emptyList<LibraryRules.SidecarEntry>()
                        val sidecarUris = ArrayList<String>()
                        val sidecarNames = ArrayList<String>()
                        for (match in LibraryRules.matchingSidecars(item, candidates)) {
                            if (match?.uri != null) {
                                sidecarUris.add(match.uri)
                                sidecarNames.add(match.name)
                            }
                        }
                        entries.add(VideoQueue.Entry(item.uri, sidecarUris, sidecarNames))
                    }
                    val id = UUID.randomUUID().toString().replace("-", "")
                    if (VideoQueueStore.save(context, id, VideoQueue(entries))) queueId = id
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    queueId = null
                }
                Triple(fallbackUris, fallbackNames, queueId)
            }
            _effects.trySend(UiEffect.OpenPlayer(video, prepared.first, prepared.second, prepared.third))
        }
    }

    /** A search hit opens inside its own folder so previous/next follow that folder. */
    fun openSearchResult(video: LibraryRules.VideoEntry) {
        val s = _state.value
        val folder = s.folders.firstOrNull { (video.parentKey ?: "") == it.key }
        if (folder == null) {
            openVideo(video, listOf(video))
            return
        }
        val queue = LibraryViewRules.filterAndSort(folder.videos, "", false, s.criterion, s.descending)
        _state.update { it.copy(searchActive = false, query = "", folderKey = folder.key) }
        openVideo(video, queue)
    }

    // ---------------------------------------------------------------- folders & access

    fun pickFolder() {
        if (!_state.value.fileBusy) _effects.trySend(UiEffect.PickFolder)
    }

    fun requestRemoveRoot(root: String) {
        if (_state.value.fileBusy) return
        _state.update { it.copy(dialog = UiDialog.ConfirmRemoveRoot(root)) }
    }

    fun removeRoot(root: String) {
        _state.update { it.copy(dialog = null) }
        repo.removeRoot(root)
        _state.update { it.copy(roots = repo.roots(), folderKey = null, statusVersion = it.statusVersion + 1) }
        ensureLibraryLoaded(false)
    }

    suspend fun inspectRoot(root: String): LibraryAccessManager.RootStatus =
        withContext(Dispatchers.IO) { accessManager.inspectRoot(root) }

    fun requestWriteAccess(rootUri: String?) {
        val s = _state.value
        if (s.fileBusy) return
        if (rootUri == null || !repo.roots().contains(rootUri)) {
            chooseAccessRoot(ArrayList(repo.roots()))
            return
        }
        pendingUpgradeRoot = rootUri
        _effects.trySend(UiEffect.PickUpgrade(rootUri))
    }

    fun onUpgradePickerUnavailable() {
        pendingUpgradeRoot = null
        showMessage(
            str(R.string.access_unavailable),
            str(R.string.access_picker_error),
        )
    }

    private fun chooseAccessRoot(candidates: List<String>) {
        when {
            candidates.isEmpty() -> showMessage(
                str(R.string.access_unavailable),
                str(R.string.access_no_root),
            )
            candidates.size == 1 -> requestWriteAccess(candidates[0])
            else -> _state.update { it.copy(dialog = UiDialog.ChooseAccessRoot(candidates)) }
        }
    }

    fun chooseAccessRootFromDialog(root: String) {
        _state.update { it.copy(dialog = null) }
        requestWriteAccess(root)
    }

    fun showAccessRoots(roots: List<String>) = chooseAccessRoot(roots)

    fun handleFolderResult(request: Int, resultOk: Boolean, data: Intent?) {
        val expected = if (request == REQUEST_UPGRADE) pendingUpgradeRoot else null
        if (request == REQUEST_UPGRADE) pendingUpgradeRoot = null
        // A canceled picker cannot remove roots, release existing grants, or start a file action.
        val candidate = data?.data
        if (!resultOk || data == null || candidate == null) return
        val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val selectedRoots = repo.roots()
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { processFolderGrant(request, expected, candidate, flags, selectedRoots) }
            _state.update { it.copy(roots = repo.roots(), statusVersion = it.statusVersion + 1) }
            ensureLibraryLoaded(false)
            showMessage(outcome.first, outcome.second)
        }
    }

    private fun processFolderGrant(
        request: Int,
        expected: String?,
        candidate: Uri,
        flags: Int,
        selectedRoots: List<String>,
    ): Pair<String, String> {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return try {
            if ("content" != candidate.scheme || !DocumentsContract.isTreeUri(candidate)) {
                throw SecurityException("Android did not return a document-tree permission")
            }
            var existing: String? = expected
            var add = false
            if (request == REQUEST_UPGRADE) {
                val current = existing
                if (current == null || !selectedRoots.contains(current) ||
                    !LibraryAccessManager.equivalent(Uri.parse(current), candidate)
                ) {
                    throw SecurityException("Select the same existing library root. The original folder and cache have been kept.")
                }
            }
            if (request == REQUEST_TREE) {
                for (r in selectedRoots) {
                    if (LibraryAccessManager.equivalent(Uri.parse(r), candidate)) {
                        existing = r
                        break
                    }
                }
                if (existing == null) {
                    if ((flags and read) == 0) throw SecurityException("Read permission was not returned")
                    existing = candidate.toString()
                    add = true
                }
            }
            val root: String = existing ?: throw SecurityException("No library root could be identified")
            val mode = LibraryAccessManager.Policy.returnedMode(true, (flags and read) != 0, (flags and write) != 0)
            if (mode == LibraryAccessManager.Policy.ReturnedMode.INVALID) {
                throw SecurityException("A readable permission was not returned; no grant was saved")
            }
            val persistFlags = read or (if (mode == LibraryAccessManager.Policy.ReturnedMode.READ_WRITE) write else 0)
            val previousFlags = accessManager.persistedModeFlags(candidate)
            context.contentResolver.takePersistableUriPermission(candidate, persistFlags)
            val verified = try {
                accessManager.persistUpgrade(root, candidate, flags)
            } catch (e: Exception) {
                releaseNewlyPersistedGrant(candidate, persistFlags, previousFlags)
                throw e
            }
            if (!verified.accepted) releaseNewlyPersistedGrant(candidate, persistFlags, previousFlags)
            if (add && verified.accepted) repo.addRoot(candidate)
            val message = verified.message + "\n\n" +
                (if (add) str(R.string.access_kept_added) else str(R.string.access_kept_existing)) +
                " " + str(R.string.access_no_file_modified)
            val header = if (verified.accepted) str(R.string.access_checked) else str(R.string.access_needs_attention)
            header to message
        } catch (e: Exception) {
            str(R.string.access_unchanged) to
                (str(R.string.access_enable_failed, safeMessage(e)) + "\n\n" + str(R.string.access_unchanged_message))
        }
    }

    private fun releaseNewlyPersistedGrant(candidate: Uri, requestedFlags: Int, previousFlags: Int) {
        val newly = LibraryAccessManager.Policy.newlyPersistedFlags(requestedFlags, previousFlags)
        if (newly != 0) {
            try { context.contentResolver.releasePersistableUriPermission(candidate, newly) } catch (_: Exception) { }
        }
    }

    // ---------------------------------------------------------------- subtitles

    fun subtitleState(video: LibraryRules.VideoEntry): String {
        val remembered = rememberedSubtitles.contains(video.uri)
        val sidecar = SubtitleAvailabilityPolicy.available(video, subtitleIndex, false)
        val mode = subtitleMemory.mode(video.uri)
        if (remembered) {
            val name = subtitleMemory.label(video.uri)
            return if (SubtitleMemory.OFF == mode) str(R.string.subtitle_state_off_named, name) else str(R.string.subtitle_state_remembered, name)
        }
        if (SubtitleMemory.MANUAL == mode) return str(R.string.subtitle_state_unavailable)
        if (SubtitleMemory.OFF == mode) return if (sidecar) str(R.string.subtitle_state_off_sidecar) else str(R.string.subtitle_state_off)
        return if (sidecar) str(R.string.subtitle_state_sidecar) else str(R.string.subtitle_state_auto)
    }

    fun turnSubtitlesOff(video: LibraryRules.VideoEntry) {
        subtitleMemory.mode(video.uri, SubtitleMemory.OFF)
        scheduleSubtitleRefresh()
        toast(str(R.string.toast_subtitles_off))
    }

    fun forgetSubtitle(video: LibraryRules.VideoEntry) {
        subtitleMemory.forget(video.uri)
        scheduleSubtitleRefresh()
        toast(str(R.string.toast_subtitle_forgotten))
    }

    fun searchSubtitleApp(video: LibraryRules.VideoEntry) {
        _effects.trySend(UiEffect.LaunchSubtitleHunter(video))
    }

    fun chooseSubtitleFile(video: LibraryRules.VideoEntry) {
        if (_state.value.fileBusy || subtitleImporting) return
        pendingSubtitleUri = video.uri
        pendingSubtitleName = video.name
        _effects.trySend(UiEffect.PickSubtitle(video))
    }

    fun onSubtitlePickerUnavailable() {
        pendingSubtitleUri = null
        pendingSubtitleName = null
        toast(str(R.string.toast_no_file_picker))
    }

    fun handleSubtitleResult(resultOk: Boolean, data: Intent?) {
        val videoUri = pendingSubtitleUri
        val videoName = pendingSubtitleName
        pendingSubtitleUri = null
        pendingSubtitleName = null
        val source = data?.data
        if (!resultOk || data == null || source == null) return
        if (videoUri == null || !SubtitleRules.localScheme(source.scheme)) {
            toast(str(R.string.toast_choose_local_subtitle))
            return
        }
        if (subtitleImporting) return
        subtitleImporting = true
        toast(str(R.string.toast_saving_subtitle))
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) { importSubtitleCopy(source, videoUri) }
            subtitleImporting = false
            if (error == null) {
                scheduleSubtitleRefresh()
                toast(str(R.string.toast_subtitle_saved, videoName ?: str(R.string.video_word)))
            } else {
                toast(str(R.string.toast_subtitle_not_saved, error))
            }
        }
    }

    /** Returns null on success, otherwise a short reason. Copy is validated and atomic. */
    private fun importSubtitleCopy(source: Uri, videoUri: String): String? {
        var temporary: File? = null
        var target: File? = null
        var done = false
        var error: String? = null
        try {
            val name = subtitleDisplayName(source)
            val extension = SubtitleRules.extension(name)
            SubtitleRules.mime(name)
            val bytes = ByteArrayOutputStream()
            context.contentResolver.openInputStream(source).use { input ->
                if (input == null) throw IllegalArgumentException("Subtitle cannot be read")
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break
                    if (Thread.currentThread().isInterrupted) throw InterruptedException("Subtitle copy canceled")
                    if (bytes.size() + count > SubtitleRules.MAX_BYTES) throw IllegalArgumentException("Subtitle exceeds 8 MiB")
                    bytes.write(buffer, 0, count)
                }
            }
            val text = SubtitleRules.validateAndDecode(name, bytes.toByteArray())
            val directory = File(context.filesDir, "subtitles")
            if (!directory.isDirectory && !directory.mkdirs()) throw IllegalArgumentException("Private subtitle storage is unavailable")
            val temp = File.createTempFile("kuma-library-manual-", ".tmp", directory)
            temporary = temp
            FileOutputStream(temp).use { out ->
                out.write(text.toByteArray(StandardCharsets.UTF_8))
                out.fd.sync()
            }
            val destination = File(directory, "kuma-library-manual-${UUID.randomUUID()}.$extension")
            target = destination
            Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            temporary = null
            subtitleMemory.remember(videoUri, destination, name)
            done = true
        } catch (e: Exception) {
            error = e.message ?: "Subtitle could not be read"
        } finally {
            temporary?.delete()
            if (target != null && !done) target.delete()
        }
        return if (done) null else (error ?: "check the file")
    }

    private fun subtitleDisplayName(uri: Uri): String {
        var name: String? = null
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) name = cursor.getString(0)
            }
        } catch (_: Exception) { }
        if (name.isNullOrBlank()) name = uri.lastPathSegment
        if (name.isNullOrBlank()) name = "subtitle.srt"
        return name!!
    }

    // ---------------------------------------------------------------- file actions

    fun requestRename(video: LibraryRules.VideoEntry) {
        if (_state.value.fileBusy || subtitleImporting) return
        _state.update { it.copy(dialog = UiDialog.Rename(video)) }
    }

    /** Returns an error to show under the text field, or null when the name is acceptable. */
    fun validateRename(name: String): String? {
        val trimmed = name.trim()
        val invalid = VideoFileOperations.Policy.validateRename(trimmed)
        if (invalid != null) return invalid
        if (!LibraryRules.isVideoName(trimmed)) return str(R.string.rename_needs_extension)
        return null
    }

    fun confirmRename(video: LibraryRules.VideoEntry, name: String) {
        if (validateRename(name) != null) return
        _state.update { it.copy(dialog = null) }
        runMutation(listOf(video), MutationAction.RENAME, name.trim(), null)
    }

    fun requestDelete(videos: List<LibraryRules.VideoEntry>) {
        if (videos.isEmpty() || _state.value.fileBusy || subtitleImporting) return
        _state.update { it.copy(dialog = UiDialog.ConfirmDelete(videos.toList())) }
    }

    fun confirmDelete(videos: List<LibraryRules.VideoEntry>) {
        _state.update { it.copy(dialog = null) }
        runMutation(videos, MutationAction.DELETE, null, null)
    }

    fun showDetails(video: LibraryRules.VideoEntry) {
        if (_state.value.fileBusy || subtitleImporting) return
        _state.update { it.copy(dialog = UiDialog.Details(video, null)) }
        detailsJob?.cancel()
        val roots = repo.roots()
        detailsJob = viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    val result = runInterruptible { fileOperations.details(video, roots).get() }
                    val details = result.details
                    if (result.success && details != null) detailsText(details) else result.message
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    str(R.string.details_failed, safeMessage(e))
                }
            }
            _state.update { s ->
                val dialog = s.dialog
                if (dialog is UiDialog.Details && dialog.video.uri == video.uri) s.copy(dialog = UiDialog.Details(video, text)) else s
            }
        }
    }

    private fun detailsText(d: VideoFileOperations.Details): String {
        val formatter = DateFormat.getDateInstance(DateFormat.MEDIUM)
        val unknown = str(R.string.unknown)
        return str(
            R.string.details_text,
            d.name,
            if (d.sizeBytes < 0) unknown else Formats.size(context, d.sizeBytes),
            if (d.durationMs < 0) unknown else Formats.duration(d.durationMs),
            if (d.width > 0 && d.height > 0) "${d.width} × ${d.height}" else unknown,
            Formats.date(formatter, d.lastModified),
        )
    }

    private fun safeMessage(e: Throwable): String {
        val problem = e.cause ?: e
        return problem.message ?: problem.javaClass.simpleName
    }

    private class MutationOutcome(
        val ok: Int,
        val errors: List<String>,
        val failed: LinkedHashMap<String, LibraryRules.VideoEntry>,
        val changed: Set<String>,
        val accessRoots: Set<String>,
        val ambiguous: Boolean,
    )

    private fun runMutation(requested: List<LibraryRules.VideoEntry>, action: MutationAction, name: String?, destination: Uri?) {
        if (_state.value.fileBusy || requested.isEmpty()) return
        val videos = ArrayList(requested)
        val roots = repo.roots()
        _state.update { it.copy(fileBusy = true, progress = str(R.string.working_on_files_count, videos.size), dialog = null, move = null) }
        mutationJob = viewModelScope.launch {
            val outcome = executeMutation(videos, action, name, destination, roots)
            repo.invalidateParents(ArrayList(outcome.changed))
            val rootsToEnable = ArrayList(outcome.accessRoots)
            rootsToEnable.retainAll(repo.roots().toSet())
            selected.clear()
            selected.putAll(outcome.failed)
            _state.update { it.copy(fileBusy = false, progress = "", selection = LinkedHashSet(selected.keys)) }
            val summary = str(R.string.mutation_summary, outcome.ok, videos.size - outcome.ok)
            if (outcome.errors.isEmpty()) {
                toast(summary)
            } else {
                _state.update {
                    it.copy(
                        dialog = UiDialog.OperationErrors(
                            summary, outcome.errors, rootsToEnable, outcome.ambiguous, outcome.failed.size > 20,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun executeMutation(
        videos: List<LibraryRules.VideoEntry>,
        action: MutationAction,
        name: String?,
        destination: Uri?,
        roots: List<String>,
    ): MutationOutcome = withContext(Dispatchers.IO) {
        val errors = ArrayList<String>()
        val changed = LinkedHashSet<String>()
        val accessRoots = LinkedHashSet<String>()
        val failed = LinkedHashMap<String, LibraryRules.VideoEntry>()
        var ok = 0
        var examined = 0
        var ambiguous = false
        for (video in videos) {
            ensureActive()
            video.parentKey?.let { changed.add(it) }
            if (destination != null) changed.add(destination.toString())
            try {
                val future = when (action) {
                    MutationAction.DELETE -> fileOperations.delete(video, roots)
                    MutationAction.RENAME -> fileOperations.rename(video, name ?: video.name, roots)
                    MutationAction.MOVE -> fileOperations.move(video, destination ?: throw IllegalStateException("No destination"), roots)
                }
                val result = try {
                    runInterruptible { future.get() }
                } catch (e: CancellationException) {
                    future.cancel(true)
                    throw e
                }
                changed.addAll(result.affectedParents)
                if (result.success) {
                    ok++
                    if (action == MutationAction.DELETE) {
                        subtitleMemory.forget(video.uri)
                        videoChangedHook?.invoke(video.uri, null)
                    } else if (result.newUri != null) {
                        subtitleMemory.transfer(video.uri, result.newUri)
                        videoChangedHook?.invoke(video.uri, result.newUri)
                    }
                } else {
                    failed[video.uri] = video
                    if (errors.size < 20) errors.add("${video.name} · ${errorTitle(result.errorCode)}\n${result.message}")
                    ambiguous = ambiguous or (result.errorCode == VideoFileOperations.ErrorCode.AMBIGUOUS)
                    if (result.errorCode == VideoFileOperations.ErrorCode.READ_ONLY ||
                        result.errorCode == VideoFileOperations.ErrorCode.ACCESS_UNAVAILABLE
                    ) accessRoots.addAll(result.accessRoots)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed[video.uri] = video
                ambiguous = true
                if (errors.size < 20) {
                    errors.add(str(R.string.outcome_unconfirmed_line, video.name, safeMessage(e)))
                }
            }
            examined++
            val progress = str(R.string.files_checked, examined, videos.size)
            _state.update { it.copy(progress = progress) }
        }
        MutationOutcome(ok, errors, failed, changed, accessRoots, ambiguous)
    }

    private fun errorTitle(code: VideoFileOperations.ErrorCode?): String = when (code) {
        VideoFileOperations.ErrorCode.READ_ONLY -> str(R.string.err_write_access)
        VideoFileOperations.ErrorCode.ACCESS_UNAVAILABLE -> str(R.string.access_unavailable)
        VideoFileOperations.ErrorCode.UNSUPPORTED -> str(R.string.err_unsupported)
        VideoFileOperations.ErrorCode.COLLISION -> str(R.string.err_conflict)
        VideoFileOperations.ErrorCode.AMBIGUOUS -> str(R.string.err_unconfirmed)
        VideoFileOperations.ErrorCode.OUT_OF_SCOPE -> str(R.string.err_out_of_scope)
        VideoFileOperations.ErrorCode.INVALID -> str(R.string.err_invalid)
        else -> str(R.string.err_provider)
    }

    fun enableAccessFromErrors(roots: List<String>) {
        _state.update { it.copy(dialog = null) }
        chooseAccessRoot(roots)
    }

    // ---------------------------------------------------------------- move browser

    fun startMove(videos: List<LibraryRules.VideoEntry>) {
        if (videos.isEmpty() || _state.value.fileBusy || subtitleImporting) return
        val first = videos[0]
        val names = ArrayList<String>()
        for (video in videos) {
            if (!MoveDestinationPolicy.sameProvider(first.uri, video.uri)) {
                showMessage(str(R.string.move_unavailable), str(R.string.move_one_provider))
                return
            }
            names.add(video.name)
        }
        if (MoveDestinationPolicy.duplicateNames(names)) {
            showMessage(str(R.string.move_unavailable), str(R.string.move_duplicate_names))
            return
        }
        _state.update { it.copy(dialog = UiDialog.Move, move = MoveUiState(videos = videos.toList())) }
        repo.directorySnapshot { directories ->
            _state.update { s ->
                val m = s.move
                if (m == null) s else s.copy(move = m.copy(directories = directories?.toList() ?: emptyList(), loading = false))
            }
        }
    }

    private fun updateMove(block: (MoveUiState) -> MoveUiState) {
        _state.update { s ->
            val m = s.move
            if (m == null) s else s.copy(move = block(m))
        }
    }

    fun moveBrowse(uri: String?) {
        moveJob?.cancel()
        updateMove { it.copy(current = uri, checking = false, status = null, needsAccess = false, accessRoot = null, confirm = null) }
    }

    fun moveDirectoriesAt(m: MoveUiState, parent: String?): List<VideoRepository.DirectorySnapshot> {
        val roots = repo.roots()
        val firstUri = m.videos.firstOrNull()?.uri ?: return emptyList()
        return m.directories.filter { item ->
            roots.contains(item.root) &&
                MoveDestinationPolicy.sameProvider(firstUri, item.uri) &&
                (if (parent == null) item.parent == null else parent == item.parent)
        }
    }

    fun moveFind(m: MoveUiState, uri: String?): VideoRepository.DirectorySnapshot? {
        if (uri == null) return null
        return m.directories.firstOrNull { it.uri == uri }
    }

    /** Why [target] cannot be a destination, or null when structurally fine. */
    fun moveStructuralReason(m: MoveUiState, target: VideoRepository.DirectorySnapshot): MoveReason? {
        if (!repo.roots().contains(target.root) || !MoveDestinationPolicy.isInsideRoot(target.root, target.uri)) {
            return MoveReason.OUTSIDE_ROOTS
        }
        for (video in m.videos) {
            if (!MoveDestinationPolicy.sameProvider(video.uri, target.uri)) return MoveReason.DIFFERENT_PROVIDER
            if (MoveDestinationPolicy.sameDocument(video.parentKey, target.uri)) return MoveReason.SOURCE
            if (MoveDestinationPolicy.hasCollision(target.entryNames, video.name)) return MoveReason.CONFLICT
        }
        return null
    }

    fun moveDestinationPath(m: MoveUiState, target: VideoRepository.DirectorySnapshot): String {
        val names = ArrayList<String>()
        val seen = HashSet<String>()
        var cursor: VideoRepository.DirectorySnapshot? = target
        while (cursor != null && names.size < 64 && seen.add(cursor.uri)) {
            names.add(cursor.name)
            cursor = moveFind(m, cursor.parent)
        }
        names.reverse()
        return if (names.isEmpty()) target.name else names.joinToString(" / ")
    }

    fun moveCheck() {
        val m = _state.value.move ?: return
        if (m.checking) return
        val target = moveFind(m, m.current) ?: return
        if (moveStructuralReason(m, target) != null) return
        updateMove { it.copy(checking = true, status = str(R.string.checking), needsAccess = false, accessRoot = null) }
        moveJob?.cancel()
        val roots = repo.roots()
        moveJob = viewModelScope.launch {
            val future = try {
                fileOperations.preflightMove(m.videos, Uri.parse(target.uri), roots)
            } catch (_: RuntimeException) {
                null
            }
            if (future == null) {
                updateMove { it.copy(checking = false, status = str(R.string.move_validation_failed_start)) }
                return@launch
            }
            val result: VideoFileOperations.MovePreflight? = try {
                withContext(Dispatchers.IO) { runInterruptible { future.get() } }
            } catch (e: CancellationException) {
                future.cancel(true)
                throw e
            } catch (_: Exception) {
                null
            }
            if (result != null && result.eligible) {
                updateMove { it.copy(checking = false, status = str(R.string.move_ready), confirm = target) }
            } else {
                val needsAccess = result != null &&
                    (result.errorCode == VideoFileOperations.ErrorCode.READ_ONLY ||
                        result.errorCode == VideoFileOperations.ErrorCode.ACCESS_UNAVAILABLE)
                val accessRoot = if (needsAccess && result != null && result.accessRoots.size == 1) result.accessRoots[0] else null
                updateMove {
                    it.copy(checking = false, status = validationText(result), needsAccess = needsAccess, accessRoot = accessRoot)
                }
            }
        }
    }

    private fun validationText(result: VideoFileOperations.MovePreflight?): String {
        if (result == null) return str(R.string.move_could_not_check)
        if (result.eligible) return str(R.string.move_ready)
        return when (result.errorCode) {
            VideoFileOperations.ErrorCode.READ_ONLY, VideoFileOperations.ErrorCode.ACCESS_UNAVAILABLE -> str(R.string.err_write_access)
            VideoFileOperations.ErrorCode.UNSUPPORTED -> str(R.string.move_not_supported)
            VideoFileOperations.ErrorCode.COLLISION -> str(R.string.move_name_conflict)
            VideoFileOperations.ErrorCode.AMBIGUOUS -> str(R.string.move_check_both)
            VideoFileOperations.ErrorCode.OUT_OF_SCOPE -> str(R.string.move_folder_unavailable)
            else -> str(R.string.move_could_not_validate)
        }
    }

    fun moveBackFromConfirm() {
        updateMove { it.copy(confirm = null, status = null) }
    }

    fun moveConfirm() {
        val m = _state.value.move ?: return
        val target = m.confirm ?: return
        moveJob?.cancel()
        runMutation(m.videos, MutationAction.MOVE, null, Uri.parse(target.uri))
    }

    fun moveEnableAccess() {
        val root = _state.value.move?.accessRoot
        moveCancel()
        requestWriteAccess(root)
    }

    fun moveCancel() {
        moveJob?.cancel()
        _state.update { it.copy(dialog = null, move = null) }
    }

    // ---------------------------------------------------------------- cleanup

    override fun onCleared() {
        subtitleJob?.cancel()
        openJob?.cancel()
        mutationJob?.cancel()
        moveJob?.cancel()
        detailsJob?.cancel()
        applyJob?.cancel()
        thumbnails.close()
        accessManager.close()
        fileOperations.close()
        repo.close()
        super.onCleared()
    }

    companion object {
        const val REQUEST_TREE = 44
        const val REQUEST_UPGRADE = 45
        const val REQUEST_SUBTITLE = 46
        private const val MAX_SELECTION = 500
        const val SEARCH_SCROLL_KEY = "~search"
        private const val KEY_FOLDER = "folder_key"
        private const val KEY_SEARCH_ACTIVE = "search_active"
        private const val KEY_QUERY = "search_query"
        private const val KEY_SELECTED = "selected_uris"
        private const val KEY_SCROLL_KEYS = "scroll_keys"
        private const val KEY_SCROLL_POS = "scroll_pos"
        private const val KEY_UPGRADE_ROOT = "upgrade_root"
        private const val KEY_SUBTITLE_URI = "pending_subtitle_uri"
        private const val KEY_SUBTITLE_NAME = "pending_subtitle_name"
    }
}
