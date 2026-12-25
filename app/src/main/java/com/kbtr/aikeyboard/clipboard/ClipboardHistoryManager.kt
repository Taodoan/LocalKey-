package com.kbtr.aikeyboard.clipboard

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.kbtr.aikeyboard.data.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

enum class ClipboardEntryType {
    TEXT,
    IMAGE,
}

data class ClipboardEntry(
    val id: String,
    val type: ClipboardEntryType,
    val text: String? = null,
    val imageFilePath: String? = null,
    val mimeType: String = "text/plain",
    val createdAtMs: Long,
    val sourceLabel: String = "",
    val dedupeKey: String = "",
    val sourceFingerprint: String = "",
)

private val SCREENSHOT_KEYWORDS = listOf(
    "screenshot",
    "screen_shot",
    "screen-shot",
    "screencapture",
    "screen_capture",
    "chụp màn hình",
    "chup man hinh",
    "ảnh chụp",
    "anh chup",
    "截屏",
    "截图",
    "스크린샷",
    "スクリーンショット",
    "captures d'écran",
)

internal fun isScreenshotMedia(
    displayName: String,
    relativePath: String,
    bucketName: String,
): Boolean {
    val haystacks = listOf(displayName, relativePath, bucketName)
    return haystacks.any { raw ->
        val lower = raw.lowercase()
        SCREENSHOT_KEYWORDS.any { kw -> lower.contains(kw) }
    }
}

internal fun normalizeMediaTimestampMs(
    rawDateAdded: Long,
    rawDateModified: Long,
    fallbackNowMs: Long,
): Long {
    fun toMs(v: Long): Long = when {
        v <= 0L -> 0L
        v > 10_000_000_000L -> v
        else -> v * 1000L
    }
    val best = maxOf(toMs(rawDateAdded), toMs(rawDateModified))
    return if (best > 0L) best else fallbackNowMs
}

object QuickClipboardChipPolicy {
    const val MAX_AGE_MS = 3 * 60 * 1000L
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun selectCandidate(
        entries: List<ClipboardEntry>,
        enabled: Boolean,
        isPasswordField: Boolean,
        allowImages: Boolean,
        isCustomizeMode: Boolean,
        dismissedEntryId: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): ClipboardEntry? {
        if (!enabled || isPasswordField || isCustomizeMode) return null
        return entries.firstOrNull { entry ->
            entry.id != dismissedEntryId &&
                (allowImages || entry.type == ClipboardEntryType.TEXT) &&
                (nowMs - entry.createdAtMs) in 0..MAX_AGE_MS
        }
    }

    fun formatChipLabel(entry: ClipboardEntry): String {
        return when (entry.type) {
            ClipboardEntryType.IMAGE -> entry.sourceLabel.ifBlank { "Ảnh chụp màn hình" }
            ClipboardEntryType.TEXT -> {
                entry.text.orEmpty()
                    .replace(WHITESPACE_REGEX, " ")
                    .trim()
                    .take(48)
            }
        }
    }
}

/**
 * Pure Kotlin clipboard policy store (zero Android dependencies for unit testing).
 * Enforces max items (default 10), TTL expiration (default 10 minutes), and deduplication.
 */
class ClipboardHistoryStore(
    val maxItems: Int = 10,
    val ttlMs: Long = 10 * 60 * 1000L,
) {
    private val items = mutableListOf<ClipboardEntry>()
    private val dismissedFingerprints = LinkedHashMap<String, Long>()

    private fun recordDismissedLocked(fingerprint: String, nowMs: Long = System.currentTimeMillis()) {
        if (fingerprint.isBlank()) return
        dismissedFingerprints.remove(fingerprint)
        dismissedFingerprints[fingerprint] = nowMs
        while (dismissedFingerprints.size > MAX_DISMISSED) {
            val eldest = dismissedFingerprints.entries.iterator()
            if (eldest.hasNext()) {
                eldest.next()
                eldest.remove()
            } else {
                break
            }
        }
    }

    fun snapshot(nowMs: Long = System.currentTimeMillis()): List<ClipboardEntry> {
        pruneExpired(nowMs)
        return items.toList()
    }

    /**
     * Adds an entry at the top (or bumps duplicate to top) and returns any expired/evicted entries
     * whose backing files should be cleaned up from disk.
     */
    @Synchronized
    fun addOrBump(entry: ClipboardEntry, nowMs: Long = System.currentTimeMillis()): List<ClipboardEntry> {
        val removed = mutableListOf<ClipboardEntry>()
        if (nowMs - entry.createdAtMs >= ttlMs) {
            return listOf(entry)
        }
        removed.addAll(pruneExpiredInternal(nowMs))

        val key = entry.dedupeKey.ifBlank {
            if (entry.type == ClipboardEntryType.TEXT) "t:${entry.text.orEmpty()}" else "i:${entry.imageFilePath.orEmpty()}"
        }
        val existingIdx = items.indexOfFirst { it.dedupeKey == key }
        if (existingIdx != -1) {
            val prev = items.removeAt(existingIdx)
            if (prev.imageFilePath != null && prev.imageFilePath != entry.imageFilePath) {
                removed.add(prev)
            }
        }
        items.add(0, entry.copy(dedupeKey = key))
        items.sortByDescending { it.createdAtMs }
        while (items.size > maxItems) {
            removed.add(items.removeAt(items.lastIndex))
        }
        return removed
    }

    @Synchronized
    fun pruneExpired(nowMs: Long = System.currentTimeMillis()): List<ClipboardEntry> {
        return pruneExpiredInternal(nowMs)
    }

    private fun pruneExpiredInternal(nowMs: Long): List<ClipboardEntry> {
        val expired = items.filter { nowMs - it.createdAtMs >= ttlMs }
        if (expired.isNotEmpty()) {
            items.removeAll(expired.toSet())
        }
        return expired
    }

    @Synchronized
    fun deleteById(id: String): ClipboardEntry? {
        val idx = items.indexOfFirst { it.id == id }
        if (idx == -1) return null
        val removed = items.removeAt(idx)
        val fp = removed.sourceFingerprint.ifBlank { removed.dedupeKey }
        recordDismissedLocked(fp)
        return removed
    }

    @Synchronized
    fun clearAll(): List<ClipboardEntry> {
        val all = items.toList()
        val now = System.currentTimeMillis()
        for (entry in all) {
            val fp = entry.sourceFingerprint.ifBlank { entry.dedupeKey }
            recordDismissedLocked(fp, now)
        }
        items.clear()
        return all
    }

    @Synchronized
    fun markDismissed(fingerprint: String, nowMs: Long = System.currentTimeMillis()) {
        recordDismissedLocked(fingerprint, nowMs)
    }

    @Synchronized
    fun isDismissed(fingerprint: String): Boolean {
        return fingerprint.isNotBlank() && dismissedFingerprints.containsKey(fingerprint)
    }

    @Synchronized
    fun clearDismissedByPrefix(dedupeKey: String) {
        if (dedupeKey.isBlank()) return
        val prefix = "$dedupeKey@"
        val it = dismissedFingerprints.keys.iterator()
        while (it.hasNext()) {
            val k = it.next()
            if (k == dedupeKey || k.startsWith(prefix)) {
                it.remove()
            }
        }
    }

    @Synchronized
    fun containsDedupeKey(key: String): Boolean {
        return items.any { it.dedupeKey == key }
    }

    companion object {
        private const val MAX_DISMISSED = 64
    }
}

class ClipboardHistoryManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val systemClipboard =
        appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val prefs = AppPreferences.getInstance(appContext)
    private val store = ClipboardHistoryStore(maxItems = MAX_ITEMS, ttlMs = TTL_MS)
    private val cacheDir = File(appContext.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _entries = MutableStateFlow<List<ClipboardEntry>>(emptyList())
    val entries: StateFlow<List<ClipboardEntry>> = _entries.asStateFlow()

    @Volatile
    private var monitoring = false

    @Volatile
    private var mediaObserverRegistered = false

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        refreshFromSystem(fromClipChanged = true)
    }

    private val mediaObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            super.onChange(selfChange, uri)
            if (prefs.settings.value.clipboardEnabled) {
                scanRecentScreenshots()
            }
        }
    }

    fun startMonitoring() {
        if (!monitoring) {
            monitoring = true
            runCatching { systemClipboard.addPrimaryClipChangedListener(clipListener) }
        }
        ensureMediaObserver()
        refreshFromSystem()
    }

    fun stopMonitoring() {
        if (monitoring) {
            monitoring = false
            runCatching { systemClipboard.removePrimaryClipChangedListener(clipListener) }
        }
        if (mediaObserverRegistered) {
            mediaObserverRegistered = false
            runCatching { appContext.contentResolver.unregisterContentObserver(mediaObserver) }
        }
    }

    fun ensureMediaObserver() {
        if (hasMediaImagesPermission() && !mediaObserverRegistered) {
            runCatching {
                appContext.contentResolver.registerContentObserver(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    true,
                    mediaObserver,
                )
                mediaObserverRegistered = true
            }
        }
    }

    fun hasMediaImagesPermission(): Boolean {
        val perm = requiredMediaPermission()
        return ContextCompat.checkSelfPermission(appContext, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun requiredMediaPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    fun pruneExpired() {
        val expired = store.pruneExpired()
        if (expired.isNotEmpty()) {
            deleteBackingFiles(expired)
        }
        _entries.value = store.snapshot()
    }

    fun refreshFromSystem(fromClipChanged: Boolean = false) {
        pruneExpired()
        if (!prefs.settings.value.clipboardEnabled) {
            return
        }
        ensureMediaObserver()
        captureCurrentPrimaryClip(fromClipChanged)
        if (hasMediaImagesPermission()) {
            scanRecentScreenshots()
        }
    }

    private fun extractClipTimestampMs(clip: ClipData): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            clip.description?.timestamp ?: 0L
        } else {
            0L
        }
    }

    private fun resolvePrimaryClipFingerprint(clip: ClipData): String? {
        if (clip.itemCount <= 0) return null
        val item = clip.getItemAt(0)
        val clipTs = extractClipTimestampMs(clip)
        val uri = item.uri
        if (uri != null) {
            val mime = runCatching { appContext.contentResolver.getType(uri) }.getOrNull()
            val isImage = (mime != null && mime.startsWith("image/")) ||
                (clip.description?.hasMimeType("image/*") == true)
            if (isImage) {
                val key = "clip_uri:$uri"
                return if (clipTs > 0L) "$key@$clipTs" else key
            }
        }
        val text = runCatching { item.coerceToText(appContext)?.toString() }.getOrNull()
        if (!text.isNullOrBlank()) {
            val trimmed = text.take(4000)
            val key = "t:$trimmed"
            return if (clipTs > 0L) "$key@$clipTs" else key
        }
        return null
    }

    private fun captureCurrentPrimaryClip(fromClipChanged: Boolean) {
        val clip = runCatching { systemClipboard.primaryClip }.getOrNull() ?: return
        if (clip.itemCount <= 0) return
        val item = clip.getItemAt(0)
        val now = System.currentTimeMillis()
        val clipTs = extractClipTimestampMs(clip)

        val uri = item.uri
        if (uri != null) {
            val mime = runCatching { appContext.contentResolver.getType(uri) }.getOrNull()
            val isImage = (mime != null && mime.startsWith("image/")) ||
                (clip.description?.hasMimeType("image/*") == true)
            if (isImage) {
                val key = "clip_uri:$uri"
                val fp = if (clipTs > 0L) "$key@$clipTs" else key
                if (fromClipChanged) {
                    store.clearDismissedByPrefix(key)
                }
                if (store.isDismissed(fp) || store.containsDedupeKey(key)) return
                scope.launch {
                    val saved = saveScaledImageToCache(uri, prefix = "clip_${UUID.randomUUID().toString().take(8)}")
                    if (saved != null) {
                        val entry = ClipboardEntry(
                            id = UUID.randomUUID().toString(),
                            type = ClipboardEntryType.IMAGE,
                            imageFilePath = saved.absolutePath,
                            mimeType = "image/jpeg",
                            createdAtMs = now,
                            sourceLabel = "Hình ảnh",
                            dedupeKey = key,
                            sourceFingerprint = fp,
                        )
                        val evicted = store.addOrBump(entry, System.currentTimeMillis())
                        deleteBackingFiles(evicted)
                        _entries.value = store.snapshot()
                    }
                }
                return
            }
        }

        val text = runCatching { item.coerceToText(appContext)?.toString() }.getOrNull()
        if (!text.isNullOrBlank()) {
            val trimmed = text.take(4000)
            val key = "t:$trimmed"
            val fp = if (clipTs > 0L) "$key@$clipTs" else key
            if (fromClipChanged) {
                store.clearDismissedByPrefix(key)
            }
            if (store.isDismissed(fp)) return
            if (!fromClipChanged && store.containsDedupeKey(key)) return
            val entry = ClipboardEntry(
                id = UUID.randomUUID().toString(),
                type = ClipboardEntryType.TEXT,
                text = trimmed,
                mimeType = "text/plain",
                createdAtMs = now,
                sourceLabel = "Văn bản",
                dedupeKey = key,
                sourceFingerprint = fp,
            )
            val evicted = store.addOrBump(entry, now)
            deleteBackingFiles(evicted)
            _entries.value = store.snapshot()
        }
    }

    private fun scanRecentScreenshots() {
        if (!hasMediaImagesPermission()) return
        scope.launch {
            val nowMs = System.currentTimeMillis()
            val minDateSec = (nowMs - TTL_MS) / 1000L
            val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.RELATIVE_PATH,
                    MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                    MediaStore.Images.Media.DATE_ADDED,
                    MediaStore.Images.Media.DATE_MODIFIED,
                )
            } else {
                arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                    MediaStore.Images.Media.DATE_ADDED,
                    MediaStore.Images.Media.DATE_MODIFIED,
                )
            }

            val selection = "(${MediaStore.Images.Media.DATE_ADDED} >= ? OR ${MediaStore.Images.Media.DATE_MODIFIED} >= ?)"
            val selectionArgs = arrayOf(minDateSec.toString(), minDateSec.toString())
            val sortOrder = "${MediaStore.Images.Media.DATE_MODIFIED} DESC"

            runCatching {
                appContext.contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                    val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                    } else {
                        -1
                    }
                    val bucketCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                    val dateAddedCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                    val dateModCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)

                    var found = 0
                    while (cursor.moveToNext() && found < 10) {
                        val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                        val rel = if (relCol >= 0) cursor.getString(relCol).orEmpty() else ""
                        val bucket = if (bucketCol >= 0) cursor.getString(bucketCol).orEmpty() else ""
                        if (!isScreenshotMedia(name, rel, bucket)) continue

                        found++
                        val mediaId = cursor.getLong(idCol)
                        val key = "ss:$mediaId"
                        if (store.isDismissed(key) || store.containsDedupeKey(key)) continue

                        val dateAdded = if (dateAddedCol >= 0) cursor.getLong(dateAddedCol) else 0L
                        val dateMod = if (dateModCol >= 0) cursor.getLong(dateModCol) else 0L
                        val checkNowMs = System.currentTimeMillis()
                        val createdMs = normalizeMediaTimestampMs(dateAdded, dateMod, checkNowMs)
                        if (checkNowMs - createdMs !in 0 until TTL_MS) continue

                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            mediaId,
                        )
                        val saved = saveScaledImageToCache(contentUri, prefix = "ss_$mediaId")
                        if (saved != null) {
                            val entry = ClipboardEntry(
                                id = UUID.randomUUID().toString(),
                                type = ClipboardEntryType.IMAGE,
                                imageFilePath = saved.absolutePath,
                                mimeType = "image/jpeg",
                                createdAtMs = createdMs,
                                sourceLabel = "Ảnh chụp màn hình",
                                dedupeKey = key,
                                sourceFingerprint = key,
                            )
                            val evicted = store.addOrBump(entry, System.currentTimeMillis())
                            deleteBackingFiles(evicted)
                        }
                    }
                }
            }
            _entries.value = store.snapshot()
        }
    }

    private fun saveScaledImageToCache(uri: Uri, prefix: String): File? {
        return runCatching {
            val outFile = File(cacheDir, "$prefix.jpg")
            if (outFile.exists() && outFile.length() > 0L) return outFile

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

            var sample = 1
            while (boundsOpts.outWidth / sample > 2048 || boundsOpts.outHeight / sample > 2048) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            try {
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, fos)
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            outFile
        }.getOrNull()
    }

    fun copyTextToSystemClipboard(text: String) {
        if (text.isEmpty()) return
        val clip = ClipData.newPlainText("Kbtr", text)
        systemClipboard.setPrimaryClip(clip)
        if (prefs.settings.value.clipboardEnabled) {
            val now = System.currentTimeMillis()
            val trimmed = text.take(4000)
            val key = "t:$trimmed"
            val clipTs = runCatching {
                systemClipboard.primaryClip?.let { extractClipTimestampMs(it) } ?: 0L
            }.getOrDefault(0L)
            val fp = if (clipTs > 0L) "$key@$clipTs" else key
            store.clearDismissedByPrefix(key)
            val entry = ClipboardEntry(
                id = UUID.randomUUID().toString(),
                type = ClipboardEntryType.TEXT,
                text = trimmed,
                mimeType = "text/plain",
                createdAtMs = now,
                sourceLabel = "Văn bản",
                dedupeKey = key,
                sourceFingerprint = fp,
            )
            val evicted = store.addOrBump(entry, now)
            deleteBackingFiles(evicted)
            _entries.value = store.snapshot()
        }
    }

    fun getLatestTextClip(): String? {
        pruneExpired()
        val systemText = runCatching {
            val clip = systemClipboard.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val item = clip.getItemAt(0)
                val uri = item.uri
                val mime = if (uri != null) appContext.contentResolver.getType(uri) else null
                if (mime != null && mime.startsWith("image/")) {
                    null
                } else {
                    item.coerceToText(appContext)?.toString()?.takeIf { it.isNotBlank() }
                }
            } else {
                null
            }
        }.getOrNull()
        if (!systemText.isNullOrBlank()) return systemText
        return store.snapshot().firstOrNull { it.type == ClipboardEntryType.TEXT }?.text
    }

    fun getShareableUri(entry: ClipboardEntry): Uri? {
        val path = entry.imageFilePath ?: return null
        val file = File(path)
        if (!file.exists()) return null
        return runCatching {
            FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
        }.getOrNull()
    }

    fun deleteEntry(id: String) {
        val removed = store.deleteById(id)
        if (removed != null) deleteBackingFiles(listOf(removed))
        _entries.value = store.snapshot()
    }

    fun clearAll() {
        val removed = store.clearAll()
        deleteBackingFiles(removed)
        runCatching {
            val activeClip = systemClipboard.primaryClip
            val activeFp = activeClip?.let { resolvePrimaryClipFingerprint(it) }
            if (!activeFp.isNullOrBlank()) {
                store.markDismissed(activeFp)
            }
        }
        // Also sweep any leftover orphan files in cacheDir
        runCatching {
            cacheDir.listFiles()?.forEach { it.delete() }
        }
        _entries.value = emptyList()
    }

    private fun deleteBackingFiles(entries: List<ClipboardEntry>) {
        val livePaths = store.snapshot().mapNotNull { it.imageFilePath }.toSet()
        for (e in entries) {
            val path = e.imageFilePath ?: continue
            if (path !in livePaths) {
                runCatching { File(path).delete() }
            }
        }
    }

    companion object {
        const val MAX_ITEMS = 10
        const val TTL_MS = 10 * 60 * 1000L
        private const val CACHE_SUBDIR = "kbtr_clipboard"

        @Volatile
        private var instance: ClipboardHistoryManager? = null

        fun getInstance(context: Context): ClipboardHistoryManager {
            return instance ?: synchronized(this) {
                instance ?: ClipboardHistoryManager(context).also { instance = it }
            }
        }
    }
}
