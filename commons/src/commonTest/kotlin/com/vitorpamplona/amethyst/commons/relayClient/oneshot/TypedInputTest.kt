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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip05DnsIdentifiers.INip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.KeyInfoSet
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05KeyInfo
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** People, events and tag values as someone types them. */
class TypedInputTest {
    private val pubKey = "b0635d6a9851d3aed0cd6c495b282167acf761729078d975fc341b22650b07b9"
    private val id = "ab".repeat(32)
    private val npub = NPub.create(pubKey)
    private val nsec = KeyPair().privKey!!.toNsec()
    private val hint = relay("hint")

    /** `alice@example.com` and `example.com`; every other name is unknown, and `down.com` never answers. */
    private val nip05 =
        object : INip05Client {
            val asked = mutableListOf<Nip05Id>()

            override suspend fun get(nip05: Nip05Id): Nip05KeyInfo? {
                asked += nip05
                if (nip05.domain == "down.com") throw IllegalStateException("fetch failed", IllegalStateException("connection refused"))
                return if (nip05.name in setOf("alice", "_")) Nip05KeyInfo(pubKey, listOf(hint.url, "not a relay")) else null
            }

            override suspend fun verify(
                nip05: Nip05Id,
                hexKey: HexKey,
            ) = false

            override suspend fun load(nip05: Nip05Id): KeyInfoSet = throw UnsupportedOperationException()

            override suspend fun list(domain: String): KeyInfoSet = throw UnsupportedOperationException()
        }

    @Test
    fun aUserIsTheWholeInput() {
        for (whole in listOf(npub, "nostr:$npub", "@$npub", " $npub ", npub.uppercase(), pubKey, pubKey.uppercase())) {
            assertEquals(pubKey, UserInput.keyOrNull(whole)?.pubKey, whole)
        }
        for (part in listOf("~$npub/friend", "$npub/friend", "see $npub", "https://njump.me/$npub", "$npub.", NNote.create(id), nsec, "ab", "")) {
            assertNull(UserInput.keyOrNull(part), part)
        }
        assertEquals(setOf(hint), UserInput.keyOrNull(NProfile.create(pubKey, listOf(hint)))?.relays)
    }

    @Test
    fun aNameOrBareDomainIsLookedUpWithItsRelays() =
        runTest {
            assertEquals(setOf(hint), UserInput.resolve("alice@example.com", nip05).relays)
            assertEquals(pubKey, UserInput.resolve("example.com", nip05).pubKey)
            assertEquals(pubKey, UserInput.resolve("@example.com", nip05).pubKey)
            assertEquals(listOf("alice", "_", "_"), nip05.asked.map { it.name })
        }

    @Test
    fun aKeyIsNeverLookedUp() =
        runTest {
            assertEquals(pubKey, UserInput.resolve(npub, nip05).pubKey)
            for (bad in listOf("~$npub/friend", "$npub/friend", "bob", nsec)) assertFailsWith<UnresolvedUser> { UserInput.resolve(bad, nip05) }
            assertTrue(nip05.asked.isEmpty())
        }

    @Test
    fun anUnknownNameIsNotAFailedLookup() =
        runTest {
            assertContains(assertFailsWith<UnresolvedUser> { UserInput.resolve("bob@example.com", nip05) }.message!!, "does not know")
            assertContains(assertFailsWith<UnresolvedUser> { UserInput.resolve("bob@down.com", nip05) }.message!!, "connection refused")
        }

    @Test
    fun anErrorNeverRepeatsAPrivateKey() =
        runTest {
            val secret = nsec.substring(5, 40)
            for (input in listOf(nsec, "~$nsec/x", "$nsec@example.com")) {
                assertFalse(secret in assertFailsWith<UnresolvedUser> { UserInput.resolve(input, nip05) }.message!!)
                assertFalse(secret in assertFailsWith<UnresolvedUser> { UserInput.requireKey(input, "--agent") }.message!!)
                assertFalse(secret in assertFailsWith<IllegalArgumentException> { FilterInput(authors = listOf(input)) }.message!!)
                assertFalse(secret in assertFailsWith<IllegalArgumentException> { FilterInput(tags = listOf("p" to input)) }.message!!)
                assertFalse(secret in assertFailsWith<IllegalArgumentException> { FilterInput(tags = listOf("e" to input)) }.message!!)
            }
        }

    private suspend fun FilterInput.offline() = toFilter { throw AssertionError("asked for $it") }

    @Test
    fun aFilterTakesCodesWhereRelaysIndexHex() =
        runTest {
            val address = "30023:$pubKey:slug"
            val naddr = NAddress.create(30023, pubKey, "slug", hint)
            val nevent = NEvent.create(id, pubKey, 1, hint)
            val filter =
                FilterInput(
                    authors = listOf(npub, pubKey),
                    ids = listOf(NNote.create(id), nevent, id),
                    tags = listOf("p" to npub, "P" to pubKey, "e" to nevent, "a" to naddr, "A" to address, "q" to nevent, "q" to naddr, "t" to npub),
                ).offline()
            assertEquals(listOf(pubKey), filter.authors)
            assertEquals(listOf(id), filter.ids)
            assertEquals(
                mapOf("p" to listOf(pubKey), "P" to listOf(pubKey), "e" to listOf(id), "a" to listOf(address), "A" to listOf(address), "q" to listOf(id, address), "t" to listOf(npub)),
                filter.tags,
            )
        }

    @Test
    fun anAddressAsIdIsTheWholeQuery() =
        runTest {
            val article = FilterInput(ids = listOf(NAddress.create(30023, pubKey, "slug", hint)), limit = 7).offline()
            assertNull(article.ids)
            assertEquals(listOf(30023), article.kinds)
            assertEquals(listOf(pubKey), article.authors)
            assertEquals(mapOf("d" to listOf("slug")), article.tags)
            assertEquals(7, article.limit)

            // A replaceable kind has no `d` tag, so `#d: [""]` would match nothing.
            assertNull(FilterInput(ids = listOf(NAddress.create(10002, pubKey, "", hint))).offline().tags)

            assertFailsWith<IllegalArgumentException> { FilterInput(ids = listOf(NAddress.create(30023, pubKey, "slug", hint), id)) }
            assertFailsWith<IllegalArgumentException> { FilterInput(ids = listOf(NAddress.create(30023, pubKey, "slug", hint)), kinds = listOf(1)) }
        }

    @Test
    fun anAddressAsAuthorAsksForWhatRefersToIt() =
        runTest {
            val address = "30023:$pubKey:slug"
            for (typed in listOf(address, NAddress.create(30023, pubKey, "slug", hint))) {
                val filter = FilterInput(authors = listOf(typed)).offline()
                assertNull(filter.authors)
                assertEquals(mapOf("a" to listOf(address)), filter.tags)
            }
            assertFailsWith<IllegalArgumentException> { FilterInput(authors = listOf(address, npub)) }
        }

    @Test
    fun aTagWithAnAmpersandAsksForEveryValue() =
        runTest {
            val filter = FilterInput(tags = listOf("&t" to "a", "&t" to "b", "&p" to npub, "t" to "c")).offline()
            assertEquals(mapOf("t" to listOf("a", "b"), "p" to listOf(pubKey)), filter.tagsAll)
            assertEquals(mapOf("t" to listOf("c")), filter.tags)
        }

    @Test
    fun aValueNoEventCouldMatchIsRefused() {
        for (id in listOf("ab", npub, "~${NNote.create(id)}")) assertFailsWith<IllegalArgumentException>(id) { FilterInput(ids = listOf(id)) }
        for (tag in listOf("e" to "ab", "e" to npub, "a" to "30023:ab:x", "a" to id, "q" to npub, "p" to "")) {
            assertFailsWith<IllegalArgumentException>(tag.toString()) { FilterInput(tags = listOf(tag)) }
        }
    }

    @Test
    fun onlyNamesAreLookedUp() =
        runTest {
            assertFalse(FilterInput(authors = listOf(npub), tags = listOf("p" to npub)).hasNames)
            val named = FilterInput(authors = listOf("alice@example.com"), tags = listOf("p" to "example.com"))
            assertTrue(named.hasNames)
            val filter = named.toFilter { UserInput.resolve(it, nip05).pubKey }
            assertEquals(listOf(pubKey), filter.authors)
            assertEquals(mapOf("p" to listOf(pubKey)), filter.tags)
        }
}
