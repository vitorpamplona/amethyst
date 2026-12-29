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

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The coding-session tool: names resolved to clone URLs, the card, and that the brief is left, not sent. */
class CodingSessionToolServerTest {
    private val amethyst = RepoCandidate("https://github.com/vitorpamplona/amethyst.git", "amethyst", "Nostr client", RepoCandidate.Source.LOCAL)
    private val started = mutableListOf<Triple<List<String>, String?, String>>()
    private val shown = mutableListOf<String>()

    private fun server(installed: Boolean = true) =
        CodingSessionToolServer(
            known = { listOf(amethyst) },
            agent = { if (installed) CodingSessionToolServer.AgentName("Claude Code") else null },
            start = { urls, title, brief ->
                started += Triple(urls, title, brief)
                "chat-1"
            },
            show = { shown += it },
        )

    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun startsOnTheKnownCloneWithTheBriefLeftForTheUser() {
        val result = runBlocking { server().call(CodingSessionToolServer.START, args("""{"repositories":["Amethyst"],"brief":"Fix the relay list crash","title":"Relay crash"}""")) }
        assertTrue(!result.isError, result.text)
        assertEquals<List<Triple<List<String>, String?, String>>>(listOf(Triple(listOf(amethyst.url), "Relay crash", "Fix the relay list crash")), started)
        assertEquals(listOf("chat-1"), shown)
        assertContains(result.text, "for the user to read and send")
    }

    @Test
    fun theCardNamesTheRepositoriesTheAgentAndTheBrief() {
        val server = server()
        runBlocking { server.prepare(CodingSessionToolServer.START, args("{}")) }
        val card = assertNotNull(server.card(CodingSessionToolServer.START, args("""{"repositories":["amethyst","https://example.com/x.git"],"brief":"Do it"}""")))
        val keys = card.lines.map { (it as CardText.Text).key }
        assertEquals(
            listOf(CardKey.CODING_SESSION_START, CardKey.CODING_SESSION_UNKNOWN_REPO, CardKey.CODING_SESSION_AGENT, CardKey.CODING_SESSION_BRIEF, CardKey.CODING_SESSION_PUSH),
            keys,
        )
        assertEquals(itemsOf(listOf("amethyst", "https://example.com/x.git")), (card.lines[0] as CardText.Text).args.single())
        assertTrue(server.alwaysAsks(CodingSessionToolServer.START))
    }

    @Test
    fun refusesWithoutAnAgentOrARepositoryItCanClone() {
        val noAgent = runBlocking { server(installed = false).call(CodingSessionToolServer.START, args("""{"repositories":["amethyst"],"brief":"x"}""")) }
        assertTrue(noAgent.isError)
        val unknown = runBlocking { server().call(CodingSessionToolServer.START, args("""{"repositories":["not a repo"],"brief":"x"}""")) }
        assertTrue(unknown.isError)
        assertTrue(started.isEmpty())
    }

    @Test
    fun listsWhatTheAppKnows() {
        val result = runBlocking { server().call(CodingSessionToolServer.LIST, args("""{"query":"nostr"}""")) }
        assertContains(result.text, amethyst.url)
    }

    @Test
    fun theCardShowsOnlyTheStartOfALongBrief() {
        val server = server()
        val long = "word ".repeat(200)
        val card = assertNotNull(server.card(CodingSessionToolServer.START, args("""{"repositories":["https://example.com/x.git"],"brief":"$long"}""")))
        val brief = card.lines.first { (it as CardText.Text).key == CardKey.CODING_SESSION_BRIEF } as CardText.Text
        val shown = ((brief.args.single() as CardText.Text).args.single() as CardText.Verbatim).text
        assertTrue(shown.length <= CodingSessionToolServer.BRIEF_SHOWN + 1, shown)
        assertTrue(shown.endsWith("\u2026"))
    }
}
