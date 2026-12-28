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
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAnswer
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.IOException

/** Deleting files from Blossom servers, for `blossom delete` and `unpublish --delete-blobs`. */
internal object BlossomDeletes {
    /** One file on one server: what it [answer]ed, or the [failure] that kept it from answering. */
    class Outcome(
        val hash: String,
        val server: String,
        val answer: BlossomAnswer?,
        val failure: IOException? = null,
    ) {
        val deleted get() = answer?.isSuccessful == true

        /** Null once the server deleted it. */
        val error: String?
            get() =
                when {
                    deleted -> null
                    answer != null -> "HTTP ${answer.status}" + (answer.reason?.let { ": $it" } ?: "")
                    else -> failure?.message ?: "unreachable"
                }
    }

    /** Every one of [hashes] from every one of [servers]: the servers at once, each asked a few files at a time. */
    suspend fun delete(
        ctx: Context,
        hashes: List<String>,
        servers: List<String>,
    ): List<Outcome> {
        val limiters = servers.associateWith { Semaphore(FILES_AT_ONCE) }
        return coroutineScope {
            hashes
                .flatMap { hash -> servers.map { server -> async { limiters.getValue(server).withPermit { delete(ctx, hash, server) } } } }
                .awaitAll()
        }
    }

    /** One token per blob and server: a server must not take one `x` among several as leave to delete it. */
    private suspend fun delete(
        ctx: Context,
        hash: String,
        server: String,
    ): Outcome =
        try {
            val auth = BlossomAuth.createDeleteAuth(hash, "Delete blob", ctx.signer, servers = listOf(server))
            Outcome(hash, server, ctx.blossom.deleteAnswer(hash, server, auth))
        } catch (e: IOException) {
            Outcome(hash, server, null, e)
        }

    private const val FILES_AT_ONCE = 4
}
