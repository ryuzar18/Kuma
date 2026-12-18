package com.ishar.kuma

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Thumbnails for the Compose library.
 *
 * - Memory LRU in front of a small JPEG disk cache, so restarting the app does not re-decode every video.
 * - Decoding is a cancellable suspend call: a row that scrolls away stops waiting in the queue instead of
 *   being decoded for nobody (and, unlike a bounded reject-on-full queue, a row is never silently dropped).
 * - The frame is taken a little into the video, not at 0 ms, which is very often black.
 * - A failed file is remembered for the session so it is not retried on every scroll.
 * - Frames are grabbed by a dedicated headless mpv instance (vo=image), the same engine
 *   that plays the files: MediaMetadataRetriever could not deliver frames for the user's
 *   SAF files on his device, so it is no longer used. The player hands mpv the raw
 *   content:// URI string via loadfile, and the grabber does exactly the same.
 */
class ThumbnailStore(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.cacheDir, "thumbs-v1").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val decodePermits = Semaphore(2)
    private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // Headless mpv grabber: one shared instance, created lazily, used by one decode at a
    // time (grabLock covers creation, the whole grab, and destruction in close()).
    private val grabLock = Any()
    @Volatile private var thumbMpv: MPVLib? = null
    @Volatile private var closed = false
    @Volatile private var grabFileLoaded = false
    @Volatile private var grabEndFile = false
    @Volatile private var grabEndError = false
    @Volatile private var grabRestarts = 0

    private val grabObserver = object : MPVLib.EventObserver {
        override fun event(eventId: Int) {
            when (eventId) {
                MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> grabFileLoaded = true
                MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> grabRestarts++
                MPVLib.MpvEvent.MPV_EVENT_END_FILE -> grabEndFile = true
            }
        }

        override fun eventEndFile(reason: Int, error: Int) {
            // mpv end-file reasons: 0 EOF, 2 stop, 3 quit, 4 error, 5 redirect.
            if (reason == 4) grabEndError = true
            grabEndFile = true
        }
    }

    private val memory = object : LruCache<String, Bitmap>(memoryBudgetKb()) {
        override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount / 1024)
    }

    /** Set by the owner: duration learned during a fresh decode, at no extra file read. */
    var onDurationLearned: ((uri: String, durationMs: Long) -> Unit)? = null

    init {
        scope.launch {
            // Orphan temp files from a crashed write are never valid cache entries.
            dir.listFiles()?.forEach { if (it.name.endsWith(".tmp")) it.delete() }
            trimDisk()
        }
    }

    private fun memoryBudgetKb(): Int = (Runtime.getRuntime().maxMemory() / 1024 / 16).toInt().coerceIn(8 * 1024, 48 * 1024)

    private fun keyOf(video: LibraryRules.VideoEntry): String {
        val raw = "${video.uri}|${video.lastModified}|${video.sizeBytes}"
        val digest = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Instant lookup used for the first frame of a row; never blocks. */
    fun peek(video: LibraryRules.VideoEntry): ImageBitmap? {
        val hit = synchronized(memory) { memory.get(keyOf(video)) }
        return hit?.asImageBitmap()
    }

    suspend fun load(video: LibraryRules.VideoEntry): ImageBitmap? {
        val key = keyOf(video)
        synchronized(memory) { memory.get(key) }?.let { return it.asImageBitmap() }
        if (key in failed) return null
        val fromDisk = withContext(Dispatchers.IO) { readDisk(key) }
        if (fromDisk != null) {
            synchronized(memory) { memory.put(key, fromDisk) }
            return fromDisk.asImageBitmap()
        }
        val decoded = decodePermits.withPermit {
            runInterruptible(Dispatchers.IO) { decode(video.uri) }
        }
        if (decoded == null) {
            failed.add(key)
            return null
        }
        if (decoded.durationMs > 0 && video.durationMs <= 0) {
            onDurationLearned?.invoke(video.uri, decoded.durationMs)
        }
        synchronized(memory) { memory.put(key, decoded.bitmap) }
        scope.launch { writeDisk(key, decoded.bitmap); trimDisk() }
        return decoded.bitmap.asImageBitmap()
    }

    private class Decoded(val bitmap: Bitmap, val durationMs: Long)

    private fun readDisk(key: String): Bitmap? {
        val file = File(dir, "$key.jpg")
        if (!file.isFile) return null
        val bitmap = try { BitmapFactory.decodeFile(file.path) } catch (_: Exception) { null }
        if (bitmap == null) file.delete() else file.setLastModified(System.currentTimeMillis())
        return bitmap
    }

    private fun writeDisk(key: String, bitmap: Bitmap) {
        val temp = File(dir, "$key.tmp")
        try {
            FileOutputStream(temp).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out) }
            if (!temp.renameTo(File(dir, "$key.jpg"))) temp.delete()
        } catch (_: Exception) {
            temp.delete()
        }
    }

    private fun trimDisk() {
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= DISK_LIMIT_BYTES) return
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= DISK_TARGET_BYTES) break
            total -= file.length()
            file.delete()
        }
    }

    /**
     * Grabs one frame with the headless mpv instance: load the file paused, read the
     * duration property, seek (exact) to the frame-time position while paused — mpv
     * renders that frame and vo=image writes it as a JPEG — then decode the newest JPEG.
     * Any failure or the overall timeout returns null.
     */
    private fun decode(uri: String): Decoded? {
        synchronized(grabLock) {
            if (closed) return null
            val mpv = ensureThumbMpv() ?: return null
            val outDir = File(dir, "grab").apply { mkdirs() }
            try {
                outDir.listFiles()?.forEach { it.delete() }
                grabFileLoaded = false
                grabEndFile = false
                grabEndError = false
                grabRestarts = 0
                mpv.setPropertyString("vo-image-outdir", outDir.absolutePath)
                val deadline = System.currentTimeMillis() + GRAB_TIMEOUT_MS
                // Same hand-off as the player: the raw content:// URI string via loadfile.
                mpv.command(arrayOf("loadfile", uri))
                mpv.setPropertyBoolean("pause", true)
                // Success needs FILE_LOADED itself; a stale plain end-file (e.g. the
                // previous grab's stop) must not fail this load — only an error end can.
                if (!await(deadline) { grabFileLoaded || grabEndError }) return null
                if (!grabFileLoaded) return null
                val durationMs = ((mpv.getPropertyDouble("duration") ?: 0.0) * 1000).toLong()
                val targetSec = frameTimeUs(durationMs) / 1_000_000.0
                var frame: File? = null
                if (targetSec > 0.05) {
                    // Park the load-position frame outside the *.jpg glob so the frame
                    // found after the seek is unambiguously the seek target frame; it
                    // stays as a fallback if the seek renders nothing.
                    val parked = newestJpeg(outDir)?.let { first ->
                        val keep = File(outDir, "first.frame")
                        if (first.renameTo(keep)) keep else first
                    }
                    val restartsBefore = grabRestarts
                    mpv.command(arrayOf("seek", String.format(Locale.ROOT, "%.3f", targetSec), "absolute+exact"))
                    await(deadline) { grabRestarts > restartsBefore || grabEndFile }
                    frame = awaitFrame(outDir, deadline) ?: parked
                } else {
                    frame = awaitFrame(outDir, deadline)
                }
                val bitmap = frame?.let { decodeScaledFile(it) } ?: return null
                return Decoded(bitmap, durationMs)
            } catch (t: Throwable) {
                if (t is InterruptedException) Thread.currentThread().interrupt()
                return null
            } finally {
                try { mpv.command(arrayOf("stop")) } catch (_: Throwable) { }
                // Drain the stop's own end-file event while still holding grabLock, so
                // it cannot land inside the next grab and be mistaken for its result.
                val drainDeadline = System.currentTimeMillis() + 1_000
                while (!grabEndFile && System.currentTimeMillis() < drainDeadline) {
                    try { Thread.sleep(10) } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
                grabEndFile = false
                grabEndError = false
                outDir.listFiles()?.forEach { it.delete() }
            }
        }
    }

    /** Creates the shared headless mpv instance on first use. Caller holds grabLock. */
    private fun ensureThumbMpv(): MPVLib? {
        thumbMpv?.let { return it }
        if (closed) return null
        val created = (try { MPVLib.create(app) } catch (_: Throwable) { null }) ?: return null
        return try {
            created.setOptionString("vo", "image")
            created.setOptionString("vo-image-format", "jpeg")
            created.setOptionString("vo-image-jpeg-quality", "90")
            created.setOptionString("ao", "null")
            created.setOptionString("aid", "no")
            created.setOptionString("sid", "no")
            created.setOptionString("sub-auto", "no")
            // Same decoder path as the player, so codec coverage matches playback.
            created.setOptionString("hwdec", "mediacodec-copy")
            created.setOptionString("input-default-bindings", "no")
            created.setOptionString("input-vo-keyboard", "no")
            created.setOptionString("save-position-on-quit", "no")
            created.addObserver(grabObserver)
            created.init()
            thumbMpv = created
            created
        } catch (_: Throwable) {
            try { created.destroy() } catch (_: Throwable) { }
            null
        }
    }

    private fun await(deadlineMs: Long, condition: () -> Boolean): Boolean {
        while (System.currentTimeMillis() < deadlineMs) {
            if (condition()) return true
            Thread.sleep(25)
        }
        return condition()
    }

    private fun newestJpeg(outDir: File): File? =
        outDir.listFiles { f -> f.isFile && f.extension == "jpg" }?.maxByOrNull { it.lastModified() }

    /** Polls until a written JPEG is complete (size stable across two polls). */
    private fun awaitFrame(outDir: File, deadlineMs: Long): File? {
        var last: File? = null
        var lastLength = -1L
        while (System.currentTimeMillis() < deadlineMs) {
            val candidate = newestJpeg(outDir)
            if (candidate != null && candidate.length() > 0) {
                if (candidate == last && candidate.length() == lastLength) return candidate
                last = candidate
                lastLength = candidate.length()
            }
            Thread.sleep(50)
        }
        return last?.takeIf { it.length() > 0 }
    }

    /** Decodes a full-size frame JPEG and scales it into the WIDTH x HEIGHT box (never up). */
    private fun decodeScaledFile(frame: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(frame.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= WIDTH && bounds.outHeight / (sample * 2) >= HEIGHT) sample *= 2
        val source = BitmapFactory.decodeFile(frame.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val scale = minOf(1f, minOf(WIDTH / source.width.toFloat(), HEIGHT / source.height.toFloat()))
        if (scale >= 1f) return source
        var small: Bitmap? = null
        try {
            small = Bitmap.createScaledBitmap(
                source,
                maxOf(1, Math.round(source.width * scale)),
                maxOf(1, Math.round(source.height * scale)),
                true,
            )
        } finally {
            if (source !== small && !source.isRecycled) source.recycle()
        }
        return small
    }

    /** About 10% into the video, clamped to 1..60 s and never past the midpoint of short clips. */
    private fun frameTimeUs(durationMs: Long): Long {
        if (durationMs <= 0L) return 0L
        return minOf((durationMs * 100L).coerceIn(1_000_000L, 60_000_000L), durationMs * 500L)
    }

    /** Deletes the whole disk + memory thumbnail cache (Settings action). */
    fun clearCache() {
        synchronized(memory) { memory.evictAll() }
        failed.clear()
        scope.launch { dir.listFiles()?.forEach { it.delete() } }
    }

    /** Current disk cache size in bytes, for Settings display. */
    suspend fun diskCacheBytes(): Long = withContext(Dispatchers.IO) {
        dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun close() {
        closed = true
        scope.cancel()
        synchronized(memory) { memory.evictAll() }
        synchronized(grabLock) {
            thumbMpv?.let { mpv ->
                try { mpv.removeObserver(grabObserver) } catch (_: Throwable) { }
                try { mpv.destroy() } catch (_: Throwable) { }
            }
            thumbMpv = null
        }
    }

    private companion object {
        const val WIDTH = 320
        const val HEIGHT = 180
        const val GRAB_TIMEOUT_MS = 20_000L
        const val DISK_LIMIT_BYTES = 96L * 1024 * 1024
        const val DISK_TARGET_BYTES = 64L * 1024 * 1024
    }
}
