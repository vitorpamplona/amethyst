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
package com.vitorpamplona.amethyst.commons.relayClient.profile

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.relayClient.composeSubscriptionManagers.ComposeSubscriptionManager
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursorHolder
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursors
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient

// This allows multiple screen to be listening to tags, even the same tag
class UserProfileQueryState(
    val user: User,
    val loadFollowers: Boolean,
    val loadZapsReceived: Boolean,
    /**
     * The profile's tab feeds, which hold the posts and media this subscription loads: their cursors
     * set those REQs' windows. Metadata, followers and zaps are held elsewhere and keep their own.
     */
    val feeds: List<RelayCursorHolder> = emptyList(),
    /** The user's notes, replies, articles: the profile's own feed. Off for a screen that shows none. */
    val loadPosts: Boolean = true,
    /** Pictures and videos, for the gallery. */
    val loadMedia: Boolean = true,
    /**
     * The follow lists of these authors, when they name the user: the "Followed by" line, asked
     * without the full follower list, which is one event per follower. Usually the account's follows.
     */
    val knownFollowers: Set<HexKey> = emptySet(),
    /** The user's apps and repos alone, without the notes: on with [loadPosts] anyway. */
    val loadApps: Boolean = false,
    /**
     * Who holds the follower lists this loads, so their cursors outlive this key: a new key (the
     * account follows one more person) then asks only for what is new instead of everything again.
     * This key holds them when null.
     */
    val followersHeldBy: RelayCursorHolder? = null,
) : RelayCursorHolder {
    /** The followers and zaps, which the profile screen's view models hold; the tab feeds keep their own. */
    override val relayCursors = RelayCursors()
}

class UserProfileFilterAssembler(
    cache: ICacheProvider,
    client: INostrClient,
) : ComposeSubscriptionManager<UserProfileQueryState>() {
    val group =
        listOf(
            // 5 subs per visible user profile screen.
            UserProfileMetadataFilterSubAssembler(cache, client, ::allKeys),
            UserProfilePostsFilterSubAssembler(cache, client, ::allKeys),
            UserProfileMediaFilterSubAssembler(cache, client, ::allKeys),
            UserProfileFollowersFilterSubAssembler(cache, client, ::allKeys),
            UserProfileZapsFilterSubAssembler(cache, client, ::allKeys),
        )

    override fun invalidateFilters() = group.forEach { it.invalidateFilters() }

    override fun invalidateKeys() = invalidateFilters()

    override fun destroy() = group.forEach { it.destroy() }
}

/**
 * Every screen open on [user]'s profile shares one subscription per kind of data, built from the
 * first of their keys, so what to load is asked of all of them: the profile and its Followers
 * screen, both open, still load the followers.
 */
internal fun Set<UserProfileQueryState>.anyFor(
    user: User,
    wants: (UserProfileQueryState) -> Boolean,
): Boolean = any { it.user == user && wants(it) }
