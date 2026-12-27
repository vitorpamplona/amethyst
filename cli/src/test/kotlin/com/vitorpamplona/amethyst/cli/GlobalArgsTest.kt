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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GlobalArgsTest {
    private fun parse(vararg argv: String) = GlobalArgs.parse(arrayOf(*argv))

    @Test
    fun optionsMayStandAnywhereBeforeADoubleDash() {
        val globals = parse("whoami", "--json", "--account", "bob", "-v")
        assertEquals(listOf("whoami"), globals.command)
        assertEquals(Output.Mode.JSON, globals.mode)
        assertEquals("bob", globals.account)
        assertTrue(globals.verbose)
        assertNull(globals.error)
    }

    @Test
    fun textAfterADoubleDashIsLeftAlone() {
        val globals = parse("notes", "post", "--", "--json", "-v", "--help")
        assertEquals(listOf("notes", "post", "--", "--json", "-v", "--help"), globals.command)
        assertEquals(Output.Mode.TEXT, globals.mode)
        assertFalse(globals.help)
    }

    @Test
    fun aValueIsNotAnOption() {
        assertEquals(listOf("event", "--content", "-v"), parse("event", "--content", "-v").command)
        assertEquals(listOf("event", "--content=--json"), parse("event", "--content=--json").command)
        assertNotNull(parse("event", "--content", "--help").error)
        // After a flag that takes no value it is the option again.
        assertTrue(parse("notes", "feed", "--following", "-v").verbose)
    }

    @Test
    fun hIsATagWhereItHasAValueAndHelpAlone() {
        assertEquals(listOf("fetch", "-h", "room"), parse("fetch", "-h", "room").command)
        assertTrue(parse("fetch", "-h").help)
        assertTrue(parse("notes", "feed", "-h").help)
    }

    @Test
    fun anOptionWithoutItsValueOrGivenTwiceIsAnError() {
        assertNotNull(parse("whoami", "--account").error)
        assertNotNull(parse("whoami", "--account", "--json").error)
        assertNotNull(parse("whoami", "--account", "a", "--account", "b").error)
        assertNotNull(parse("whoami", "--json=maybe").error)
        assertEquals(Output.Mode.JSON, parse("whoami", "--account", "--json").mode)
    }

    @Test
    fun helpAsAWordIsHelp() {
        val globals = parse("help", "fetch")
        assertTrue(globals.help)
        assertEquals(listOf("fetch"), globals.command)
    }

    @Test
    fun relayOptionsStandAnywhereToo() {
        val globals = parse("fetch", "--trace-relays", "--kind", "1", "--connect-timeout", "3")
        assertEquals(listOf("fetch", "--kind", "1"), globals.command)
        assertEquals("3", globals.connectTimeout)
        assertEquals(true, globals.traceRelays)
    }

    @Test
    fun aConnectTimeoutIsANumberOfSeconds() {
        listOf("0", "x", "3601", "1.5").forEach { assertEquals(2, amy("--connect-timeout", it, "kind", "1").exit, it) }
        assertEquals(0, amy("--connect-timeout", "5", "kind", "1").exit)
        assertEquals(0, amy("kind", "1").exit)
    }
}
