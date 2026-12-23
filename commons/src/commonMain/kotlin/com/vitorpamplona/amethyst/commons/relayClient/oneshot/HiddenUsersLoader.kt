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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.FollowSetDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteList.MuteListDecryptionCache
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.mutedUsersAndWords
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag

/**
 * What [viewer]'s mute list (kind 10000) and block list (the `mute` follow set) hide, their
 * private parts decrypted by [signer] when it can (a read-only login sees the public part).
 * The store's copies first, else the ones [viewer]'s outbox serves. `amy notes feed` and
 * `amy notes thread` hide with it, as the app does with `HiddenUsersState`.
 */
suspend fun loadHiddenUsers(
    access: OneShotRelayAccess,
    notes: OneShotNoteCache,
    viewer: HexKey,
    signer: NostrSigner?,
    timeoutMs: Long,
): LiveHiddenUsers {
    val muteFilter = Filter(kinds = listOf(MuteListEvent.KIND), authors = listOf(viewer), limit = 1)
    val blockAddress = FollowSetEvent.createBlockAddress(viewer)
    val blockFilter = Filter(kinds = listOf(FollowSetEvent.KIND), authors = listOf(viewer), tags = mapOf("d" to listOf(blockAddress.dTag)), limit = 1)

    var mute = access.query(muteFilter).firstOrNull() as? MuteListEvent
    var block = access.query(blockFilter).firstOrNull() as? FollowSetEvent
    if (mute == null || block == null) {
        notes.addUsers(listOf(viewer), fetchMissing = true)
        val relays =
            notes
                .user(viewer)
                .outboxRelays()
                ?.toSet()
                ?.ifEmpty { null } ?: access.bootstrapRelays()
        val wanted = listOfNotNull(muteFilter.takeIf { mute == null }, blockFilter.takeIf { block == null })
        val received = access.fetch(relays.associateWith { wanted }, timeoutMs).map { it.second }
        mute = mute ?: received.filterIsInstance<MuteListEvent>().maxByOrNull { it.createdAt }
        block = block ?: received.filterIsInstance<FollowSetEvent>().filter { it.dTag() == blockAddress.dTag }.maxByOrNull { it.createdAt }
    }

    val muteTags: List<MuteTag> =
        mute?.let { if (signer != null) MuteListDecryptionCache(signer).mutedUsersAndWords(it) else it.tags.mutedUsersAndWords() } ?: emptyList()
    val blockTags: List<MuteTag> =
        block?.let { if (signer != null) FollowSetDecryptionCache(signer).usersAndWords(it) else it.tags.mutedUsersAndWords() } ?: emptyList()
    return HiddenUsersState.liveHiddenUsers(blockList = blockTags, muteList = muteTags)
}
