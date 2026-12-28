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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.utils.Hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitRepositoryNameTest {
    private val hex = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
    private val npub = Hex.decode(hex).toNpub()

    private fun coordinate(text: String) = GitRepositoryName.parse(text)?.address?.toValue()

    @Test
    fun everyFormNamesTheSameRepository() {
        val naddr = NAddress.create(30617, hex, "app", null)
        listOf(
            naddr,
            "nostr:$naddr",
            "https://gitworkshop.dev/$naddr",
            "https://gitworkshop.dev/$naddr/?tab=issues",
            "30617:$hex:app",
            "30617:$npub:app",
            "$hex:app",
            "$npub:app",
            "$npub/app",
            "$hex/app",
            "nostr://$npub/app",
            "nostr://$npub/relay.example/app",
            "nostr://$npub/ws%3A%2F%2F127.0.0.1%3A7777/app",
            "nostr://$naddr",
        ).forEach { assertEquals("30617:$hex:app", coordinate(it), it) }
    }

    @Test
    fun aCloneUrlCarriesItsRelayAndDecodesItsName() {
        assertEquals(listOf("wss://relay.example/"), GitRepositoryName.parse("nostr://$npub/relay.example/app")?.relays?.map { it.url })
        assertEquals(listOf("ws://127.0.0.1:7777/"), GitRepositoryName.parse("nostr://$npub/ws%3A%2F%2F127.0.0.1%3A7777/app")?.relays?.map { it.url })
        assertEquals("30617:$hex:my app+1", coordinate("nostr://$npub/my%20app+1"))
        assertNull(coordinate("nostr://$npub/broken%2"))
        // Only a URL is encoded: this name really holds a percent sign.
        assertEquals("30617:$hex:my%20app", coordinate("$npub/my%20app"))
    }

    @Test
    fun anIdentifierMayHoldSeparators() {
        assertEquals("30617:$hex:group/app", coordinate("$npub/group/app"))
        assertEquals("30617:$hex:group:app", coordinate("30617:$hex:group:app"))
    }

    @Test
    fun aNip05OwnerIsLookedUpLater() {
        val name = GitRepositoryName.parse("alice@example.com/app")
        assertEquals("alice@example.com", name?.owner)
        assertNull(name?.address)
        assertEquals("_@example.com", GitRepositoryName.parse("nostr://example.com/app")?.owner)
    }

    @Test
    fun anythingElseIsNoRepository() {
        listOf("app", "", "folder/app", "npub1typo/app", "npub1typo:app", "nostr://npub1typo/app", "30023:$hex:post", NAddress.create(30023, hex, "post", null), "$npub/", "https://github.com/x/app.git", "nostr://$npub").forEach { assertNull(GitRepositoryName.parse(it), it) }
    }

    @Test
    fun aMistypedAddressIsNotTakenForText() {
        listOf("npub1typo/app", "naddr1typo", hex.dropLast(1) + ":app", "alice@example/app", "30023:$hex:post").forEach { assertTrue(GitRepositoryName.looksLikeOne(it), it) }
        listOf("app", "It crashes: see foo/bar", "fixed").forEach { assertFalse(GitRepositoryName.looksLikeOne(it, strict = true), it) }
        assertFalse(GitRepositoryName.looksLikeOne("group/app"))
        assertTrue(GitRepositoryName.looksLikeOne("group/app", strict = true))
    }
}
