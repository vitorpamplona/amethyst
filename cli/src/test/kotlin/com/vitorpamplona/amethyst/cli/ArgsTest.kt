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

import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArgsTest {
    @Test
    fun flagForms() {
        val args = Args(arrayOf("--name", "alice", "--about=hi there", "pos1"))
        assertEquals("alice", args.flag("name"))
        assertEquals("hi there", args.flag("about"))
        assertEquals("pos1", args.positional(0, "first"))
    }

    @Test
    fun booleanFlags() {
        val args = Args(arrayOf("--json-ish", "--limit", "5"))
        assertTrue(args.bool("json-ish"))
        assertEquals(5, args.intFlag("limit", 1))
        assertFalse(args.bool("absent"))
    }

    @Test
    fun aKnownBooleanNeverSwallowsThePositionalAfterIt() {
        // `schedule set --paused weekly --cron …` edits `weekly`, not the default task.
        val args = Args(arrayOf("--paused", "weekly", "--cron", "0 10 * * 1"), booleanFlags = setOf("paused"))
        assertTrue(args.bool("paused"))
        assertEquals(listOf("weekly"), args.positional)
        assertEquals("0 10 * * 1", args.flag("cron"))
    }

    @Test
    fun aKnownBooleanGivenAValueIsBadArgsWithoutEchoingIt() {
        val args = Args(arrayOf("--key-stdin=sk-secret"), booleanFlags = setOf("key-stdin"))
        val failure = assertFailsWith<IllegalArgumentException> { args.bool("key-stdin") }
        assertFalse(failure.message!!.contains("sk-secret"))
    }

    // `publish EVENT --relay $UNSET` went to the default outbox, and `--limit`/`--timeout` took their defaults.
    @Test
    fun aRelayListOrANumberGivenBareIsBadArgs() {
        val args = Args(arrayOf("--relay", "--limit", "--since", "--timeout"))
        assertFailsWith<IllegalArgumentException> { RawEventSupport.relayFlag(args) }
        assertFailsWith<IllegalArgumentException> { args.intFlag("limit", 10) }
        assertFailsWith<IllegalArgumentException> { args.longFlag("since", 0) }
        assertFailsWith<IllegalArgumentException> { args.timeoutMs(5) }
        assertFailsWith<IllegalArgumentException> { args.timeoutMsOrNull() }
        assertEquals(emptySet(), RawEventSupport.relayFlag(Args(emptyArray())))
    }

    @Test
    fun aKnownValueFlagGivenBareIsBadArgs() {
        // `agent set URL --key-file` with no path must not fall back to "no key".
        val args = Args(arrayOf("https://x.example/v1", "--key-file"), valueFlags = setOf("key-file"))
        assertFailsWith<IllegalArgumentException> { args.flag("key-file") }
        // Unknown to the command, the old reading stays: a bare flag is a boolean.
        assertEquals(null, Args(arrayOf("--key-file")).flag("key-file"))
    }

    @Test
    fun doubleDashEndsFlagParsing() {
        val args = Args(arrayOf("--relay", "wss://a", "--", "--not-a-flag", "-x"))
        assertEquals("wss://a", args.flag("relay"))
        assertEquals(listOf("--not-a-flag", "-x"), args.positional)
    }

    @Test
    fun nonNumericIntFlagThrows() {
        val args = Args(arrayOf("--limit", "ten"))
        assertFailsWith<IllegalArgumentException> { args.intFlag("limit", 1) }
    }

    @Test
    fun nonNumericLongFlagThrows() {
        val args = Args(arrayOf("--timeout", "soon"))
        assertFailsWith<IllegalArgumentException> { args.longFlag("timeout", 1) }
    }

    @Test
    fun absentNumericFlagsFallBackToDefault() {
        val args = Args(arrayOf())
        assertEquals(7, args.intFlag("limit", 7))
        assertEquals(9L, args.longFlag("timeout", 9))
    }

    @Test
    fun requireFlagThrowsWithFlagNameInMessage() {
        val e = assertFailsWith<IllegalArgumentException> { Args(arrayOf()).requireFlag("server") }
        assertTrue(e.message!!.contains("--server"))
    }

    @Test
    fun missingPositionalThrows() {
        assertFailsWith<IllegalArgumentException> { Args(arrayOf()).positional(0, "text") }
        assertNull(Args(arrayOf()).positionalOrNull(0))
    }

    @Test
    fun rejectUnknownFlagsTypo() {
        val args = Args(arrayOf("--limt", "5"))
        args.intFlag("limit", 1)
        val e = assertFailsWith<IllegalArgumentException> { args.rejectUnknown() }
        assertTrue(e.message!!.contains("--limt"))
    }

    @Test
    fun rejectUnknownPassesWhenAllFlagsRead() {
        val args = Args(arrayOf("--limit", "5", "--force"))
        args.intFlag("limit", 1)
        args.bool("force")
        args.rejectUnknown() // must not throw
    }

    @Test
    fun rejectUnknownHonoursAlsoAllowed() {
        val args = Args(arrayOf("--relay", "wss://a"))
        args.rejectUnknown("relay") // read by a helper later — declared instead
    }

    @Test
    fun rejectUnknownAlwaysAllowsHelp() {
        val args = Args(arrayOf("--help"))
        args.rejectUnknown()
        assertTrue(args.help)
    }

    @Test
    fun conditionalReadStillRegisters() {
        // flag() records the name even when the flag is absent from argv.
        val args = Args(arrayOf("--mint", "https://m"))
        assertNull(args.flag("mints"))
        assertEquals("https://m", args.flag("mint"))
        args.rejectUnknown()
    }

    @Test
    fun aRepeatedFlagKeepsTheLastValueUnlessRefused() {
        val args = Args(arrayOf("--kind", "1", "--kind=7", "--private", "--private", "--title", "T"))
        assertEquals("7", args.flag("kind"))
        assertEquals(setOf("kind", "private"), args.repeated)
        val e = assertFailsWith<IllegalArgumentException> { args.rejectRepeated() }
        assertTrue(e.message!!.contains("--kind") && e.message!!.contains("--private"), e.message)
    }

    @Test
    fun noRepeatedFlagPassesRejectRepeated() {
        val args = Args(arrayOf("--words", "a,b", "--title", "T", "--", "--title"))
        assertTrue(args.repeated.isEmpty())
        args.rejectRepeated()
    }

    @Test
    fun extraPositionalsAreRefusedWhenAsked() {
        val args = Args(arrayOf("spam", "free", "btc"))
        args.rejectExtraPositionals(3)
        val e = assertFailsWith<IllegalArgumentException> { args.rejectExtraPositionals(2) }
        assertTrue(e.message!!.contains("btc"), e.message)
    }
}
