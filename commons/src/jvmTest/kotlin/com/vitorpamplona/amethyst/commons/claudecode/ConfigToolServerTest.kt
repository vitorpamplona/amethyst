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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Companion.beforeAfter
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Companion.normalizeServerUrl
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Companion.pickServer
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Companion.profileChanges
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Companion.relayOf
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Companion.report
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Companion.stringsArg
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Companion.suggestionOf
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Companion.summary
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Companion.verdictOf
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Reach
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.RelayList
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.RelayTest
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer.Verdict
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigToolServerTest {
    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun listsAreFoundByKeyOrCommonWord() {
        assertEquals(RelayList.OUTBOX, RelayList.of("outbox"))
        assertEquals(RelayList.OUTBOX, RelayList.of("Outbox relays"))
        assertEquals(RelayList.INBOX, RelayList.of("read"))
        assertEquals(RelayList.DM, RelayList.of("DMs"))
        assertEquals(RelayList.KEY_PACKAGE, RelayList.of("key-package"))
        assertEquals(RelayList.RELAY_FEEDS, RelayList.of("favorites"))
        assertNull(RelayList.of("nowhere"))
        assertNull(RelayList.of(""))
    }

    @Test
    fun relayAddressesAreNormalized() {
        assertEquals("wss://relay.damus.io/", relayOf(" wss://relay.damus.io ")?.url)
        assertNotNull(relayOf("relay.damus.io"))
        assertNull(relayOf(""))
        assertNull(relayOf(null))
    }

    @Test
    fun relaysComeAsAnArrayOrAString() {
        assertEquals(listOf("wss://a.com", "wss://b.com"), stringsArg(args("""{"relays":["wss://a.com"," wss://b.com "]}"""), "relays"))
        assertEquals(listOf("wss://a.com", "wss://b.com"), stringsArg(args("""{"relays":"wss://a.com, wss://b.com"}"""), "relays"))
        assertNull(stringsArg(args("""{}"""), "relays"))
    }

    @Test
    fun theCardShowsTheListBeforeAndAfter() {
        assertEquals("Before: a, b\nAfter: a, b, c", beforeAfter(listOf("a", "b"), listOf("a", "b", "c")))
        assertEquals("Before: (none)\nAfter: a", beforeAfter(emptyList(), listOf("a")))
    }

    @Test
    fun onlyTheGivenFieldsChange() {
        val current = mapOf("name" to "alice", "about" to "hi", "website" to "https://a.com", "lud16" to null)
        val changes = profileChanges(current, args("""{"name":"alice","about":"hello","website":"","lud16":"alice@wallet.com","nip05":""}"""))
        // name is the same; nip05 was already empty.
        assertEquals(listOf("about", "website", "lud16"), changes.map { it.field })
        assertEquals("about: “hi” → “hello”", changes[0].describe())
        assertNull(changes[1].after)
        assertTrue(changes[1].describe().startsWith("remove website"))
        assertEquals("set lud16 to “alice@wallet.com”", changes[2].describe())
    }

    @Test
    fun mediaServersMustBeWebAddresses() {
        assertEquals("https://blossom.example.com/", normalizeServerUrl("blossom.example.com")?.let { if (it.endsWith("/")) it else "$it/" })
        assertNotNull(normalizeServerUrl("https://cdn.example.com"))
        assertNull(normalizeServerUrl("wss://relay.example.com"))
        assertNull(normalizeServerUrl("not a url"))
        assertNull(normalizeServerUrl(""))
    }

    @Test
    fun theDefaultServerIsPickedByAddressOrName() {
        val choices = listOf(ServerName("Nostr.Build", "https://blossom.band/"), ServerName("cdn.example.com", "https://cdn.example.com"))
        assertEquals("Nostr.Build", pickServer(choices, "https://blossom.band")?.name)
        assertEquals("cdn.example.com", pickServer(choices, "cdn.example.com")?.name)
        assertEquals("Nostr.Build", pickServer(choices, "nostr.build")?.name)
        assertNull(pickServer(choices, "https://elsewhere.com"))
    }

    private val known = mapOf(0 to 100L, 3 to 100L, 10002 to 100L)

    @Test
    fun aRelayWithEverythingIsGood() {
        val test = RelayTest("wss://a.com/", setOf(RelayList.OUTBOX), Reach.READ, connectMs = 200, readMs = 400, events = 5, found = known, known = known)
        assertEquals(Verdict.GOOD, verdictOf(test))
        assertNull(suggestionOf(test))
        assertTrue("has your latest profile, follow list, relay list" in report(test), report(test))
    }

    @Test
    fun anOutboxWithoutTheLatestEventsIsMissingData() {
        val test = RelayTest("wss://a.com/", setOf(RelayList.OUTBOX), Reach.READ, connectMs = 200, readMs = 400, found = mapOf(0 to 100L, 3 to 50L), known = known)
        assertEquals(Verdict.MISSING_DATA, verdictOf(test))
        assertEquals(listOf(10002), test.missing)
        assertEquals(listOf(3), test.stale)
        assertTrue(suggestionOf(test)!!.contains("start_relay_sync"))
        // An inbox isn't expected to hold the user's own events.
        assertEquals(Verdict.GOOD, verdictOf(RelayTest("wss://a.com/", setOf(RelayList.INBOX), Reach.READ, connectMs = 200, readMs = 400, known = known)))
    }

    @Test
    fun slowAndFailingRelaysAreCalledSo() {
        assertEquals(Verdict.SLOW, verdictOf(RelayTest("wss://a.com/", setOf(RelayList.INBOX), Reach.READ, connectMs = 3_000, readMs = 4_000)))
        val down = RelayTest("wss://a.com/", setOf(RelayList.OUTBOX), Reach.OFFLINE, message = "connection refused")
        assertEquals(Verdict.FAILING, verdictOf(down))
        assertTrue(suggestionOf(down)!!.contains("remove it from your outbox"))
        assertTrue(report(down).contains("connection refused"))
        val paid = RelayTest("wss://a.com/", setOf(RelayList.INBOX), Reach.REFUSED, info = Nip11RelayInformation(limitation = Nip11RelayInformation.RelayInformationLimitation(payment_required = true)))
        assertTrue(suggestionOf(paid)!!.contains("paid relay"))
    }

    @Test
    fun loginIsExpectedOnlyOnPrivateRelays() {
        assertEquals(Verdict.RESTRICTED, verdictOf(RelayTest("wss://a.com/", setOf(RelayList.DM), Reach.AUTH_REQUIRED)))
        assertEquals(Verdict.FAILING, verdictOf(RelayTest("wss://a.com/", setOf(RelayList.OUTBOX), Reach.AUTH_REQUIRED)))
        assertEquals(Verdict.NOT_TESTED, verdictOf(RelayTest("wss://a.com/", setOf(RelayList.OUTBOX), Reach.BLOCKED)))
    }

    @Test
    fun theSummaryWarnsWhenAListHasNoWorkingRelay() {
        val results =
            listOf(
                RelayTest("wss://a.com/", setOf(RelayList.OUTBOX), Reach.TIMEOUT),
                RelayTest("wss://b.com/", setOf(RelayList.INBOX), Reach.READ, connectMs = 100, readMs = 100),
            )
        val text = summary(results)
        assertTrue(text.startsWith("Summary: 1 good, 1 failing."), text)
        assertTrue("None of your outbox relays (NIP-65) works" in text, text)
        assertTrue("inbox" !in text.substringAfter('\n'), text)
    }

    @Test
    fun theSpecListsEveryTool() {
        val names = ConfigToolServer.TOOLS.map { it.name }.toSet()
        assertEquals(names, (ConfigToolServer.READ_ONLY_TOOLS + ConfigToolServer.ALWAYS_ASK).toSet())
        assertTrue(ConfigToolServer.ALWAYS_ASK.none { it in ConfigToolServer.READ_ONLY_TOOLS })
    }
}
