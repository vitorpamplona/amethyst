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
import kotlin.test.assertTrue

/**
 * Reads amy's own sources, for what no single command run can show: that [ArgNames] lists what the
 * verbs read, and that no verb looks at argv behind the strict check's back.
 */
class ArgSourcesTest {
    private class Function(
        val file: String,
        val name: String,
        val body: String,
    )

    private val files =
        File("src/main/kotlin")
            .walkTopDown()
            .filter { it.extension == "kt" && it.name !in setOf("Args.kt", "ArgNames.kt") }
            .associate { it.name to withoutComments(it.readText()) }

    private val commands = files.filterValues { "cli.commands" in it.lineSequence().first { line -> line.startsWith("package") } }

    private val constants = files.values.flatMap { Regex("const val (\\w+) = \"([\\w-]+)\"").findAll(it) }.associate { it.groupValues[1] to it.groupValues[2] }

    private fun withoutComments(source: String) = source.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("(?m)^\\s*//.*$"), "")

    /** The names given to any of [accessors]: literals, constants, and the parameters of a helper called with a literal are left to it. */
    private fun namesReadWith(vararg accessors: String): Set<String> =
        files.values
            .flatMap { source -> Regex("\\b(?:${accessors.joinToString("|")})\\((?:args, )?(?:\"([\\w-]+)\"|([A-Z_]+))[,)]").findAll(source) }
            .mapNotNull { it.groupValues[1].ifEmpty { constants[it.groupValues[2]] } }
            .toSet()

    /** `args.switch("x")` reads `--x` and `--no-x`; `either` and `eitherOr` read both the names they get. */
    private val opposites: Set<String> =
        files.values
            .flatMap { source ->
                Regex("\\bargs\\.switch\\(\"([\\w-]+)\"\\)").findAll(source).flatMap { sequenceOf(it.groupValues[1], "no-" + it.groupValues[1]) } +
                    Regex("\\beither(?:Or)?\\((?:args, )?\"([\\w-]+)\", \"([\\w-]+)\"\\)").findAll(source).flatMap { it.groupValues.drop(1) }
            }.toSet()

    private val switches = namesReadWith("bool", "switchNumber") + "help" + setOf("anon", "nonzap") + opposites
    private val lists = namesReadWith("flagAll", "listFlag", "listFlagOrNull", "urlListFlag", "kindListFlag", "occurrences") + setOf("relay", "also-relay", "kind")
    private val values =
        lists +
            namesReadWith("flag", "requireFlag", "intFlag", "intFlagOrNull", "longFlag", "longFlagOrNull", "doubleFlag", "doubleFlagOrNull", "kindFlag", "timeFlag", "sinceFlag", "untilFlag", "futureFlag")

    @Test
    fun theSwitchesAreListed() {
        assertEquals((switches - values).sorted(), ArgNames.BOOLEANS.sorted())
        assertEquals((switches intersect values).sorted(), ArgNames.DUAL_USE.sorted())
    }

    @Test
    fun theListsAreListed() = assertEquals(lists.sorted(), ArgNames.LISTS.sorted())

    /** `args.flag("limit")?.toIntOrNull() ?: 50` runs `--limit ten` as if it said nothing. */
    @Test
    fun noNumberIsReadPastItsAccessor() {
        val loose = Regex("[fF]lag\\([^()\\n]*\\)\\s*\\?\\.(let \\{ it\\.)?to\\w+OrNull")
        assertEquals(emptyList(), commands.flatMap { (file, source) -> loose.findAll(source).map { "$file: ${it.value}" } })
    }

    /** A positional taken from the raw array is one the strict check doesn't know was read. The first word is the router's verb. */
    @Test
    fun argvIsReadThroughArgs() {
        val raw = Regex("\\b(rest|tail)(\\[[1-9]|\\.size\\b|\\.getOrNull\\([1-9])")
        assertEquals(emptyList(), commands.flatMap { (file, source) -> raw.findAll(source).map { "$file: ${it.value}" } })
    }

    @Test
    fun everyVerbEndsWithTheStrictCheck() {
        val functions = commands.flatMap { (file, source) -> functionsOf(file, source) }
        // A function checks when it calls rejectUnknown, or hands its args to one that does.
        val checking = mutableSetOf("rejectUnknown", "filterArgs")
        do {
            val more = functions.filter { it.name !in checking && checking.any { check -> passesArgsTo(check, it.body) } }
            checking += more.map { it.name }
        } while (more.isNotEmpty())
        val unchecked = functions.filter { Regex("\\bArgs\\((?!emptyArray\\(\\)\\))").containsMatchIn(it.body) && it.name !in checking }.map { "${it.file} ${it.name}" }
        assertEquals(emptyList(), unchecked)
    }

    @Test
    fun noPositionalIsReadAfterTheStrictCheck() {
        val late =
            commands.flatMap { (file, source) ->
                functionsOf(file, source).filter { function ->
                    val end = function.body.lastIndexOf("args.rejectUnknown(")
                    end >= 0 && Regex("args\\.(positional\\w*|firstPositionals|allPositionals)\\b").containsMatchIn(function.body.substring(end)) && "args.positional" !in function.body.substring(0, end)
                }
            }
        assertEquals(emptyList(), late.map { "${it.file} ${it.name}" })
    }

    private fun passesArgsTo(
        name: String,
        body: String,
    ) = if (name == "rejectUnknown") "rejectUnknown(" in body else Regex("\\b$name\\((\\s*[^()]*,)?\\s*(args|Args\\([^()]*(\\([^()]*\\))?\\))\\s*[,)]").containsMatchIn(body)

    private fun functionsOf(
        file: String,
        source: String,
    ): List<Function> {
        val starts = Regex("(?m)^ *(?:[a-z]+ )*fun (?:Args\\.)?(\\w+)").findAll(source).toList()
        assertTrue(starts.size < 1000)
        return starts.mapIndexed { i, match -> Function(file, match.groupValues[1], source.substring(match.range.first, starts.getOrNull(i + 1)?.range?.first ?: source.length)) }
    }
}
