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
package com.vitorpamplona.amethyst.commons.model.nip51Lists

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.signers.caches.DecryptCache
import com.vitorpamplona.quartz.nip51Lists.PrivateReplaceableTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEventCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Where a [PrivateListCache] gets the private tags it did not sign itself. */
interface PrivateTagsSource<T : Event> {
    /** The private tags already decrypted, without asking the signer. */
    fun cached(event: T): TagArray?

    /** The private tags, decrypted by the signer and kept if they weren't yet; null if they can't be. */
    suspend fun decrypt(event: T): TagArray?

    fun remove(event: T)
}

/**
 * The decrypted private tags of a NIP-51 list, plus the plaintext of the versions this device just
 * signed ([put]).
 *
 * An edit of a private list used to cost four signer round trips: decrypt the earlier version
 * (bypassing the screen's cache), encrypt, sign, then decrypt the new version again for the
 * screen. Built with [edit], it costs two (encrypt and sign), which with a remote signer (NIP-46,
 * NIP-55) is the difference between a mute that lands at once and one that lands seconds later.
 *
 * Quartz's caches can't be seeded yet; once they can, [put] moves there.
 */
class PrivateListCache<T : Event>(
    private val source: PrivateTagsSource<T>,
) {
    /**
     * Encrypted content → private tags of the versions signed here, oldest first; a few is enough.
     * Keyed by the ciphertext, not the event: a version re-signed at a later `created_at`
     * ([ListEditLocks]) or edited only in its public tags carries the same ciphertext, and so the
     * same plaintext, under a new id. The lists are the user's own, encrypted to themselves.
     */
    private val signedHere = MutableStateFlow<Map<String, TagArray>>(emptyMap())

    /** Remembers that [event], just signed here, holds [privateTags]: nothing needs decrypting. */
    fun put(
        event: T,
        privateTags: TagArray,
    ) {
        if (event.content.isBlank()) return
        signedHere.update { (it - event.content + (event.content to privateTags)).latest(SIGNED_HERE) }
    }

    fun remove(event: T) {
        source.remove(event)
        signedHere.update { it - event.content }
    }

    private fun signedHere(event: T): TagArray? = if (event.content.isBlank()) null else signedHere.value[event.content]

    fun cachedPrivateTags(event: T): TagArray? = signedHere(event) ?: source.cached(event)

    suspend fun privateTags(event: T): TagArray? = signedHere(event) ?: source.decrypt(event)

    suspend fun mergeTagList(event: T): TagArray = event.tags + (privateTags(event) ?: emptyArray())

    fun mergeTagListPrecached(event: T): TagArray = event.tags + (cachedPrivateTags(event) ?: emptyArray())

    /**
     * [event]'s private tags to build its next version on: what is held here, else the signer's
     * decryption, kept for next time. Throws, as quartz's builders do, when they can't be read:
     * building without them would drop every private item.
     */
    suspend fun privateTagsForEdit(event: T): TagArray {
        if (event.content.isBlank()) return emptyArray()
        return privateTags(event) ?: throw SignerExceptions.UnauthorizedDecryptionException()
    }

    /**
     * Signs [earlier]'s next version, its public tags through [public] and its private ones through
     * [private], built on the plaintext held here, and keeps the new version's private tags.
     */
    suspend fun edit(
        earlier: T,
        public: (TagArray) -> TagArray = { it },
        private: (TagArray) -> TagArray = { it },
        resign: suspend (publicTags: TagArray, privateTags: TagArray) -> T,
    ): T {
        val privateTags = private(privateTagsForEdit(earlier))
        return resign(public(earlier.tags), privateTags).also { put(it, privateTags) }
    }

    companion object {
        private const val SIGNED_HERE = 4
    }
}

/** A NIP-51 list (or set) of the user's, decrypted through quartz's [PrivateTagArrayEventCache]. */
fun <T : PrivateTagArrayEvent> PrivateListCache(
    signer: NostrSigner,
    cacheSize: Int = 10,
): PrivateListCache<T> {
    val decrypted = PrivateTagArrayEventCache<T>(signer, cacheSize)
    return PrivateListCache(
        object : PrivateTagsSource<T> {
            override fun cached(event: T) = decrypted.cachedPrivateTags(event)

            override suspend fun decrypt(event: T) = decrypted.privateTags(event)

            override fun remove(event: T) {
                decrypted.remove(event)
            }
        },
    )
}

/**
 * A replaceable list of the user's whose private tags quartz has no cache for (the bookmark list):
 * each of its latest versions is decrypted once.
 */
fun <T : PrivateReplaceableTagArrayEvent> replaceableListPrivateCache(signer: NostrSigner): PrivateListCache<T> = PrivateListCache(LatestVersionsPrivateTags(signer))

private class LatestVersionsPrivateTags<T : PrivateReplaceableTagArrayEvent>(
    private val signer: NostrSigner,
) : PrivateTagsSource<T> {
    private val versions = MutableStateFlow<Map<HexKey, DecryptCache<T, TagArray>>>(emptyMap())

    private fun cacheFor(event: T): DecryptCache<T, TagArray>? {
        if (event.pubKey != signer.pubKey || event.content.isBlank()) return null
        versions.value[event.id]?.let { return it }
        val created =
            object : DecryptCache<T, TagArray>(signer) {
                override suspend fun decryptAndParse(
                    event: T,
                    signer: NostrSigner,
                ) = event.decrypt(signer)
            }
        // Two readers racing here may each make one; the first to land is the one kept.
        versions.update { if (event.id in it) it else (it + (event.id to created)).latest(VERSIONS) }
        return versions.value[event.id] ?: created
    }

    override fun cached(event: T) = cacheFor(event)?.cached()

    override suspend fun decrypt(event: T) = cacheFor(event)?.decrypt(event)

    override fun remove(event: T) {
        versions.update { it - event.id }
    }

    companion object {
        private const val VERSIONS = 4
    }
}

/** The last [count] entries, in insertion order. */
private fun <K, V> Map<K, V>.latest(count: Int): Map<K, V> = if (size <= count) this else entries.drop(size - count).associate { it.key to it.value }
