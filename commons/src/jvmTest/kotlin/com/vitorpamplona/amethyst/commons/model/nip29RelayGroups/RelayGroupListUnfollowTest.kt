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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.GroupTag
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class RelayGroupListUnfollowTest {
    private val signer = NostrSignerInternal(KeyPair())

    /** Another client may write the relay without the trailing slash we normalize to; leaving must still drop it. */
    @Test
    fun unfollowDropsEverySpellingOfTheGroupsRelay() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val cache = EventCache()
                val kept = GroupTag("bbbb", "wss://relay.example.com", null)
                val list =
                    SimpleGroupListEvent.create(
                        publicGroups = listOf(GroupTag("aaaa", "wss://relay.example.com", null), kept),
                        privateGroups = listOf(GroupTag("aaaa", "wss://relay.example.com/", null)),
                        signer = signer,
                    )
                cache.justConsumeMyOwnEvent(list)
                val decryption = RelayGroupListDecryptionCache(signer)
                val settings =
                    object : RelayGroupRepository {
                        override fun relayGroupList(): SimpleGroupListEvent? = null

                        override fun updateRelayGroupListTo(newRelayGroupList: SimpleGroupListEvent?) = Unit
                    }
                val state = RelayGroupListState(signer, cache, decryption, scope, settings)
                val channel = cache.getOrCreateRelayGroupChannel(GroupId("aaaa", RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com/")!!))

                val updated = assertNotNull(state.unfollow(channel))
                assertEquals(setOf("bbbb"), decryption.groupSet(updated).mapTo(HashSet()) { it.groupId })
            } finally {
                scope.cancel()
            }
        }
}
