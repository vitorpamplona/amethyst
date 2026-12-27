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
package com.vitorpamplona.amethyst.cli

import kotlinx.coroutines.test.runTest
import java.io.ByteArrayInputStream
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InputReaderTest {
    private val realStdin = System.`in`

    @BeforeTest
    fun textMode() = Output.reset(Output.Mode.TEXT)

    @AfterTest
    fun restore() = System.setIn(realStdin)

    private fun pipe(text: String) = System.setIn(ByteArrayInputStream(text.toByteArray()))

    private suspend fun Inputs.all(): List<String> {
        val seen = mutableListOf<String>()
        each.collect { seen += if (it is Input.Value) it.text else "BROKEN" }
        return seen
    }

    private suspend fun json(vararg lines: String): List<String> {
        pipe(lines.joinToString("\n"))
        return InputReader.jsonValues(Args(arrayOf("-")), "event").all()
    }

    @Test
    fun argumentsWinAndStdinIsOnlyReadForADash() =
        runTest {
            pipe("piped\n\n  two  \n")
            assertEquals(listOf("a", "b"), InputReader.lines(Args(arrayOf("a", "b")), "entity").all())
            assertEquals(listOf("a", "piped", "two"), InputReader.lines(Args(arrayOf("a", "-")), "entity").all())
        }

    @Test
    fun jsonValuesMayShareALineOrSpanSeveral() =
        runTest {
            assertEquals(listOf("""{"kind":1}""", """{"kind":2}"""), json("""{"kind":1}""", "", """{"kind":2}"""))
            assertEquals(listOf("""{"kind":1}""", """{"kind":2}"""), json("""{"kind":1}{"kind":2}"""))
            assertEquals(listOf("{\n\"kind\":\n1\n}", """{"kind":2}"""), json("{", "\"kind\":", "1", "}", """{"kind":2}"""))
            assertEquals(listOf("""{"kind":1,"content":"} \" {"}"""), json("""{"kind":1,"content":"} \" {"}"""))
        }

    @Test
    fun aBrokenValueCostsOnlyItself() =
        runTest {
            assertEquals(listOf("BROKEN", """{"kind":2}"""), json("""{"kind":1,"content":"cut""", """{"kind":2}"""))
            assertEquals(listOf("BROKEN", """{"kind":2}"""), json("not json", """{"kind":2}"""))
            assertEquals(listOf("""{"kind":2}""", "BROKEN"), json("""{"kind":2}""", """{"kind":3"""))
        }

    @Test
    fun amysOwnResultsCountAsTheEventsInThem() =
        runTest {
            assertEquals(listOf("""{"kind":1}""", """{"kind":2}"""), json("""{"events":[{"kind":1},{"kind":2}],"count":2}"""))
            assertEquals(listOf("""{"kind":1}"""), json("""{"event":{"kind":1},"relay":"wss://a"}"""))
            // An event that happens to carry the key is an event.
            assertEquals(listOf("""{"kind":1,"events":[]}"""), json("""{"kind":1,"events":[]}"""))
        }

    @Test
    fun aBatchRunsToItsEndAndExits1WhenAnyFailed() {
        val hex = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
        val note = "npub180cvv07tjdrrgpa0j7j7tmnyl2yr6yr7l8j4s3evf6u64th6gkwsyjh6w6"
        val r = amy("--json", "decode", note, "garbage", note)
        assertEquals(1, r.exit, r.stderr)
        assertEquals(listOf(hex, hex), r.stdoutLines.map { JsonNode.parse(it)["pubkey"].asText() })
        assertEquals(1, JsonNode.parse(r.stderr.lines().first { it.startsWith("{") })["input_index"].asLong())
    }

    @Test
    fun oneArgumentKeepsItsOwnExitCodeAndNoIndex() {
        val r = amy("--json", "decode", "garbage")
        assertEquals(2, r.exit)
        assertTrue(!JsonNode.parse(r.stderr.lines().first { it.startsWith("{") }).has("input_index"), r.stderr)
    }

    @Test
    fun nothingOnStdinIsAMissingInput() {
        pipe("")
        val r = amy("decode")
        assertEquals(2, r.exit)
        assertTrue("missing entity" in r.stderr, r.stderr)
    }

    @Test
    fun spacesAroundAWholeLineAreNotPartOfTheValue() =
        runTest {
            assertEquals(listOf("""{"kind":1}""", """{"kind":2}"""), json("""{"kind":1}  """, """  {"kind":2}"""))
            assertEquals(listOf("""{"kind":1}""", """{"kind":2}"""), json("""{"kind":1} {"kind":2} """))
        }

    @Test
    fun anEmptyIdentifierGivenAsAnArgumentIsOne() {
        val hex = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
        val named = amy("encode", "naddr", "--identifier", "", "--kind", "30023", "--pubkey", hex)
        assertEquals(0, named.exit, named.stderr)
        assertEquals(named.stdout, amy("encode", "naddr", "", "--kind", "30023", "--pubkey", hex).stdout)
    }

    /** A private key pasted without its type must not end up in a log. */
    @Test
    fun aValueWithoutItsTypeIsNotRepeated() {
        val key = "67dea2ed018072d675f5415ecfaed7d2597555e202d85b3d65ea4e58d2d92ffa"
        val r = amy("encode", key)
        assertEquals(2, r.exit)
        assertTrue(key !in r.stderr, r.stderr)
        assertTrue("npbu" in amy("encode", "npbu", key).stderr)
    }

    /** Half of all 32-byte values are not a public key; the check used to throw on them and end a whole pipe. */
    @Test
    fun anEventWhosePubkeyIsNoKeyIsInvalidLikeAnyOther() {
        val forged = """{"id":"${"0".repeat(64)}","pubkey":"${"f".repeat(64)}","created_at":1,"kind":1,"tags":[],"content":"","sig":"${"0".repeat(128)}"}"""
        val r = amyPiped(forged, "--json", "verify")
        assertEquals(0, r.exit, r.stderr)
        assertEquals(false, JsonNode.parse(r.stdout)["valid"].asBoolean())
        assertEquals(0, amyPiped(forged, "verify", "--pass").exit)
    }
}
