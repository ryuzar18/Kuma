@file:OptIn(ExperimentalMaterial3Api::class)

package com.ishar.kuma

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(vm: LibraryViewModel, state: LibraryUiState) {
    val context = LocalContext.current
    val version = remember {
        try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
    }
    val noticeOne = stringResource(R.string.third_party_notices)
    val noticeTwo = stringResource(R.string.apache_license)
    Scaffold(
        containerColor = KumaColors.Navy,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Surface(
                color = KumaColors.Navy,
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            ) {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    KumaIconButton("back", stringResource(R.string.back_to_library), { vm.showLibrary() })
                    Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = KumaColors.White)
                }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "h:folders") { SectionLabel(stringResource(R.string.section_library_folders)) }
            item(key = "add") {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(KumaColors.Panel),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ActionRow("plus", stringResource(R.string.add_library_folder), enabled = !state.fileBusy) { vm.pickFolder() }
                }
            }
            items(state.roots, key = { "r:$it" }) { root -> RootCard(vm, state, root) }
            item(key = "h:display") { SectionLabel(stringResource(R.string.section_display), Modifier.padding(top = 12.dp)) }
            item(key = "layout") {
                Box(Modifier.clip(RoundedCornerShape(16.dp)).background(KumaColors.Panel)) {
                    ActionRow(
                        if (state.grid) "list" else "grid",
                        stringResource(if (state.grid) R.string.display_list else R.string.display_grid),
                        subtitle = stringResource(R.string.display_layout_subtitle),
                    ) { vm.setLayout(!state.grid) }
                }
            }
            item(key = "sort") {
                Box(Modifier.clip(RoundedCornerShape(16.dp)).background(KumaColors.Panel)) {
                    ActionRow("sort", stringResource(R.string.sort_and_layout), subtitle = sortSummaryText(state.criterion, state.descending)) { vm.showSortSheet() }
                }
            }
            item(key = "h:thumbs") { SectionLabel(stringResource(R.string.section_thumbnails), Modifier.padding(top = 12.dp)) }
            item(key = "thumbs") { ThumbnailCacheRow(vm) }
            item(key = "h:enhance") { SectionLabel(stringResource(R.string.section_enhancement), Modifier.padding(top = 12.dp)) }
            item(key = "shader") { ShaderRow() }
            item(key = "h:legal") { SectionLabel(stringResource(R.string.section_notices), Modifier.padding(top = 12.dp)) }
            item(key = "notice1") {
                Box(Modifier.clip(RoundedCornerShape(16.dp)).background(KumaColors.Panel)) {
                    ActionRow("info", noticeOne) { vm.showNotice(noticeOne, "third-party-notices.txt") }
                }
            }
            item(key = "notice2") {
                Box(Modifier.clip(RoundedCornerShape(16.dp)).background(KumaColors.Panel)) {
                    ActionRow("info", noticeTwo) { vm.showNotice(noticeTwo, "LICENSE-Apache-2.0.txt") }
                }
            }
            item(key = "h:about") { SectionLabel(stringResource(R.string.section_about), Modifier.padding(top = 12.dp)) }
            item(key = "version") {
                Text(
                    stringResource(R.string.about_version, version),
                    color = KumaColors.Muted,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun RootCard(vm: LibraryViewModel, state: LibraryUiState, root: String) {
    val status by produceState<LibraryAccessManager.RootStatus?>(null, root, state.statusVersion) {
        value = null
        value = vm.inspectRoot(root)
    }
    val result = status
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(KumaColors.Panel).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column {
            Text(
                Formats.rootTitle(context, root),
                style = MaterialTheme.typography.titleMedium,
                color = KumaColors.White,
                maxLines = 2,
            )
            Text(Formats.rootSubtitle(context, root), style = MaterialTheme.typography.bodySmall, color = KumaColors.Muted)
        }
        Text(
            result?.message() ?: stringResource(R.string.checking),
            style = MaterialTheme.typography.bodyMedium,
            color = when {
                result == null -> KumaColors.Muted
                result.writable() -> KumaColors.Accent
                result.readable() -> KumaColors.Muted
                else -> KumaColors.Danger
            },
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (result != null && !result.writable()) {
                OutlinedButton(onClick = { vm.requestWriteAccess(root) }, enabled = !state.fileBusy, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.enable_file_changes))
                }
            } else {
                Box(Modifier.weight(1f))
            }
            TextButton(onClick = { vm.requestRemoveRoot(root) }, enabled = !state.fileBusy) {
                Text(stringResource(R.string.remove), color = KumaColors.Danger)
            }
        }
    }
}

@Composable
private fun ShaderRow() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PlayerActivity.SHADER_PREFS, android.content.Context.MODE_PRIVATE) }
    var mode by remember { mutableStateOf(prefs.getString(PlayerActivity.SHADER_KEY, PlayerActivity.SHADER_AUTO) ?: PlayerActivity.SHADER_AUTO) }
    var showDialog by remember { mutableStateOf(false) }
    val options = listOf(
        PlayerActivity.SHADER_AUTO to stringResource(R.string.shader_auto),
        PlayerActivity.SHADER_OFF to stringResource(R.string.shader_off),
        PlayerActivity.SHADER_FSRCNNX to stringResource(R.string.shader_fsrcnnx),
        PlayerActivity.SHADER_ANIME4K to stringResource(R.string.shader_anime4k),
        PlayerActivity.SHADER_ANIME4K_VL to stringResource(R.string.shader_anime4k_quality),
    )
    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(KumaColors.Panel)) {
        ActionRow(
            "shader",
            stringResource(R.string.shader_title),
            subtitle = stringResource(R.string.shader_subtitle) + " · " + options.firstOrNull { it.first == mode }?.second.orEmpty(),
        ) { showDialog = true }
    }
    if (showDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.shader_title)) },
            text = {
                Column {
                    options.forEach { (value, label) ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(if (value == mode) KumaColors.Selected else androidx.compose.ui.graphics.Color.Transparent)
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(
                                selected = value == mode,
                                onClick = {
                                    prefs.edit().putString(PlayerActivity.SHADER_KEY, value).apply()
                                    mode = value
                                    showDialog = false
                                },
                            )
                            Text(label, color = KumaColors.White, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun ThumbnailCacheRow(vm: LibraryViewModel) {
    val context = LocalContext.current
    var version by remember { mutableStateOf(0) }
    val bytes by produceState(0L, version) { value = vm.thumbnailCacheBytes() }
    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(KumaColors.Panel)) {
        ActionRow(
            "delete",
            stringResource(R.string.clear_thumbnail_cache),
            subtitle = stringResource(R.string.thumbnail_cache_size, android.text.format.Formatter.formatShortFileSize(context, bytes)),
        ) { vm.clearThumbnailCache(); version++ }
    }
}
