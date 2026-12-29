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

import com.vitorpamplona.amethyst.cli.commands.CatallaxCommands
import com.vitorpamplona.amethyst.cli.commands.CatallaxTaskCommands
import com.vitorpamplona.quartz.catallax.arbiter.tags.CatallaxFeeType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The offline half of `amy catallax`: argument errors exit 2 before any account or relay is touched. */
class CatallaxVerbsTest {
    private val pk = "a".repeat(64)
    private val task = "33401:$pk:landing-page"
    private val service = "33400:$pk:arbiter"

    private fun refused(vararg commands: List<String>) {
        for (argv in commands) {
            val r = amy(*argv.toTypedArray())
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), r.stderr)
        }
    }

    @Test
    fun arbiterFlags() =
        refused(
            listOf("catallax", "arbiter", "create", "--fee-type", "flat", "--fee", "10"),
            listOf("catallax", "arbiter", "create", "--name", "A", "--fee-type", "hourly", "--fee", "10"),
            listOf("catallax", "arbiter", "create", "--name", "A", "--fee-type", "flat", "--fee", "1.5"),
            listOf("catallax", "arbiter", "create", "--name", "A", "--fee-type", "percentage", "--fee", "5"),
            listOf("catallax", "arbiter", "create", "--name", "A", "--fee-type", "flat", "--fee", "1", "--min", "10", "--max", "5"),
            listOf("catallax", "arbiter", "list", "--limit", "0"),
            listOf("catallax", "arbiter", "delete"),
        )

    @Test
    fun taskFlags() =
        refused(
            listOf("catallax", "task", "create", "--amount", "100"),
            listOf("catallax", "task", "create", "--title", "T"),
            listOf("catallax", "task", "create", "--title", "T", "--amount", "0"),
            listOf("catallax", "task", "create", "--title", "T", "--amount", "100", "--arbiter", task),
            listOf("catallax", "task", "create", "--title", "T", "--amount", "100", "--arbiter", "none"),
            listOf("catallax", "task", "create", "--title", "T", "--amount", "100", "--deadline", "someday"),
            listOf("catallax", "task", "edit", "30023:$pk:x", "--amount", "5"),
            listOf("catallax", "task", "edit", task, "--url", "https://x.example"),
            listOf("catallax", "task", "move", task),
            listOf("catallax", "task", "move", task, "--status", "done"),
            listOf("catallax", "task", "move", task, "--status", "funded", "--receipt", "not-an-id"),
            listOf("catallax", "task", "show"),
            listOf("catallax", "task", "show", "not-a-task"),
            listOf("catallax", "task", "list", "--opne"),
        )

    @Test
    fun bidAndConclusionFlags() =
        refused(
            listOf("catallax", "bid", task, "I can do it"),
            listOf("catallax", "bid", task, "--amount", "100"),
            listOf("catallax", "bid", service, "--amount", "100", "pitch"),
            listOf("catallax", "bid", task, "--amount", "100", "--eta", "whenever", "pitch"),
            listOf("catallax", "conclude", task),
            listOf("catallax", "conclude", task, "--resolution", "paid"),
            listOf("catallax", "conclude", task, "--resolution", "successful", "--receipt", "x"),
        )

    @Test
    fun helpTexts() {
        for (group in listOf(listOf("catallax"), listOf("catallax", "task"), listOf("catallax", "arbiter"))) {
            val r = amy(*(group + "--help").toTypedArray())
            assertEquals(0, r.exit, "$group: ${r.stderr}")
            assertTrue(r.stdout.contains("catallax "), r.stdout)
        }
    }

    @Test
    fun tasksAreNamedByAddress() {
        assertEquals(task, CatallaxTaskCommands.taskAddress(task).address.toValue())
        assertEquals(task, CatallaxTaskCommands.taskAddress("nostr:$task").address.toValue())
        assertFailsWith<IllegalArgumentException> { CatallaxTaskCommands.taskAddress(service) }
        assertFailsWith<IllegalArgumentException> { CatallaxTaskCommands.taskAddress("landing-page") }
    }

    @Test
    fun feesAreWrittenAsTheDraftDoes() {
        assertEquals("1000", CatallaxCommands.fee(CatallaxFeeType.FLAT, " 1000 "))
        assertEquals("0.05", CatallaxCommands.fee(CatallaxFeeType.PERCENTAGE, "0.05"))
        assertFailsWith<IllegalArgumentException> { CatallaxCommands.fee(CatallaxFeeType.FLAT, "-1") }
        assertFailsWith<IllegalArgumentException> { CatallaxCommands.fee(CatallaxFeeType.PERCENTAGE, "1.5") }
    }
}
