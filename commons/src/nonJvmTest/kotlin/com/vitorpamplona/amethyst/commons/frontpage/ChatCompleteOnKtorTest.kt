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
package com.vitorpamplona.amethyst.commons.frontpage

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.nipFAAgentKeys.tags.AgentKeyTag
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The writer's Chat Completions call over Ktor (iOS, the web), against a faked provider: the JVM's cases (ChatCompleteTest). */
class ChatCompleteOnKtorTest {
    private class Answer(
        val code: Int,
        val type: String,
        val body: String,
    )

    private val requests = mutableListOf<String>()

    private fun clients(vararg answers: Answer): IRoleBasedHttpClientBuilder {
        val queue = answers.toMutableList()
        val http =
            HttpClient(
                MockEngine { request ->
                    requests.add(request.body.toByteArray().decodeToString())
                    val answer = queue.removeAt(0)
                    respond(answer.body, HttpStatusCode.fromValue(answer.code), headersOf(HttpHeaders.ContentType, answer.type))
                },
            ) { install(HttpTimeout) }
        return object : IRoleBasedHttpClientBuilder {
            override fun ktorClientForPreview(url: String) = http

            override fun ktorClientForImage(url: String) = http

            override fun ktorClientForVideo(url: String) = http

            override fun ktorClientForMoney(url: String) = http

            override fun ktorClientForNip05(url: String) = http

            override fun ktorClientForUploads(url: String) = http

            override fun ktorClientForPushRegistration(url: String) = http

            override fun shouldUseTorForVideo(url: String) = false
        }
    }

    private val key = AgentKeyTag("sk-or-v1-x", "https://openrouter.ai/api/v1")
    private val messages = listOf(ChatMessage("user", "hi"))

    @Test
    fun streamsThePageAndItsUsage() =
        runTest {
            val sse =
                listOf(
                    """data: {"choices":[{"delta":{"content":"<html>"}}]}""",
                    """data: {"choices":[{"delta":{"content":"</html>"}}]}""",
                    """data: {"choices":[],"usage":{"prompt_tokens":7,"completion_tokens":3}}""",
                    "data: [DONE]",
                ).joinToString("\n\n")
            val seen = mutableListOf<Int>()
            val written = clients(Answer(200, "text/event-stream", sse)).chatComplete(key, "m", messages) { (it as? WriterEvent.Text)?.let { text -> seen.add(text.total) } }
            assertEquals("<html></html>", written.text)
            assertEquals(10L, written.usage?.total)
            assertEquals(listOf(6, 13), seen)
            assertTrue(requests.single().contains("\"stream\":true"))
            assertFalse(requests.single().contains("\"reasoning\""))
        }

    @Test
    fun aStreamThatStopsMidPageIsNotAPaper() =
        runTest {
            val cut = """data: {"choices":[{"delta":{"content":"<html><h1>Half"}}]}"""
            val failure = assertFailsWith<WriterException> { clients(Answer(200, "text/event-stream", cut)).chatComplete(key, "m", messages) {} }
            assertEquals(WriterFailure.CUT_OFF, failure.failure)
        }

    @Test
    fun aProviderThatAnswersWholeIsSaidToSendItAllAtOnce() =
        runTest {
            val events = mutableListOf<WriterEvent>()
            val written =
                clients(
                    Answer(400, "application/json", """{"error":"stream not supported"}"""),
                    Answer(200, "application/json", """{"choices":[{"message":{"content":"<p>ok</p>"}}]}"""),
                ).chatComplete(key, "m", messages) { events.add(it) }
            assertEquals("<p>ok</p>", written.text)
            assertEquals(listOf(WriterEvent.Sent(true), WriterEvent.Sent(false), WriterEvent.AllAtOnce), events.take(3))
            assertEquals(9, (events.last() as WriterEvent.Text).total)
            assertTrue(requests[1].contains("\"stream\":false"))
        }

    @Test
    fun aStreamAnsweredWholeComesAllAtOnce() =
        runTest {
            val events = mutableListOf<WriterEvent>()
            val written = clients(Answer(200, "application/json", """{"choices":[{"message":{"content":"<p>ok</p>"}}]}""")).chatComplete(key, "m", messages) { events.add(it) }
            assertEquals("<p>ok</p>", written.text)
            assertEquals(listOf(WriterEvent.Sent(true), WriterEvent.AllAtOnce), events.take(2))
            assertEquals(1, requests.size)
        }

    @Test
    fun aRefusedDeepCallIsSentOnceMoreWithoutItsExtras() =
        runTest {
            val written =
                clients(
                    Answer(400, "application/json", """{"error":"unknown field reasoning"}"""),
                    Answer(400, "application/json", """{"error":"unknown field reasoning"}"""),
                    Answer(200, "application/json", """{"choices":[{"message":{"content":"<p>ok</p>"}}]}"""),
                ).chatComplete(key, "m", messages, maxTokens = 48_000, effort = WritingEffort.DEEP) {}
            assertEquals("<p>ok</p>", written.text)
            assertTrue(requests[0].contains("\"reasoning\":{\"effort\":\"high\"}"))
            assertTrue(requests[0].contains("\"max_tokens\":48000"))
            assertFalse(requests[2].contains("reasoning"))
            assertFalse(requests[2].contains("max_tokens"))
        }

    @Test
    fun aPlainCallIsNotRetriedOnARefusal() =
        runTest {
            val failure =
                assertFailsWith<WriterException> {
                    clients(
                        Answer(400, "application/json", "{}"),
                        Answer(400, "application/json", "{}"),
                    ).chatComplete(key, "m", messages) {}
                }
            assertEquals(400, failure.status)
            assertEquals(2, requests.size)
        }

    @Test
    fun aRejectedKeySaysSo() =
        runTest {
            val failure = assertFailsWith<WriterException> { clients(Answer(401, "application/json", "{}")).chatComplete(key, "m", messages) {} }
            assertEquals(WriterFailure.REJECTED, failure.failure)
        }

    @Test
    fun aKeyIsNeverSentInCleartextOffThisDevice() =
        runTest {
            val cleartext = AgentKeyTag("sk-or-v1-x", "http://openrouter.example/api/v1")
            val failure = assertFailsWith<WriterException> { clients().chatComplete(cleartext, "m", messages) {} }
            assertEquals(WriterFailure.INSECURE_URL, failure.failure)
            assertTrue(requests.isEmpty())
        }
}
