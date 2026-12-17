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
package com.vitorpamplona.amethyst.desktop.ui.media

import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.amethyst.commons.service.http.EncryptedBlobInterceptor
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.desktop.service.media.MediaHttp
import com.vitorpamplona.crypto.aes.AESGCM
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Save" on an encrypted DM attachment writes the decrypted file, offered under a name with the
 * extension of what it decrypted to, never the ciphertext's `.bin`; a key that doesn't open the
 * blob saves nothing. Only the file dialog is stubbed: the download goes through [MediaHttp]'s
 * client and its [EncryptedBlobInterceptor], as in the app.
 */
class SaveDecryptedMediaTest {
    private val hash = "fe2530a44c2cdcb37d134fdd840b458214d0282833111fcd1fe762d076ae81a0"
    private val pdf = "%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n".encodeToByteArray()
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(300) { it.toByte() }
    private val blobs = mutableMapOf<String, ByteArray>()
    private lateinit var server: HttpServer
    private lateinit var folder: File
    private val keys = EncryptionKeyCache()

    // What the server calls the ciphertext; how many times it was asked for a blob.
    private var serverType = "application/octet-stream"
    private var requests = 0

    @BeforeTest
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            requests++
            val body = blobs[exchange.requestURI.path] ?: ByteArray(0)
            exchange.responseHeaders.add("Content-Type", serverType)
            exchange.sendResponseHeaders(if (body.isEmpty()) 404 else 200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        folder = Files.createTempDirectory("save-decrypted").toFile()
        val client = OkHttpClient.Builder().addNetworkInterceptor(EncryptedBlobInterceptor(keys)).build()
        MediaHttp.install(clientFor = { client }, keyCache = keys)
    }

    @AfterTest
    fun stop() {
        server.stop(0)
        folder.deleteRecursively()
    }

    private fun host(
        name: String,
        plain: ByteArray,
        cipher: AESGCM,
    ): String {
        blobs["/$name"] = cipher.encrypt(plain)
        return "http://127.0.0.1:${server.address.port}/$name"
    }

    @Test
    fun anImageIsSavedDecryptedUnderTheEventsType() =
        runBlocking {
            val cipher = AESGCM()
            val url = host("$hash.bin", jpeg, cipher)
            keys.add(url, cipher, "image/jpeg")

            var offered: String? = null
            val saved =
                SaveMediaAction.saveDecrypted(url, null, alreadyDecrypted = { null }) { name ->
                    offered = name
                    File(folder, name)
                }

            assertEquals("$hash.jpg", offered)
            assertContentEquals(jpeg, saved!!.readBytes())
        }

    @Test
    fun aFileWithNoDeclaredTypeIsNamedFromItsBytes() =
        runBlocking {
            val cipher = AESGCM()
            val url = host(hash, pdf, cipher)
            keys.add(url, cipher, null)

            var offered: String? = null
            val saved =
                SaveMediaAction.saveDecrypted(url, null, alreadyDecrypted = { null }) { name ->
                    offered = name
                    File(folder, name)
                }

            assertEquals("$hash.pdf", offered)
            assertContentEquals(pdf, saved!!.readBytes())
            // Nothing staged is left behind beside it.
            assertEquals(listOf("$hash.pdf"), folder.list()!!.toList())
        }

    @Test
    fun aKeyThatDoesNotOpenTheBlobSavesNothing() =
        runBlocking {
            val url = host("$hash.bin", jpeg, AESGCM())
            keys.add(url, AESGCM(), "image/jpeg")

            var asked = false
            val saved =
                SaveMediaAction.saveDecrypted(url, null, alreadyDecrypted = { null }) { name ->
                    asked = true
                    File(folder, name)
                }

            assertNull(saved)
            assertFalse(asked, "the dialog must not open for a file that can't be decrypted")
            assertEquals(0, folder.list()!!.size)
        }

    @Test
    fun cancellingTheDialogSavesNothing() =
        runBlocking {
            val cipher = AESGCM()
            val url = host("$hash.bin", jpeg, cipher)
            keys.add(url, cipher, "image/jpeg")

            assertNull(SaveMediaAction.saveDecrypted(url, null, alreadyDecrypted = { null }) { null })
            assertEquals(0, folder.list()!!.size)
        }

    @Test
    fun theServersLabelForTheCiphertextDoesNotNameTheFile() =
        runBlocking {
            serverType = "text/plain"
            val cipher = AESGCM()
            val url = host(hash, jpeg, cipher)
            keys.add(url, cipher, null)

            var offered: String? = null
            SaveMediaAction.saveDecrypted(url, null, alreadyDecrypted = { null }) { name ->
                offered = name
                File(folder, name)
            }

            assertEquals("$hash.jpg", offered)
        }

    @Test
    fun aBlobThePlayerAlreadyDecryptedIsNotDownloadedAgain() =
        runBlocking {
            val cipher = AESGCM()
            val url = host("$hash.bin", jpeg, cipher)
            keys.add(url, cipher, "image/jpeg")
            val playerCopy = File(folder, "player-copy").apply { writeBytes(jpeg) }
            val target = File(folder, "out").apply { mkdirs() }

            val saved =
                SaveMediaAction.saveDecrypted(url, null, alreadyDecrypted = { playerCopy }) { File(target, it) }

            assertEquals(0, requests, "the player's decrypted copy is saved without fetching the blob")
            assertContentEquals(jpeg, saved!!.readBytes())
            assertTrue(playerCopy.exists(), "the player's copy stays for the player")
        }

    @Test
    fun anExistingFileIsReplacedWholeWithNothingLeftBeside() =
        runBlocking {
            val cipher = AESGCM()
            val url = host("$hash.bin", jpeg, cipher)
            keys.add(url, cipher, "image/jpeg")
            File(folder, "$hash.jpg").writeBytes(ByteArray(5000) { 7 })

            val saved = SaveMediaAction.saveDecrypted(url, null, alreadyDecrypted = { null }) { File(folder, it) }

            assertContentEquals(jpeg, saved!!.readBytes())
            assertEquals(listOf("$hash.jpg"), folder.list()!!.toList())
        }
}
