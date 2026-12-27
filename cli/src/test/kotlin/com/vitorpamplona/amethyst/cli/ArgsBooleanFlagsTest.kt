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

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A flag that takes no value never swallows the word after it, whichever command reads it. */
class ArgsBooleanFlagsTest {
    @Test
    fun aBooleanFlagLeavesTheNextWordAlone() {
        val args = Args(arrayOf("LIST", "--private", "BOB", "CAROL"))
        assertTrue(args.bool("private"))
        assertEquals(listOf("LIST", "BOB", "CAROL"), args.positional)
    }

    @Test
    fun aBooleanFlagGivenAValueIsRefusedNotIgnored() {
        assertFailsWith<IllegalArgumentException> { Args(arrayOf("--private=true")).bool("private") }
        // Also one that isn't in the shared set.
        assertFailsWith<IllegalArgumentException> { Args(arrayOf("--mentionable", "x")).bool("mentionable") }
    }

    @Test
    fun aCommandMayStillGiveASharedNameAValue() {
        assertEquals("soon", Args(arrayOf("--open", "soon"), valueFlags = setOf("open")).flag("open"))
    }

    @Test
    fun theSharedSetMatchesWhatTheCommandsRead() {
        val sources =
            File("src/main/kotlin")
                .walk()
                .filter { it.extension == "kt" && it.name != "Args.kt" }
                .map { it.readText() }
                .toList()
        assertTrue(sources.isNotEmpty())
        val read = Regex("""\b(bool|flag|requireFlag|intFlag|longFlag)\(\s*"([a-z0-9-]+)"""")
        val booleans = HashSet<String>()
        val values = HashSet<String>()
        for (source in sources) {
            for (match in read.findAll(source)) (if (match.groupValues[1] == "bool") booleans else values).add(match.groupValues[2])
        }
        val missing = booleans - values - Args.BOOLEAN_FLAGS
        assertTrue(missing.isEmpty(), "add to Args.BOOLEAN_FLAGS: $missing")
        val ambiguous = Args.BOOLEAN_FLAGS intersect values
        assertTrue(ambiguous.isEmpty(), "read as a value somewhere, so each command must declare it instead: $ambiguous")
    }
}
