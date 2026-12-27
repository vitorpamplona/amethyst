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
package com.vitorpamplona.geode

import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RequestLogPolicyTest {
    private val signature = "5e".repeat(64)
    private val event = """{"id":"01","pubkey":"02","created_at":1,"kind":4,"tags":[["p","03"],["challenge","c4a11e46e"]],"content":"private words","sig":"$signature"}"""

    private fun entry(frame: String) = RequestLogEntry.of(frame, connection = 7)

    /** Everything an entry could put in a log. */
    private fun RequestLogEntry.all() = "$verb $connection $authenticated $details"

    @Test
    fun aSignInShowsWhoAndNothingThatSignsIn() {
        val entry = entry("""["AUTH",$event]""")
        assertEquals("AUTH", entry.verb)
        assertEquals(mapOf("pubkey" to JsonPrimitive("02")), entry.details)
        assertFalse(signature in entry.all() || "c4a11e46e" in entry.all())
    }

    @Test
    fun anEventShowsWhichAndNotWhatItSays() {
        val entry = entry("""["EVENT",$event]""")
        assertEquals(setOf("id", "kind", "pubkey"), entry.details.keys)
        assertFalse(signature in entry.all() || "private words" in entry.all())
    }

    @Test
    fun aRequestShowsItsFilters() {
        assertEquals("""{subscription="s", filters=[{"kinds":[1]},{"limit":2}]}""", entry("""["REQ","s",{"kinds":[1]},{"limit":2}]""").details.toString())
        val sync = entry("""["NEG-OPEN","n",{"kinds":[1]},"61abcdef"]""")
        assertEquals("""{subscription="n", filters=[{"kinds":[1]}], negentropy=true}""", sync.details.toString())
    }

    /** It may be anything, a key pasted into the wrong place included. */
    @Test
    fun whatCannotBeReadIsNotRepeated() {
        for (frame in listOf("nsec1secret", """["nsec1secret"]""", """{"nsec1secret":1}""", """["EVENT","nsec1secret"]""", """["AUTH",["nsec1secret"]]""")) {
            assertFalse("nsec1secret" in entry(frame).all(), frame)
        }
        assertEquals(mapOf("chars" to JsonPrimitive(11)), entry("nsec1secret").details)
    }
}
