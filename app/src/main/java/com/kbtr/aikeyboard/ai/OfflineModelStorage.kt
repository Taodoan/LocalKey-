package com.kbtr.aikeyboard.ai

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

enum class OfflineStorageKind {
    SAF_TREE,
    SHARED_DOWNLOADS,
    LEGACY_APP_DIR,
}

data class StoredGgufModel(
    val uriString: String,
    val name: String,
    val sizeBytes: Long,
    val kind: OfflineStorageKind,
    val lastModifiedMs: Long,
)

/**
 * Pure Kotlin validation, deduplication, and preset matching rules for GGUF models
 * across SAF trees, MediaStore shared downloads, and legacy app-private directories.
 */
object OfflineModelDiscoveryPolicy {

    const val MIN_GGUF_SIZE_BYTES = 1024L * 1024L

    fun isValidGgufCandidate(name: String, sizeBytes: Long): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.endsWith(".part", ignoreCase = true)) return false
        if (!trimmed.endsWith(".gguf", ignoreCase = true)) return false
        return sizeBytes > MIN_GGUF_SIZE_BYTES
    }

    fun deduplicateModels(models: List<StoredGgufModel>): List<StoredGgufModel> {
        val byNormalizedName = LinkedHashMap<String, StoredGgufModel>()
        for (model in models) {
            if (!isValidGgufCandidate(model.name, model.sizeBytes)) continue
            val key = model.name.trim().lowercase()
            val existing = byNormalizedName[key]
            if (existing == null || isHigherPriority(candidate = model, current = existing)) {
                byNormalizedName[key] = model
            }
        }
        return byNormalizedName.values.sortedWith(
            compareBy<StoredGgufModel> { it.kind.ordinal }
                .thenByDescending { it.lastModifiedMs }
                .thenBy { it.name.lowercase() },
        )
    }

    fun matchPreset(models: List<StoredGgufModel>, preset: GgufModelPreset): StoredGgufModel? {
        val ordered = deduplicateModels(models)
        ordered.firstOrNull { it.name.equals(preset.fallbackFileName, ignoreCase = true) }?.let { return it }
        ordered.firstOrNull { it.name.startsWith(preset.id, ignoreCase = true) }?.let { return it }

        val rawPrefix = preset.displayName.substringBefore(" (").replace(" ", "")
        val normPrefix = normalizeToken(rawPrefix)
        val normQuant = normalizeToken(preset.quantHint)
        return ordered.firstOrNull { model ->
            val directMatch = model.name.contains(rawPrefix, ignoreCase = true) &&
                model.name.contains(preset.quantHint, ignoreCase = true)
            if (directMatch) {
                true
            } else {
                val normName = normalizeToken(model.name)
                normPrefix.isNotEmpty() && normQuant.isNotEmpty() &&
                    normName.contains(normPrefix) && normName.contains(normQuant)
            }
        }
    }

    fun isGgufMagicBytes(header: ByteArray): Boolean {
        return header.size >= 4 &&
            header[0] == 'G'.code.toByte() &&
            header[1] == 'G'.code.toByte() &&
            header[2] == 'U'.code.toByte() &&
            header[3] == 'F'.code.toByte()
    }

    fun matchesActiveModelPath(activePath: String, candidatePathOrUri: String): Boolean {
        val a = activePath.trim()
        val b = candidatePathOrUri.trim()
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val normA = stripFileScheme(a)
        val normB = stripFileScheme(b)
        return normA == normB
    }

    private fun isHigherPriority(candidate: StoredGgufModel, current: StoredGgufModel): Boolean {
        if (candidate.kind.ordinal != current.kind.ordinal) {
            return candidate.kind.ordinal < current.kind.ordinal
        }
        if (candidate.lastModifiedMs != current.lastModifiedMs) {
            return candidate.lastModifiedMs > current.lastModifiedMs
        }
        return candidate.sizeBytes > current.sizeBytes
    }

    private fun normalizeToken(value: String): String {
        return buildString(value.length) {
            for (ch in value) {
                if (ch.isLetterOrDigit()) append(ch.lowercaseChar())
            }
        }
    }

    private fun stripFileScheme(raw: String): String {
        return if (raw.startsWith("file://", ignoreCase = true)) {
            raw.removePrefix("file://")
        } else {
            raw
        }
    }
}

internal interface PersistentWriteTarget {
    val fileName: String
    val kind: OfflineStorageKind
    val existingPartBytes: Long
    fun openOutputStream(append: Boolean): OutputStream
    fun finalizeAndVerify(expectedBytes: Long? = null): StoredGgufModel
    fun abortAndCleanup()
}

object OfflineModelStorage {

    const val SHARED_DOWNLOADS_SUBDIR = "KbtrModels"
    const val SHARED_RELATIVE_PATH = "Download/KbtrModels"

    fun takeTreePermission(context: Context, treeUri: Uri): Boolean {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
            true
        }.getOrElse {
            hasValidTreePermission(context, treeUri.toString(), requireWrite = true)
        }
    }

    fun hasValidTreePermission(
        context: Context,
        treeUriString: String,
        requireWrite: Boolean = false,
    ): Boolean {
        val trimmed = treeUriString.trim()
        if (trimmed.isEmpty()) return false
        val targetUri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        val persisted = context.contentResolver.persistedUriPermissions
        return persisted.any { perm ->
            perm.uri == targetUri && perm.isReadPermission && (!requireWrite || perm.isWritePermission)
        }
    }

    fun resolveTreeDisplayName(context: Context, treeUriString: String): String {
        val trimmed = treeUriString.trim()
        if (trimmed.isEmpty()) return ""
        val treeUri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return ""
        val queried = runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
        if (!queried.isNullOrBlank()) return queried
        return treeUri.lastPathSegment?.substringAfterLast(':')?.takeIf { it.isNotBlank() }
            ?: "Thư mục đã chọn"
    }

    fun describeActiveStorageLocation(context: Context, treeUriString: String): String {
        if (hasValidTreePermission(context, treeUriString, requireWrite = true)) {
            val folderName = resolveTreeDisplayName(context, treeUriString)
            return "Thư mục SAF: $folderName"
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "Thư mục công cộng: $SHARED_RELATIVE_PATH"
        } else {
            "Thư mục riêng của app: ${legacyModelsDir(context).absolutePath}"
        }
    }

    fun legacyModelsDir(context: Context): File {
        val base = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun scanSafTree(context: Context, treeUriString: String): List<StoredGgufModel> {
        if (!hasValidTreePermission(context, treeUriString, requireWrite = false)) return emptyList()
        val treeUri = runCatching { Uri.parse(treeUriString.trim()) }.getOrNull() ?: return emptyList()
        return runCatching {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            val results = mutableListOf<StoredGgufModel>()
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idxId = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val idxName = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val idxSize = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val idxMod = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val idxMime = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val docId = if (idxId >= 0) cursor.getString(idxId) else null
                    val name = if (idxName >= 0) cursor.getString(idxName) else null
                    val size = if (idxSize >= 0 && !cursor.isNull(idxSize)) cursor.getLong(idxSize) else 0L
                    val modified = if (idxMod >= 0 && !cursor.isNull(idxMod)) cursor.getLong(idxMod) else 0L
                    val mime = if (idxMime >= 0) cursor.getString(idxMime) else null
                    if (docId.isNullOrBlank() || name.isNullOrBlank()) continue
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    if (!OfflineModelDiscoveryPolicy.isValidGgufCandidate(name, size)) continue
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    results.add(
                        StoredGgufModel(
                            uriString = docUri.toString(),
                            name = name,
                            sizeBytes = size,
                            kind = OfflineStorageKind.SAF_TREE,
                            lastModifiedMs = modified,
                        ),
                    )
                }
            }
            results
        }.getOrDefault(emptyList())
    }

    fun scanSharedDownloads(context: Context): List<StoredGgufModel> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        return runCatching {
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
            )
            val selection = "${MediaStore.MediaColumns.IS_PENDING} = 0 AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf("%$SHARED_RELATIVE_PATH%")
            val results = mutableListOf<StoredGgufModel>()
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                val idxId = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val idxName = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val idxSize = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val idxMod = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    if (idxId < 0 || idxName < 0) continue
                    val id = cursor.getLong(idxId)
                    val name = cursor.getString(idxName) ?: continue
                    val size = if (idxSize >= 0 && !cursor.isNull(idxSize)) cursor.getLong(idxSize) else 0L
                    val modifiedSec = if (idxMod >= 0 && !cursor.isNull(idxMod)) cursor.getLong(idxMod) else 0L
                    if (!OfflineModelDiscoveryPolicy.isValidGgufCandidate(name, size)) continue
                    val contentUri = ContentUris.withAppendedId(collection, id)
                    results.add(
                        StoredGgufModel(
                            uriString = contentUri.toString(),
                            name = name,
                            sizeBytes = size,
                            kind = OfflineStorageKind.SHARED_DOWNLOADS,
                            lastModifiedMs = modifiedSec * 1000L,
                        ),
                    )
                }
            }
            results
        }.getOrDefault(emptyList())
    }

    fun scanLegacyAppDir(context: Context): List<StoredGgufModel> {
        val dir = legacyModelsDir(context)
        return dir.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && OfflineModelDiscoveryPolicy.isValidGgufCandidate(it.name, it.length()) }
            ?.map { file ->
                StoredGgufModel(
                    uriString = file.absolutePath,
                    name = file.name,
                    sizeBytes = file.length(),
                    kind = OfflineStorageKind.LEGACY_APP_DIR,
                    lastModifiedMs = file.lastModified(),
                )
            }
            ?.sortedByDescending { it.lastModifiedMs }
            ?.toList()
            .orEmpty()
    }

    fun listLegacyModels(context: Context): List<StoredGgufModel> = scanLegacyAppDir(context)

    fun listAvailableModels(context: Context, treeUriString: String = ""): List<StoredGgufModel> {
        val all = buildList {
            if (treeUriString.isNotBlank()) {
                addAll(scanSafTree(context, treeUriString))
            }
            addAll(scanSharedDownloads(context))
            addAll(scanLegacyAppDir(context))
        }
        return OfflineModelDiscoveryPolicy.deduplicateModels(all)
    }

    fun findDownloadedModel(
        context: Context,
        preset: GgufModelPreset,
        treeUriString: String = "",
    ): StoredGgufModel? {
        return OfflineModelDiscoveryPolicy.matchPreset(
            models = listAvailableModels(context, treeUriString),
            preset = preset,
        )
    }

    fun resolveModelUri(rawPathOrUri: String): Uri {
        val trimmed = rawPathOrUri.trim()
        if (trimmed.isEmpty()) {
            throw IllegalStateException("Đường dẫn model GGUF đang trống")
        }
        return if (trimmed.startsWith("content://", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true)
        ) {
            Uri.parse(trimmed)
        } else {
            val file = File(trimmed)
            if (!file.exists()) {
                throw IllegalStateException("Không tìm thấy file model tại: $trimmed")
            }
            Uri.fromFile(file)
        }
    }

    fun openReadFileDescriptor(context: Context, rawPathOrUri: String): ParcelFileDescriptor {
        val uri = resolveModelUri(rawPathOrUri)
        return context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("Không thể mở file model GGUF: $uri")
    }

    fun openInputStream(context: Context, rawPathOrUri: String): InputStream {
        val uri = resolveModelUri(rawPathOrUri)
        return context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Không thể đọc luồng model GGUF: $uri")
    }

    fun isModelAccessible(context: Context, rawPathOrUri: String): Boolean {
        return runCatching {
            openReadFileDescriptor(context, rawPathOrUri).use { true }
        }.getOrDefault(false)
    }

    fun hasGgufMagicHeader(context: Context, rawPathOrUri: String): Boolean {
        return runCatching {
            openInputStream(context, rawPathOrUri).use { stream ->
                val header = ByteArray(4)
                val read = stream.read(header)
                read == 4 && OfflineModelDiscoveryPolicy.isGgufMagicBytes(header)
            }
        }.getOrDefault(false)
    }

    fun matchesActiveModelPath(activePath: String, candidatePathOrUri: String): Boolean {
        if (OfflineModelDiscoveryPolicy.matchesActiveModelPath(activePath, candidatePathOrUri)) {
            return true
        }
        val activeFile = toLocalFileOrNull(activePath) ?: return false
        val candidateFile = toLocalFileOrNull(candidatePathOrUri) ?: return false
        return runCatching {
            activeFile.canonicalPath == candidateFile.canonicalPath
        }.getOrDefault(false)
    }

    fun deleteStoredModel(context: Context, model: StoredGgufModel): Boolean {
        return runCatching {
            when (model.kind) {
                OfflineStorageKind.SAF_TREE -> {
                    DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(model.uriString))
                }
                OfflineStorageKind.SHARED_DOWNLOADS -> {
                    context.contentResolver.delete(Uri.parse(model.uriString), null, null) > 0
                }
                OfflineStorageKind.LEGACY_APP_DIR -> {
                    toLocalFileOrNull(model.uriString)?.delete() == true
                }
            }
        }.getOrDefault(false)
    }

    fun importLegacyModelToPersistent(
        context: Context,
        legacyFile: File,
        treeUriString: String = "",
    ): Result<StoredGgufModel> {
        return runCatching {
            if (!legacyFile.exists() || !legacyFile.isFile) {
                throw IllegalStateException("File model cũ không tồn tại: ${legacyFile.name}")
            }
            val expectedBytes = legacyFile.length()
            if (!OfflineModelDiscoveryPolicy.isValidGgufCandidate(legacyFile.name, expectedBytes)) {
                throw IllegalStateException("File không hợp lệ hoặc quá nhỏ để là model GGUF: ${legacyFile.name}")
            }
            if (!hasGgufMagicHeader(context, legacyFile.absolutePath)) {
                throw IllegalStateException("File không có chữ ký GGUF hợp lệ: ${legacyFile.name}")
            }

            val useSaf = hasValidTreePermission(context, treeUriString, requireWrite = true)
            if (!useSaf && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                throw IllegalStateException("Trên Android 9, hãy chọn thư mục SAF trước khi di chuyển model.")
            }

            val target = openPersistentWriteTarget(
                context = context,
                fileName = legacyFile.name,
                treeUriString = treeUriString,
            )
            try {
                FileInputStream(legacyFile).use { input ->
                    target.openOutputStream(append = false).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
                target.finalizeAndVerify(expectedBytes = expectedBytes)
            } catch (t: Throwable) {
                target.abortAndCleanup()
                throw t
            }
        }
    }

    internal fun openPersistentWriteTarget(
        context: Context,
        fileName: String,
        treeUriString: String = "",
    ): PersistentWriteTarget {
        if (hasValidTreePermission(context, treeUriString, requireWrite = true)) {
            return SafWriteTarget(
                context = context.applicationContext,
                treeUri = Uri.parse(treeUriString.trim()),
                fileName = fileName,
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return MediaStoreWriteTarget(
                context = context.applicationContext,
                fileName = fileName,
            )
        }
        return LegacyDirWriteTarget(
            context = context.applicationContext,
            fileName = fileName,
        )
    }

    private fun toLocalFileOrNull(raw: String): File? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("content://", ignoreCase = true)) return null
        return if (trimmed.startsWith("file://", ignoreCase = true)) {
            Uri.parse(trimmed).path?.let(::File)
        } else {
            File(trimmed)
        }
    }

    private data class SafChildEntry(
        val uri: Uri,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
    )

    private fun findChildInSafTree(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        displayName: String,
    ): SafChildEntry? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        return runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idxId = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val idxName = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val idxSize = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val idxMod = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    val name = if (idxName >= 0) cursor.getString(idxName) else null
                    if (name != null && name.equals(displayName, ignoreCase = true)) {
                        val docId = if (idxId >= 0) cursor.getString(idxId) else continue
                        val size = if (idxSize >= 0 && !cursor.isNull(idxSize)) cursor.getLong(idxSize) else 0L
                        val mod = if (idxMod >= 0 && !cursor.isNull(idxMod)) cursor.getLong(idxMod) else 0L
                        return@use SafChildEntry(
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                            sizeBytes = size,
                            lastModifiedMs = mod,
                        )
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun queryOpenableMetadata(context: Context, uri: Uri): Pair<String?, Long> {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null to 0L
                val idxName = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val idxSize = cursor.getColumnIndex(OpenableColumns.SIZE)
                val name = if (idxName >= 0) cursor.getString(idxName) else null
                val size = if (idxSize >= 0 && !cursor.isNull(idxSize)) cursor.getLong(idxSize) else 0L
                name to size
            } ?: (null to 0L)
        }.getOrDefault(null to 0L)
    }

    private class SafWriteTarget(
        private val context: Context,
        private val treeUri: Uri,
        override val fileName: String,
    ) : PersistentWriteTarget {

        override val kind: OfflineStorageKind = OfflineStorageKind.SAF_TREE
        private val cr = context.contentResolver
        private val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
        private val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        private val partName = "$fileName.part"
        private var partDocUri: Uri
        override val existingPartBytes: Long

        init {
            val existing = findChildInSafTree(context, treeUri, parentDocId, partName)
            if (existing != null) {
                partDocUri = existing.uri
                existingPartBytes = existing.sizeBytes
            } else {
                partDocUri = DocumentsContract.createDocument(
                    cr,
                    parentDocUri,
                    "application/octet-stream",
                    partName,
                ) ?: throw IOException("Không thể tạo file tạm trong thư mục SAF: $partName")
                existingPartBytes = 0L
            }
        }

        override fun openOutputStream(append: Boolean): OutputStream {
            if (append) {
                return cr.openOutputStream(partDocUri, "wa")
                    ?: throw IOException("Không thể mở luồng ghi tiếp SAF cho $partName")
            }
            return try {
                cr.openOutputStream(partDocUri, "wt")
                    ?: cr.openOutputStream(partDocUri, "w")
                    ?: throw IOException("Không thể mở luồng ghi SAF cho $partName")
            } catch (e: UnsupportedOperationException) {
                recreatePartFileAndOpen()
            } catch (e: IllegalArgumentException) {
                recreatePartFileAndOpen()
            }
        }

        private fun recreatePartFileAndOpen(): OutputStream {
            runCatching { DocumentsContract.deleteDocument(cr, partDocUri) }
            partDocUri = DocumentsContract.createDocument(
                cr,
                parentDocUri,
                "application/octet-stream",
                partName,
            ) ?: throw IOException("Không thể tạo lại file tạm SAF: $partName")
            return cr.openOutputStream(partDocUri, "w")
                ?: throw IOException("Không thể mở luồng ghi SAF cho $partName")
        }

        override fun finalizeAndVerify(expectedBytes: Long?): StoredGgufModel {
            if (!hasGgufMagicHeader(context, partDocUri.toString())) {
                throw IOException("Dữ liệu tải về không phải file GGUF hợp lệ")
            }

            findChildInSafTree(context, treeUri, parentDocId, fileName)?.let { old ->
                runCatching { DocumentsContract.deleteDocument(cr, old.uri) }
            }

            val finalUri = runCatching {
                DocumentsContract.renameDocument(cr, partDocUri, fileName)
            }.getOrNull() ?: copyPartToFinalSafDoc()

            val (actualName, size) = queryOpenableMetadata(context, finalUri)
            if (expectedBytes != null && size > 0L && size != expectedBytes) {
                runCatching { DocumentsContract.deleteDocument(cr, finalUri) }
                throw IOException("Kích thước file GGUF sau khi lưu không khớp ($size != $expectedBytes)")
            }

            return StoredGgufModel(
                uriString = finalUri.toString(),
                name = actualName ?: fileName,
                sizeBytes = if (size > 0L) size else (expectedBytes ?: 0L),
                kind = OfflineStorageKind.SAF_TREE,
                lastModifiedMs = System.currentTimeMillis(),
            )
        }

        private fun copyPartToFinalSafDoc(): Uri {
            val destUri = DocumentsContract.createDocument(
                cr,
                parentDocUri,
                "application/octet-stream",
                fileName,
            ) ?: throw IOException("Không thể tạo file đích SAF: $fileName")
            try {
                cr.openInputStream(partDocUri)?.use { input ->
                    cr.openOutputStream(destUri, "w")?.use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    } ?: throw IOException("Không thể ghi vào file đích SAF: $fileName")
                } ?: throw IOException("Không thể đọc file tạm SAF: $partName")
                runCatching { DocumentsContract.deleteDocument(cr, partDocUri) }
                return destUri
            } catch (t: Throwable) {
                runCatching { DocumentsContract.deleteDocument(cr, destUri) }
                throw t
            }
        }

        override fun abortAndCleanup() {
            runCatching { DocumentsContract.deleteDocument(cr, partDocUri) }
        }
    }

    private class MediaStoreWriteTarget(
        private val context: Context,
        override val fileName: String,
    ) : PersistentWriteTarget {

        override val kind: OfflineStorageKind = OfflineStorageKind.SHARED_DOWNLOADS
        override val existingPartBytes: Long = 0L
        private val cr = context.contentResolver
        private val pendingUri: Uri

        init {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                throw UnsupportedOperationException("MediaStore.Downloads requires API 29+")
            }
            cleanupStalePendingEntries()
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$SHARED_DOWNLOADS_SUBDIR",
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            pendingUri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Không thể tạo file trong Download/$SHARED_DOWNLOADS_SUBDIR")
        }

        private fun cleanupStalePendingEntries() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
            runCatching {
                val selection =
                    "${MediaStore.MediaColumns.IS_PENDING} = 1 AND " +
                        "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND " +
                        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                cr.delete(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    selection,
                    arrayOf(fileName, "%$SHARED_RELATIVE_PATH%"),
                )
            }
        }

        override fun openOutputStream(append: Boolean): OutputStream {
            val mode = if (append) "wa" else "w"
            return cr.openOutputStream(pendingUri, mode)
                ?: throw IOException("Không thể mở luồng ghi MediaStore cho $fileName")
        }

        override fun finalizeAndVerify(expectedBytes: Long?): StoredGgufModel {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                throw UnsupportedOperationException("MediaStore.Downloads requires API 29+")
            }
            if (!hasGgufMagicHeader(context, pendingUri.toString())) {
                abortAndCleanup()
                throw IOException("Dữ liệu tải về không phải file GGUF hợp lệ")
            }

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            cr.update(pendingUri, publishValues, null, null)

            val (actualName, size) = queryOpenableMetadata(context, pendingUri)
            if (expectedBytes != null && size > 0L && size != expectedBytes) {
                runCatching { cr.delete(pendingUri, null, null) }
                throw IOException("Kích thước file GGUF sau khi lưu không khớp ($size != $expectedBytes)")
            }

            return StoredGgufModel(
                uriString = pendingUri.toString(),
                name = actualName ?: fileName,
                sizeBytes = if (size > 0L) size else (expectedBytes ?: 0L),
                kind = OfflineStorageKind.SHARED_DOWNLOADS,
                lastModifiedMs = System.currentTimeMillis(),
            )
        }

        override fun abortAndCleanup() {
            runCatching { cr.delete(pendingUri, null, null) }
        }
    }

    private class LegacyDirWriteTarget(
        context: Context,
        override val fileName: String,
    ) : PersistentWriteTarget {

        override val kind: OfflineStorageKind = OfflineStorageKind.LEGACY_APP_DIR
        private val dir = legacyModelsDir(context)
        private val targetFile = File(dir, fileName)
        private val partFile = File(dir, "$fileName.part")
        override val existingPartBytes: Long = if (partFile.exists()) partFile.length() else 0L

        override fun openOutputStream(append: Boolean): OutputStream {
            return FileOutputStream(partFile, append)
        }

        override fun finalizeAndVerify(expectedBytes: Long?): StoredGgufModel {
            if (!partFile.exists() || partFile.length() < 4L) {
                throw IOException("File tạm GGUF bị thiếu hoặc rỗng")
            }
            val header = ByteArray(4)
            FileInputStream(partFile).use { input ->
                if (input.read(header) != 4 || !OfflineModelDiscoveryPolicy.isGgufMagicBytes(header)) {
                    throw IOException("Dữ liệu tải về không phải file GGUF hợp lệ")
                }
            }
            val actualLength = partFile.length()
            if (expectedBytes != null && actualLength != expectedBytes) {
                throw IOException("Kích thước file GGUF không khớp ($actualLength != $expectedBytes)")
            }
            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            return StoredGgufModel(
                uriString = targetFile.absolutePath,
                name = targetFile.name,
                sizeBytes = targetFile.length(),
                kind = OfflineStorageKind.LEGACY_APP_DIR,
                lastModifiedMs = targetFile.lastModified(),
            )
        }

        override fun abortAndCleanup() {
            runCatching { partFile.delete() }
        }
    }
}
