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
package com.vitorpamplona.amethyst.commons.model.concord

import androidx.compose.runtime.Stable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * This account's per-community inbox choices for Concord: which communities are hidden from the
 * Messages list, which are muted, and which are blocked. All three are local decisions about the
 * inbox, not membership: a hidden community stays joined and readable (the Concord hub still lists
 * it), a muted community still syncs, and a blocked community only stops its Direct Invites from
 * re-surfacing. There is no Nostr event for any of them, so they live in this holder and the
 * platform mirrors them to disk ([com.vitorpamplona.amethyst.commons.model.preferences.ConcordInboxStateStore]),
 * the same split as [com.vitorpamplona.amethyst.commons.model.buzz.BuzzChannelStars].
 *
 * **One instance per account** (`Account.concordInboxStates`): one account's choices must not
 * hide or badge another account's communities.
 */
@Stable
class ConcordInboxStates {
    private val _hidden = MutableStateFlow<Set<String>>(emptySet())
    private val _muted = MutableStateFlow<Set<String>>(emptySet())
    private val _blocked = MutableStateFlow<Set<String>>(emptySet())

    /** Communities dropped from the Messages list while still joined. The Concord hub is the way back. */
    val hidden: StateFlow<Set<String>> = _hidden.asStateFlow()

    /** Communities whose messages never light a row dot or an unread badge. */
    val muted: StateFlow<Set<String>> = _muted.asStateFlow()

    /** Communities whose Direct Invites are ignored: never a request row, never a notification card. */
    val blocked: StateFlow<Set<String>> = _blocked.asStateFlow()

    fun isHidden(communityId: String): Boolean = communityId in _hidden.value

    fun isMuted(communityId: String): Boolean = communityId in _muted.value

    fun isBlocked(communityId: String): Boolean = communityId in _blocked.value

    fun setHidden(
        communityId: String,
        hidden: Boolean,
    ) {
        _hidden.update { if (hidden) it + communityId else it - communityId }
    }

    fun setMuted(
        communityId: String,
        muted: Boolean,
    ) {
        _muted.update { if (muted) it + communityId else it - communityId }
    }

    fun setBlocked(
        communityId: String,
        blocked: Boolean,
    ) {
        _blocked.update { if (blocked) it + communityId else it - communityId }
    }

    /** Replaces the sets — used to restore from disk at startup. */
    fun restore(
        hiddenIds: Set<String>,
        mutedIds: Set<String>,
        blockedIds: Set<String>,
    ) {
        _hidden.value = hiddenIds
        _muted.value = mutedIds
        _blocked.value = blockedIds
    }
}
