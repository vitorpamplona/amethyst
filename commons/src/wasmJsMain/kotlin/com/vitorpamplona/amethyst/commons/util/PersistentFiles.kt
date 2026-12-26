/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.util

import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path
import okio.Path.Companion.toPath
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Keeps the files of [platformFileSystem] in IndexedDB, so they survive a reload.
 *
 * [open] reads every kept file into memory, once, before the app touches one: until then
 * [platformFileSystem] refuses every path but the temporary and cache ones, since a store told "no
 * such file" would start over and write that on top of what is stored. From then on the memory is
 * what the app reads, and each finished change (a written file closed or flushed, a move, a deletion,
 * a new directory) is written behind it. The changes made while one write runs go together in the
 * next, in one transaction, so what is stored is always the files as they all were at one moment: a
 * move is never half done, and a file is never older than one that was finished before it.
 *
 * **A finished write is not yet a stored one.** A page that dies loses the last few milliseconds,
 * more while the disk is busy or full. What must be stored before something else happens (MLS state,
 * before the message that used its keys is sent) calls [flush] and waits.
 *
 * **One tab only.** Tabs share what is stored, but each has its own memory: a second one does not see
 * what the first wrote after it opened, and writes its own files over the first's. For MLS that
 * reuses keys and forks the group. So [open] needs [TabLock.claim] first, and refuses when another
 * tab is the owner. Where the browser can't tell ([TabOwnership.UNKNOWN]) it goes on, unprotected:
 * whether to run at all is then the app's call.
 *
 * What is stored is exactly what the app wrote: a file that needs encrypting is encrypted by its
 * store, with [SecretEncryption][com.vitorpamplona.amethyst.commons.model.preferences.SecretEncryption].
 */
object PersistentFiles {
    private const val TAG = "PersistentFiles"
    private const val DATABASE = "amethyst-files"
    private const val STORE = "files"

    /** The trust network's folder (`AccountCacheState`): tens of MB that a download brings back. */
    private const val REFETCHABLE = "/wot/"
    private val FIRST_RETRY = 5.seconds
    private val LAST_RETRY = 5.minutes

    /** For the app's own files. */
    val filesDirectory: Path = "/files".toPath()

    /** For what can be fetched or made again: kept in memory only, and gone with the page. */
    val cacheDirectory: Path = "/cache".toPath()

    private sealed interface Change {
        class File(
            val contents: InMemoryFileSystem.FileContents,
        ) : Change

        class Directory(
            val createdAt: Long,
        ) : Change

        data object Deletion : Change
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val openMutex = Mutex()
    private var database: IndexedDb? = null

    /** Whether the store ever held something: then an empty one means the user cleared the site's data. */
    private var hasStored = false

    /** What each path became since it was last stored, for the next transaction. */
    private var pending = HashMap<String, Change>()
    private val writeMutex = Mutex()
    private var writer: Job? = null
    private val changed = Channel<Unit>(Channel.CONFLATED)

    private val _writeFailure = MutableStateFlow<BrowserStorageException?>(null)

    /**
     * Why the last write failed (the browser's quota is full, the user cleared the site's data), null
     * once one succeeds again. The files are then in memory only; they are kept, and tried again.
     */
    val writeFailure: StateFlow<BrowserStorageException?> = _writeFailure

    /** Whether closing the page now would lose a change: what a `beforeunload` handler asks. */
    val hasUnsavedChanges: Boolean get() = pending.isNotEmpty() || writeMutex.isLocked

    /**
     * Loads the kept files. Calls at the same time wait for one result, later ones return at once, and
     * one that failed can be tried again: it changed nothing.
     *
     * @throws IllegalStateException when [TabLock.claim] was not called, or another tab is the owner.
     * @throws BrowserStorageUnavailableException when the browser gives this page no IndexedDB.
     * @throws BrowserStorageException when the stored files can't be read.
     */
    suspend fun open() {
        openMutex.withLock {
            if (database != null) return
            check(TabLock.ownership != null) { "TabLock.claim() has to say this tab may write files first" }
            check(TabLock.ownership != TabOwnership.OTHER_TAB) { "Another tab writes the files" }
            val db = openIndexedDb(DATABASE, STORE)
            try {
                val stored = readAll(db, STORE).await() ?: throw BrowserStorageException("The browser returned no files")
                hasStored = stored.length > 0
                restore(stored)
            } catch (e: Throwable) {
                db.close()
                throw e
            }
            inMemoryFileSystem.changes = Listener
            database = db
        }
    }

    /**
     * Returns once every change finished before this call is stored on disk.
     *
     * @throws BrowserStorageException when it could not be. The changes stay queued.
     */
    suspend fun flush() = writeMutex.withLock { writePending() }

    internal fun requireOpen(path: Path) {
        check(database != null || !isPersisted(path)) { "PersistentFiles.open() has not finished: $path can't be used yet" }
    }

    /** Everything is checked before the first file is put back, so a failure leaves nothing behind. */
    private fun restore(stored: StoredFiles) {
        val files = ArrayList<() -> Unit>(stored.length)
        for (i in 0 until stored.length) {
            val path = pathAt(stored, i).toPath()
            val createdAt = createdAt(stored, i).toLong()
            val modifiedAt = modifiedAt(stored, i).toLong()
            if (isDirectory(stored, i)) {
                files += { inMemoryFileSystem.restoreDirectory(path, createdAt) }
            } else {
                val bytes = bytesAt(stored, i)?.toByteArray() ?: throw BrowserStorageException("The stored file $path is damaged")
                files += { inMemoryFileSystem.restoreFile(path, bytes, createdAt, modifiedAt) }
            }
        }
        inMemoryFileSystem.restoreDirectory(filesDirectory, currentTimeMillis())
        files.forEach { it() }
    }

    private object Listener : InMemoryFileSystem.ChangeListener {
        override fun onFile(
            path: Path,
            contents: InMemoryFileSystem.FileContents,
        ) = record(path, Change.File(contents))

        override fun onDirectory(
            path: Path,
            createdAt: Long,
        ) = record(path, Change.Directory(createdAt))

        override fun onDelete(path: Path) = record(path, Change.Deletion)
    }

    private fun record(
        path: Path,
        change: Change,
    ) {
        if (!isPersisted(path)) {
            if (change is Change.File) change.contents.release()
            return
        }
        pending[path.toString()] = change
        val _ = changed.trySend(Unit)
        startWriter()
    }

    private fun startWriter() {
        if (writer?.isActive != true) writer = scope.launch { writeUntilStored() }
    }

    private suspend fun writeUntilStored() {
        var retry = FIRST_RETRY
        while (pending.isNotEmpty()) {
            try {
                val _ = changed.tryReceive()
                flush()
                retry = FIRST_RETRY
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Logged by writePending. A new change may be the deletion that makes room.
                val _ = withTimeoutOrNull(retry) { changed.receive() }
                retry = minOf(retry * 2, LAST_RETRY)
            }
        }
    }

    /** One transaction with everything pending. Holds [writeMutex]. */
    private suspend fun writePending() {
        if (pending.isEmpty()) return
        if (database == null) return
        val changes = pending
        pending = HashMap()
        try {
            // To its end even when the caller gives up: the transaction runs either way.
            withContext(NonCancellable) { store(changes) }
        } catch (e: Throwable) {
            // Back in the queue, under what changed since: a path's newest state is the one to store.
            for ((path, change) in changes) if (path !in pending) pending[path] = change
            startWriter()
            if (e is CancellationException) throw e
            Log.e(TAG, "Could not store ${changes.size} changed files; they are kept in memory and tried again", e)
            // A JavaScript exception (no memory for the copy) is a Throwable that no caller expects.
            val failure = e as? BrowserStorageException ?: BrowserStorageException("The changed files could not be copied", e)
            _writeFailure.value = failure
            throw failure
        }
        changes.values.forEach { if (it is Change.File) it.contents.release() }
        _writeFailure.value = null
    }

    private suspend fun store(changes: Map<String, Change>) {
        try {
            commitReconnecting(batchOf(changes))
        } catch (e: BrowserStorageException) {
            if (!e.isQuotaExceeded()) throw e
            // The large downloads that can be made again must not keep a login or a group's keys from
            // being stored. They stay in memory for this visit, and are fetched again in the next.
            val (large, needed) = changes.entries.partition { (path, change) -> change is Change.File && REFETCHABLE in path }
            if (large.isEmpty()) throw e
            Log.w(TAG) { "The browser has no room for ${large.size} files that can be fetched again: not stored" }
            commitReconnecting(batchOf(needed.associate { it.toPair() } + large.associate { it.key to Change.Deletion }))
        }
    }

    private fun batchOf(changes: Map<String, Change>): FileBatch {
        val batch = newBatch()
        for ((path, change) in changes) {
            when (change) {
                is Change.File -> {
                    val contents = change.contents
                    addFile(batch, path, contents.bytes.toJsBytes(contents.size), contents.createdAt.toDouble(), contents.modifiedAt.toDouble())
                }

                is Change.Directory -> {
                    addDirectory(batch, path, change.createdAt.toDouble())
                }

                Change.Deletion -> {
                    addDeletion(batch, path)
                }
            }
        }
        return batch
    }

    /**
     * The browser may close the connection under the page (Safari does to one in the background), and
     * a closed one fails every write after it. So any failure but a full disk is tried once more on a
     * new connection.
     */
    private suspend fun commitReconnecting(batch: FileBatch) {
        val db = database ?: throw BrowserStorageException("The page's database is not open")
        try {
            commit(db, STORE, batch).await()
        } catch (e: BrowserStorageException) {
            if (e.isQuotaExceeded()) throw e
            Log.w(TAG, "The write failed; opening the page's database again", e)
            db.close()
            val reopened = openIndexedDb(DATABASE, STORE)
            database = reopened
            // Cleared by the user or the browser, along with the key that opens the encrypted files:
            // a few new files on their own would not make a login that works.
            if (hasStored && firstKey(reopened, STORE).await() == null) {
                throw BrowserStorageException("The site's stored data was cleared while the page was open", e)
            }
            commit(reopened, STORE, batch).await()
        }
        hasStored = true
    }

    private fun BrowserStorageException.isQuotaExceeded() = message?.startsWith("QuotaExceededError") == true
}

/** Every record of the store: `{ keys: string[], values: object[], length }`. */
private external interface StoredFiles : JsAny {
    val length: Int
}

private external interface FileBatch : JsAny

private fun readAll(
    db: IndexedDb,
    storeName: String,
): JsPromise<StoredFiles> =
    js(
        """new Promise((resolve, reject) => {
            const transaction = db.transaction(storeName, 'readonly')
            const store = transaction.objectStore(storeName)
            const keys = store.getAllKeys()
            const values = store.getAll()
            transaction.oncomplete = () => resolve({ keys: keys.result, values: values.result, length: keys.result.length })
            transaction.onabort = () => reject(transaction.error)
        })""",
    )

/** Null when the store holds nothing, else a key of it. */
private fun firstKey(
    db: IndexedDb,
    storeName: String,
): JsPromise<JsAny> =
    js(
        """new Promise((resolve, reject) => {
            const transaction = db.transaction(storeName, 'readonly')
            const cursor = transaction.objectStore(storeName).openKeyCursor()
            transaction.oncomplete = () => resolve(cursor.result)
            transaction.onabort = () => reject(transaction.error)
        })""",
    )

private fun pathAt(
    files: StoredFiles,
    index: Int,
): String = js("String(files.keys[index])")

private fun isDirectory(
    files: StoredFiles,
    index: Int,
): Boolean = js("!!files.values[index] && files.values[index].directory === true")

private fun bytesAt(
    files: StoredFiles,
    index: Int,
): JsBytes? = js("files.values[index] && files.values[index].bytes instanceof Uint8Array ? files.values[index].bytes : null")

private fun createdAt(
    files: StoredFiles,
    index: Int,
): Double = js("Number(files.values[index] && files.values[index].createdAt) || 0")

private fun modifiedAt(
    files: StoredFiles,
    index: Int,
): Double = js("Number(files.values[index] && files.values[index].modifiedAt) || 0")

private fun newBatch(): FileBatch = js("[]")

private fun addFile(
    batch: FileBatch,
    path: String,
    bytes: JsBytes,
    createdAt: Double,
    modifiedAt: Double,
): Unit = js("{ batch.push([path, { bytes: bytes, createdAt: createdAt, modifiedAt: modifiedAt }]); }")

private fun addDirectory(
    batch: FileBatch,
    path: String,
    createdAt: Double,
): Unit = js("{ batch.push([path, { directory: true, createdAt: createdAt }]); }")

private fun addDeletion(
    batch: FileBatch,
    path: String,
): Unit = js("{ batch.push([path, null]); }")

/** All of [batch] or, when the browser refuses any of it, none. On disk before it resolves. */
private fun commit(
    db: IndexedDb,
    storeName: String,
    batch: FileBatch,
): JsPromise<JsAny?> =
    js(
        """new Promise((resolve, reject) => {
            const transaction = db.transaction(storeName, 'readwrite', { durability: 'strict' })
            transaction.oncomplete = () => resolve()
            transaction.onabort = () => reject(transaction.error || new Error('the write was aborted'))
            const store = transaction.objectStore(storeName)
            try {
                for (const [path, value] of batch) value ? store.put(value, path) : store.delete(path)
            } catch (error) {
                reject(error)
                transaction.abort()
            }
        })""",
    )
