package com.tufein.valkyr.data.service

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.tufein.valkyr.util.ActionKind
import com.tufein.valkyr.util.ActionReason
import com.tufein.valkyr.util.DiskDir
import com.tufein.valkyr.util.DiskScanner
import com.tufein.valkyr.util.StorageHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

data class RemovalFile(val uri: String, val parent: String, val name: String, val bytes: Long, val path: String = name, val relativePath: String? = null)

/** Backups stay on the original volume. Their durable receipt is saved before the source is unlinked. */
@Singleton
class TrashService @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val copier: VerifiedDocumentCopy,
    private val history: OperationHistoryService,
    private val gate: StorageMoveGate,
    private val actionLog: ActionLogService
) {
    private val preferences = context.getSharedPreferences("library_recovery", Context.MODE_PRIVATE)
    var retentionDays: Int
        get() = preferences.getInt("days", 30)
        set(value) { preferences.edit().putInt("days", value.coerceIn(1, 365)).apply() }
    var autoClean: Boolean
        get() = preferences.getBoolean("auto_clean", false)
        set(value) { preferences.edit().putBoolean("auto_clean", value).apply() }
    init { CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { runCatching { cleanExpired() } } }

    /**
     * [consoleId], [fileName] (the library file name when known, else the first file's) and
     * [reason] (an [ActionReason] code) only go to the action history, so it can say why a game
     * went and offer Download again once the trash is emptied.
     */
    suspend fun move(
        files: List<RemovalFile>,
        title: String,
        consoleId: String? = null,
        fileName: String? = null,
        reason: String = ActionReason.BY_USER,
        directories: List<OperationDirectory> = emptyList()
    ): Int = withContext(Dispatchers.IO) {
        gate.lock.withLock {
            if (files.isEmpty() && directories.isEmpty()) return@withLock 0
            require(files.all { it.relativePath == null || safePath(it.relativePath) } && directories.all { safePath(it.name) })
            var operation = LibraryOperation(kind = "trash", title = title, directories = directories)
            history.put(operation)
            gate.hold("*")
            try {
                for (file in files.distinctBy { it.uri }) {
                    val parent = StorageHelper.getDocumentFile(context, file.parent) ?: error("Original folder unavailable")
                    val relativeParent = file.relativePath?.substringBeforeLast('/', "").orEmpty()
                    val trash = StorageHelper.createDirectory(parent, ".dogmatix-trash/${operation.id}" +
                        relativeParent.takeIf { it.isNotEmpty() }?.let { "/$it" }.orEmpty()) ?: error("Trash unavailable")
                    val target = copier.copy(Uri.parse(file.uri), trash, file.name)
                    val hash = copier.hash(Uri.parse(file.uri))
                    check(copier.mayRemove(Uri.parse(file.uri), target.uri, hash)) { "Source changed" }
                    operation = operation.copy(files = operation.files + OperationFile(file.uri, target.uri.toString(), file.path, file.bytes, hash, file.parent, relativePath = file.relativePath))
                    history.put(operation)
                }
                operation = operation.copy(phase = "ready")
                history.put(operation)
                var count = 0
                for (receipt in operation.files) {
                    if (copier.mayRemove(Uri.parse(receipt.source), Uri.parse(receipt.target), receipt.hash) && DiskScanner.delete(context, Uri.parse(receipt.source))) count++
                    else error("Original could not be removed; backup retained")
                }
                history.put(operation.copy(phase = "stored"))
                actionLog.record(
                    ActionKind.REMOVED, title, consoleId = consoleId, fileName = fileName ?: files.firstOrNull()?.name,
                    opId = operation.id, reason = reason, count = count, bytes = operation.files.sumOf { it.bytes }
                )
                count
            } catch (e: Exception) {
                history.put(operation.copy(phase = "interrupted"))
                throw e
            } finally { gate.release("*") }
        }
    }

    suspend fun restore(id: String) = withContext(Dispatchers.IO) {
        makeRoomForPrevious(id)
        gate.lock.withLock {
        val operation = history.get(id)?.takeIf { it.kind == "trash" && it.phase !in setOf("done", "purging") } ?: return@withLock
        gate.hold("*")
        try {
            history.put(operation.copy(phase = "restoring"))
            operation.directories.orEmpty().forEach { directory ->
                val root = StorageHelper.getDocumentFile(context, directory.parent) ?: error("Original folder unavailable")
                check(StorageHelper.createDirectory(root, directory.name) != null) { "Original folder unavailable" }
            }
            for (receipt in operation.files) {
                val root = StorageHelper.getDocumentFile(context, receipt.parent) ?: error("Original folder unavailable")
                val path = receipt.relativePath?.substringBeforeLast('/', "").orEmpty()
                val parent = if (path.isEmpty()) root else StorageHelper.createDirectory(root, path) ?: error("Original folder unavailable")
                val source = DocumentFile.fromSingleUri(context, Uri.parse(receipt.target)) ?: error("Backup unavailable")
                if (!source.exists()) {
                    val restored = parent.findFile(receipt.name.substringAfterLast('/')) ?: error("Backup unavailable")
                    check(copier.hash(restored.uri) == receipt.hash)
                    continue
                }
                check(copier.hash(source.uri) == receipt.hash) { "Backup changed" }
                val target = copier.copy(source.uri, parent, receipt.name.substringAfterLast('/'))
                check(copier.mayRemove(source.uri, target.uri, receipt.hash))
                check(source.delete()) { "Restored, but backup cleanup failed" }
            }
            cleanupTrashFolders(operation)
            history.put(operation.copy(phase = "done"))
            // The log's writer fills in the game's console and file name from the removal line.
            actionLog.record(
                ActionKind.RESTORED, operation.title, opId = id, count = operation.files.size, bytes = operation.files.sumOf { it.bytes }
            )
        } finally { gate.release("*") }
    } }

    /**
     * 3.5.0: the previous version of a file that a tool replaced (Tools -> RetroArch playlists) comes
     * back where a newer version of the same name stands now, and a restore never writes over a
     * different file. That newer version goes to the trash first, as an operation of its own that
     * can be restored in turn. Only for removals recorded with [ActionReason.RETROARCH_PLAYLIST].
     */
    private suspend fun makeRoomForPrevious(id: String) {
        val operation = history.get(id)?.takeIf { it.kind == "trash" && it.phase in setOf("stored", "restoring") } ?: return
        val receipt = operation.files.singleOrNull()?.takeIf { it.relativePath == null } ?: return
        if (actionLog.removal(id)?.reason != ActionReason.RETROARCH_PLAYLIST) return
        val parent = StorageHelper.getDocumentFile(context, receipt.parent) ?: return
        val name = receipt.name.substringAfterLast('/')
        val current = parent.findFile(name)?.takeIf { it.isFile } ?: return
        if (copier.hash(current.uri) == receipt.hash) return
        // Nothing is moved aside unless the restore that follows can actually bring the backup back.
        val backup = DocumentFile.fromSingleUri(context, Uri.parse(receipt.target))?.takeIf { it.exists() } ?: return
        if (copier.hash(backup.uri) != receipt.hash) return
        move(
            listOf(RemovalFile(current.uri.toString(), receipt.parent, name, current.length(), name)),
            name, fileName = name, reason = ActionReason.RETROARCH_PLAYLIST
        )
    }

    /** Verifies the original contents, rather than assuming an absent backup was restored. */
    suspend fun restoredFiles(id: String): Int = withContext(Dispatchers.IO) {
        val operation = history.get(id)?.takeIf { it.kind == "trash" && it.phase != "done" } ?: return@withContext 0
        operation.files.count { receipt ->
            runCatching {
                val root = StorageHelper.getDocumentFile(context, receipt.parent) ?: return@runCatching false
                val path = receipt.relativePath?.substringBeforeLast('/', "").orEmpty()
                val parent = if (path.isEmpty()) root else StorageHelper.findFile(root, path) ?: return@runCatching false
                val original = parent.findFile(receipt.name.substringAfterLast('/')) ?: return@runCatching false
                copier.hash(original.uri) == receipt.hash
            }.getOrDefault(false)
        }
    }

    /** Permanent purge: called only after explicit confirmation, or the opt-in retention policy. */
    suspend fun purge(id: String) { purge(id, ActionReason.BY_USER) }

    /** Empty every trash operation in [ids] that is still stored, as one confirmed action. Returns how many went. */
    suspend fun emptyAll(ids: Collection<String>): Int = withContext(Dispatchers.IO) {
        val operations = ids.distinct().mapNotNull { id ->
            history.get(id)?.takeIf { it.kind == "trash" && it.phase in setOf("stored", "purging") }
        }
        var done = 0
        var folded = 0
        var foldedBytes = 0L
        try {
            for (operation in operations) {
                val record = done < EMPTY_LINES
                if (purge(operation.id, ActionReason.BY_USER, record = record)) {
                    if (!record) { folded++; foldedBytes += operation.files.sumOf { it.bytes } }
                    done++
                }
            }
        } finally {
            if (folded > 0) actionLog.record(ActionKind.PURGED, reason = ActionReason.BY_USER, count = folded, bytes = foldedBytes)
        }
        done
    }

    /** [reason]: [ActionReason.BY_USER] or [ActionReason.EXPIRED], for the action history; [record] false leaves the line to a summary. */
    private suspend fun purge(id: String, reason: String, record: Boolean = true): Boolean = withContext(Dispatchers.IO) { gate.lock.withLock {
        val operation = history.get(id)?.takeIf { it.kind == "trash" && it.phase in setOf("stored", "purging") } ?: return@withLock false
        history.put(operation.copy(phase = "purging"))
        for (receipt in operation.files) {
            val target = DocumentFile.fromSingleUri(context, Uri.parse(receipt.target)) ?: error("Trash unavailable")
            if (target.exists()) {
                check(copier.hash(target.uri) == receipt.hash) { "Trash changed" }
                check(target.delete()) { "Trash could not be emptied" }
            }
        }
        // Before the receipt loses the paths it needs: an emptied trash should not leave folders behind.
        cleanupTrashFolders(operation)
        history.put(operation.copy(phase = "done"))
        if (!record) return@withLock true
        // The log's writer fills in the game's console and file name from the removal line (Download again needs them).
        actionLog.record(
            ActionKind.PURGED, operation.title, opId = id, reason = reason, count = operation.files.size, bytes = operation.files.sumOf { it.bytes }
        )
        true
    } }

    /** Delete the now-empty `.dogmatix-trash/<operation>` trees, and the trash root when it is empty too. */
    private fun cleanupTrashFolders(operation: LibraryOperation) {
        for (parent in operation.files.map { it.parent }.distinct()) {
            runCatching {
                val root = StorageHelper.getDocumentFile(context, parent) ?: return@runCatching
                val trash = root.findFile(".dogmatix-trash") ?: return@runCatching
                val dir = DiskScanner.dirOf(trash.uri) ?: return@runCatching
                deleteEmptyTree(dir)
            }.onFailure { Log.w("Valkyr", "Trash folder cleanup failed: ${it.javaClass.simpleName}") }
        }
    }

    /** True only when [dir] and every empty child could be removed; a strict listing guards against hidden files. */
    private fun deleteEmptyTree(dir: DiskDir): Boolean {
        val entries = DiskScanner.listOrNull(context, dir, strict = true) ?: return false
        for (entry in entries) {
            if (entry.isDirectory) deleteEmptyTree(DiskScanner.dirOf(dir, entry))
        }
        val left = DiskScanner.listOrNull(context, dir, strict = true) ?: return false
        if (left.isNotEmpty()) return false
        return DiskScanner.delete(context, DiskScanner.uriOf(dir))
    }

    suspend fun cleanExpired() {
        if (!autoClean) return
        val before = System.currentTimeMillis() - retentionDays * 86_400_000L
        val expired = history.entries.value.filter { it.kind == "trash" && it.phase == "stored" && it.time < before }
        // A big clean-up is a few lines and one "N more" line, so it cannot push the rest out of the history.
        var folded = 0
        var foldedBytes = 0L
        try {
            expired.forEachIndexed { i, op ->
                purge(op.id, ActionReason.EXPIRED, record = i < EXPIRED_LINES)
                if (i >= EXPIRED_LINES) { folded++; foldedBytes += op.files.sumOf { it.bytes } }
            }
        } finally {
            if (folded > 0) actionLog.record(ActionKind.PURGED, reason = ActionReason.EXPIRED, count = folded, bytes = foldedBytes)
        }
    }

    private companion object {
        const val EXPIRED_LINES = 8
        const val EMPTY_LINES = 8
        fun safePath(path: String): Boolean = path.isNotBlank() && !path.contains('\\') &&
            path.split('/').all { it.isNotBlank() && it !in setOf(".", "..", ".dogmatix-trash") }
    }
}
