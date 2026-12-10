package com.mediaorganizer.app.data.storage

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import com.mediaorganizer.app.domain.models.MediaType
import java.io.File
import java.io.InputStream

/** A media file found at the top level of the source folder. */
data class SourceItem(
    /** Document URI (SAF) or absolute path (Download mode). */
    val ref: String,
    val name: String,
    val size: Long,
    val lastModified: Long,
    val type: MediaType,
) {
    /** Changes whenever the file is replaced or modified, so a re-downloaded file counts as new. */
    val fingerprint: String get() = "$ref|$size|$lastModified"
}

interface MediaSource {
    val displayLocation: String
    fun isAvailable(): Boolean
    /** Media files at the top level only. Sub-folders are never scanned, so a destination inside the source is safe. */
    fun list(): List<SourceItem>
    /** Fresh size and date, or null if the file no longer exists. */
    fun stat(item: SourceItem): SourceItem?
    fun openInput(item: SourceItem): InputStream
    fun delete(item: SourceItem): Boolean
}

object StorageUtils {

    fun describeTree(uri: Uri): String {
        if (uri.authority == "com.android.providers.downloads.documents") return "Downloads"
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return uri.toString()
        if (docId.startsWith("raw:")) return docId.removePrefix("raw:")
        val volume = docId.substringBefore(':')
        val path = docId.substringAfter(':', "")
        val root = if (volume.equals("primary", ignoreCase = true)) "Internal storage" else "SD card"
        return if (path.isEmpty()) root else "$root/$path"
    }

    fun hasPersistedAccess(context: Context, uri: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }

    fun sameTree(a: String?, b: String?): Boolean {
        if (a == null || b == null) return false
        val ua = Uri.parse(a)
        val ub = Uri.parse(b)
        if (ua.authority != ub.authority) return false
        val ia = runCatching { DocumentsContract.getTreeDocumentId(ua) }.getOrNull()
        val ib = runCatching { DocumentsContract.getTreeDocumentId(ub) }.getOrNull()
        return ia != null && ia == ib
    }

    fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    fun downloadsDir(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    /** Size of a file referenced by a stored ref, or null if it doesn't exist / can't be read. */
    fun sizeOfRef(context: Context, ref: String): Long? =
        if (ref.startsWith("content://")) {
            runCatching {
                context.contentResolver.query(
                    Uri.parse(ref), arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null
                )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
            }.getOrNull()
        } else {
            File(ref).takeIf { it.isFile }?.length()
        }

    fun deleteRef(context: Context, ref: String): Boolean = runCatching {
        if (ref.startsWith("content://")) {
            DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(ref))
        } else {
            val file = File(ref)
            file.delete() || !file.exists()
        }
    }.getOrDefault(false)
}
