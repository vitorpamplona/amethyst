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
package com.vitorpamplona.amethyst.commons.claudecode

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The source tools on a fake GitHub: refs picked from the running version, and each tool's answer. */
class SourceToolServerTest {
    private val requested = mutableListOf<String>()

    private fun tree(vararg files: Pair<String, Int>): String {
        val dirs = files.flatMap { (path, _) -> path.split('/').dropLast(1).runningReduce { a, b -> "$a/$b" } }.toSet()
        val items = dirs.map { """{"path":"$it","type":"tree"}""" } + files.map { (path, size) -> """{"path":"$path","type":"blob","size":$size}""" }
        return """{"sha":"x","truncated":false,"tree":[${items.joinToString(",")}]}"""
    }

    private val amethystTree =
        tree(
            "gradle/libs.versions.toml" to 40,
            "commons/src/commonMain/kotlin/a/RelayHealth.kt" to 100,
            "commons/src/commonMain/kotlin/a/Feed.kt" to 100,
            "commons/src/commonMain/kotlin/a/logo.png" to 100,
            "README.md" to 10,
        )
    private val quartzTree = tree("quartz/src/commonMain/kotlin/q/RelayStats.kt" to 100)

    private val files =
        mapOf(
            "amethyst/v1.22.2/gradle/libs.versions.toml" to "[versions]\nquartzKmp = \"2.39.0\"\n",
            "amethyst/v1.22.2/commons/src/commonMain/kotlin/a/RelayHealth.kt" to (1..500).joinToString("\n") { if (it == 42) "    fun markUnhealthy() = Unit // rate-limited" else "line $it" },
            "amethyst/v1.22.2/commons/src/commonMain/kotlin/a/Feed.kt" to "class Feed\n// RATE-LIMITED here too\n",
            "quartz/v2.39.0/quartz/src/commonMain/kotlin/q/RelayStats.kt" to "class RelayStats\nfun newNotice() {}\n",
        )

    private fun server(
        version: String = "1.22.2",
        tags: Set<String> = setOf("amethyst/v1.22.2", "quartz/v2.39.0"),
        apiCode: Int = 200,
    ) = SourceToolServer(
        fetch = { url, _, _ ->
            requested += url
            val api = Regex("""api.github.com/repos/vitorpamplona/(\w+)/git/trees/([^?]+)""").find(url)
            if (api != null) {
                val (repo, ref) = api.destructured
                when {
                    apiCode != 200 -> SourceToolServer.Fetched(apiCode, "{}")
                    "$repo/$ref" in tags || ref == "main" -> SourceToolServer.Fetched(200, if (repo == "amethyst") amethystTree else quartzTree)
                    else -> SourceToolServer.Fetched(404, "{}")
                }
            } else {
                val key = url.substringAfter("raw.githubusercontent.com/vitorpamplona/")
                files[key]?.let { SourceToolServer.Fetched(200, it) } ?: SourceToolServer.Fetched(404, "404")
            }
        },
        appVersion = { version },
    )

    private suspend fun SourceToolServer.run(
        tool: String,
        json: String,
    ) = call(tool, Json.parseToJsonElement(json).jsonObject)

    @Test
    fun readsTheRunningVersionsTagWithLineNumbers() =
        runBlocking {
            val read = server().run(SourceToolServer.READ, """{"path":"commons/src/commonMain/kotlin/a/RelayHealth.kt","from_line":40,"to_line":43}""")
            assertFalse(read.isError, read.text)
            assertContains(read.text, "amethyst at v1.22.2 (the app runs 1.22.2, its release tag)")
            assertContains(read.text, "lines 40-43 of 500")
            assertContains(read.text, "42:     fun markUnhealthy()")
            assertContains(read.text, "(457 more lines: from_line 44)")
        }

    @Test
    fun quartzFollowsTheVersionTheAppPins() =
        runBlocking {
            val read = server().run(SourceToolServer.READ, """{"repo":"quartz","path":"quartz/src/commonMain/kotlin/q/RelayStats.kt"}""")
            assertFalse(read.isError, read.text)
            assertContains(read.text, "quartz at v2.39.0 (amethyst v1.22.2 builds on quartz 2.39.0, its release tag)")
            assertContains(read.text, "2: fun newNotice() {}")
        }

    @Test
    fun withoutATagItReadsMainAndSaysSo() =
        runBlocking {
            val list = server(version = "1.99.0-dev", tags = emptySet()).run(SourceToolServer.LIST, "{}")
            assertContains(list.text, "amethyst at main (the app runs 1.99.0-dev, with no release tag for it")
            // Both the full version and the plain one were tried before main.
            assertTrue(requested.any { it.contains("/trees/v1.99.0-dev?") } && requested.any { it.contains("/trees/v1.99.0?") })
            assertContains(list.text, "commons/")
            assertContains(list.text, "README.md (10 bytes)")
        }

    @Test
    fun findRanksFileNamesFirst() =
        runBlocking {
            val found = server().run(SourceToolServer.FIND, """{"query":"relay health"}""")
            assertContains(found.text, "commons/src/commonMain/kotlin/a/RelayHealth.kt")
            assertFalse(found.text.contains("Feed.kt"))
            assertTrue(server().run(SourceToolServer.FIND, """{"query":""}""").isError)
        }

    @Test
    fun grepSearchesTextFilesUnderAFolderOnThisDevice() =
        runBlocking {
            val tools = server()
            val grep = tools.run(SourceToolServer.GREP, """{"pattern":"rate-limited","path":"commons/src"}""")
            assertFalse(grep.isError, grep.text)
            assertContains(grep.text, "commons/src/commonMain/kotlin/a/RelayHealth.kt:42: fun markUnhealthy() = Unit // rate-limited")
            assertContains(grep.text, "commons/src/commonMain/kotlin/a/Feed.kt:2: // RATE-LIMITED here too")
            assertContains(grep.text, "2 matches in 2 files.")
            // The search term never went over the network, and the png was never fetched.
            assertTrue(requested.none { "rate" in it.lowercase() || it.endsWith(".png") }, requested.toString())

            val strict = tools.run(SourceToolServer.GREP, """{"pattern":"RATE-LIMITED","path":"commons/src","case_sensitive":true}""")
            assertContains(strict.text, "1 match in 1 file.")
            val regex = tools.run(SourceToolServer.GREP, """{"pattern":"fun \\w+Unhealthy","path":"commons","regex":true}""")
            assertContains(regex.text, "RelayHealth.kt:42")
            // Later greps read from the cache: no file is fetched twice.
            val raw = requested.filter { "raw.githubusercontent" in it }
            assertEquals(raw.toSet().size, raw.size)
        }

    @Test
    fun aRateLimitedApiSaysSo() =
        runBlocking {
            val answer = server(apiCode = 403).run(SourceToolServer.FIND, """{"query":"feed"}""")
            assertTrue(answer.isError)
            assertContains(answer.text, "60 an hour")
        }

    @Test
    fun versionsMapToTags() {
        assertEquals(listOf("v1.22.2"), SourceToolServer.tagsFor("1.22.2"))
        assertEquals(listOf("v1.23.0-personal2", "v1.23.0"), SourceToolServer.tagsFor("1.23.0-personal2"))
        assertEquals(emptyList(), SourceToolServer.tagsFor("test"))
        assertEquals("2.39.0", SourceToolServer.quartzVersionIn("[versions]\nquartzKmp = \"2.39.0\"\nquartz2 = \"9\""))
    }

    /** The places the brief points at exist, in this checkout and in quartz's beside it. */
    @Test
    fun theBriefsMapPointsAtRealFolders() {
        val amethyst = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile && File(it, "commons").isDirectory }
        val quartz = File(amethyst.parentFile, "quartz")
        SourceToolServer.MAP.forEach { (repo, path) ->
            val root = if (repo == SourceToolServer.Repo.AMETHYST) amethyst else quartz
            if (root.isDirectory) assertTrue(File(root, path).exists(), "${repo.key}: $path")
        }
    }
}
