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
package com.vitorpamplona.amethyst.commons.mediaServers

import com.vitorpamplona.amethyst.commons.service.upload.BlobPresence
import com.vitorpamplona.amethyst.commons.service.upload.BlossomBlobClient
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nipB7Blossom.BlossomPaymentProof
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class BlossomBlobScanTest {
    /** [held] by server; a server in [unlisted] answers HEAD but has no `/list`. */
    private class FakeServers(
        val held: Map<String, Set<HexKey>>,
        val unlisted: Set<String> = emptySet(),
        val dead: Set<String> = emptySet(),
    ) : BlossomBlobClient {
        val asked = mutableListOf<String>()

        override suspend fun presence(
            hash: HexKey,
            serverBaseUrl: String,
        ): BlobPresence {
            asked += serverBaseUrl
            return if (serverBaseUrl in dead) BlobPresence.UNREACHABLE else super.presence(hash, serverBaseUrl)
        }

        override suspend fun upload(
            bytes: ByteArray,
            contentType: String,
            serverBaseUrl: String,
            authHeader: String?,
            onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)?,
        ): BlossomUploadResult = error("read only")

        override suspend fun mirrorOrUpload(
            sourceUrl: String,
            expectedHash: HexKey,
            contentType: String,
            serverBaseUrl: String,
            authHeader: String?,
            paymentProof: BlossomPaymentProof?,
        ): BlossomUploadResult = error("read only")

        override suspend fun list(
            serverBaseUrl: String,
            pubkey: HexKey,
            authHeader: String?,
        ): List<BlossomUploadResult> {
            check(serverBaseUrl !in unlisted && serverBaseUrl !in dead) { "HTTP 404" }
            return held[serverBaseUrl].orEmpty().map { BlossomUploadResult("$serverBaseUrl$it", it, 3) }
        }

        override suspend fun delete(
            hash: HexKey,
            serverBaseUrl: String,
            authHeader: String?,
            extension: String,
        ): Boolean = error("read only")

        override suspend fun has(
            hash: HexKey,
            serverBaseUrl: String,
        ): Boolean = hash in held[serverBaseUrl].orEmpty()

        override suspend fun report(
            serverBaseUrl: String,
            reportEventJson: String,
        ): Boolean = error("read only")
    }

    private val one = "1".repeat(64)
    private val two = "2".repeat(64)
    private val a = "https://a.example/"
    private val b = "https://b.example/"
    private val c = "https://c.example/"

    private fun scan(servers: FakeServers) = BlossomBlobScan("f".repeat(64), { "auth" }) { servers }

    @Test
    fun aServerWithoutListIsAskedForEachBlob() =
        runTest {
            val rows = scan(FakeServers(mapOf(a to setOf(one, two), b to setOf(one)), unlisted = setOf(b))).matrix(listOf(a, b))
            val byHash = rows.associate { row -> row.hash to row.servers.associate { it.server to it.state } }
            assertEquals(mapOf(a to PresenceState.PRESENT, b to PresenceState.PRESENT), byHash[one])
            assertEquals(mapOf(a to PresenceState.PRESENT, b to PresenceState.MISSING), byHash[two])
        }

    @Test
    fun onlyWhatAnOwnServerLacksIsWorthImporting() =
        runTest {
            val servers = FakeServers(mapOf(c to setOf(one, two), a to setOf(one), b to setOf(one)), unlisted = setOf(b))
            val candidate = scan(servers).importCandidates(sources = listOf(c), targets = listOf(a, b)).single()
            assertEquals(two, candidate.hash)
            assertEquals("$c$two", candidate.sourceUrl)
            assertEquals(listOf(a, b), candidate.missingTargets)
        }

    @Test
    fun aDeadServerIsAskedOnceAndMissesNothing() =
        runTest {
            val servers = FakeServers(mapOf(a to setOf(one, two)), dead = setOf(b))
            val rows = scan(servers).matrix(listOf(a, b))
            assertEquals(listOf(emptyList(), emptyList<String>()), rows.map { it.missingServers })
            assertEquals(listOf(listOf(b), listOf(b)), rows.map { it.unknownServers })
            assertEquals(listOf(b), servers.asked)
            assertEquals(emptyList(), scan(servers).importCandidates(sources = listOf(a), targets = listOf(b)))
        }
}
