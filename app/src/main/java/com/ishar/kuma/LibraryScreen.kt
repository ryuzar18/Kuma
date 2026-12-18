@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.ishar.kuma

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat

/** Root composable: one screen at a time, dialogs/sheets hosted on top. */
@Composable
fun KumaRoot(vm: LibraryViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    BackHandler(
        enabled = state.selectionMode || state.screen == AppScreen.SETTINGS || state.searchActive || state.folderKey != null,
    ) { vm.onBack() }
    Box(Modifier.fillMaxSize().background(KumaColors.Navy)) {
        if (state.screen == AppScreen.SETTINGS) SettingsScreen(vm, state) else LibraryScreen(vm, state, content)
        DialogHost(vm, state)
    }
}

@Composable
private fun LibraryScreen(vm: LibraryViewModel, state: LibraryUiState, content: LibraryContent) {
    val dateFormat = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val openKey = state.folderKey
    val scrollKey: String = when {
        state.searchActive -> LibraryViewModel.SEARCH_SCROLL_KEY
        openKey != null -> openKey
        else -> ""
    }
    val gridState = remember(scrollKey) { LazyGridState(vm.scrollIndexFor(scrollKey), vm.scrollOffsetFor(scrollKey)) }
    var restored by remember(scrollKey) { mutableStateOf(false) }
    val loaded = content !is LibraryContent.Loading
    // The list may be empty when first composed (process restart); apply the saved position once data exists.
    LaunchedEffect(scrollKey, loaded) {
        if (loaded && !restored) {
            gridState.scrollToItem(vm.scrollIndexFor(scrollKey), vm.scrollOffsetFor(scrollKey))
            restored = true
        }
    }
    LaunchedEffect(gridState, restored) {
        if (restored) {
            snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
                .collect { (index, offset) -> vm.saveScroll(scrollKey, index, offset) }
        }
    }
    // A new search term starts at the top of its results.
    LaunchedEffect(state.query) { if (state.searchActive) gridState.scrollToItem(0) }
    val visibleVideos: List<LibraryRules.VideoEntry> = when (content) {
        is LibraryContent.FolderVideos -> content.videos
        is LibraryContent.Search -> content.videos
        else -> emptyList()
    }

    Scaffold(
        containerColor = KumaColors.Navy,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { LibraryTopBar(vm, state, content, visibleVideos) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            // Grid adapts to the actual width (phones get 2 columns, tablets/foldables more)
            // instead of a fixed 2 columns on every screen size.
            val gridCells = if (state.grid) GridCells.Adaptive(minSize = 150.dp) else GridCells.Fixed(1)
            LazyVerticalGrid(
                columns = gridCells,
                state = gridState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (state.fileBusy) {
                    item(key = "busy", span = { GridItemSpan(maxLineSpan) }) { BusyBanner(state.progress) }
                }
                if (state.warnings.isNotEmpty()) {
                    items(state.warnings.size, key = { "w:$it" }, span = { GridItemSpan(maxLineSpan) }) { index ->
                        WarningRow(state.warnings[index])
                    }
                }
                if (state.loading && content !is LibraryContent.Loading) {
                    item(key = "updating", span = { GridItemSpan(maxLineSpan) }) { UpdatingRow() }
                }
                when (content) {
                    is LibraryContent.Loading -> item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 64.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                CircularProgressIndicator(color = KumaColors.Accent, modifier = Modifier.size(32.dp))
                                Text(stringResource(R.string.loading_library), color = KumaColors.Muted, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    is LibraryContent.NoRoots -> item(key = "noroots", span = { GridItemSpan(maxLineSpan) }) {
                        EmptyState(
                            title = stringResource(R.string.add_folder_title),
                            message = stringResource(R.string.add_folder_message),
                            action = { Button(onClick = { vm.pickFolder() }) { Text(stringResource(R.string.choose_folders)) } },
                        )
                    }
                    is LibraryContent.FolderMissing -> item(key = "missing", span = { GridItemSpan(maxLineSpan) }) {
                        EmptyState(stringResource(R.string.folder_not_found), stringResource(R.string.folder_not_found_message))
                    }
                    is LibraryContent.Folders -> {
                        if (content.items.isEmpty()) {
                            if (!state.loading) item(key = "nofolders", span = { GridItemSpan(maxLineSpan) }) {
                                EmptyState(
                                    stringResource(R.string.no_videos_found),
                                    stringResource(R.string.no_videos_found_message),
                                    action = { TextButton(onClick = { vm.showSettings() }) { Text(stringResource(R.string.open_settings)) } },
                                )
                            }
                        } else {
                            item(key = "h:folders", span = { GridItemSpan(maxLineSpan) }) {
                                SectionLabel(
                                    stringResource(R.string.section_folders_sorted, sortSummaryText(state.criterion, state.descending).uppercase()),
                                    Modifier.padding(top = 8.dp),
                                )
                            }
                            items(content.items, key = { "f:" + it.key }) { folder ->
                                FolderCard(folder, state.grid, null) { vm.openFolder(folder.key) }
                            }
                        }
                    }
                    is LibraryContent.FolderVideos -> {
                        if (content.videos.isEmpty()) {
                            if (!state.loading) item(key = "novideos", span = { GridItemSpan(maxLineSpan) }) {
                                EmptyState(stringResource(R.string.no_videos_here), stringResource(R.string.no_videos_here_message))
                            }
                        } else {
                            items(content.videos, key = { "v:" + it.uri }) { video ->
                                VideoItem(
                                    video, state, vm, dateFormat,
                                    subtitle = video.uri in state.subtitleUris,
                                    showFolder = false,
                                    onOpen = { vm.openVideo(video, content.videos) },
                                )
                            }
                        }
                    }
                    is LibraryContent.Search -> {
                        if (state.query.trim().isEmpty()) {
                            item(key = "prompt", span = { GridItemSpan(maxLineSpan) }) {
                                EmptyState(stringResource(R.string.search_library), stringResource(R.string.search_library_message))
                            }
                        } else if (content.folders.isEmpty() && content.videos.isEmpty()) {
                            if (!state.loading) item(key = "nomatch", span = { GridItemSpan(maxLineSpan) }) {
                                EmptyState(stringResource(R.string.no_matches), stringResource(R.string.no_matches_message, state.query.trim()))
                            }
                        } else {
                            if (content.folders.isNotEmpty()) {
                                item(key = "h:sf", span = { GridItemSpan(maxLineSpan) }) {
                                    SectionLabel(stringResource(R.string.section_folders_count, content.folders.size), Modifier.padding(top = 8.dp))
                                }
                                items(content.folders, key = { "f:" + it.key }) { folder ->
                                    FolderCard(folder, state.grid, content.matchCounts[folder.key]) { vm.openFolder(folder.key) }
                                }
                            }
                            if (content.videos.isNotEmpty()) {
                                item(key = "h:sv", span = { GridItemSpan(maxLineSpan) }) {
                                    SectionLabel(stringResource(R.string.section_videos_count, content.videos.size), Modifier.padding(top = 8.dp))
                                }
                                items(content.videos, key = { "v:" + it.uri }) { video ->
                                    VideoItem(
                                        video, state, vm, dateFormat,
                                        subtitle = video.uri in state.subtitleUris,
                                        showFolder = true,
                                        onOpen = { vm.openSearchResult(video) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

}

// ------------------------------------------------------------------------------------------- top bar

@Composable
private fun LibraryTopBar(
    vm: LibraryViewModel,
    state: LibraryUiState,
    content: LibraryContent,
    visibleVideos: List<LibraryRules.VideoEntry>,
) {
    Surface(
        color = KumaColors.Navy,
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                state.selectionMode -> SelectionBar(vm, state, visibleVideos)
                state.searchActive -> SearchBar(vm, state)
                else -> NormalBar(vm, state, content)
            }
        }
    }
}

@Composable
private fun RowScopeTitle(title: String, subtitle: String, modifier: Modifier) {
    Column(modifier.padding(horizontal = 8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = KumaColors.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotEmpty()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = KumaColors.Accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NormalBar(vm: LibraryViewModel, state: LibraryUiState, content: LibraryContent) {
    val inFolder = content is LibraryContent.FolderVideos
    if (inFolder) KumaIconButton("back", stringResource(R.string.back_to_folders), { vm.closeFolder() })
    val title = if (content is LibraryContent.FolderVideos) content.folder.displayName else stringResource(R.string.app_name)
    val subtitle = when (content) {
        is LibraryContent.FolderVideos -> stringResource(R.string.folder_video_count_header, content.videos.size)
        else -> stringResource(R.string.local_videos)
    }
    RowScopeTitle(title, subtitle, Modifier.weight(1f).padding(start = if (inFolder) 0.dp else 12.dp))
    KumaIconButton("search", stringResource(R.string.search_description), { vm.enterSearch() })
    KumaIconButton("sort", stringResource(R.string.layout_and_sort), { vm.showSortSheet() })
    KumaIconButton("settings", stringResource(R.string.library_settings), { vm.showSettings() })
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SearchBar(vm: LibraryViewModel, state: LibraryUiState) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    KumaIconButton("back", stringResource(R.string.close_search), { keyboard?.hide(); vm.exitSearch() })
    BasicTextField(
        value = state.query,
        onValueChange = { vm.setQuery(it) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = KumaColors.White),
        cursorBrush = SolidColor(KumaColors.Accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        modifier = Modifier.weight(1f).focusRequester(focus).padding(horizontal = 8.dp),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (state.query.isEmpty()) Text(stringResource(R.string.search_hint), color = KumaColors.Muted, style = MaterialTheme.typography.bodyLarge)
                inner()
            }
        },
    )
    if (state.query.isNotEmpty()) KumaIconButton("close", stringResource(R.string.clear_search_text), { vm.setQuery("") })
    KumaIconButton("sort", stringResource(R.string.layout_and_sort), { vm.showSortSheet() })
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SelectionBar(
    vm: LibraryViewModel,
    state: LibraryUiState,
    visibleVideos: List<LibraryRules.VideoEntry>,
) {
    val busy = state.fileBusy
    KumaIconButton("close", stringResource(R.string.clear_selection), { vm.clearSelection() }, enabled = !busy)
    RowScopeTitle(stringResource(R.string.selected_count, state.selection.size), if (busy) stringResource(R.string.working_caps) else "", Modifier.weight(1f))
    if (visibleVideos.isNotEmpty() && state.selection.size < visibleVideos.size) {
        TextButton(onClick = { vm.selectAll(visibleVideos) }, enabled = !busy) { Text(stringResource(R.string.select_all)) }
    }
    KumaIconButton("move", stringResource(R.string.move_selected), { vm.startMove(vm.selectedVideos()) }, enabled = !busy)
    KumaIconButton("delete", stringResource(R.string.delete_selected), { vm.requestDelete(vm.selectedVideos()) }, tint = KumaColors.Danger, enabled = !busy)
}

// ------------------------------------------------------------------------------------------- banners

@Composable
private fun BusyBanner(progress: String) {
    val workingLabel = stringResource(R.string.working_on_files)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(KumaColors.Panel).padding(14.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(progress.ifEmpty { workingLabel }, color = KumaColors.Accent, style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = KumaColors.Accent, trackColor = KumaColors.Outline)
    }
}

@Composable
private fun WarningRow(text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.Top) {
        KumaIcon("info", tint = KumaColors.Muted, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, color = KumaColors.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun UpdatingRow() {
    Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(color = KumaColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.updating_library), color = KumaColors.Muted, style = MaterialTheme.typography.labelMedium)
    }
}

// ------------------------------------------------------------------------------------------- items

@Composable
private fun FolderCard(folder: LibraryRules.FolderEntry, grid: Boolean, matches: Int?, onClick: () -> Unit) {
    val context = LocalContext.current
    val count = if (folder.directCount == 1) stringResource(R.string.video_one, 1) else stringResource(R.string.video_many, folder.directCount)
    val matchText = if (matches != null && matches != folder.directCount) {
        "  ·  " + (if (matches == 1) stringResource(R.string.match_one, 1) else stringResource(R.string.match_many, matches))
    } else ""
    val meta = count + matchText + "  ·  " + Formats.size(context, folder.totalBytes)
    val shape = RoundedCornerShape(16.dp)
    val base = Modifier.fillMaxWidth().clip(shape).background(KumaColors.Panel).clickable(onClick = onClick)
    if (grid) {
        Column(base.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FolderBadge()
            Text(folder.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = KumaColors.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(meta, style = MaterialTheme.typography.bodySmall, color = KumaColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    } else {
        Row(base.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            FolderBadge()
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(folder.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = KumaColors.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta, style = MaterialTheme.typography.bodySmall, color = KumaColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            KumaIcon("forward", tint = KumaColors.Muted, size = 20.dp)
        }
    }
}

@Composable
private fun FolderBadge() {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(KumaColors.AccentTint), contentAlignment = Alignment.Center) {
        KumaIcon("folder", size = 26.dp)
    }
}

@Composable
private fun VideoItem(
    video: LibraryRules.VideoEntry,
    state: LibraryUiState,
    vm: LibraryViewModel,
    dateFormat: DateFormat,
    subtitle: Boolean,
    showFolder: Boolean,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val isSelected = video.uri in state.selection
    val selectionMode = state.selectionMode
    val busy = state.fileBusy
    val meta = remember(video.uri, video.sizeBytes, video.lastModified, video.durationMs, showFolder) {
        val parts = ArrayList<String>()
        if (showFolder && video.parentName.isNotEmpty()) parts.add(video.parentName)
        if (video.durationMs > 0) parts.add(Formats.duration(video.durationMs))
        if (video.sizeBytes > 0) parts.add(Formatter.formatShortFileSize(context, video.sizeBytes))
        val date = Formats.date(dateFormat, video.lastModified)
        if (date.isNotEmpty()) parts.add(date)
        parts.joinToString("  ·  ")
    }
    val description = video.name + (if (isSelected) stringResource(R.string.selected_suffix) else "")
    val openLabel = stringResource(R.string.action_open)
    val toggleLabel = if (isSelected) stringResource(R.string.action_deselect) else stringResource(R.string.action_select)
    val moreLabel = stringResource(R.string.more_actions)
    val shape = RoundedCornerShape(16.dp)
    val background = if (isSelected) KumaColors.Selected else KumaColors.Panel
    val click = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(background)
        .combinedClickable(
            enabled = !busy,
            onClickLabel = if (selectionMode) toggleLabel else openLabel,
            onLongClickLabel = toggleLabel,
            onClick = { if (selectionMode) vm.toggleSelection(video) else onOpen() },
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.toggleSelection(video)
            },
        )
        .semantics(mergeDescendants = true) {
            contentDescription = description
            selected = isSelected
            customActions = listOf(
                CustomAccessibilityAction(toggleLabel) { vm.toggleSelection(video); true },
                CustomAccessibilityAction(moreLabel) { vm.showVideoMenu(video); true },
            )
        }

    if (state.grid) {
        Column(click.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                VideoThumbnail(video, vm.thumbnails, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)))
                if (selectionMode) {
                    SelectMark(isSelected, Modifier.align(Alignment.TopStart).padding(6.dp))
                } else {
                    MoreButton(video, vm, busy, Modifier.align(Alignment.TopEnd))
                }
            }
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text(video.name, style = MaterialTheme.typography.bodyMedium, color = KumaColors.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                MetaLine(meta, subtitle)
            }
        }
    } else {
        Row(click.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(selectionMode) { SelectMark(isSelected, Modifier.padding(end = 10.dp)) }
            VideoThumbnail(video, vm.thumbnails, Modifier.width(104.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(video.name, style = MaterialTheme.typography.bodyLarge, color = KumaColors.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                MetaLine(meta, subtitle)
            }
            if (!selectionMode) MoreButton(video, vm, busy, Modifier)
        }
    }
}

@Composable
private fun MetaLine(meta: String, subtitle: Boolean) {
    val subtitleLabel = stringResource(R.string.local_subtitle_available)
    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (subtitle) {
            Text(
                stringResource(R.string.sub_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = KumaColors.Accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(KumaColors.AccentTint)
                    .padding(horizontal = 5.dp, vertical = 1.dp)
                    .semantics { contentDescription = subtitleLabel },
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(meta, style = MaterialTheme.typography.bodySmall, color = KumaColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MoreButton(video: LibraryRules.VideoEntry, vm: LibraryViewModel, busy: Boolean, modifier: Modifier) {
    KumaIconButton("more", stringResource(R.string.more_actions_for, video.name), { vm.showVideoMenu(video) }, modifier, enabled = !busy)
}

@Composable
private fun SelectMark(checked: Boolean, modifier: Modifier) {
    Box(
        modifier
            .size(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (checked) KumaColors.Accent else KumaColors.Navy.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) KumaIcon("check", tint = KumaColors.Navy, size = 16.dp)
    }
}

@Composable
fun VideoThumbnail(video: LibraryRules.VideoEntry, store: ThumbnailStore, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(store.peek(video), video.uri, video.lastModified, video.sizeBytes) {
        if (value == null) value = store.load(video)
    }
    Box(modifier.background(KumaColors.Thumbnail), contentAlignment = Alignment.Center) {
        val ready = bitmap
        if (ready != null) {
            Image(bitmap = ready, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            KumaIcon("play", tint = KumaColors.Accent.copy(alpha = 0.7f), size = 24.dp)
        }
    }
}
