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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.episode.Podcasting20EpisodeEvent
import com.vitorpamplona.quartz.podcasts.PodcastAudio
import com.vitorpamplona.quartz.podcasts.PodcastValue
import com.vitorpamplona.quartz.podcasts.PodcastValueRecipient
import com.vitorpamplona.quartz.podcasts.PodcastValueShare
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Who a podcast's value block pays and what a node's keysend carries. */
class V4VPlannerTest {
    private val host = NostrSignerInternal(KeyPair())
    private val node = "02" + "ab".repeat(32)

    private suspend fun episode(value: PodcastValue?): Podcasting20EpisodeEvent =
        host.sign(
            Podcasting20EpisodeEvent.build(
                dTag = "ep1",
                title = "Episode 1",
                audios = listOf(PodcastAudio("https://media.example.com/1.mp3")),
                pubdate = "Mon, 01 Jan 2024 00:00:00 GMT",
                value = value,
            ),
        )

    @Test
    fun onlyAValueBlockSomeoneCanBePaidFromIsUsed() =
        runTest {
            val payable = PodcastValue(recipients = listOf(PodcastValueRecipient("Host", "node", node, 90)))
            assertNotNull(V4VPlanner.payableValueOf(episode(payable)))
            assertNull(V4VPlanner.payableValueOf(episode(null)))
            assertNull(V4VPlanner.payableValueOf(episode(PodcastValue(recipients = listOf(PodcastValueRecipient("Host", "node", node, 0))))))
            assertNull(V4VPlanner.payableValueOf(host.sign<TextNoteEvent>(1L, TextNoteEvent.KIND, emptyArray(), "hi")))
        }

    @Test
    fun aKeysendCarriesTheBoostagramAndTheRecipientsOwnRecord() =
        runTest {
            val share = PodcastValueShare(PodcastValueRecipient("Host", "node", node, 90, customKey = "696969", customValue = "user-1"), 9_000)
            val boost = V4VPlanner.boost(episode(null), 10_000, "alice", "great show")
            val params = V4VPlanner.keysend(share, boost)!!.params!!
            assertEquals(9_000L, params.amount)
            assertEquals(node, params.pubkey)

            val records = params.tlv_records!!.associate { it.type to it.value!!.hexToByteArray().decodeToString() }
            assertEquals(setOf(PodcastValue.PODCAST_TLV_RECORD, 696969L), records.keys)
            assertEquals("user-1", records[696969L])
            val json = records.getValue(PodcastValue.PODCAST_TLV_RECORD)
            for (part in listOf("Episode 1", "great show", "alice", "boost", "10000")) assertTrue(part in json, json)
        }

    @Test
    fun aShareWithoutANodeHasNoKeysend() =
        runTest {
            assertNull(V4VPlanner.keysend(PodcastValueShare(PodcastValueRecipient("Host", "node"), 1_000), V4VPlanner.boost(null, 1_000, null)))
        }
}
