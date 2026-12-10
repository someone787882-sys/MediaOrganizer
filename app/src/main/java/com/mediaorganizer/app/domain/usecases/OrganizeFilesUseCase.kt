package com.mediaorganizer.app.domain.usecases

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.room.withTransaction
import com.mediaorganizer.app.data.database.ActivityEntity
import com.mediaorganizer.app.data.database.AppDatabase
import com.mediaorganizer.app.data.database.KnownFileEntity
import com.mediaorganizer.app.data.database.StateEntity
import com.mediaorganizer.app.data.preferences.SettingsRepository
import com.mediaorganizer.app.data.storage.FileMediaSource
import com.mediaorganizer.app.data.storage.MediaSource
import com.mediaorganizer.app.data.storage.SafDestination
import com.mediaorganizer.app.data.storage.SafMediaSource
import com.mediaorganizer.app.data.storage.SourceItem
import com.mediaorganizer.app.data.storage.StorageUtils
import com.mediaorganizer.app.domain.models.AppSettings
import com.mediaorganizer.app.domain.models.FolderMode
import com.mediaorganizer.app.domain.models.MediaType
import com.mediaorganizer.app.domain.models.MediaTypes
import com.mediaorganizer.app.domain.models.OperationMode
import com.mediaorganizer.app.domain.models.OperationStatus
import com.mediaorganizer.app.domain.models.SourceMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * The organizing engine. Every caller (service, worker, UI) goes through one Mutex, so files are
 * handled strictly one at a time and two files can never get the same folder number.
 *
 * Safety pipeline for each file:
 *  1. Seen twice with the same size and date at least [STABLE_MS] apart (still-downloading files wait).
 *  2. Re-checked right before work starts.
 *  3. A new numbered folder is created; a journal row (IN_PROGRESS) is written.
 *  4. Atomic move when the storage provider supports it, otherwise copy + fsync.
 *  5. Verified: bytes copied == original size == destination size, and the original didn't change.
 *  6. Only then is the original deleted (MOVE). Any failure rolls back the new folder and keeps the original.
 */
class OrganizeFilesUseCase(
    context: Context,
    private val db: AppDatabase,
    private val settingsRepository: SettingsRepository,
) {
    data class ScanResult(
        val processed: Int = 0,
        val failed: Int = 0,
        val waiting: Int = 0,
        /** When the caller should look again (stability window, retry back-off), or null if nothing is pending. */
        val nextCheckDelayMs: Long? = null,
        val problem: String? = null,
        val lastFailure: String? = null,
    )

    private sealed interface Outcome {
        data object Success : Outcome
        data object Skipped : Outcome
        data class Failure(val reason: String) : Outcome
    }

    private data class Observation(val size: Long, val modified: Long, val since: Long)
    private data class RetryState(val attempts: Int, val notBefore: Long)

    private val appContext = context.applicationContext
    private val activityDao = db.activityDao()
    private val knownDao = db.knownFileDao()
    private val stateDao = db.stateDao()
    private val mutex = Mutex()
    private val observations = HashMap<String, Observation>()
    private val retries = HashMap<String, RetryState>()

    suspend fun runOnce(): ScanResult = mutex.withLock {
        withContext(Dispatchers.IO) { scanAndProcess() }
    }

    /** Marks every file currently in the source as "already there" so only new arrivals are organized. */
    suspend fun snapshotBaseline(): Int = mutex.withLock {
        withContext(Dispatchers.IO) {
            val source = buildSource(settingsRepository.current())
            if (source == null || !source.isAvailable()) return@withContext 0
            val items = runCatching { source.list() }.getOrDefault(emptyList())
            val now = System.currentTimeMillis()
            knownDao.insertAll(items.map { KnownFileEntity(it.fingerprint, KnownFileEntity.BASELINE, now) })
            observations.clear()
            items.size
        }
    }

    /** Changes the next folder number. Waits for any file in progress, so numbering can't race. */
    suspend fun setNextNumber(value: Int) = mutex.withLock {
        withContext(Dispatchers.IO) {
            db.withTransaction {
                val state = stateDao.get() ?: StateEntity()
                stateDao.put(state.copy(nextNumber = value.coerceAtLeast(1), currentGroup = null))
            }
        }
    }

    /**
     * "Next folder": the file being processed right now (if any) finishes in the current folder,
     * then the next file starts a new numbered folder.
     */
    suspend fun startNewFolder() = mutex.withLock {
        withContext(Dispatchers.IO) {
            db.withTransaction {
                stateDao.get()?.let { stateDao.put(it.copy(currentGroup = null)) }
            }
        }
    }

    fun buildSource(settings: AppSettings): MediaSource? = runCatching {
        when (settings.sourceMode) {
            SourceMode.DOWNLOADS -> FileMediaSource(appContext, StorageUtils.downloadsDir())
            SourceMode.FOLDER -> settings.sourceUri?.let { SafMediaSource(appContext, Uri.parse(it)) }
        }
    }.getOrNull()

    private fun buildDestination(settings: AppSettings): SafDestination? = runCatching {
        settings.destinationUri?.let { SafDestination(appContext, Uri.parse(it)) }
    }.getOrNull()

    private suspend fun scanAndProcess(): ScanResult {
        val settings = settingsRepository.current()
        val source = buildSource(settings) ?: return ScanResult(problem = "Choose a source folder")
        val dest = buildDestination(settings) ?: return ScanResult(problem = "Choose a destination folder")
        if (!source.isAvailable()) {
            return ScanResult(problem = "Can't read the source folder. Check access or storage.", nextCheckDelayMs = UNAVAILABLE_RETRY_MS)
        }
        if (!dest.isAvailable()) {
            return ScanResult(problem = "Can't write to the destination folder. Check access or storage.", nextCheckDelayMs = UNAVAILABLE_RETRY_MS)
        }

        recoverInterrupted(dest)

        val listed = try {
            source.list()
        } catch (e: Exception) {
            return ScanResult(problem = "Couldn't list the source folder", nextCheckDelayMs = UNAVAILABLE_RETRY_MS)
        }
        val items = listed.filter { MediaTypes.accepts(settings.mediaFilter, it.type) }
        observations.keys.retainAll(items.mapTo(HashSet()) { it.ref })
        retries.keys.retainAll(items.mapTo(HashSet()) { it.fingerprint })

        val now = SystemClock.elapsedRealtime()
        val ready = ArrayList<SourceItem>()
        var waiting = 0
        var nextDelay: Long? = null
        fun checkAgainIn(ms: Long) {
            nextDelay = nextDelay?.let { minOf(it, ms) } ?: ms
        }

        for (item in items) {
            if (item.size <= 0L) continue // empty placeholder; a later change event will bring it back
            if (knownDao.exists(item.fingerprint)) {
                observations.remove(item.ref)
                continue
            }
            val retry = retries[item.fingerprint]
            if (retry != null) {
                if (retry.attempts >= MAX_ATTEMPTS) continue
                if (now < retry.notBefore) {
                    checkAgainIn(retry.notBefore - now)
                    continue
                }
            }
            val seen = observations[item.ref]
            if (seen == null || seen.size != item.size || seen.modified != item.lastModified) {
                observations[item.ref] = Observation(item.size, item.lastModified, now)
                waiting++
                checkAgainIn(STABLE_MS)
                continue
            }
            val stableFor = now - seen.since
            if (stableFor < STABLE_MS) {
                waiting++
                checkAgainIn(STABLE_MS - stableFor)
                continue
            }
            ready += item
        }

        var processed = 0
        var failed = 0
        var lastFailure: String? = null
        if (ready.isNotEmpty()) {
            val taken = dest.childNames()
            // Oldest first, so folder numbers follow the order files arrived in.
            for (item in ready.sortedBy { it.lastModified }) {
                when (val outcome = processItem(item, source, dest, settings, taken)) {
                    Outcome.Success -> {
                        processed++
                        observations.remove(item.ref)
                        retries.remove(item.fingerprint)
                    }
                    Outcome.Skipped -> {
                        observations.remove(item.ref)
                        checkAgainIn(STABLE_MS)
                    }
                    is Outcome.Failure -> {
                        failed++
                        lastFailure = "${item.name}: ${outcome.reason}"
                        observations.remove(item.ref)
                        val attempts = (retries[item.fingerprint]?.attempts ?: 0) + 1
                        val delay = RETRY_DELAYS_MS.getOrElse(attempts - 1) { RETRY_DELAYS_MS.last() }
                        retries[item.fingerprint] = RetryState(attempts, SystemClock.elapsedRealtime() + delay)
                        if (attempts < MAX_ATTEMPTS) checkAgainIn(delay)
                    }
                }
            }
        }
        return ScanResult(processed, failed, waiting, nextDelay, null, lastFailure)
    }

    private data class TargetFolder(val number: Int, val uri: Uri, val created: Boolean)

    private suspend fun processItem(
        item: SourceItem,
        source: MediaSource,
        dest: SafDestination,
        settings: AppSettings,
        taken: MutableSet<String>,
    ): Outcome {
        val fresh = source.stat(item) ?: return Outcome.Skipped
        if (fresh.size != item.size || fresh.lastModified != item.lastModified) return Outcome.Skipped

        val folder = try {
            resolveFolder(dest, settings, taken)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return recordFailure(item, source, dest, settings, "Couldn't create a numbered folder (${e.message})")
        }
        val number = folder.number
        val folderUri = folder.uri

        val journal = ActivityEntity(
            fileName = item.name,
            mediaType = item.type,
            sourceLocation = source.displayLocation,
            destinationLocation = "${dest.displayLocation}/$number",
            folderNumber = number,
            timestamp = System.currentTimeMillis(),
            status = OperationStatus.IN_PROGRESS,
            operation = settings.operationMode,
            sizeBytes = item.size,
            fingerprint = item.fingerprint,
            sourceRef = item.ref,
            destFolderRef = folderUri.toString(),
            folderCreated = folder.created,
        )
        var entry = journal.copy(id = activityDao.insert(journal))
        var originalConsumed = false
        try {
            // In a shared folder a file with the same name may already exist: then never move onto it.
            val nameTaken = !folder.created && dest.findChild(folderUri, item.name) != null
            if (settings.operationMode == OperationMode.MOVE && source is SafMediaSource && !nameTaken) {
                val moved = source.tryMoveInto(item, folderUri)
                if (moved != null) {
                    originalConsumed = true
                    entry = entry.copy(destFileRef = moved.toString())
                }
            }
            if (!originalConsumed && source.stat(item) == null) {
                // A move attempt that reported failure may still have gone through; accept it only if complete.
                val landed = if (nameTaken) null else dest.findChild(folderUri, item.name)
                if (landed != null && dest.size(landed) == item.size) {
                    originalConsumed = true
                    entry = entry.copy(destFileRef = landed.toString())
                } else {
                    throw IOException("The original disappeared before it could be copied")
                }
            }
            if (!originalConsumed) {
                // The provider adds " (1)" to the name if it already exists, so nothing is overwritten.
                val target = dest.createFile(folderUri, item.name) ?: throw IOException("Couldn't create the destination file")
                entry = entry.copy(destFileRef = target.toString())
                activityDao.update(entry)
                copyAndVerify(item, source, dest, target)
                if (settings.operationMode == OperationMode.MOVE) {
                    if (!source.delete(item)) throw IOException("Copied, but the original couldn't be deleted")
                    originalConsumed = true
                }
            }
            commitSuccess(entry, message = null)
            return Outcome.Success
        } catch (e: Exception) {
            // Cancelled mid-way: leave the journal row IN_PROGRESS; the next run finishes or rolls back.
            if (e is CancellationException) throw e
            val reason = e.message ?: e.javaClass.simpleName
            val originalStillThere = source.stat(item) != null
            if (!originalConsumed && originalStillThere) {
                if (folder.created) {
                    runCatching { dest.delete(folderUri) }
                    taken.remove(number.toString())
                } else {
                    entry.destFileRef?.let { ref -> runCatching { dest.delete(Uri.parse(ref)) } }
                }
            }
            activityDao.update(
                entry.copy(status = OperationStatus.FAILED, message = reason, timestamp = System.currentTimeMillis())
            )
            return Outcome.Failure(reason)
        }
    }

    /** Picks the folder for the next file: the current group folder, or a new numbered folder. */
    private suspend fun resolveFolder(dest: SafDestination, settings: AppSettings, taken: MutableSet<String>): TargetFolder {
        val state = stateDao.get()
        val firstCandidate = (state?.nextNumber ?: settings.startingNumber).coerceAtLeast(1)
        val grouping = settings.folderMode == FolderMode.SAME_UNTIL_NEXT
        val group = if (grouping) state?.currentGroup else null
        if (group != null) {
            dest.findTopLevelFolder(group.toString())?.let { return TargetFolder(group, it, created = false) }
        }
        // No group yet, or its folder was deleted: create it (or the next free number).
        val (number, uri) = createNumberedFolder(dest, group ?: firstCandidate, taken)
        if (grouping) {
            db.withTransaction {
                val current = stateDao.get() ?: StateEntity(nextNumber = firstCandidate)
                stateDao.put(current.copy(currentGroup = number))
            }
        }
        return TargetFolder(number, uri, created = true)
    }

    /** Creates folder "N" (first free number >= [start]). Never reuses or overwrites an existing name. */
    private fun createNumberedFolder(dest: SafDestination, start: Int, taken: MutableSet<String>): Pair<Int, Uri> {
        var number = start
        repeat(MAX_FOLDER_ATTEMPTS) {
            while (taken.contains(number.toString())) number++
            val name = number.toString()
            val uri = dest.createFolder(name) ?: throw IOException("the storage refused to create folder $name")
            val actual = dest.displayName(uri)
            if (actual == name) {
                taken += name
                return number to uri
            }
            // The provider renamed it (e.g. "5 (1)") because the name was taken: undo and try the next one.
            runCatching { dest.delete(uri) }
            taken += name
            number++
        }
        throw IOException("no free folder number found")
    }

    private fun copyAndVerify(item: SourceItem, source: MediaSource, dest: SafDestination, target: Uri) {
        val copied = source.openInput(item).use { input -> dest.write(target, input) }
        val after = source.stat(item) ?: throw IOException("The original disappeared while copying")
        if (after.size != item.size || after.lastModified != item.lastModified) {
            throw IOException("The original changed while copying (still downloading?)")
        }
        if (copied != item.size) throw IOException("Copied $copied of ${item.size} bytes")
        val written = dest.size(target) ?: throw IOException("The copy is missing after writing")
        if (written != item.size) throw IOException("The copy is incomplete ($written of ${item.size} bytes)")
    }

    private suspend fun commitSuccess(entry: ActivityEntity, message: String?) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            activityDao.update(entry.copy(status = OperationStatus.SUCCESS, message = message, timestamp = now))
            val number = entry.folderNumber ?: 0
            val state = stateDao.get() ?: StateEntity(nextNumber = number + 1)
            stateDao.put(
                state.copy(
                    nextNumber = maxOf(state.nextNumber, number + 1),
                    totalImages = state.totalImages + if (entry.mediaType == MediaType.IMAGE) 1 else 0,
                    totalVideos = state.totalVideos + if (entry.mediaType == MediaType.VIDEO) 1 else 0,
                    lastFileName = entry.fileName,
                    lastFolderNumber = number,
                    lastProcessedAt = now,
                )
            )
            if (entry.operation == OperationMode.COPY) {
                knownDao.insert(KnownFileEntity(entry.fingerprint, KnownFileEntity.PROCESSED, now))
            }
        }
    }

    private suspend fun recordFailure(
        item: SourceItem,
        source: MediaSource,
        dest: SafDestination,
        settings: AppSettings,
        reason: String,
    ): Outcome {
        activityDao.insert(
            ActivityEntity(
                fileName = item.name,
                mediaType = item.type,
                sourceLocation = source.displayLocation,
                destinationLocation = dest.displayLocation,
                folderNumber = null,
                timestamp = System.currentTimeMillis(),
                status = OperationStatus.FAILED,
                operation = settings.operationMode,
                sizeBytes = item.size,
                message = reason,
                fingerprint = item.fingerprint,
                sourceRef = item.ref,
                destFolderRef = null,
            )
        )
        return Outcome.Failure(reason)
    }

    private suspend fun markFailed(row: ActivityEntity, message: String) {
        activityDao.update(row.copy(status = OperationStatus.FAILED, message = message, timestamp = System.currentTimeMillis()))
    }

    /** Finishes or rolls back operations that were cut off (app killed, phone switched off, …). */
    private suspend fun recoverInterrupted(dest: SafDestination) {
        for (row in activityDao.inProgress()) {
            try {
                val folderUri = row.destFolderRef?.let(Uri::parse)
                // Only trust a name lookup when the folder belonged to this file alone.
                val copy = row.destFileRef?.let(Uri::parse)
                    ?: if (row.folderCreated) folderUri?.let { dest.findChild(it, row.fileName) } else null
                val copyComplete = copy != null && dest.size(copy) == row.sizeBytes
                val originalSize = StorageUtils.sizeOfRef(appContext, row.sourceRef)
                val rollback: () -> Unit = {
                    if (row.folderCreated) folderUri?.let { runCatching { dest.delete(it) } }
                    else row.destFileRef?.let { runCatching { dest.delete(Uri.parse(it)) } }
                }
                when {
                    copyComplete && (row.operation == OperationMode.COPY || originalSize == null) ->
                        commitSuccess(row, "Completed after an interruption")
                    copyComplete && originalSize == row.sizeBytes -> {
                        if (StorageUtils.deleteRef(appContext, row.sourceRef)) {
                            commitSuccess(row, "Completed after an interruption")
                        } else {
                            rollback()
                            markFailed(row, "Interrupted. The original was kept and will be retried.")
                        }
                    }
                    originalSize != null -> {
                        rollback()
                        markFailed(row, "Interrupted. The original was kept and will be retried.")
                    }
                    else -> markFailed(row, "Interrupted. Check folder ${row.folderNumber} for this file.")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                markFailed(row, "Recovery failed: ${e.message}")
            }
        }
    }

    companion object {
        const val STABLE_MS = 5_000L
        const val UNAVAILABLE_RETRY_MS = 60_000L
        private const val MAX_ATTEMPTS = 3
        private const val MAX_FOLDER_ATTEMPTS = 50
        private val RETRY_DELAYS_MS = listOf(30_000L, 120_000L, 600_000L)
    }
}
