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
package com.vitorpamplona.amethyst.commons.nip34Git.repository

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GitRepositoryReferenceTest {
    private val owner = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val npub = owner.hexToByteArray().toNpub()
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!
    private val naddr = NAddress.create(GitRepositoryEvent.KIND, owner, "app", relay)

    private fun parsed(text: String) = GitRepositoryReference.parse(text)?.let { it.address.toValue() to it.relays.map { relay -> relay.url } }

    @Test
    fun readsAnNaddrHoweverItIsWritten() {
        val expected = "30617:$owner:app" to listOf(relay.url)
        for (text in listOf(naddr, "nostr:$naddr", "nostr://$naddr", " $naddr ", "https://gitworkshop.dev/$naddr", "https://gitworkshop.dev/$naddr/?tab=issues")) {
            assertEquals(expected, parsed(text), text)
        }
    }

    @Test
    fun readsNgitCloneUrls() {
        assertEquals("30617:$owner:app" to listOf(relay.url), parsed("nostr://$npub/relay.example.com/app"))
        assertEquals("30617:$owner:app" to emptyList(), parsed("nostr://$npub/app"))
        assertEquals("30617:$owner:app" to emptyList(), parsed("nostr://$npub/app.git"))
        assertEquals("30617:$owner:my app" to listOf("ws://127.0.0.1:7777/"), parsed("nostr://$npub/ws%3A%2F%2F127.0.0.1%3A7777/my%20app"))
    }

    @Test
    fun readsCoordinatesWithEitherKeyFormAndAColonInTheIdentifier() {
        assertEquals("30617:$owner:app" to emptyList(), parsed("30617:$owner:app"))
        assertEquals("30617:$owner:app" to emptyList(), parsed("$npub:app"))
        assertEquals("30617:$owner:a:b" to emptyList(), parsed("30617:$npub:a:b"))
    }

    @Test
    fun refusesWhatNamesNoRepository() {
        val article = NAddress.create(30023, owner, "app", relay)
        for (text in listOf("", "app", npub, "30617:$owner:", "30023:$owner:app", article, "nostr://$npub", "nostr://nobody/app", "https://example.com/app.git")) {
            assertNull(parsed(text), text)
        }
    }
}
