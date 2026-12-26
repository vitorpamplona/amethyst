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

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

/** An open `IDBDatabase`. */
internal external interface IndexedDb : JsAny {
    fun close()
}

/** A JavaScript promise whose value is a [T], or nothing. */
internal external interface JsPromise<T : JsAny?> : JsAny

/** The promise's value (null for `undefined`); [BrowserStorageException] with the browser's reason when it is rejected. */
internal suspend fun <T : JsAny?> JsPromise<T>.await(): T? {
    val promise = this
    return suspendCancellableCoroutine { continuation ->
        settle(
            promise = promise,
            onValue = { if (continuation.isActive) continuation.resume(it) },
            onError = { if (continuation.isActive) continuation.resumeWithException(BrowserStorageException(it)) },
        )
    }
}

/**
 * Opens [name], a database with the single object store [storeName], creating it the first time.
 *
 * One store per database: a new store in a shared one needs a version upgrade, which waits for every
 * other tab to let go of the database.
 */
internal suspend fun openIndexedDb(
    name: String,
    storeName: String,
): IndexedDb {
    if (!hasIndexedDb()) throw BrowserStorageUnavailableException("This browser gives the page no IndexedDB")
    return try {
        openDatabase(name, storeName).await()
    } catch (e: BrowserStorageException) {
        throw BrowserStorageUnavailableException("The browser could not open the page's database: ${e.message}", e)
    } ?: throw BrowserStorageUnavailableException("The browser opened no database")
}

private fun <T : JsAny?> settle(
    promise: JsPromise<T>,
    onValue: (T?) -> Unit,
    onError: (String) -> Unit,
): Unit =
    js(
        """{
            promise.then(
                value => onValue(value === undefined ? null : value),
                error => onError(error && error.name ? error.name + ': ' + error.message : String(error)))
        }""",
    )

// Reading `indexedDB` itself throws in a sandboxed frame.
private fun hasIndexedDb(): Boolean = js("{ try { return !!globalThis.indexedDB; } catch (e) { return false; } }")

// Lets go when another tab deletes or upgrades the database, which would otherwise wait for this one.
private fun openDatabase(
    name: String,
    storeName: String,
): JsPromise<IndexedDb> =
    js(
        """new Promise((resolve, reject) => {
            const request = globalThis.indexedDB.open(name, 1)
            request.onupgradeneeded = () => { request.result.createObjectStore(storeName) }
            request.onerror = () => reject(request.error)
            request.onsuccess = () => {
                const db = request.result
                db.onversionchange = () => db.close()
                resolve(db)
            }
        })""",
    )
