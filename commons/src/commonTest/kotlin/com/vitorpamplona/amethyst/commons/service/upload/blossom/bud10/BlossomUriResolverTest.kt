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
package com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10

import com.vitorpamplona.quartz.nipB7Blossom.BlossomServersEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Which server a `blossom:` URI resolves to, from what each hinted server answers. */
class BlossomUriResolverTest {
    private val sha = "b1674191a88ec5cdd733e4240a81803105dc412d6c6708d53ab94fc248f4f553"

    private fun TestScope.resolver(
        answers: Map<String, BlobAnswer>,
        asked: MutableStateFlow<Int> = MutableStateFlow(0),
    ) = BlossomUriResolver(
        loggedInUsers = { emptyList() },
        blossomServers = { emptyList() },
        scope = backgroundScope,
        head = { url, _ ->
            // Servers are asked at the same time.
            asked.update { it + 1 }
            answers[url] ?: BlobAnswer.Missing(lasting = true)
        },
    )

    private val gone = "https://gone.example/$sha.jpg"
    private val hiding = "https://hiding.example/$sha.jpg"
    private val good = "https://good.example/$sha.jpg"
    private val uri = "blossom:$sha.jpg?xs=gone.example&xs=hiding.example&xs=good.example"

    @Test
    fun aServerWhoseFileCanBeReadWins() =
        runTest {
            val found = resolver(mapOf(hiding to BlobAnswer.Unreadable, good to BlobAnswer.Found("image/jpeg", 10))).findServers(uri)
            assertNotNull(found)
            assertEquals(good, found.serverUrl)
            assertTrue(found.readable)
        }

    @Test
    fun aServerThatHidesItsAnswerIsTheLastResortAndSaysSo() =
        runTest {
            val found = resolver(mapOf(hiding to BlobAnswer.Unreadable)).findServers(uri)
            assertNotNull(found)
            assertEquals(hiding, found.serverUrl)
            assertFalse(found.readable)
        }

    @Test
    fun aServerThatIsDownIsNotFound() =
        runTest {
            assertNull(resolver(mapOf(gone to BlobAnswer.Missing(lasting = false))).findServers(uri))
        }

    @Test
    fun aFileOfAnotherSizeOrTypeIsNotTheOne() =
        runTest {
            val sized = "blossom:$sha.jpg?xs=good.example&sz=10"
            assertNull(resolver(mapOf(good to BlobAnswer.Found("image/jpeg", 11))).findServers(sized))
            assertNull(resolver(mapOf(good to BlobAnswer.Found("text/html", 11))).findServers(uri))
            // A browser may not be told the size; the type decides then.
            assertEquals(good, resolver(mapOf(good to BlobAnswer.Found("image/jpeg", null))).findServers(sized)?.serverUrl)
        }

    @Test
    fun aFoundServerIsRemembered() =
        runTest {
            val asked = MutableStateFlow(0)
            val resolver = resolver(mapOf(good to BlobAnswer.Found("image/jpeg", 10)), asked)
            assertNull(resolver.cachedFindServer(uri))
            resolver.findServers(uri)
            val before = asked.value
            resolver.findServers(uri)
            assertEquals(before, asked.value)
            assertEquals(good, resolver.cachedFindServer(uri)?.serverUrl)
        }

    /** The author's own list names [server], with no server in the link; the flow never ends, as the app's. */
    private fun TestScope.byAuthor(
        server: String,
        answers: Map<String, BlobAnswer>,
    ): BlossomUriResolver {
        val list = BlossomServersEvent("00".repeat(32), author, 1L, arrayOf(arrayOf("server", server)), "", "00".repeat(64))
        return BlossomUriResolver(
            loggedInUsers = { emptyList() },
            blossomServers = {
                listOf(
                    flow {
                        emit(list)
                        awaitCancellation()
                    },
                )
            },
            scope = backgroundScope,
            head = { url, _ -> answers[url] ?: BlobAnswer.Missing(lasting = true) },
        )
    }

    private val author = "ab".repeat(32)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aServerOfTheAuthorsThatHidesItsAnswerDoesNotTakeTheWholeWait() =
        runTest {
            val found = byAuthor("https://hiding.example", mapOf(hiding to BlobAnswer.Unreadable)).findServers("blossom:$sha.jpg?as=$author")
            assertEquals(hiding, found?.serverUrl)
            assertTrue(currentTime < 5_000, "took $currentTime ms")
        }
}
