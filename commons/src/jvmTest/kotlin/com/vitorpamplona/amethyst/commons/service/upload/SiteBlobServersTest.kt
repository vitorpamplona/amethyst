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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Where a site's files come from, against Blossom servers on loopback. */
class SiteBlobServersTest {
    private val a = StubBlossom()
    private val b = StubBlossom()
    private val client = BlossomClient(OkHttpClient())
    private val dir = createTempDirectory("site-blobs").toFile()
    private val target = File(dir, "blob")

    @AfterTest
    fun cleanup() {
        a.close()
        b.close()
        dir.deleteRecursively()
    }

    private suspend fun SiteBlobServers.at(
        path: String,
        paths: List<PathTag>,
    ) = resolveInto(client, path, paths, target.toOkioPath())

    @Test
    fun theOtherServersAreAskedForOnceAndOnlyWhenNeeded() =
        runBlocking<Unit> {
            var asked = 0
            val here = a.put("x".encodeToByteArray())
            val there = b.put("y".encodeToByteArray())
            val servers = SiteBlobServers(listOf(a.url)) { listOf(b.url, a.url).also { asked++ } }
            assertIs<SiteFileResult.Found>(servers.at("/x", listOf(PathTag("/x", here))))
            assertEquals(0, asked)
            repeat(2) { assertEquals(b.url, assertIs<SiteFileResult.Found>(servers.at("/y", listOf(PathTag("/y", there)))).server) }
            assertEquals(1, asked)
            assertEquals(listOf(a.url, b.url), servers.known)
            assertFalse(servers.isEmpty())
        }

    @Test
    fun onlyTheRightBytesOfADeclaredPathCount() =
        runBlocking<Unit> {
            val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            val hash = b.put(png)
            a.blobs[hash] = "forged".encodeToByteArray()
            val servers = SiteBlobServers(listOf(a.url, b.url))
            val found = assertIs<SiteFileResult.Found>(servers.at("/logo", listOf(PathTag("/logo", hash))))
            assertEquals(b.url, found.server)
            assertEquals(8L, found.size)
            assertEquals("image/png", found.contentType)
            assertEquals(SiteFileResult.PathNotInManifest, servers.at("/other", listOf(PathTag("/logo", hash))))
            b.blobs.clear()
            assertTrue(target.delete())
            assertIs<SiteFileResult.Unresolvable>(servers.at("/logo", listOf(PathTag("/logo", hash))))
            assertFalse(target.exists())
        }

    @Test
    fun aBlobOverTheLimitIsGivenUpOn() =
        runBlocking<Unit> {
            val hash = a.put(ByteArray(100_000))
            val servers = SiteBlobServers(listOf(a.url))
            assertNull(servers.fetch(client, hash, target.toOkioPath(), maxBytes = 99_999))
            assertEquals(emptyList(), dir.list()!!.toList())
            assertEquals(100_000L, servers.fetch(client, hash, target.toOkioPath(), maxBytes = 100_000)!!.size)
        }

    @Test
    fun aFileThatCantBeWrittenIsNotTheServersFault() =
        runBlocking<Unit> {
            val hash = a.put("x".encodeToByteArray())
            val nowhere = File(dir, "missing/blob").toOkioPath()
            assertFailsWith<BlossomSaveException> { SiteBlobServers(listOf(a.url)).fetch(client, hash, nowhere) }
        }

    @Test
    fun onlyServersOnThePublicInternetPass() {
        for (url in listOf("https://cdn.example.com", "http://cdn.example.com:8080/blossom", "https://93.184.216.34")) assertTrue(isPublicBlossomServer(url), url)
        for (
        url in listOf(
            "http://127.0.0.1:80",
            "http://localhost",
            "http://192.168.1.1",
            "http://10.0.0.1",
            "http://169.254.169.254",
            "http://[::1]",
            "http://router",
            "http://nas.local",
            "https://cdn.example.com/x?y=",
            "https://cdn.example.com/#",
            "https://cdn.example.com@127.0.0.1",
            "https://user@cdn.example.com",
            "ftp://cdn.example.com",
        )
        ) {
            assertFalse(isPublicBlossomServer(url), url)
        }
    }
}
