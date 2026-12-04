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
package com.vitorpamplona.amethyst.commons.service.http

import androidx.collection.LruCache
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.crypto.SymmetricCipher
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUri

/**
 * Neigther ExoPlayer, nor Coil support passing key and nonce to the Interceptor via
 * Request.tag, which would be the right way to do this.
 *
 * This class serves as a key cache to decrypt the body of HTTP calls that need it.
 *
 * A key registered under a BUD-10 `blossom:` URI is also filed under the blob's sha256, because
 * nobody downloads the URI itself: Coil's `BlossomFetcher`, the cart player and the video player
 * resolve it to a server URL first, and the key has to follow. [get] falls back to that hash when
 * the URL's last path segment is a Blossom blob name (`<sha256>[.ext]`, BUD-01), on any server,
 * since the hash names the encrypted bytes wherever they are served from.
 *
 * Anyone can register a key (any DM or group message carries one), so a URL or hash holds up to
 * [MAX_CANDIDATES] of them instead of the first one seen: a bogus key registered first can't lock
 * the real one out. The decryptor tries them in turn ([candidates]), [confirm]s the one that
 * opens the blob, and [reject]s those that fail on bytes known to be the right ones.
 */
class EncryptionKeyCache {
    private val byUrl = LruCache<String, KeyCandidates>(100)
    private val byBlobHash = LruCache<String, KeyCandidates>(100)
    private val lock = KmpLock()

    fun add(
        url: String?,
        decryptInformation: DecryptInformation,
    ) {
        if (url == null) return
        lock.withLock {
            byUrl.slot(url).add(decryptInformation)
            blossomHash(url)?.let { hash -> byBlobHash.slot(hash).add(decryptInformation) }
        }
    }

    fun add(
        url: String?,
        cipher: SymmetricCipher,
        expectedMimeType: String?,
    ) = add(url, DecryptInformation(cipher, expectedMimeType))

    /** The best key for [url]: one that opened it before, else the first registered. */
    fun get(url: String): DecryptInformation? = lookup(url)?.all?.firstOrNull()

    /** Every key registered for [url], the URL's own first, then its blob hash's; null when none. */
    fun lookup(url: String): KeyLookup? =
        lock.withLock {
            val own = byUrl[url]?.snapshot().orEmpty()
            // Runs for every request on the media clients, nearly all unencrypted: parse the path
            // only while some blossom: key is registered.
            val hash = if (own.isEmpty() && byBlobHash.size() == 0) null else blobHashInPath(url) ?: blossomHash(url)
            val byHash = hash?.let { byBlobHash[it]?.snapshot() }.orEmpty().filter { candidate -> own.none { it === candidate } }
            if (own.isEmpty() && byHash.isEmpty()) null else KeyLookup(url, own, byHash, hash)
        }

    /** [info] opened [url]: try it first from now on, and never drop it to make room. */
    fun confirm(
        url: String,
        info: DecryptInformation,
    ) = lock.withLock { slotsOf(url).forEach { it.confirm(info) } }

    /** [info] failed on [url]'s genuine bytes: it is not a key for them, wherever it was filed. */
    fun reject(
        url: String,
        info: DecryptInformation,
    ) = lock.withLock { slotsOf(url).forEach { it.remove(info) } }

    /** Forgets [url]'s key, e.g. when the message that carried it expired (CORD-08). */
    fun remove(url: String) {
        lock.withLock {
            byUrl.remove(url)
            blossomHash(url)?.let { byBlobHash.remove(it) }
        }
    }

    private fun slotsOf(url: String): List<KeyCandidates> = listOfNotNull(byUrl[url], (blobHashInPath(url) ?: blossomHash(url))?.let { byBlobHash[it] })

    private fun LruCache<String, KeyCandidates>.slot(key: String): KeyCandidates = get(key) ?: KeyCandidates().also { put(key, it) }

    private fun blossomHash(url: String): String? = if (url.startsWith("blossom:", ignoreCase = true)) BlossomUri.parse(url)?.sha256?.lowercase() else null

    companion object {
        /** Keys kept per URL or blob hash. */
        const val MAX_CANDIDATES = 4

        private val BLOB_NAME = Regex("^([0-9a-fA-F]{64})(?:\\.[^./]+)?$")

        /** The sha256 an http(s) URL's last path segment names as a Blossom blob (`<sha256>[.ext]`), lowercase; null otherwise. */
        fun blobHashInPath(url: String): String? {
            if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return null
            val path = url.substringBefore('#').substringBefore('?')
            if (path.indexOf('/', path.indexOf("//") + 2) < 0) return null
            return BLOB_NAME
                .matchEntire(path.substringAfterLast('/'))
                ?.groupValues
                ?.get(1)
                ?.lowercase()
        }
    }
}

/**
 * The keys registered for [url]: [own] under the URL itself, [byHash] under the blob [hash] its
 * path names (or its `blossom:` URI does).
 */
class KeyLookup(
    val url: String,
    val own: List<DecryptInformation>,
    val byHash: List<DecryptInformation>,
    val hash: String?,
) {
    val all: List<DecryptInformation> get() = own + byHash
}

/** The keys of one URL or hash: confirmed ones first, then in the order they came. Guarded by the cache's lock. */
private class KeyCandidates {
    private val keys = ArrayList<DecryptInformation>(2)
    private val confirmed = ArrayList<DecryptInformation>(1)

    fun snapshot(): List<DecryptInformation> = confirmed + keys

    fun add(info: DecryptInformation) {
        if (confirmed.any { it === info } || keys.any { it === info }) return
        if (confirmed.size + keys.size >= EncryptionKeyCache.MAX_CANDIDATES) {
            // Full: the oldest unconfirmed key gives way; a confirmed one never does.
            if (keys.isEmpty()) return
            keys.removeAt(0)
        }
        keys.add(info)
    }

    fun confirm(info: DecryptInformation) {
        if (keys.removeAll { it === info }) confirmed.add(0, info)
    }

    fun remove(info: DecryptInformation) {
        keys.removeAll { it === info }
        confirmed.removeAll { it === info }
    }
}

class DecryptInformation(
    val cipher: SymmetricCipher,
    val mimeType: String?,
)

/**
 * [bytes] decrypted, or null when they don't open. A whole blob: the AEAD tag covers all of it.
 * Tries the correct way first; if that fails, AES-GCM is retried with the nonce read as UTF-8,
 * which is how 0xChat started encrypting.
 */
fun DecryptInformation.decryptBlob(bytes: ByteArray): ByteArray? = cipher.decryptOrNull(bytes) ?: (cipher as? AESGCM)?.copyUsingUTF8Nonce()?.decryptOrNull(bytes)

/** The same key with the nonce's hex text as the nonce bytes: what early 0xChat files used. */
private fun AESGCM.copyUsingUTF8Nonce(): AESGCM = AESGCM(keyBytes, nonce.toHexKey().encodeToByteArray())
