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
import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheTemplates
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nipCCGeocaching.foundLog.GeocacheFoundLogEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent

/**
 * `amy geocache <log|archive|lock-ftf>` — geocache log comments and the owner's revisions, built
 * by commons' [GeocacheTemplates] (the app's log sheet and owner menu).
 */
object GeocacheCommands {
    val USAGE: String =
        """
        |amy geocache — geocaching (kind 37516 listings)
        |
        |  geocache log CACHE dnf|note|maintenance MESSAGE   a log comment on a cache
        |  geocache archive CACHE                            the owner archives it (a new revision)
        |  geocache lock-ftf CACHE                           the owner locks in the first finder
        |
        |CACHE is an naddr1… or 37516:<pubkey>:<d>. --relay URL[,URL] overrides the targets.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "geocache",
            tail,
            "geocache <log|archive|lock-ftf>",
            mapOf(
                "log" to { rest -> log(dataDir, rest) },
                "archive" to { rest -> owner(dataDir, rest, lockIn = false) },
                "lock-ftf" to { rest -> owner(dataDir, rest, lockIn = true) },
            ),
            help = USAGE,
        )

    private suspend fun log(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val cacheArg = args.positional(0, "cache")
        val type = GeocacheTemplates.parseLogType(args.positional(1, "type")) ?: return Output.error("bad_args", "type is dnf, note or maintenance")
        val message = args.positional(2, "message").trim()
        if (message.isEmpty()) return Output.error("bad_args", "an empty log")
        return withListing(dataDir, args, cacheArg) { ctx, listing ->
            val signed = ctx.signer.sign(GeocacheTemplates.log(type, message, listing))
            RawEventSupport.publishAndEmit(ctx, signed, targets(ctx, args, listing), mapOf("kind" to signed.kind, "cache" to listing.address().toValue(), "type" to type.name.lowercase()))
        }
    }

    private suspend fun owner(
        dataDir: DataDir,
        rest: Array<String>,
        lockIn: Boolean,
    ): Int {
        val args = Args(rest)
        val cacheArg = args.positional(0, "cache")
        return withListing(dataDir, args, cacheArg) { ctx, listing ->
            if (listing.pubKey != ctx.identity.pubKeyHex) return@withListing Output.error("bad_args", "only the cache's owner can change it")
            val template =
                if (lockIn) {
                    val finds =
                        ActionSupport.collect<GeocacheFoundLogEvent>(
                            ctx,
                            args,
                            Filter(kinds = listOf(GeocacheFoundLogEvent.KIND), tags = mapOf("a" to listOf(listing.address().toValue()))),
                            listing.logRelays().toSet(),
                        )
                    GeocacheTemplates.lockFirstToFind(listing, finds)
                        ?: return@withListing Output.error("no_change", "not a first-to-find cache, already locked in, or no verified finder yet")
                } else {
                    GeocacheTemplates.archive(listing) ?: return@withListing Output.error("no_change", "already archived")
                }
            val signed = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(ctx, signed, targets(ctx, args, listing), mapOf("kind" to signed.kind, "cache" to listing.address().toValue()))
        }
    }

    private suspend fun targets(
        ctx: Context,
        args: Args,
        listing: GeocacheListingEvent,
    ) = RawEventSupport.relayFlag(args).ifEmpty { ctx.outboxRelays() + listing.logRelays() }

    private suspend fun withListing(
        dataDir: DataDir,
        args: Args,
        cacheArg: String,
        block: suspend (Context, GeocacheListingEvent) -> Int,
    ): Int {
        val ref = ActionSupport.address(cacheArg) ?: return Output.error("bad_args", "CACHE is an naddr1… or 37516:<pubkey>:<d>")
        if (ref.address.kind != GeocacheListingEvent.KIND) return Output.error("bad_args", "not a geocache (kind ${GeocacheListingEvent.KIND})")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val listing = ActionSupport.load(ctx, ref, args) as? GeocacheListingEvent ?: return@use Output.error("not_found", "no geocache at ${ref.address.toValue()}")
            val code = block(ctx, listing)
            args.rejectUnknown("relay")
            code
        }
    }
}
