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

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The shell parts the launchers are made of (`cli/packaging/launcher`), each run by `sh` on its own. */
class LauncherPartsTest {
    private val parts = File("packaging/launcher").absoluteFile
    private val work: File = Files.createTempDirectory("amy-launcher").toFile()

    @AfterTest
    fun cleanUp() {
        work.deleteRecursively()
    }

    private fun sh(
        script: File,
        env: Map<String, String> = emptyMap(),
    ): String {
        assumeTrue("needs a POSIX shell", File("/bin/sh").canExecute())
        val process =
            ProcessBuilder(script.path)
                .redirectErrorStream(true)
                .also { builder ->
                    listOf("LC_ALL", "LC_CTYPE", "LANG").forEach(builder.environment()::remove)
                    builder.environment().putAll(env)
                }.start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(true, process.waitFor(20, TimeUnit.SECONDS))
        return output.trim()
    }

    private fun script(
        name: String,
        vararg lines: String,
    ): File {
        val file = File(work, name)
        file.parentFile.mkdirs()
        file.writeText((listOf("#!/bin/sh") + lines).joinToString("\n", postfix = "\n"))
        file.setExecutable(true)
        return file
    }

    private fun part(name: String) = File(parts, "$name.sh").readText()

    @Test
    fun aLocaleWithoutUtf8BecomesCUtf8() {
        val show = script("locale", part("utf8-locale"), "echo \"\${LC_ALL-unset}\"")
        // What Java reads is LC_ALL, else LC_CTYPE, else LANG.
        for (env in listOf(
            emptyMap(),
            mapOf("LANG" to "C"),
            mapOf("LC_ALL" to "C", "LANG" to "C.UTF-8"),
            mapOf("LC_ALL" to "POSIX"),
            mapOf("LC_CTYPE" to "C", "LANG" to "C.UTF-8"),
        )) {
            assertEquals("C.UTF-8", sh(show, env), "$env")
        }
        assertEquals("unset", sh(show, mapOf("LANG" to "C.UTF-8")))
        assertEquals("unset", sh(show, mapOf("LC_CTYPE" to "C.UTF-8", "LANG" to "C")))
    }

    @Test
    fun aChainOfLinksLeadsToTheScript() {
        val real = script("app dir/bin/amy", part("resolve-links"), "echo \"\$self\"")
        File(work, "links").mkdirs()
        val absolute = Files.createSymbolicLink(File(work, "links/current").toPath(), real.toPath()).toFile()
        val relative = Files.createSymbolicLink(File(work, "amy").toPath(), File("links/current").toPath()).toFile()
        assertEquals(real.path, sh(real))
        assertEquals(real.path, sh(absolute))
        assertEquals(real.path, sh(relative))
    }

    @Test
    fun theUnsafeFlagGoesOnlyToAJavaThatKnowsIt() {
        val flag = "x --sun-misc-unsafe-memory-access=allow"
        val expected = mapOf("25.0.1" to flag, "24" to flag, "21.0.9" to "x", "1.8.0_402" to "x", null to "x")
        expected.entries.forEachIndexed { i, (version, options) ->
            val java = script("jdk$i/bin/java")
            version?.let { File(work, "jdk$i/release").writeText("IMPLEMENTOR=\"x\"\nJAVA_VERSION=\"$it\"\n") }
            val run = script("run$i", "JAVACMD='${java.path}'", "DEFAULT_JVM_OPTS=x", part("quiet-unsafe"), "echo \"\$DEFAULT_JVM_OPTS\"")
            assertEquals(options, sh(run), "Java $version")
        }
        // On the PATH, and through the link a package manager makes.
        File(work, "path").mkdirs()
        Files.createSymbolicLink(File(work, "path/java").toPath(), File(work, "jdk0/bin/java").toPath())
        val onPath = script("run-path", "JAVACMD=java", "DEFAULT_JVM_OPTS=x", part("quiet-unsafe"), "echo \"\$DEFAULT_JVM_OPTS\"")
        assertEquals(flag, sh(onPath, mapOf("PATH" to "${work.path}/path:/usr/bin:/bin")))
    }
}
