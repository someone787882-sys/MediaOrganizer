package com.mediaorganizer.app.data.storage

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.mediaorganizer.app.domain.models.MediaTypes
import java.io.IOException
import java.io.InputStream

/** A source folder picked with the Storage Access Framework. No broad storage permission needed. */
class SafMediaSource(context: Context, private val treeUri: Uri) : MediaSource {

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val rootDocId: String = DocumentsContract.getTreeDocumentId(treeUri)
    val rootDocumentUri: Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
    val childrenUri: Uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)

    override val displayLocation: String = StorageUtils.describeTree(treeUri)

    override fun isAvailable(): Boolean {
        if (!StorageUtils.hasPersistedAccess(appContext, treeUri)) return false
        return runCatching {
            resolver.query(rootDocumentUri, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)
                ?.use { it.moveToFirst() } ?: false
        }.getOrDefault(false)
    }

    override fun list(): List<SourceItem> {
        val result = ArrayList<SourceItem>()
        resolver.query(childrenUri, PROJECTION, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(2) == Document.MIME_TYPE_DIR) continue
                val name = c.getString(1) ?: continue
                val type = MediaTypes.classify(name) ?: continue
                val docId = c.getString(0) ?: continue
                result += SourceItem(
                    ref = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString(),
                    name = name,
                    size = if (c.isNull(3)) -1L else c.getLong(3),
                    lastModified = if (c.isNull(4)) 0L else c.getLong(4),
                    type = type,
                )
            }
        }
        return result
    }

    override fun stat(item: SourceItem): SourceItem? = runCatching {
        resolver.query(
            Uri.parse(item.ref), arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null
        )?.use { c ->
            if (!c.moveToFirst()) null
            else item.copy(
                size = if (c.isNull(0)) -1L else c.getLong(0),
                lastModified = if (c.isNull(1)) 0L else c.getLong(1),
            )
        }
    }.getOrNull()

    override fun openInput(item: SourceItem): InputStream =
        resolver.openInputStream(Uri.parse(item.ref)) ?: throw IOException("Can't open ${item.name}")

    override fun delete(item: SourceItem): Boolean =
        DocumentsContract.deleteDocument(resolver, Uri.parse(item.ref))

    /**
     * Fast path: an atomic rename inside the same storage provider (no copy, no extra space).
     * Returns the new document URI, or null when the provider can't move it (then we copy instead).
     */
    fun tryMoveInto(item: SourceItem, targetFolder: Uri): Uri? {
        val document = Uri.parse(item.ref)
        if (document.authority != targetFolder.authority) return null
        return try {
            DocumentsContract.moveDocument(resolver, document, rootDocumentUri, targetFolder)
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        val PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
    }
}
