@file:OptIn(ExperimentalMaterial3Api::class)

package com.ishar.kuma

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat

@Composable
fun DialogHost(vm: LibraryViewModel, state: LibraryUiState) {
    val context = LocalContext.current
    when (val dialog = state.dialog) {
        null -> Unit
        is UiDialog.SortSheet -> SortSheet(vm, state)
        is UiDialog.Move -> state.move?.let { MoveSheet(vm, it) }
        is UiDialog.VideoMenu -> VideoMenuSheet(vm, dialog.video)
        is UiDialog.Rename -> RenameDialog(vm, dialog.video)
        is UiDialog.Details -> DetailsDialog(vm, dialog)
        is UiDialog.ConfirmDelete -> DeleteDialog(vm, dialog.videos)
        is UiDialog.ConfirmRemoveRoot -> AlertDialog(
            onDismissRequest = { vm.dismissDialog() },
            containerColor = KumaColors.PanelHigh,
            title = { Text(stringResource(R.string.remove_folder_title)) },
            text = { Text(stringResource(R.string.remove_folder_message, Formats.rootTitle(context, dialog.root))) },
            confirmButton = { TextButton(onClick = { vm.removeRoot(dialog.root) }) { Text(stringResource(R.string.remove_folder), color = KumaColors.Danger) } },
            dismissButton = { TextButton(onClick = { vm.dismissDialog() }) { Text(stringResource(R.string.keep)) } },
        )
        is UiDialog.ChooseAccessRoot -> AlertDialog(
            onDismissRequest = { vm.dismissDialog() },
            containerColor = KumaColors.PanelHigh,
            title = { Text(stringResource(R.string.enable_file_changes)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.choose_access_root_message), color = KumaColors.Muted)
                    Spacer(Modifier.height(8.dp))
                    for (root in dialog.roots) {
                        ActionRow("folder", Formats.rootTitle(context, root), subtitle = Formats.rootSubtitle(context, root)) { vm.chooseAccessRootFromDialog(root) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { vm.dismissDialog() }) { Text(stringResource(R.string.cancel)) } },
        )
        is UiDialog.Message -> AlertDialog(
            onDismissRequest = { vm.dismissDialog() },
            containerColor = KumaColors.PanelHigh,
            title = { Text(dialog.title) },
            text = { Text(dialog.text, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { vm.dismissDialog() }) { Text(stringResource(R.string.ok)) } },
        )
        is UiDialog.Notice -> NoticeDialog(vm, dialog)
        is UiDialog.OperationErrors -> ErrorsDialog(vm, dialog)
    }
}

// ------------------------------------------------------------------------------------------- sort & layout

@Composable
private fun SortSheet(vm: LibraryViewModel, state: LibraryUiState) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = { vm.dismissDialog() }, sheetState = sheetState, containerColor = KumaColors.Surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            SectionLabel(stringResource(R.string.layout))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !state.grid, onClick = { vm.setLayout(false) }, label = { Text(stringResource(R.string.list)) },
                    leadingIcon = { KumaIcon("list", size = 18.dp) })
                FilterChip(selected = state.grid, onClick = { vm.setLayout(true) }, label = { Text(stringResource(R.string.grid)) },
                    leadingIcon = { KumaIcon("grid", size = 18.dp) })
            }
            Spacer(Modifier.height(12.dp))
            SectionLabel(stringResource(R.string.sort_by))
            Column(Modifier.selectableGroup()) {
                for (criterion in LibraryViewRules.Criterion.values()) {
                    Row(
                        Modifier.fillMaxWidth().height(48.dp)
                            .selectable(selected = state.criterion == criterion, role = Role.RadioButton, onClick = { vm.setCriterion(criterion) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = state.criterion == criterion, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(Formats.criterionTitleRes(criterion)), color = KumaColors.White)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SectionLabel(stringResource(R.string.direction))
            val (ascending, descending) = when (state.criterion) {
                LibraryViewRules.Criterion.LAST_MODIFIED -> stringResource(R.string.sort_oldest) to stringResource(R.string.sort_newest)
                LibraryViewRules.Criterion.SIZE -> stringResource(R.string.sort_smallest) to stringResource(R.string.sort_largest)
                else -> stringResource(R.string.sort_az) to stringResource(R.string.sort_za)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !state.descending, onClick = { vm.setDescending(false) }, label = { Text(ascending) })
                FilterChip(selected = state.descending, onClick = { vm.setDescending(true) }, label = { Text(descending) })
            }
        }
    }
}

// ------------------------------------------------------------------------------------------- video menu

@Composable
private fun VideoHeader(vm: LibraryViewModel, video: LibraryRules.VideoEntry) {
    val context = LocalContext.current
    val format = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val meta = remember(video.uri) {
        listOfNotNull(
            if (video.sizeBytes > 0) Formats.size(context, video.sizeBytes) else null,
            Formats.date(format, video.lastModified).ifEmpty { null },
        ).joinToString("  ·  ")
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        VideoThumbnail(video, vm.thumbnails, Modifier.width(96.dp).height(54.dp).clip(RoundedCornerShape(10.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(video.name, style = MaterialTheme.typography.titleMedium, color = KumaColors.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = KumaColors.Muted)
        }
    }
}

@Composable
private fun VideoMenuSheet(vm: LibraryViewModel, video: LibraryRules.VideoEntry) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = { vm.dismissDialog() }, sheetState = sheetState, containerColor = KumaColors.Surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            VideoHeader(vm, video)
            SectionLabel(stringResource(R.string.section_file))
            ActionRow("rename", stringResource(R.string.rename)) { vm.requestRename(video) }
            ActionRow("info", stringResource(R.string.details)) { vm.showDetails(video) }
            SectionLabel(stringResource(R.string.section_subtitles, vm.subtitleState(video)), Modifier.padding(top = 8.dp))
            ActionRow("subtitles", stringResource(R.string.change_subtitle)) { vm.dismissDialog(); vm.chooseSubtitleFile(video) }
            ActionRow("off", stringResource(R.string.turn_subtitles_off)) { vm.dismissDialog(); vm.turnSubtitlesOff(video) }
            ActionRow("close", stringResource(R.string.forget_subtitle)) { vm.dismissDialog(); vm.forgetSubtitle(video) }
            ActionRow("search", stringResource(R.string.search_subtitle_hunter)) { vm.dismissDialog(); vm.searchSubtitleApp(video) }
            SectionLabel(stringResource(R.string.section_organize), Modifier.padding(top = 8.dp))
            ActionRow("move", stringResource(R.string.move)) { vm.dismissDialog(); vm.startMove(listOf(video)) }
            SectionLabel(stringResource(R.string.section_delete), Modifier.padding(top = 8.dp), color = KumaColors.Danger)
            ActionRow("delete", stringResource(R.string.delete), danger = true) { vm.requestDelete(listOf(video)) }
        }
    }
}

@Composable
private fun RenameDialog(vm: LibraryViewModel, video: LibraryRules.VideoEntry) {
    val stemEnd = video.name.lastIndexOf('.').let { if (it > 0) it else video.name.length }
    var field by remember { mutableStateOf(TextFieldValue(video.name, TextRange(0, stemEnd))) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        containerColor = KumaColors.PanelHigh,
        title = { Text(stringResource(R.string.rename_video_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.rename_hint), color = KumaColors.Muted, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = field,
                    onValueChange = { field = it; error = null },
                    singleLine = true,
                    isError = error != null,
                    supportingText = { error?.let { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val problem = vm.validateRename(field.text)
                if (problem != null) error = problem else vm.confirmRename(video, field.text)
            }) { Text(stringResource(R.string.rename)) }
        },
        dismissButton = { TextButton(onClick = { vm.dismissDialog() }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun DetailsDialog(vm: LibraryViewModel, dialog: UiDialog.Details) {
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        containerColor = KumaColors.PanelHigh,
        title = { Text(stringResource(R.string.video_details_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(dialog.video.name, fontWeight = FontWeight.Bold, color = KumaColors.White, maxLines = 4, overflow = TextOverflow.Ellipsis)
                val text = dialog.text
                if (text == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = KumaColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.reading_metadata), color = KumaColors.Muted)
                    }
                } else {
                    SelectionContainer { Text(text, color = KumaColors.White) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.dismissDialog() }) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun DeleteDialog(vm: LibraryViewModel, videos: List<LibraryRules.VideoEntry>) {
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        containerColor = KumaColors.PanelHigh,
        title = { Text(if (videos.size == 1) stringResource(R.string.delete_one_title) else stringResource(R.string.delete_many_title, videos.size)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.delete_message), color = KumaColors.White)
                val more = if (videos.size > 12) "\n" + stringResource(R.string.and_more, videos.size - 12) else ""
                val shown = videos.take(12).joinToString("\n") { it.name } + more
                Text(shown, color = KumaColors.Muted, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { vm.confirmDelete(videos) }) { Text(stringResource(R.string.delete_files), color = KumaColors.Danger) } },
        dismissButton = { TextButton(onClick = { vm.dismissDialog() }) { Text(stringResource(R.string.keep_files)) } },
    )
}

@Composable
private fun NoticeDialog(vm: LibraryViewModel, dialog: UiDialog.Notice) {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.notice_unavailable)
    val text by produceState<String?>(null, dialog.asset) {
        value = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                context.assets.open(dialog.asset).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        } catch (_: Exception) {
            unavailable
        }
    }
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        containerColor = KumaColors.PanelHigh,
        title = { Text(dialog.title) },
        text = {
            Box(Modifier.verticalScroll(rememberScrollState())) {
                SelectionContainer { Text(text ?: stringResource(R.string.loading), color = KumaColors.White, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { vm.dismissDialog() }) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun ErrorsDialog(vm: LibraryViewModel, dialog: UiDialog.OperationErrors) {
    var expanded by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        containerColor = KumaColors.PanelHigh,
        title = { Text(stringResource(R.string.file_actions_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(dialog.summary, color = KumaColors.Accent, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (dialog.uncertain) stringResource(R.string.errors_uncertain) else stringResource(R.string.errors_blocked),
                    color = KumaColors.White,
                )
                if (dialog.rootsToEnable.isNotEmpty()) {
                    Text(
                        stringResource(R.string.errors_enable_hint),
                        color = KumaColors.Muted, style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) stringResource(R.string.hide_file_details) else stringResource(R.string.show_file_details)) }
                if (expanded) {
                    SelectionContainer {
                        Text(
                            dialog.errors.joinToString("\n\n") + if (dialog.truncated) "\n\n" + stringResource(R.string.first_20_issues) else "",
                            color = KumaColors.Muted, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (dialog.rootsToEnable.isNotEmpty()) {
                Button(onClick = { vm.enableAccessFromErrors(dialog.rootsToEnable) }) { Text(stringResource(R.string.enable_file_changes)) }
            } else {
                TextButton(onClick = { vm.dismissDialog() }) { Text(stringResource(R.string.review_files)) }
            }
        },
        dismissButton = {
            if (dialog.rootsToEnable.isNotEmpty()) TextButton(onClick = { vm.dismissDialog() }) { Text(stringResource(R.string.review_files)) }
        },
    )
}

// ------------------------------------------------------------------------------------------- move

@Composable
private fun MoveSheet(vm: LibraryViewModel, m: MoveUiState) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val here = vm.moveFind(m, m.current)
    val confirm = m.confirm
    val libraryFolder = stringResource(R.string.library_folder)
    val sources = m.videos.map { if (it.parentName.isEmpty()) libraryFolder else it.parentName }.distinct()
    val countText = if (m.videos.size == 1) stringResource(R.string.video_one, 1) else stringResource(R.string.video_many, m.videos.size)
    val sourceText = stringResource(R.string.move_from, countText, if (sources.size == 1) sources[0] else stringResource(R.string.multiple_folders))

    ModalBottomSheet(onDismissRequest = { vm.moveCancel() }, sheetState = sheetState, containerColor = KumaColors.Surface) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 20.dp)) {
            if (confirm != null) {
                Text(stringResource(R.string.confirm_move), style = MaterialTheme.typography.titleLarge, color = KumaColors.White)
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.move_confirm_message, countText, vm.moveDestinationPath(m, confirm)),
                    color = KumaColors.White,
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { vm.moveBackFromConfirm() }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.back)) }
                    Button(onClick = { vm.moveConfirm() }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.move)) }
                }
            } else {
                Text(stringResource(R.string.move_destination), style = MaterialTheme.typography.titleLarge, color = KumaColors.White)
                Text(sourceText, style = MaterialTheme.typography.bodySmall, color = KumaColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Breadcrumbs(vm, m, here)
                Text(
                    if (here == null) stringResource(R.string.choose_destination) else stringResource(R.string.move_selected_in, m.videos.size, here.name),
                    color = KumaColors.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    val targets = vm.moveDirectoriesAt(m, m.current)
                    when {
                        m.loading -> Text(stringResource(R.string.loading_folders), color = KumaColors.Muted, modifier = Modifier.padding(12.dp))
                        targets.isEmpty() -> Text(stringResource(R.string.no_folders), color = KumaColors.Muted, modifier = Modifier.padding(12.dp))
                        else -> for (item in targets) {
                            val reason = vm.moveStructuralReason(m, item)
                            ActionRow(
                                icon = "folder",
                                title = item.name,
                                subtitle = reason?.let { stringResource(shortReasonRes(it)) },
                            ) { vm.moveBrowse(item.uri) }
                        }
                    }
                }
                if (m.checking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = KumaColors.Accent)
                if (m.status != null) Text(m.status, color = if (m.needsAccess) KumaColors.Danger else KumaColors.Muted, modifier = Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(12.dp))
                if (m.needsAccess) {
                    OutlinedButton(onClick = { vm.moveEnableAccess() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.enable_file_changes)) }
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = { vm.moveCheck() },
                    enabled = here != null && vm.moveStructuralReason(m, here) == null && !m.checking,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text(stringResource(R.string.move_here)) }
                TextButton(onClick = { vm.moveCancel() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

@androidx.annotation.StringRes
private fun shortReasonRes(reason: MoveReason): Int = when (reason) {
    MoveReason.CONFLICT -> R.string.reason_conflict
    MoveReason.SOURCE -> R.string.reason_source
    else -> R.string.reason_unavailable
}

@Composable
private fun Breadcrumbs(vm: LibraryViewModel, m: MoveUiState, here: VideoRepository.DirectorySnapshot?) {
    val trail = ArrayList<VideoRepository.DirectorySnapshot>()
    val seen = HashSet<String>()
    var cursor = here
    while (cursor != null && trail.size < 64 && seen.add(cursor.uri)) {
        trail.add(cursor)
        cursor = vm.moveFind(m, cursor.parent)
    }
    trail.reverse()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { vm.moveBrowse(null) }) { Text(stringResource(R.string.library_roots)) }
        for (step in trail) {
            Text("/", color = KumaColors.Muted)
            TextButton(onClick = { vm.moveBrowse(step.uri) }) { Text(step.name, maxLines = 1) }
        }
    }
}
