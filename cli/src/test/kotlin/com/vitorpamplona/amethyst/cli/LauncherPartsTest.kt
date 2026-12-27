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
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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

    /**
     * A start script with the archive part in it, as Gradle's script holds it, and a Java that does as the
     * JVM does: it writes [content] to the file of -XX:ArchiveClassesAtExit, and refuses to start with
     * -Xshare:on from a file that isn't "whole". It says what it did.
     */
    private fun archiving(
        name: String = "archiving",
        release: String = "JAVA_VERSION=\"25.0.1\"",
        content: String = "whole",
    ): File {
        val java =
            script(
                "$name-jdk/bin/java",
                "if [ \"${'$'}1\" = -Xshare:on ]; then grep -q whole \"${'$'}{2#*=}\"; exit; fi",
                "for o in \"${'$'}@\"; do case ${'$'}o in",
                "  -XX:ArchiveClassesAtExit=*) echo $content > \"${'$'}{o#*=}\"; echo writes ;;",
                "  -XX:SharedArchiveFile=*) echo \"maps ${'$'}{o#*=}\" ;;",
                "esac; done",
            )
        File(work, "$name-jdk/release").writeText("$release\n")
        File(work, "app/lib").mkdirs()
        return script(
            name,
            "cygwin=false; msys=false; APP_HOME='${work.path}/app'; CLASSPATH=x; JAVACMD='${java.path}'; DEFAULT_JVM_OPTS=",
            part("quiet-unsafe"),
            part("class-archive"),
            "eval \"exec '${java.path}' ${'$'}(printf '%s' \"${'$'}DEFAULT_JVM_OPTS\" | sed 's/[*]/\\\\*/g')\"",
        )
    }

    private fun sh(
        script: File,
        home: File,
        vararg arguments: String,
        env: Map<String, String> = emptyMap(),
    ): String {
        // XDG_CACHE_HOME of whoever runs the tests must not be written to.
        val run = script("run-${script.name}", "exec '${script.path}' ${arguments.joinToString(" ")}")
        return sh(run, mapOf("HOME" to home.path, "XDG_CACHE_HOME" to "", "JAVA_TOOL_OPTIONS" to "", "_JAVA_OPTIONS" to "", "JDK_JAVA_OPTIONS" to "") + env)
    }

    private fun home(name: String = "home") = File(work, name).apply { mkdirs() }

    private fun archives(root: File) = File(root, "amy").listFiles().orEmpty().map { it.name }

    @Test
    fun theFirstSigningCommandWritesTheClassArchiveAndTheNextOnesMapIt() {
        val home = home("a home")
        val amy = archiving()
        val cache = File(home, ".cache/amy")
        assertEquals("", sh(amy, home, "--help"))
        assertEquals("", sh(amy, home, "event", "--help"))
        assertEquals("", sh(amy, home, "serve"))
        assertFalse(cache.exists())
        assertEquals("writes", sh(amy, home, "--json", "event"))
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(cache.toPath())))
        val archive = sh(amy, home, "whoami").removePrefix("maps ")
        assertEquals(listOf(File(archive).name), archives(File(home, ".cache")))
        assertTrue("-java-25.0.1-" in archive, archive)
        assertEquals("maps $archive", sh(amy, home, "serve"))

        // Another jar, or another Java, is another archive.
        File(work, "app/lib/new.jar").writeText("x")
        assertEquals("writes", sh(amy, home, "event"))
        assertEquals("writes", sh(archiving(release = "JAVA_VERSION=\"26\""), home, "event"))
    }

    @Test
    fun aClassArchiveCutShortOrStillBeingWrittenIsNotUsed() {
        val home = home()
        val cut = archiving(content = "half")
        repeat(2) { assertEquals("writes", sh(cut, home, "event")) }
        assertEquals(1, archives(File(home, ".cache")).size)
        // This JVM is alive, so the file with its number is its own to finish.
        val pending = File(home, ".cache/amy").listFiles().orEmpty().single()
        val live = File(pending.path.substringBeforeLast('.') + "." + ProcessHandle.current().pid())
        live.writeText("x")
        assertEquals("", sh(cut, home, "event"))
        assertTrue(live.isFile)
    }

    @Test
    fun aFolderOthersCanWriteOrAnOptionOfTheUsersOwnLeavesTheArchiveOut() {
        val amy = archiving()
        val open = home("open")
        val folder = File(open, "amy").apply { mkdirs() }
        val xdg = mapOf("XDG_CACHE_HOME" to open.path)
        for (mode in listOf("rwxrwxrwx", "rwxrwx---", "rwxr-xr-x")) {
            Files.setPosixFilePermissions(folder.toPath(), PosixFilePermissions.fromString(mode))
            assertEquals("", sh(amy, open, "event", env = xdg), mode)
        }
        Files.setPosixFilePermissions(folder.toPath(), PosixFilePermissions.fromString("rwx------"))
        assertEquals("writes", sh(amy, open, "event", env = xdg))
        assertTrue(sh(amy, open, "event", env = xdg).startsWith("maps ${open.path}/amy/"))
        Files.setPosixFilePermissions(open.toPath(), PosixFilePermissions.fromString("rwxrwxrwx"))
        assertEquals("", sh(amy, open, "event", env = xdg), "a cache folder that others may rename things in")

        val home = home()
        assertEquals("", sh(amy, home, "event", env = mapOf("JAVA_OPTS" to "-Xshare:off")))
        assertEquals("", sh(amy, File(work, "no home"), "event"))
        assertEquals("", sh(archiving(release = "JAVA_VERSION=\"17.0.1\""), home, "event"))
        assertEquals("", sh(archiving(release = "JAVA_VERSION=\"21.0.1\"\nJVM_VARIANT=\"Openj9\""), home, "event"))
        assertTrue(archives(File(home, ".cache")).isEmpty())
    }
}
