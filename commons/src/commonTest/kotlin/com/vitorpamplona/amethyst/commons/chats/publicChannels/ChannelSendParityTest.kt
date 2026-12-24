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
package com.vitorpamplona.amethyst.commons.chats.publicChannels

import com.vitorpamplona.amethyst.commons.chats.geohashChat.GeohashChatPow
import com.vitorpamplona.amethyst.commons.chats.geohashChat.prepareGeohashChatPost
import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.GeohashChatIdentityState
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.geohashChat.GeohashChatChannel
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.EmojiPackState
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.selectedPackEmojis
import com.vitorpamplona.amethyst.commons.model.relayGroupDeleteEventsTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupDeleteTemplate
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.FakeRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.relay
import com.vitorpamplona.quartz.experimental.bitchat.identity.GeohashKeyDerivation
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip13Pow.miner.PoWRankEvaluator
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * The chat composer (over the app's `LocalCache`, an [EventCache] fed by the relay client) and
 * amy's chat verbs (over a [OneShotNoteCache] fed from relay fetches) build the same message from
 * the same shared functions: [tagChannelMessage], [channelMessageTemplate], the custom emoji
 * resolution, the geohash identity and PoW, and the NIP-29 delete templates.
 */
class ChannelSendParityTest {
    private fun signer(n: Int) = NostrSignerInternal(KeyPair(n.toString(16).padStart(64, '0').hexToByteArray()))

    private val me = signer(21)
    private val bob = signer(22)
    private val carol = signer(23)
    private val host = relay("groups")
    private val group = GroupId("abc", host)

    private fun strip(template: EventTemplate<out Event>?) = assertNotNull(template).tags.map { it.toList() }

    @Test
    fun relayGroupMessageIsTheSameFromTheAppsCacheAndAmysCache() =
        runTest {
            val earlier = (1..3).map { i -> bob.sign(ChatEvent.build("hello $i", createdAt = 1_000L + i) { hTag(group.id) }) }
            val mine = me.sign(ChatEvent.build("mine", createdAt = 1_010L) { hTag(group.id) })
            val quoted = carol.sign(ChatEvent.build("quote me", createdAt = 1_005L) { hTag(group.id) })
            val all = earlier + mine + quoted

            // The app: the relay client hands each event to LocalCache with its relay.
            val app = EventCache()
            all.forEach { app.justConsume(it, host, true) }
            val appChannel = app.getOrCreateRelayGroupChannel(group)

            // amy: the same events drained from the host and loaded into a one-shot cache.
            val access = FakeRelayAccess()
            val amy = OneShotNoteCache(access)
            amy.addAll(all.map { host to it })
            val amyChannel = amy.cache.getOrCreateRelayGroupChannel(group)

            val text = "re nostr:${NNote.create(quoted.id)} :wave:"
            val emojis = listOf(EmojiUrlTag("wave", "https://e.example.com/wave.png"))

            fun build(
                cache: EventCache,
                channel: Channel,
            ) = suspend {
                val reply = cache.getNoteIfExists(earlier.last().id)
                val tagger = tagChannelMessage(text, reply, cache)
                channelMessageTemplate(channel, tagger.message, tagger.pTags.orEmpty(), reply, emojis, me.pubKey)
            }

            val fromApp = strip(build(app, appChannel)())
            val fromAmy = strip(build(amy.cache, amyChannel)())
            assertEquals(fromApp, fromAmy)

            // And it is the full NIP-29 shape: h, previous refs (not ours), the reply's q and p, mentions, emoji.
            assertTrue(fromApp.contains(listOf("h", group.id)))
            val previous = fromApp.filter { it[0] == "previous" }.flatMap { it.drop(1) }
            assertTrue(previous.isNotEmpty())
            assertTrue(previous.none { mine.id.startsWith(it) })
            assertTrue(fromApp.any { it[0] == "q" && it[1] == earlier.last().id })
            assertTrue(fromApp.any { it[0] == "p" && it[1] == bob.pubKey })
            assertTrue(fromApp.any { it[0] == "p" && it[1] == carol.pubKey })
            assertTrue(fromApp.contains(listOf("emoji", "wave", "https://e.example.com/wave.png")))
            assertEquals(setOf(host), appChannel.relays())
            assertEquals(appChannel.relays(), amyChannel.relays())
        }

    @Test
    fun customEmojiResolveFromTheSelectedPacksFirstPackWinning() =
        runTest {
            val first = me.sign(EmojiPackEvent.build("A", "a") { emojis(listOf(EmojiUrlTag("cat", "https://a/cat.png"))) })
            val second = bob.sign(EmojiPackEvent.build("B", "b") { emojis(listOf(EmojiUrlTag("cat", "https://b/cat.png"), EmojiUrlTag("dog", "https://b/dog.png"))) })
            val emojis = selectedPackEmojis(listOf(first, second, first), me)
            assertEquals(listOf("cat" to "https://a/cat.png", "dog" to "https://b/dog.png"), emojis.map { it.code to it.link })
            val tags = customEmojiTagsIn(":dog: and :cat: and :cow: :cat:", emojis)
            assertEquals(listOf(EmojiUrlTag("dog", "https://b/dog.png"), EmojiUrlTag("cat", "https://a/cat.png")), tags)
            // The app's state resolves through the same function.
            assertEquals(tags, customEmojiTagsIn(":dog: and :cat:", EmojiPackState.firstByCode(listOf(EmojiPackState.EmojiPackGroup("x", null, null, emojis)))))
        }

    @Test
    fun geohashPostUsesTheAccountsCellIdentityOrTheAccountAsSelf() =
        runTest {
            val identity = GeohashChatIdentityState(me, CoroutineScope(Dispatchers.Default), InMemoryGeohashIdentityStore())
            val template = assertNotNull(channelMessageTemplate(GeohashChatChannel("u4pru"), "hi", emptyList(), null, emptyList(), me.pubKey, nickname = "n"))

            val anon = prepareGeohashChatPost(template, "u4pru", identity, me, postAsSelf = false, minerWorkers = 1, bits = 4, budget = 5.seconds)
            val expected = GeohashKeyDerivation.deriveKeyPair(GeohashKeyDerivation.accountSeed(me.keyPair.privKey!!), "u4pru")
            assertEquals(expected.pubKey.toHexKey(), anon.signer.pubKey)
            val signed = anon.signer.sign(anon.template)
            assertTrue(PoWRankEvaluator.calculatePowRankOf(signed.id) >= 4)

            val self = prepareGeohashChatPost(template, "u4pru", identity, me, postAsSelf = true, minerWorkers = 1, bits = 0)
            assertEquals(me.pubKey, self.signer.pubKey)
            assertEquals(8, GeohashChatPow.DEFAULT_BITS)
            assertEquals(2.seconds, GeohashChatPow.DEFAULT_BUDGET)
        }

    @Test
    fun relayGroupDeleteTemplates() {
        val events = relayGroupDeleteEventsTemplate(group.id, listOf("aa", "bb"))
        assertEquals(9005, events.kind)
        assertContentEquals(listOf(listOf("h", group.id), listOf("e", "aa"), listOf("e", "bb")), events.tags.map { it.toList() })
        val delete = relayGroupDeleteTemplate(group.id)
        assertEquals(9008, delete.kind)
        assertContentEquals(listOf(listOf("h", group.id)), delete.tags.map { it.toList() })
    }
}
