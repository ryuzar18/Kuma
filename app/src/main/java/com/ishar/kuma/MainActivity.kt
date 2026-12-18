package com.ishar.kuma

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Hosts the Compose UI and the few things only an Activity can do: pickers, player launch, toasts. */
class MainActivity : ComponentActivity() {
    private val vm: LibraryViewModel by viewModels()
    private val roundTripExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private lateinit var roundTrip: LibrarySubtitleRoundTrip

    override fun onCreate(savedInstanceState: Bundle?) {
        val navy = KumaColors.Navy.toArgb()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(navy),
            navigationBarStyle = SystemBarStyle.dark(navy),
        )
        super.onCreate(savedInstanceState)
        roundTrip = LibrarySubtitleRoundTrip(this, roundTripExecutor)
        roundTrip.restoreInstanceState(savedInstanceState)
        vm.videoChangedHook = { before, after -> roundTrip.onVideoChanged(before, after) }
        setContent { KumaTheme { KumaRoot(vm) } }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.effects.collect { handle(it) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onStart()
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    override fun onStop() {
        vm.onStop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        roundTrip.saveInstanceState(outState)
        vm.flushForSave()
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        vm.videoChangedHook = null
        roundTrip.close()
        roundTripExecutor.shutdownNow()
        super.onDestroy()
    }

    @Deprecated("Kept because LibrarySubtitleRoundTrip reports through the legacy result callback")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (roundTrip.handleActivityResult(requestCode, resultCode, data)) return
        when (requestCode) {
            LibraryViewModel.REQUEST_SUBTITLE -> vm.handleSubtitleResult(resultCode == RESULT_OK, data)
            LibraryViewModel.REQUEST_TREE, LibraryViewModel.REQUEST_UPGRADE ->
                vm.handleFolderResult(requestCode, resultCode == RESULT_OK, data)
        }
    }

    @Suppress("DEPRECATION")
    private fun handle(effect: UiEffect) {
        when (effect) {
            is UiEffect.Toast -> Toast.makeText(this, effect.text, Toast.LENGTH_LONG).show()
            is UiEffect.PickFolder -> try {
                startActivityForResult(folderPermissionIntent(null), LibraryViewModel.REQUEST_TREE)
            } catch (_: RuntimeException) {
                Toast.makeText(this, R.string.no_folder_picker, Toast.LENGTH_LONG).show()
            }
            is UiEffect.PickUpgrade -> try {
                startActivityForResult(folderPermissionIntent(effect.root), LibraryViewModel.REQUEST_UPGRADE)
            } catch (_: RuntimeException) {
                vm.onUpgradePickerUnavailable()
            }
            is UiEffect.PickSubtitle -> {
                val picker = Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                    .putExtra(
                        Intent.EXTRA_MIME_TYPES,
                        arrayOf("application/x-subrip", "text/vtt", "text/x-ssa", "text/plain"),
                    )
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    startActivityForResult(picker, LibraryViewModel.REQUEST_SUBTITLE)
                } catch (_: RuntimeException) {
                    vm.onSubtitlePickerUnavailable()
                }
            }
            is UiEffect.LaunchSubtitleHunter -> roundTrip.launch(effect.video)
            is UiEffect.OpenPlayer -> {
                val intent = Intent(this, PlayerActivity::class.java)
                    .putExtra("video_uri", effect.video.uri)
                    .putExtra("video_name", effect.video.name)
                    .putStringArrayListExtra("sidecar_uris", effect.sidecarUris)
                    .putStringArrayListExtra("sidecar_names", effect.sidecarNames)
                if (effect.queueId != null) intent.putExtra("playback_queue", effect.queueId)
                startActivity(intent)
            }
        }
    }

    private fun folderPermissionIntent(existingRoot: String?): Intent {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            .addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
            )
        if (existingRoot != null) picker.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse(existingRoot))
        return picker
    }
}
