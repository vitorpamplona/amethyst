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
package com.vitorpamplona.amethyst.cli.commands

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `amy git clone` as a process of its own, with a git config of its own, against servers on this machine. */
class GitCloneProcessTest {
    private val scratch: File = Files.createTempDirectory("amy-git-clone").toFile()

    // One folder down, so that a link to `..` stays inside.
    private val box = File(scratch, "box").apply { mkdirs() }
    private val target = File(box, "dst")

    @AfterTest
    fun cleanUp() {
        listOf(File(scratch, "source/sibling"), File(scratch, "source/parent"), File(target, "sibling"), File(target, "parent")).forEach { Files.deleteIfExists(it.toPath()) }
        assertTrue(scratch.deleteRecursively())
    }

    private fun clone(url: String): Process =
        ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), "com.vitorpamplona.amethyst.cli.MainKt", "git", "clone", url, target.path)
            .apply {
                environment()["HOME"] = scratch.path
                environment()["AMY_LOCAL_ONLY"] = "1"
                environment()["GIT_CONFIG_GLOBAL"] = File(scratch, "gitconfig").path
            }.redirectErrorStream(true)
            .redirectOutput(File(scratch, "output"))
            .start()

    private fun said() = File(scratch, "output").readText()

    /** A repository whose links point out of it, cloned where writing a file fails (a missing git-lfs, a full disk). */
    @Test
    fun aFailedCheckoutDeletesNothingBehindALink() {
        val source = File(scratch, "source").apply { mkdirs() }

        fun git(vararg args: String) = assertEquals(0, ProcessBuilder("git", "-c", "user.name=t", "-c", "user.email=t@e.st", *args).directory(source).start().waitFor())
        git("init", "-q", "-b", "main")
        Files.createSymbolicLink(File(source, "sibling").toPath(), File("../victim").toPath())
        Files.createSymbolicLink(File(source, "parent").toPath(), File("..").toPath())
        File(source, ".gitattributes").writeText("z filter=boom\n")
        File(source, "z").writeText("z")
        git("add", "-A")
        git("commit", "-q", "-m", "one")
        git("update-server-info")
        File(scratch, "gitconfig").writeText("[filter \"boom\"]\n\tsmudge = false\n\trequired = true\n")
        val victim = File(box, "victim/notes").apply { parentFile.mkdirs() }.apply { writeText("mine") }

        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/app.git/") { exchange ->
            val bytes = File(source, ".git/" + exchange.requestURI.path.removePrefix("/app.git/")).takeIf { it.isFile }?.readBytes()
            exchange.sendResponseHeaders(if (bytes == null) 404 else 200, bytes?.size?.toLong()?.takeIf { it > 0 } ?: -1)
            if (bytes != null) exchange.responseBody.write(bytes)
            exchange.close()
        }
        server.start()
        try {
            val clone = clone("http://127.0.0.1:${server.address.port}/app.git")
            assertTrue(clone.waitFor(60, TimeUnit.SECONDS))
            assertEquals(1, clone.exitValue(), said())
            assertTrue("git_failed" in said(), said())
        } finally {
            server.stop(0)
        }
        assertEquals("mine", victim.readText())
        assertEquals(listOf("victim"), box.list()?.toList())
    }

    @Test
    fun anInterruptedCloneLeavesNoFolder() {
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { silent ->
            val clone = clone("http://127.0.0.1:${silent.localPort}/app.git")
            // Its git has connected: the folder is made and being filled.
            silent.soTimeout = 60_000
            silent.accept().use {
                assertTrue(File(target, ".git").isDirectory, said())
                clone.destroy()
                assertTrue(clone.waitFor(30, TimeUnit.SECONDS))
            }
        }
        assertFalse(target.exists(), said())
    }
}
