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

package com.vitorpamplona.amethyst.commons.model.preferences

import com.vitorpamplona.amethyst.commons.util.BrowserStorageException
import com.vitorpamplona.amethyst.commons.util.BrowserStorageUnavailableException
import com.vitorpamplona.amethyst.commons.util.IndexedDb
import com.vitorpamplona.amethyst.commons.util.JsBytes
import com.vitorpamplona.amethyst.commons.util.JsPromise
import com.vitorpamplona.amethyst.commons.util.await
import com.vitorpamplona.amethyst.commons.util.openIndexedDb
import com.vitorpamplona.amethyst.commons.util.toByteArray
import com.vitorpamplona.amethyst.commons.util.toJsBytes
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

/** This browser's encryption key is there but can't be used. It is left as it is: a new one would not open what the old one encrypted. */
class WebSecretKeyUnreadableException(
    message: String,
    cause: Throwable? = null,
) : BrowserStorageException(message, cause)

/**
 * The key of [SecretEncryption] in a browser. [open] unlocks it once, before the app reads or writes
 * anything encrypted: Web Crypto only answers asynchronously, and [SecretEncryption] can't wait.
 *
 * It is 32 random bytes in IndexedDB, wrapped by an AES-GCM key that the browser made and won't
 * export, kept in the same record. So a copy of the values does not decrypt without the browser's own
 * key, whose bytes no script can read. It does not protect from code running in this page (it can
 * use the same key, and once open the data key is in the page's memory), nor from someone who has
 * the whole browser profile, where the browser keeps the wrapping key.
 */
object WebSecretKey {
    private const val TAG = "WebSecretKey"
    private const val DATABASE = "amethyst-secret-key"
    private const val STORE = "keys"
    private const val KEY_SIZE = 32
    private const val NONCE_SIZE = 12

    private val mutex = Mutex()
    private var dataKey: ByteArray? = null

    val isOpen: Boolean get() = dataKey != null

    /**
     * Unlocks this browser's key, making it the first time. Calls at the same time wait for one
     * result, later ones return at once, and one that failed can be tried again. Two tabs opening for
     * the first time together end up with the same key.
     *
     * @throws BrowserStorageUnavailableException when the browser gives this page no IndexedDB or no Web Crypto.
     * @throws WebSecretKeyUnreadableException when the stored key is damaged. It is never replaced.
     * @throws BrowserStorageException when the browser failed to read or write it.
     */
    suspend fun open() {
        mutex.withLock {
            if (dataKey == null) dataKey = loadOrCreate()
        }
    }

    internal fun requireOpen(): ByteArray = dataKey ?: throw IllegalStateException("WebSecretKey.open() has not finished: nothing can be encrypted or decrypted yet")

    private suspend fun loadOrCreate(): ByteArray {
        if (!hasWebCrypto()) throw BrowserStorageUnavailableException("This browser gives the page no Web Crypto, which needs https or localhost")
        val db = openIndexedDb(DATABASE, STORE)
        try {
            // Made before the transaction, which ends as soon as nothing is asked of it: it would not
            // outlive the wait for Web Crypto. The key goes unused when one is stored already.
            val stored = getOrAdd(db, STORE, newRecord()).await()
            return unwrap(stored)
        } finally {
            db.close()
        }
    }

    private suspend fun newRecord(): JsAny {
        val wrappingKey = generateWrappingKey().await() ?: throw BrowserStorageException("Web Crypto made no key")
        val key = RandomInstance.bytes(KEY_SIZE)
        val nonce = RandomInstance.bytes(NONCE_SIZE).toJsBytes()
        val wrapped = encryptWith(wrappingKey, nonce, key.toJsBytes()).await() ?: throw BrowserStorageException("Web Crypto encrypted nothing")
        key.fill(0)
        return keyRecord(wrappingKey, nonce, wrapped)
    }

    private suspend fun unwrap(record: JsAny?): ByteArray {
        if (record == null || !isKeyRecord(record)) throw unreadable("part of it is missing")
        val key =
            try {
                decryptRecord(record).await()
            } catch (e: BrowserStorageException) {
                throw unreadable("the browser's own key does not open it", e)
            }
        if (key == null || key.length != KEY_SIZE) throw unreadable("it is ${key?.length} bytes, expected $KEY_SIZE")
        return key.toByteArray()
    }

    private fun unreadable(
        reason: String,
        cause: Throwable? = null,
    ): WebSecretKeyUnreadableException {
        Log.e(TAG, "The stored encryption key can't be used: $reason", cause)
        return WebSecretKeyUnreadableException("This browser's stored encryption key can't be used: $reason", cause)
    }
}

/** A Web Crypto `CryptoKey`. */
private external interface WrappingKey : JsAny

private fun hasWebCrypto(): Boolean = js("!!(globalThis.crypto && globalThis.crypto.subtle)")

/** `false`: not extractable, so the browser never gives its bytes to a script. */
private fun generateWrappingKey(): JsPromise<WrappingKey> = js("globalThis.crypto.subtle.generateKey({ name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt'])")

private fun encryptWith(
    key: WrappingKey,
    nonce: JsBytes,
    bytes: JsBytes,
): JsPromise<JsBytes> = js("globalThis.crypto.subtle.encrypt({ name: 'AES-GCM', iv: nonce }, key, bytes).then(result => new Uint8Array(result))")

private fun keyRecord(
    wrappingKey: WrappingKey,
    nonce: JsBytes,
    wrapped: JsBytes,
): JsAny = js("({ wrappingKey: wrappingKey, nonce: nonce, wrapped: wrapped })")

private fun isKeyRecord(record: JsAny): Boolean = js("record.wrappingKey instanceof CryptoKey && record.nonce instanceof Uint8Array && record.wrapped instanceof Uint8Array")

private fun decryptRecord(record: JsAny): JsPromise<JsBytes> =
    js(
        """globalThis.crypto.subtle.decrypt({ name: 'AES-GCM', iv: record.nonce }, record.wrappingKey, record.wrapped)
            .then(result => new Uint8Array(result))""",
    )

/**
 * The stored record, after adding [record] if there was none, in one transaction: the browser runs the
 * writing transactions of every tab one after the other. Counted, since reading alone can't tell a
 * damaged empty record from none. On disk before it resolves, as what it encrypts will be.
 */
private fun getOrAdd(
    db: IndexedDb,
    storeName: String,
    record: JsAny,
): JsPromise<JsAny> =
    js(
        """new Promise((resolve, reject) => {
            const transaction = db.transaction(storeName, 'readwrite', { durability: 'strict' })
            const store = transaction.objectStore(storeName)
            const id = 'aes-256-gcm'
            let stored
            const count = store.count(id)
            count.onsuccess = () => {
                if (count.result === 0) store.add(record, id)
                const read = store.get(id)
                read.onsuccess = () => { stored = read.result }
            }
            transaction.oncomplete = () => resolve(stored)
            transaction.onabort = () => reject(transaction.error)
        })""",
    )
