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
package com.vitorpamplona.amethyst.commons.lists.actions

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.PinListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.BookmarkIdTag
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.EventBookmark
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-51 list edits shared by the app's list states (`BookmarkListState`, `PinListState`,
 * `FollowSetsState`) and `amy bookmark` / `pin` / `list` / `pack`: what a bookmark names, the pin
 * list's next version, and who a people list still lacks. The list events themselves are quartz's.
 */
object ListTemplates {
    /** A bookmark names an addressable event by its address (so it follows edits), anything else by id. */
    fun bookmarkIdTag(
        address: Address?,
        eventId: HexKey,
        relayHint: NormalizedRelayUrl?,
    ): BookmarkIdTag = if (address != null) AddressBookmark(address, relayHint) else EventBookmark(eventId, relayHint)

    fun bookmarkIdTag(
        event: Event,
        relayHint: NormalizedRelayUrl? = null,
    ): BookmarkIdTag = bookmarkIdTag((event as? AddressableEvent)?.address(), event.id, relayHint)

    /** The pin list with [pin] added: a new list when there is none yet. */
    suspend fun addPin(
        current: PinListEvent?,
        pin: EventBookmark,
        signer: NostrSigner,
    ): PinListEvent = if (current == null) PinListEvent.create(pin = pin, signer = signer) else PinListEvent.add(earlierVersion = current, pin = pin, signer = signer)

    /** The pin list without [pin]; null when there is no list. */
    suspend fun removePin(
        current: PinListEvent?,
        pin: EventBookmark,
        signer: NostrSigner,
    ): PinListEvent? = current?.let { PinListEvent.remove(earlierVersion = it, pin = pin, signer = signer) }

    private fun TagArray.peopleKeys() = mapNotNullTo(mutableSetOf()) { if (it.size > 1 && it[0] == "p") it[1] else null }

    /** The [users] a people list with these public and private tags does not hold yet, each once. */
    fun peopleToAdd(
        publicTags: TagArray,
        privateTags: TagArray,
        users: Collection<HexKey>,
    ): List<HexKey> {
        val present = publicTags.peopleKeys() + privateTags.peopleKeys()
        return users.filter { it !in present }.distinct()
    }

    /** Whether a list with these tags holds any of [users]. */
    fun holdsAny(
        publicTags: TagArray,
        privateTags: TagArray,
        users: Collection<HexKey>,
    ): Boolean {
        val present = publicTags.peopleKeys() + privateTags.peopleKeys()
        return users.any { it in present }
    }

    /** A people list's next version and its private tags. */
    class PeopleListEdit(
        val event: FollowSetEvent,
        val privateTags: TagArray,
    )

    /**
     * [earlier] (whose decrypted private tags are [privateTags]) with [adding] appended, in public
     * or in private; null when there is nobody to add.
     */
    suspend fun addPeople(
        earlier: FollowSetEvent,
        privateTags: TagArray,
        adding: List<UserTag>,
        isPrivate: Boolean,
        signer: NostrSigner,
        createdAt: Long = TimeUtils.nextCreatedAt(earlier.createdAt),
    ): PeopleListEdit? {
        val newTags = adding.map { it.toTagArray() }
        if (newTags.isEmpty()) return null
        return if (isPrivate) {
            val newPrivate = privateTags + newTags
            PeopleListEdit(FollowSetEvent.resign(publicTags = earlier.tags, privateTags = newPrivate, signer = signer, createdAt = createdAt), newPrivate)
        } else {
            PeopleListEdit(FollowSetEvent.resign(content = earlier.content, tags = earlier.tags + newTags, signer = signer, createdAt = createdAt), privateTags)
        }
    }
}
