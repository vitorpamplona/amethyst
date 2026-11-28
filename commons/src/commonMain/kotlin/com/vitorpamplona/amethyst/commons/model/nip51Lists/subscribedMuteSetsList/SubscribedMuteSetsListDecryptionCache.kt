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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList

import androidx.collection.LruCache
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.signers.caches.CacheResults
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEventDecryptCache
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.subscribedMuteSetBookmarks
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * The entries of the account's subscription list, decrypted once per version.
 *
 * Unlike the favourite lists, the entries keep their order: public ones in tag order, then
 * private ones, one entry per address (the first occurrence wins). The order decides which sets
 * apply under [com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL].
 *
 * What quartz's `PrivateTagArrayEventCache` does, keeping each version's [CacheResults] in reach:
 * after a failure, [mayRetry] tells one the signer may get past from one that will not change, and
 * [retry] asks again directly, which tells a refusal from a timeout.
 */
class SubscribedMuteSetsListDecryptionCache(
    private val signer: NostrSigner,
) {
    private val decryptions =
        object : LruCache<SubscribedMuteSetsListEvent, PrivateTagArrayEventDecryptCache<SubscribedMuteSetsListEvent>>(10) {
            override fun create(key: SubscribedMuteSetsListEvent) =
                if (key.content.isNotBlank() && key.canReadPrivateTags(signer.pubKey)) {
                    PrivateTagArrayEventDecryptCache<SubscribedMuteSetsListEvent>(signer)
                } else {
                    null
                }
        }

    private fun cachedPrivateTags(event: SubscribedMuteSetsListEvent): TagArray? = decryptions[event]?.cached()

    /** The entries, decrypting the private part when it is not cached yet; public ones only when that fails. */
    suspend fun subscribedMuteSets(event: SubscribedMuteSetsListEvent): List<AddressBookmark> {
        val privateTags = decryptions[event]?.decrypt(event) ?: emptyArray()
        return (event.tags + privateTags).subscribedMuteSetBookmarks().distinctBy { it.address }
    }

    /**
     * The entries of [event] when all of it could be read: it has no private part, or that part was
     * decrypted. Null after a refusal or a timeout, when [subscribedMuteSets] gives the public
     * entries alone.
     */
    suspend fun subscribedMuteSetsIfReadInFull(event: SubscribedMuteSetsListEvent): List<AddressBookmark>? {
        subscribedMuteSets(event)
        return cachedIfReadInFull(event)
    }

    /** [subscribedMuteSetsIfReadInFull] without asking the signer: null unless the private part is already decrypted. */
    fun cachedIfReadInFull(event: SubscribedMuteSetsListEvent): List<AddressBookmark>? {
        val privateTags = if (event.content.isBlank()) emptyArray() else cachedPrivateTags(event) ?: return null
        return (event.tags + privateTags).subscribedMuteSetBookmarks().distinctBy { it.address }
    }

    /**
     * Whether the private part of [event] is unread after a failure the signer may get past: a
     * refusal or a timeout on the first read, or an app that needs to come to the foreground. False
     * once it is read, when there is none, after a failure that will not change (a read-only
     * account, a signer that cannot decrypt, an app that refused for good or is gone), and after
     * [retry] stopped.
     */
    fun mayRetry(event: SubscribedMuteSetsListEvent): Boolean =
        when (decryptions[event]?.cache) {
            is CacheResults.CanTryAgain, is CacheResults.NeedsForegroundActivityToTryAgain -> true
            else -> false
        }

    /** Whether the last failure on [event] was a signer app that can only answer from the foreground. */
    fun waitsForForeground(event: SubscribedMuteSetsListEvent): Boolean = decryptions[event]?.cache is CacheResults.NeedsForegroundActivityToTryAgain

    /** What a [retry] of a version's private part came to. */
    enum class Retry {
        /** Read: the entries are cached. */
        Read,

        /** No answer in time: ask again later. */
        Later,

        /** The signer app can only answer from the foreground: ask again once it can. */
        InForeground,

        /** The user refused, or the signer never will: no more retries for this version. */
        Stop,
    }

    /**
     * Asks the signer again for the private part of [event], directly, so the answer says why it
     * failed: the decryption cache records a refusal and a timeout alike. A refusal is the user's
     * answer for this version: [mayRetry] turns false, and only an edit ([privateTagsOrThrow]) asks
     * again. The caller paces the attempts.
     */
    suspend fun retry(event: SubscribedMuteSetsListEvent): Retry {
        val decryption = decryptions[event] ?: return Retry.Stop
        if (decryption.cached() != null) return Retry.Read
        val result = runCatchingCancellable { event.decrypt(signer) }
        result.getOrNull()?.let {
            decryption.preload(it)
            return Retry.Read
        }
        return when (result.exceptionOrNull()) {
            is SignerExceptions.TimedOutException -> Retry.Later
            is SignerExceptions.RunningOnBackgroundWithoutAutomaticPermissionException -> Retry.InForeground
            else -> {
                decryption.cache = decryption.dontTryAgain
                Retry.Stop
            }
        }
    }

    private val readOutsideTheFlow = MutableStateFlow(0)

    /** Moves each time an edit reads a private part the list flow could not: the flow shows its entries then. */
    val reads: StateFlow<Int> = readOutsideTheFlow

    /** Keeps [privateTags] as the private part of [event], a version this client just signed, so reading it asks the signer for nothing. */
    fun remember(
        event: SubscribedMuteSetsListEvent,
        privateTags: TagArray,
    ) {
        decryptions[event]?.preload(privateTags)
    }

    /**
     * The private tags of [event]: the cached ones, or a fresh decryption that throws what the
     * signer threw. An edit must not build on a list it could not read. A fresh one is kept, and
     * [reads] moves, so the flow shows the entries even after its own retries stopped.
     */
    suspend fun privateTagsOrThrow(event: SubscribedMuteSetsListEvent): TagArray {
        if (event.content.isBlank()) return emptyArray()
        cachedPrivateTags(event)?.let { return it }
        return event.decrypt(signer).also {
            decryptions[event]?.preload(it)
            readOutsideTheFlow.update { reads -> reads + 1 }
        }
    }
}
