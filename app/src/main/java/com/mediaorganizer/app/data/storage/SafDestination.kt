package com.mediaorganizer.app.data.storage

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.InputStream

/** The destination folder (e.g. Internal storage/QPK), accessed through SAF. */
class SafDestination(context: Context, private val treeUri: Uri) {

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val rootDocId: String = DocumentsContract.getTreeDocumentId(treeUri)
    private val rootDocumentUri: Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)

    val displayLocation: String = StorageUtils.describeTree(treeUri)

    fun isAvailable(): Boolean {
        if (!StorageUtils.hasPersistedAccess(appContext, treeUri)) return false
        return runCatching {
            resolver.query(rootDocumentUri, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)
                ?.use { it.moveToFirst() } ?: false
        }.getOrDefault(false)
    }

    /** Names of everything directly inside the destination (used to never reuse a taken number). */
    fun childNames(): MutableSet<String> {
        val names = HashSet<String>()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        resolver.query(children, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let(names::add)
        }
        return names
    }

    fun createFolder(name: String): Uri? =
        DocumentsContract.createDocument(resolver, rootDocumentUri, Document.MIME_TYPE_DIR, name)

    /** "application/octet-stream" keeps the original file name and extension exactly as they are. */
    fun createFile(folder: Uri, name: String): Uri? =
        DocumentsContract.createDocument(resolver, folder, "application/octet-stream", name)

    fun displayName(document: Uri): String? = queryString(document, Document.COLUMN_DISPLAY_NAME)

    fun size(document: Uri): Long? = runCatching {
        resolver.query(document, arrayOf(Document.COLUMN_SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }.getOrNull()

    fun findChild(folder: Uri, name: String): Uri? = try {
        val folderId = DocumentsContract.getDocumentId(folder)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, folderId)
        var found: Uri? = null
        resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { c ->
                while (found == null && c.moveToNext()) {
                    if (c.getString(1) == name) found = DocumentsContract.buildDocumentUriUsingTree(folder, c.getString(0))
                }
            }
        found
    } catch (e: Exception) {
        null
    }

    /** The folder named [name] directly inside the destination, or null. */
    fun findTopLevelFolder(name: String): Uri? = try {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        var found: Uri? = null
        resolver.query(
            children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE), null, null, null
        )?.use { c ->
            while (found == null && c.moveToNext()) {
                if (c.getString(1) == name && c.getString(2) == Document.MIME_TYPE_DIR) {
                    found = DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0))
                }
            }
        }
        found
    } catch (e: Exception) {
        null
    }

    fun delete(document: Uri): Boolean = DocumentsContract.deleteDocument(resolver, document)

    /** Streams [input] into [document], flushes it to disk, and returns the number of bytes written. */
    fun write(document: Uri, input: InputStream): Long {
        val pfd = resolver.openFileDescriptor(document, "w") ?: throw IOException("Can't open the destination for writing")
        ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
            val buffer = ByteArray(BUFFER_SIZE)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                total += read
            }
            out.flush()
            // Make sure the bytes are on storage before the original can be deleted.
            runCatching { out.fd.sync() }
            return total
        }
    }

    private fun queryString(document: Uri, column: String): String? = runCatching {
        resolver.query(document, arrayOf(column), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private companion object {
        const val BUFFER_SIZE = 256 * 1024
    }
}
