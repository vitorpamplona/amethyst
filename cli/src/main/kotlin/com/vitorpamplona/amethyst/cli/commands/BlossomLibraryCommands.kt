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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.mediaServers.BlossomBlobScan
import com.vitorpamplona.amethyst.commons.model.nipB7Blossom.BlossomServerListEdits
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * The account's files across its media servers, as the apps' "My Blossom data" and import screens
 * show and fix them: `amy blossom files`, `sync` and `import`.
 */
internal object BlossomLibraryCommands {
    val USAGE: String =
        """
        |  blossom files [--missing]                    your files on all your kind:10063 servers, and which
        |                                                server lacks which (--missing: only those)
        |  blossom sync [--dry-run] [--limit N]         copy every file to the servers of your list that
        |                                                lack it
        |  blossom import --from URL[,URL]              copy the files another server holds of yours to
        |          [--dry-run] [--limit N]               every server of your list that lacks them
        """.trimMargin()

    /** One file to copy: where from and to which servers. */
    private class Copy(
        val hash: String,
        val source: String,
        val size: Long?,
        val type: String?,
        val targets: List<String>,
    )

    private suspend fun scan(ctx: Context): BlossomBlobScan {
        // One token for every server: a remote signer is asked once.
        val auth = BlossomAuth.createListAuth("List blobs", ctx.signer)
        return BlossomBlobScan(ctx.identity.pubKeyHex, { auth }) { ctx.blossom }
    }

    private suspend fun myServers(ctx: Context): List<String>? =
        ctx.accountBlossomServers().ifEmpty {
            val _ = Output.error("no_servers", "no Blossom server in your kind:10063 list (see `amy blossom servers add`)")
            null
        }

    private fun listing(it: BlossomBlobScan.Listing) = mapOf("server" to it.server, "listed" to (it.blobs != null), "count" to it.blobs?.size, "error" to it.error)

    suspend fun files(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val onlyMissing = args.bool("missing")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val servers = myServers(ctx) ?: return 1
            val scan = scan(ctx)
            val listings = scan.list(servers)
            if (listings.all { it.blobs == null }) return unlistable(listings)
            val rows = scan.matrix(servers, listings)
            val shown = if (onlyMissing) rows.filter { it.hasMissing } else rows
            Output.emit(
                mapOf(
                    "servers" to listings.map(::listing),
                    "count" to shown.size,
                    "total" to rows.size,
                    "blobs" to
                        shown.map { row ->
                            mapOf(
                                "sha256" to row.hash,
                                "url" to row.url,
                                "size_bytes" to row.size,
                                "type" to row.type,
                                "on" to row.presentServers,
                                "missing_on" to row.missingServers,
                                "unknown_on" to row.unknownServers,
                            )
                        },
                ),
            )
            return 0
        }
    }

    suspend fun sync(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val dryRun = args.bool("dry-run")
        val limit = limit(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val servers = myServers(ctx) ?: return 1
            val scan = scan(ctx)
            val listings = scan.list(servers)
            if (listings.all { it.blobs == null }) return unlistable(listings)
            val copies =
                scan.matrix(servers, listings).mapNotNull { row ->
                    val missing = row.missingServers
                    val holder = row.presentServers.firstOrNull()
                    if (missing.isEmpty() || holder == null) null else Copy(row.hash, row.url?.ifBlank { null } ?: BlossomServerUrl.blob(holder, row.hash), row.size, row.type, missing)
                }
            return copy(ctx, copies, dryRun, limit, mapOf("servers" to listings.map(::listing)))
        }
    }

    suspend fun import(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val from = StaticSiteFetch.commaList(args.requireFlag("from")).map(BlossomServerListEdits::normalize).distinct()
        val dryRun = args.bool("dry-run")
        val limit = limit(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        require(from.isNotEmpty()) { "--from needs a server URL" }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val servers = myServers(ctx) ?: return 1
            val listings = mutableListOf<BlossomBlobScan.Listing>()
            val candidates = scan(ctx).importCandidates(from, servers) { synchronized(listings) { listings.add(it) } }
            if (listings.all { it.blobs == null }) return unlistable(listings)
            return copy(ctx, candidates.map { Copy(it.hash, it.sourceUrl, it.size, it.type, it.missingTargets) }, dryRun, limit, mapOf("from" to listings.map(::listing)))
        }
    }

    private fun limit(args: Args): Int = args.intFlag("limit", Int.MAX_VALUE).also { require(it > 0) { "--limit must be at least 1" } }

    private fun unlistable(listings: List<BlossomBlobScan.Listing>): Int =
        Output.error(
            "not_listed",
            "no server would list your files: ${listings.joinToString("; ") { "${it.server}: ${it.error}" }}",
            mapOf("servers" to listings.map(::listing)),
        )

    private suspend fun copy(
        ctx: Context,
        copies: List<Copy>,
        dryRun: Boolean,
        limit: Int,
        fields: Map<String, Any?>,
    ): Int {
        val chosen = copies.take(limit)
        val limiter = Semaphore(COPIES_AT_ONCE)
        val copied =
            coroutineScope {
                chosen
                    .map { copy ->
                        async {
                            limiter.withPermit {
                                if (dryRun) return@withPermit null
                                System.err.println("[blossom] ${copy.hash} -> ${copy.targets.joinToString { BlossomServerUrl.domain(it) }}")
                                BlossomUploadMirror.mirror(copy.source, copy.hash, copy.size, copy.type, copy.targets, ctx.signer) { ctx.blossom }
                            }
                        }
                    }.awaitAll()
            }
        val rows =
            chosen.zip(copied) { copy, outcomes ->
                val failed = outcomes.orEmpty().filter { it.error != null }
                mapOf("sha256" to copy.hash, "source" to copy.source, "size_bytes" to copy.size, "type" to copy.type) +
                    if (outcomes == null) {
                        mapOf("missing_on" to copy.targets)
                    } else {
                        mapOf(
                            "copied_to" to outcomes.filter { it.error == null }.map { it.server },
                            "failed" to failed.map { mapOf("server" to it.server, "error" to it.error) },
                        )
                    }
            }
        val failures = rows.sumOf { (it["failed"] as? List<*>)?.size ?: 0 }
        Output.emit(fields + mapOf("dry_run" to dryRun, "count" to rows.size, "remaining" to copies.size - chosen.size, "failures" to failures, "blobs" to rows))
        return if (failures == 0) 0 else 1
    }

    /** How many files are copied at once. */
    private const val COPIES_AT_ONCE = 4
}
