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
import com.vitorpamplona.amethyst.commons.media.actions.ProfileGalleryTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.LocatedEvent
import com.vitorpamplona.quartz.experimental.profileGallery.ProfileGalleryEntryEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent

/** `amy gallery …`: the pictures and videos shown on a profile (kind 1163), as the app's "add to gallery". */
object GalleryCommands {
    val USAGE: String =
        """
        |Profile gallery (kind:1163):
        |  gallery add EVENT URL [--relay URL[,URL]]   show a picture or video of a post in your profile's
        |                                                gallery (URL must be one the post shows)
        |  gallery remove URL|ENTRY --yes              take one out (every entry with that URL, or one by id)
        |        [--relay URL[,URL]]
        |  gallery list [USER] [--limit N]             a user's gallery (default: yours)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "gallery",
            tail,
            "gallery <add|remove|list> …",
            help = USAGE,
            routes =
                mapOf(
                    "add" to { rest -> add(dataDir, rest) },
                    "remove" to { rest -> remove(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                ),
        )

    private suspend fun add(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "event")
        val url = args.positional(1, "url")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val post = ActionSupport.event(ctx, args, ref) ?: return Output.error("not_found", "event not found: $ref")
            // An entry is public and names the post, so a private one must stay out.
            if (post is GiftWrapEvent || post is SealEvent || post.sig.isEmpty()) return Output.error("private_event", "$ref is private; a gallery entry would show it in public")
            val media = ProfileGalleryTemplates.mediaOf(post, url) ?: return Output.error("not_in_event", "$ref does not show $url")
            val relay = EventLocator.storedHints(NoteSupport.access(ctx), post).firstOrNull()
            return ActionSupport.sendToOutbox(ctx, ProfileGalleryTemplates.entryOf(post, media, relay), relays) { mapOf("url" to url, "from_event" to post.id) }
        }
    }

    private suspend fun entries(
        ctx: Context,
        args: Args,
        pubkey: HexKey,
        limit: Int,
    ): List<ProfileGalleryEntryEvent> =
        ActionSupport
            .collectFrom<ProfileGalleryEntryEvent>(ctx, args, pubkey, Filter(kinds = listOf(ProfileGalleryEntryEvent.KIND), authors = listOf(pubkey), limit = limit))
            .sortedByDescending { it.createdAt }

    private suspend fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positional(0, "url-or-entry")
        val confirmed = args.bool("yes")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        require(confirmed) { "gallery remove deletes the entry; pass --yes to confirm" }
        val id = GitSupport.resolveEventId(target)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val found = entries(ctx, args, ctx.identity.pubKeyHex, MAX_ENTRIES).filter { if (id != null) it.id == id else target in it.urls() }
            if (found.isEmpty()) return Output.error("not_found", "your gallery has no entry for $target")
            val access = NoteSupport.access(ctx)
            return DeleteCommand.delete(ctx, found.map { LocatedEvent(it, EventLocator.storedHints(access, it), "cache") }, relays, fields = mapOf("urls" to found.mapNotNull { it.url() }.distinct()))
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val user = args.positionalOrNull(0)
        val limit = args.intFlag("limit", 100)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val open = if (user == null) Context.open(dataDir) else Context.openOrAnonymous(dataDir)
        open.use { ctx ->
            ctx.prepare()
            val pubkey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val entries = entries(ctx, args, pubkey, limit).take(limit)
            Output.emit(
                mapOf(
                    "pubkey" to pubkey,
                    "count" to entries.size,
                    "entries" to
                        entries.map {
                            mapOf(
                                "event_id" to it.id,
                                "created_at" to it.createdAt,
                                "url" to it.url(),
                                "type" to it.mimeType(),
                                "sha256" to it.hash(),
                                "dim" to it.dimensions()?.toString(),
                                "from_event" to it.fromEvent(),
                            )
                        },
                ),
            )
            return 0
        }
    }

    private const val MAX_ENTRIES = 500
}
