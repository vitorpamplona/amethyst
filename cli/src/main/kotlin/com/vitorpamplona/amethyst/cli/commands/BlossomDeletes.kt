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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.cancellation.CancellationException

/** Deleting files from Blossom servers, for `blossom delete` and `unpublish --delete-blobs`. */
internal object BlossomDeletes {
    /** One file on one server: [error] is null once the server deleted it. */
    class Outcome(
        val hash: String,
        val server: String,
        val error: String?,
    )

    /** Every one of [hashes] from every one of [servers]: the servers at once, each asked a few files at a time. */
    suspend fun delete(
        ctx: Context,
        hashes: List<String>,
        servers: List<String>,
    ): List<Outcome> {
        val limiters = servers.associateWith { Semaphore(FILES_AT_ONCE) }
        return coroutineScope {
            hashes
                .flatMap { hash -> servers.map { server -> async { limiters.getValue(server).withPermit { Outcome(hash, server, delete(ctx, hash, server)) } } } }
                .awaitAll()
        }
    }

    private suspend fun delete(
        ctx: Context,
        hash: String,
        server: String,
    ): String? =
        try {
            val auth = BlossomAuth.createDeleteAuth(hash, "Delete blob", ctx.signer, servers = listOf(server))
            if (ctx.blossom.delete(hash, server, auth)) null else "refused, or not held"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "unreachable"
        }

    private const val FILES_AT_ONCE = 4
}
