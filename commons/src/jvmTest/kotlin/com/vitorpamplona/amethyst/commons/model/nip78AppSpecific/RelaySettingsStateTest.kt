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
package com.vitorpamplona.amethyst.commons.model.nip78AppSpecific

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A choice saved on one device reaches another: the setting goes out as an encrypted NIP-78
 * event under its own `d` tag, and a fresh state that finds that event in the cache reads it back.
 */
class RelaySettingsStateTest {
    private val wine = NormalizedRelayUrl("wss://nostr.wine/")

    @Test
    fun aSavedChoiceIsPublishedEncryptedAndReadBack() {
        runBlocking {
            val signer = NostrSignerInternal(KeyPair())
            val published = mutableListOf<Event>()
            val scope = this + Job()

            val device1 = RelaySettingsState(signer, LocalCache, scope) { published += it }
            device1.setPostsOnlyTo(wine, true)
            assertTrue(device1.flow.value.postsOnlyTo(wine))

            val event = published.single() as AppSpecificDataEvent
            assertEquals(RelaySettingsState.D_TAG, event.dTag())
            assertFalse("nostr.wine" in event.content, "the relay list must not travel in the clear")

            // Saving the same choice again publishes nothing.
            device1.setPostsOnlyTo(wine, true)
            assertEquals(1, published.size)

            LocalCache.justConsumeMyOwnEvent(event)
            val device2 = RelaySettingsState(signer, LocalCache, scope) { published += it }
            withTimeout(5_000) { device2.flow.first { it.postsOnlyTo(wine) } }
            scope.coroutineContext[Job]?.cancel()
        }
    }

    private val ditto = NormalizedRelayUrl("wss://relay.ditto.pub/")

    private suspend fun storedEvent(
        signer: NostrSignerInternal,
        settings: RelaySettings,
        createdAt: Long,
        encryptTo: String = signer.pubKey,
    ) = signer.sign(
        AppSpecificDataEvent.build(
            dTag = RelaySettingsState.D_TAG,
            description = signer.nip44Encrypt(JsonMapper.toJson(settings), encryptTo),
            createdAt = createdAt,
        ),
    )

    /** A stored event this signer can't read is never replaced by one that would drop its relays. */
    @Test
    fun anUnreadableStoredEventIsNotOverwritten() {
        runBlocking {
            val signer = NostrSignerInternal(KeyPair())
            val scope = this + Job()
            val other = KeyPair().pubKey.toHexKey()
            LocalCache.justConsumeMyOwnEvent(storedEvent(signer, RelaySettings(), 1_000, encryptTo = other))

            val published = mutableListOf<Event>()
            val state = RelaySettingsState(signer, LocalCache, scope) { published += it }
            state.setPostsOnlyTo(wine, true)

            assertTrue(state.flow.value.postsOnlyTo(wine), "the choice still holds for this session")
            assertTrue(published.isEmpty(), "nothing may replace the event that couldn't be read")
            scope.coroutineContext[Job]?.cancel()
        }
    }

    /**
     * The startup subscription can deliver the stored settings after the user already changed one
     * relay: the change stays, the other relays come from the stored event, and the merge goes out.
     */
    @Test
    fun anOlderStoredEventMergesWithThisSessionsChanges() {
        runBlocking {
            val signer = NostrSignerInternal(KeyPair())
            val scope = this + Job()
            val published = mutableListOf<Event>()
            val state = RelaySettingsState(signer, LocalCache, scope) { published += it }

            state.setPostsOnlyTo(wine, true)
            assertEquals(1, published.size)

            val older = RelaySettings().withPostsOnlyTo(ditto, true)
            LocalCache.justConsumeMyOwnEvent(storedEvent(signer, older, published.single().createdAt - 100))

            withTimeout(5_000) { state.flow.first { it.postsOnlyTo(ditto) } }
            assertTrue(state.flow.value.postsOnlyTo(wine), "this session's change survives")
            withTimeout(5_000) { while (published.size < 2) delay(10) }
            val merged = published.last()
            assertTrue(merged.createdAt > published.first().createdAt)
            val decoded = JsonMapper.fromJson<RelaySettings>(signer.decrypt(merged.content, signer.pubKey))
            assertTrue(decoded.postsOnlyTo(wine) && decoded.postsOnlyTo(ditto))
            scope.coroutineContext[Job]?.cancel()
        }
    }
}
