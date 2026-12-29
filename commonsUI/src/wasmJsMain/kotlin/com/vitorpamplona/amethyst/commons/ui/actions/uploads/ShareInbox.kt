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

package com.vitorpamplona.amethyst.commons.ui.actions.uploads

import com.vitorpamplona.amethyst.commons.model.navigation.limitToRouteTextArg
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.ui.navigation.sharedTextOf
import com.vitorpamplona.amethyst.commons.ui.platform.BrowserFile
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.js

/** Something another app shared with the installed web app, kept by `service-worker.js`. */
class ReceivedShare internal constructor(
    val id: String,
    val text: String?,
    internal val files: List<BrowserFile>,
    /** The browser had no room for its files. */
    val lostFiles: Boolean,
) {
    val fileNames: List<String> get() = files.map { it.name }

    val mimeTypes: List<String> get() = files.map { it.type }
}

/**
 * What other apps shared and the user has not dealt with yet. The service worker puts a share there and
 * it stays until [remove], a day at most: through the page's reload, a login, a password to type, or
 * the wait for the other tab that runs the app.
 */
object ShareInbox {
    /** Emits at once, and after each share that arrives while the app runs, in this tab or another window. */
    fun arrivals(): Flow<Unit> =
        callbackFlow {
            val channel = listenToOtherWindows({ trySend(Unit) }, {})
            trySend(Unit)
            awaitClose { closeChannel(channel) }
        }.buffer(Channel.CONFLATED)

    /** Addresses another window was opened at while this one runs the app: see [handOver]. */
    fun handedOver(): Flow<String> =
        callbackFlow {
            val channel = listenToOtherWindows({}, { trySend(it) })
            awaitClose { closeChannel(channel) }
        }

    /** Asks the tab that runs the app to open [address]. */
    fun handOver(address: String) = postAddress(address)

    /** The oldest share waiting, if any. */
    suspend fun next(): ReceivedShare? {
        val stored =
            suspendCancellableCoroutine<StoredShare?> { continuation ->
                readOldestShare { if (continuation.isActive) continuation.resume(it) }
            } ?: return null
        return ReceivedShare(
            id = stored.id,
            text = sharedTextOf(stored.title, stored.text, stored.url)?.limitToRouteTextArg(),
            files = List(fileCount(stored)) { fileOf(stored, it) },
            lostFiles = stored.lostFiles,
        )
    }

    /** The user chose what to do with it, or closed it. */
    suspend fun remove(id: String) = suspendCancellableCoroutine { continuation -> deleteShare(id) { if (continuation.isActive) continuation.resume(Unit) } }
}

/**
 * The files of the share the user is posting, by the address its composer's route carries. The browser
 * keeps them on the disk; [rememberSharedMediaResolver] reads them when the composer opens.
 */
object SharedFiles {
    private const val PREFIX = "shared-file:"

    private var files: Map<String, BrowserFile> = emptyMap()

    /** Shares for the composer on screen, which adds them to its text instead of a new one opening. */
    internal val inPlace = MutableSharedFlow<ReceivedShare>(extraBufferCapacity = 1)

    /** The addresses of [share]'s files. Those of the share before stop working. */
    fun open(share: ReceivedShare): List<String> {
        files = share.files.withIndex().associate { (index, file) -> "$PREFIX${share.id}/$index" to file }
        return files.keys.toList()
    }

    fun addToOpenComposer(share: ReceivedShare) {
        inPlace.tryEmit(share)
    }

    /** The browser's `File` at [address], or null for an address of another kind or from before a reload. */
    fun fileAt(address: String): JsAny? = files[address]

    internal fun isShared(address: String) = address.startsWith(PREFIX)

    internal suspend fun read(address: String): SelectedMedia? = files[address]?.copyToTemp()
}

/** A record of the worker's database. */
private external interface StoredShare : JsAny {
    val id: String
    val title: String
    val text: String
    val url: String
    val lostFiles: Boolean
}

private external interface OtherWindows : JsAny

private fun fileCount(share: StoredShare): Int = js("share.files.length")

private fun fileOf(
    share: StoredShare,
    index: Int,
): BrowserFile = js("share.files[index]")

// The database, its version and its store are the worker's too (service-worker.js): change both.
// Ids start with the time in milliseconds, so they sort by it.
private fun readOldestShare(onDone: (StoredShare?) -> Unit): Unit =
    js(
        """{
            const opening = globalThis.indexedDB.open('amethyst-shares', 1)
            opening.onupgradeneeded = () => opening.result.createObjectStore('shares', { keyPath: 'id' })
            opening.onerror = () => onDone(null)
            opening.onsuccess = () => {
                const db = opening.result
                const transaction = db.transaction('shares', 'readwrite')
                const shares = transaction.objectStore('shares')
                shares.delete(IDBKeyRange.upperBound(String(Date.now() - 24 * 60 * 60 * 1000)))
                const reading = shares.getAll(null, 1)
                transaction.oncomplete = () => { db.close(); onDone(reading.result[0] || null) }
                transaction.onabort = () => { db.close(); onDone(null) }
            }
        }""",
    )

private fun deleteShare(
    id: String,
    onDone: () -> Unit,
): Unit =
    js(
        """{
            const opening = globalThis.indexedDB.open('amethyst-shares', 1)
            opening.onupgradeneeded = () => opening.result.createObjectStore('shares', { keyPath: 'id' })
            opening.onerror = () => onDone()
            opening.onsuccess = () => {
                const db = opening.result
                const transaction = db.transaction('shares', 'readwrite')
                transaction.objectStore('shares').delete(id)
                transaction.oncomplete = transaction.onabort = () => { db.close(); onDone() }
            }
        }""",
    )

private fun listenToOtherWindows(
    onShare: () -> Unit,
    onAddress: (String) -> Unit,
): OtherWindows =
    js(
        """(() => {
            const channel = new BroadcastChannel('amethyst-shares')
            channel.onmessage = event => {
                if (event.data && typeof event.data.address === 'string') onAddress(event.data.address)
                else onShare()
            }
            return channel
        })()""",
    )

private fun closeChannel(channel: OtherWindows): Unit = js("{ channel.close(); }")

private fun postAddress(address: String): Unit =
    js(
        """{
            const channel = new BroadcastChannel('amethyst-shares')
            channel.postMessage({ address: address })
            channel.close()
        }""",
    )
