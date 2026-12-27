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
package com.vitorpamplona.amethyst.appfunctions

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.amethyst.commons.claudecode.AssistantTools
import com.vitorpamplona.amethyst.commons.claudecode.ServerToolServer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Holds Android's App Functions and the Amethyst assistant's tools to [AppFunctionParity], and
 * keeps the generated region of [AmethystAppFunctions] in step with the assistant's tool specs.
 * Run with `REGENERATE_APP_FUNCTIONS=1` to rewrite that region after adding or changing a tool.
 */
class AppFunctionParityTest {
    private val source = File("src/play/java/com/vitorpamplona/amethyst/appfunctions/AmethystAppFunctions.kt")

    private val tools: List<HostTool> = AssistantTools.ALL.flatMap { it.tools }
    private val toolNames = tools.map { it.name }.toSet()

    private fun text() = source.readText()

    private fun region(text: String): IntRange {
        val start = text.indexOf(REGION_START)
        val end = text.indexOf(REGION_END, start)
        check(start >= 0 && end > start) { "The generated region's markers are missing from $source" }
        return (text.indexOf('\n', start) + 1) until end
    }

    /** The App Functions written by hand: every declaration outside the generated region. */
    private fun handWritten(): Set<String> {
        val text = text()
        val generated = region(text)
        return DECLARATION
            .findAll(text)
            .filter { it.range.first !in generated }
            .map { it.groupValues[1] }
            .toSet()
    }

    @Test
    fun everyHandWrittenFunctionNamesItsAssistantTwins() {
        val written = handWritten()
        val unmapped = written - AppFunctionParity.HAND_WRITTEN.keys
        assertTrue("Hand-written App Functions missing from AppFunctionParity.HAND_WRITTEN: $unmapped", unmapped.isEmpty())
        val gone = AppFunctionParity.HAND_WRITTEN.keys - written
        assertTrue("AppFunctionParity.HAND_WRITTEN names App Functions that no longer exist: $gone", gone.isEmpty())
        val missingTwins = AppFunctionParity.HAND_WRITTEN.flatMap { (fn, twins) -> twins.filter { it !in toolNames }.map { "$fn → $it" } }
        assertTrue("Hand-written App Functions whose assistant twin doesn't exist (add the tool to the assistant): $missingTwins", missingTwins.isEmpty())
        AppFunctionParity.HAND_WRITTEN.forEach { (fn, twins) -> assertTrue("$fn names no assistant twin", twins.isNotEmpty()) }
    }

    @Test
    fun everyAssistantToolHasAnAppFunctionOrAReason() {
        val twinned =
            AppFunctionParity.HAND_WRITTEN.values
                .flatten()
                .toSet()
        val notTwinned = AppFunctionParity.COVERED - twinned
        assertTrue("COVERED tools that no hand-written App Function names as a twin: $notTwinned", notTwinned.isEmpty())
        val both = AppFunctionParity.COVERED intersect AppFunctionParity.SKIPPED.keys
        assertTrue("Tools both COVERED and SKIPPED: $both", both.isEmpty())
        val stale = (AppFunctionParity.COVERED + AppFunctionParity.SKIPPED.keys) - toolNames
        assertTrue("AppFunctionParity names assistant tools that no longer exist: $stale", stale.isEmpty())
        val clash = generatedTools().map { functionNameOf(it.name) }.toSet() intersect handWritten()
        assertTrue("Generated App Functions would clash with hand-written ones: $clash", clash.isEmpty())
    }

    @Test
    fun theGeneratedRegionMatchesTheAssistantsTools() {
        val text = text()
        val range = region(text)
        val expected = generate()
        if (System.getenv("REGENERATE_APP_FUNCTIONS") == "1") {
            source.writeText(text.replaceRange(range, expected))
            return
        }
        assertEquals(
            "The App Functions generated from the assistant's tools are out of date: run this test with REGENERATE_APP_FUNCTIONS=1, then spotlessApply.",
            normalize(expected),
            normalize(text.substring(range)),
        )
    }

    /**
     * The server tools the assistant asks about every time (a resize, more storage, deleting
     * strangers' messages): an App Function has no approval card, so Gemini gets none of them.
     */
    @Test
    fun noAppFunctionRunsAServerToolThatAlwaysAsks() {
        val called = Regex("""AssistantToolBridge\.call\("([a-z_]+)"""").findAll(text()).map { it.groupValues[1] }.toSet()
        val exposed = ServerToolServer.ALWAYS_ASK intersect called
        assertTrue("App Functions run server tools that need the user's approval: $exposed", exposed.isEmpty())
        assertTrue(ServerToolServer.ALWAYS_ASK.all { it in AppFunctionParity.SKIPPED })
    }

    private fun generatedTools() = tools.filter { it.name !in AppFunctionParity.COVERED && it.name !in AppFunctionParity.SKIPPED }

    private fun generate(): String = generatedTools().joinToString("") { functionOf(it) }

    private fun functionOf(tool: HostTool): String {
        val properties = (tool.inputSchema["properties"] as? JsonObject).orEmpty()
        val required = (tool.inputSchema["required"] as? JsonArray)?.map { it.jsonPrimitive.content }?.toSet().orEmpty()
        val params = properties.map { (key, schema) -> Param(key, schema as JsonObject, key in required) }.sortedBy { !it.required }
        return buildString {
            appendLine()
            appendLine("    /**")
            wrap(describe(tool.description)).forEach { appendLine("     * $it".trimEnd()) }
            if (params.isNotEmpty()) {
                appendLine("     *")
                params.forEach { param -> wrap("@param ${param.name} ${param.doc()}").forEachIndexed { i, line -> appendLine("     * ${if (i > 0) "  " else ""}$line".trimEnd()) } }
            }
            appendLine("     */")
            appendLine("    @AppFunctionDeclaration(isDescribedByKDoc = true)")
            if (params.isEmpty()) {
                appendLine("    suspend fun ${functionNameOf(tool.name)}(): AssistantToolResult = AssistantToolBridge.call(\"${tool.name}\")")
            } else {
                appendLine("    suspend fun ${functionNameOf(tool.name)}(")
                params.forEach { appendLine("        ${it.name}: ${it.type}${if (it.required) "" else "? = null"},") }
                appendLine("    ): AssistantToolResult =")
                appendLine("        AssistantToolBridge.call(\"${tool.name}\") {")
                params.forEach { appendLine("            ${it.put()}") }
                appendLine("        }")
            }
        }
    }

    private class Param(
        val key: String,
        val schema: JsonObject,
        val required: Boolean,
    ) {
        val name: String = identifierOf(key)
        private val jsonType = (schema["type"] as? JsonPrimitive)?.content
        private val itemType = ((schema["items"] as? JsonObject)?.get("type") as? JsonPrimitive)?.content

        /** The Kotlin type an App Function can take: JSON objects and nested arrays come as JSON text. */
        val kind: Kind =
            when {
                jsonType == "string" -> Kind.STRING
                jsonType == "integer" -> Kind.LONG
                jsonType == "number" -> Kind.DOUBLE
                jsonType == "boolean" -> Kind.BOOLEAN
                jsonType == "array" && itemType == "string" -> Kind.STRINGS
                else -> Kind.JSON
            }

        val type: String = kind.kotlin

        fun put(): String =
            when (kind) {
                Kind.STRINGS -> "putStrings(\"$key\", $name)"
                Kind.JSON -> "putJson(\"$key\", $name)"
                else -> if (required) "put(\"$key\", $name)" else "$name?.let { put(\"$key\", it) }"
            }

        fun doc(): String {
            val described = (schema["description"] as? JsonPrimitive)?.content?.trim()?.removeSuffix(".") ?: "The ${key.replace('_', ' ')}"
            val options = (schema["enum"] as? JsonArray)?.joinToString { it.jsonPrimitive.content }?.let { " One of: $it." } ?: ""
            val json = if (kind == Kind.JSON) " Given as JSON text." else ""
            val optional = if (required) "" else " Optional."
            return clean("$described.$options$json$optional")
        }
    }

    private enum class Kind(
        val kotlin: String,
    ) {
        STRING("String"),
        LONG("Long"),
        DOUBLE("Double"),
        BOOLEAN("Boolean"),
        STRINGS("List<String>"),
        JSON("String"),
    }

    companion object {
        const val REGION_START = "// region Generated from the assistant's tools"
        const val REGION_END = "    // endregion"

        private val DECLARATION = Regex("""@AppFunctionDeclaration\([^)]*\)\s+suspend fun (\w+)""")

        private val KEYWORDS =
            setOf(
                "as",
                "break",
                "class",
                "continue",
                "do",
                "else",
                "false",
                "for",
                "fun",
                "if",
                "in",
                "interface",
                "is",
                "null",
                "object",
                "package",
                "return",
                "super",
                "this",
                "throw",
                "true",
                "try",
                "typealias",
                "typeof",
                "val",
                "var",
                "when",
                "while",
            )

        /** `read_home_feed` → `readHomeFeed`. */
        fun functionNameOf(tool: String): String = camel(tool)

        private fun camel(text: String): String {
            val words = text.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotEmpty() }
            return words.first().replaceFirstChar { it.lowercase() } + words.drop(1).joinToString("") { it.replaceFirstChar(Char::uppercase) }
        }

        private fun identifierOf(key: String): String = camel(key).let { if (it in KEYWORDS) it + "Value" else it }

        /**
         * The tool's description for Gemini: the assistant asks the user on a card before acting,
         * an App Function doesn't, so the sentences about that card go.
         */
        private fun describe(description: String): String =
            clean(
                description
                    .split(Regex("""(?<=\.)\s+"""))
                    .filterNot { Regex("(?i)approves?|is asked to approve|show the user").containsMatchIn(it) }
                    .joinToString(" "),
            )

        /** Text safe inside a KDoc block. */
        private fun clean(text: String): String =
            text
                .replace("*/", "*&#47;")
                .replace("/*", "&#47;*")
                .replace(Regex("\\s+"), " ")
                .trim()

        private fun wrap(
            text: String,
            width: Int = 100,
        ): List<String> {
            val lines = mutableListOf<String>()
            val line = StringBuilder()
            text.split(' ').forEach { word ->
                if (line.isNotEmpty() && line.length + 1 + word.length > width) {
                    lines.add(line.toString())
                    line.clear()
                }
                if (line.isNotEmpty()) line.append(' ')
                line.append(word)
            }
            if (line.isNotEmpty()) lines.add(line.toString())
            return lines
        }

        /** Compares code as spotless may reformat it: whitespace and trailing commas don't count. */
        private fun normalize(code: String): String = code.replace(Regex(",\\s*([)}])"), "$1").replace(Regex("\\s+"), "")
    }
}
