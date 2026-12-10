package com.mediaorganizer.app.data.storage

import android.content.Context
import android.media.MediaScannerConnection
import com.mediaorganizer.app.domain.models.MediaTypes
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * The Download root, accessed with "All files access" (MANAGE_EXTERNAL_STORAGE).
 * Only used when the user chooses "Use Download", because Android 11+ won't let the folder
 * picker select Download itself.
 */
class FileMediaSource(context: Context, private val directory: File) : MediaSource {

    private val appContext = context.applicationContext

    override val displayLocation: String = "Internal storage/${directory.name}"

    override fun isAvailable(): Boolean =
        StorageUtils.hasAllFilesAccess() && directory.isDirectory && directory.canRead()

    override fun list(): List<SourceItem> =
        directory.listFiles()
            ?.asSequence()
            ?.filter { it.isFile }
            ?.mapNotNull { file ->
                MediaTypes.classify(file.name)?.let { type ->
                    SourceItem(file.absolutePath, file.name, file.length(), file.lastModified(), type)
                }
            }
            ?.toList()
            ?: emptyList()

    override fun stat(item: SourceItem): SourceItem? =
        File(item.ref).takeIf { it.isFile }?.let { item.copy(size = it.length(), lastModified = it.lastModified()) }

    override fun openInput(item: SourceItem): InputStream = FileInputStream(File(item.ref))

    override fun delete(item: SourceItem): Boolean {
        val file = File(item.ref)
        val deleted = file.delete() || !file.exists()
        // Tell MediaStore the file is gone so galleries don't show a dead entry.
        if (deleted) MediaScannerConnection.scanFile(appContext, arrayOf(file.absolutePath), null, null)
        return deleted
    }
}
