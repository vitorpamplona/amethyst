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

import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEventCache
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.subscribedMuteSetBookmarks

/**
 * The entries of the account's subscription list, decrypted once per version.
 *
 * Unlike the favourite lists, the entries keep their order: public ones in tag order, then
 * private ones, one entry per address (the first occurrence wins). The order decides which sets
 * apply under [com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL].
 */
class SubscribedMuteSetsListDecryptionCache(
    private val signer: NostrSigner,
) {
    private val cachedPrivateLists = PrivateTagArrayEventCache<SubscribedMuteSetsListEvent>(signer)

    /** The entries, decrypting the private part when it is not cached yet; public ones only when that fails. */
    suspend fun subscribedMuteSets(event: SubscribedMuteSetsListEvent) = cachedPrivateLists.mergeTagList(event).subscribedMuteSetBookmarks().distinctBy { it.address }

    /**
     * The entries of [event] when all of it could be read: it has no private part, or that part was
     * decrypted. Null after a refusal or a timeout, when [subscribedMuteSets] gives the public
     * entries alone.
     */
    suspend fun subscribedMuteSetsIfReadInFull(event: SubscribedMuteSetsListEvent): List<AddressBookmark>? {
        val entries = subscribedMuteSets(event)
        return entries.takeIf { event.content.isBlank() || cachedPrivateLists.cachedPrivateTags(event) != null }
    }

    /**
     * The private tags of [event]: the cached ones, or a fresh decryption that throws what the
     * signer threw. An edit must not build on a list it could not read.
     */
    suspend fun privateTagsOrThrow(event: SubscribedMuteSetsListEvent): TagArray =
        when {
            event.content.isBlank() -> emptyArray()
            else -> cachedPrivateLists.cachedPrivateTags(event) ?: event.decrypt(signer)
        }
}
