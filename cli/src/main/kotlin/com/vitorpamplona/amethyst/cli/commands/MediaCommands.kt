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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.media.actions.MediaPostTemplates
import com.vitorpamplona.amethyst.commons.model.VideoPostKind
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.nip68Picture.PictureEvent
import com.vitorpamplona.quartz.nip71Video.VideoNormalEvent
import com.vitorpamplona.quartz.nip71Video.VideoShortEvent
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip94FileMetadata.FileMetadataEvent

/**
 * `amy media …`: the app's media composer. Files are uploaded like `amy blossom upload` and then
 * posted: every picture in one NIP-68 post, each video as NIP-71 (short or normal), any other file
 * as NIP-94, built by commons' [MediaPostTemplates].
 */
object MediaCommands {
    val USAGE: String =
        """
        |Media posts (NIP-68 pictures kind:20, NIP-71 videos kind:21/22, NIP-94 files kind:1063):
        |  media post FILE… [--caption TEXT]           upload files and post them: all pictures in one
        |        [--alt TEXT[|TEXT…]] [--cw REASON]      post, each video or other file in its own.
        |        [--short|--long] [--dim WxH]            --alt describes them in order, split by |. A video
        |        [--server URL] [--mirror]               is short or normal by its shape unless --short or
        |        [--keep-metadata] [--quality Q]         --long; its size is read with ffprobe, or given
        |        [--mime-type M] [--relay URL[,URL]]     with --dim. The upload flags are `blossom upload`'s
        |  media list [USER] [--limit N]               a user's media posts (default: yours)
        |        [--type picture|video|file]
        """.trimMargin()

    private val TYPES =
        mapOf(
            "picture" to listOf(PictureEvent.KIND),
            "video" to listOf(VideoNormalEvent.KIND, VideoShortEvent.KIND),
            "file" to listOf(FileMetadataEvent.KIND),
        )

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "media",
            tail,
            "media <post|list> …",
            help = USAGE,
            routes =
                mapOf(
                    "post" to { rest -> post(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                ),
        )

    private suspend fun post(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        require(args.positional.isNotEmpty()) { "media post needs at least one FILE" }
        val files = args.positional.map(MediaUploads::requireFile)
        val options = MediaUploads.options(args)
        val caption = args.flag("caption")
        val alts =
            args
                .flag("alt")
                ?.split('|')
                ?.map { it.trim() }
                .orEmpty()
        val contentWarning = args.flag("cw")
        val short = args.bool("short")
        val long = args.bool("long")
        val given = MediaUploads.dimension(args)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        require(!(short && long)) { "--short and --long exclude each other" }
        require(alts.size <= files.size) { "${alts.size} --alt texts for ${files.size} file${if (files.size == 1) "" else "s"}" }
        val videoKind =
            if (short) {
                VideoPostKind.SHORT
            } else if (long) {
                VideoPostKind.NORMAL
            } else {
                VideoPostKind.AUTO
            }

        val types = files.associateWith { options.mimeType ?: MediaUploads.mimeTypeOf(it) }
        val dimensions = files.filter { types.getValue(it).startsWith("video/") }.associateWith { given ?: MediaUploads.videoDimension(it, types.getValue(it)) }
        // Before any upload: without a size a video cannot be a kind 21 or 22 at all.
        dimensions.entries.firstOrNull { it.value == null }?.let { (file, _) ->
            if (short || long) return Output.error("bad_args", "the size of ${file.name} is unknown (no ffprobe on this machine, or it could not read it): pass --dim WxH")
            System.err.println("[media] the size of ${file.name} is unknown, so it is posted as a file (kind 1063) and not as a video: pass --dim WxH, or install ffprobe")
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val uploaded = mutableListOf<Pair<String?, MediaUploads.Uploaded>>()

            fun uploads() = mapOf("files" to uploaded.map { (alt, file) -> file.fields(alt) })
            files.forEachIndexed { index, file ->
                val alt = alts.getOrNull(index)?.ifEmpty { null }
                try {
                    uploaded += alt to MediaUploads.upload(ctx, file, options, alt ?: caption ?: file.name, dimensions[file])
                } catch (e: CliFailure) {
                    // The files already up are not lost with the one that failed.
                    return Output.error(e.code, "${e.message}; nothing was posted", if (uploaded.isEmpty()) emptyMap() else uploads())
                }
            }
            val (pictures, others) = uploaded.partition { (_, file) -> MediaPostTemplates.isImage(file.url, file.mimeType) }
            val templates =
                buildList {
                    if (pictures.isNotEmpty()) {
                        val altByUrl = pictures.mapNotNull { (alt, file) -> alt?.let { file.url to it } }.toMap()
                        add(MediaPostTemplates.pictures(pictures.associate { (_, file) -> file.url to file.header }, caption, contentWarning, altByUrl))
                    }
                    others.forEach { (alt, file) ->
                        add(MediaPostTemplates.file(file.url, file.header, alt ?: caption, contentWarning, originalHash = file.fileHash.takeIf { it != file.header.hash }, videoKind = videoKind, content = caption))
                    }
                }
            val uploads = uploads()
            if (templates.size == 1) return ActionSupport.broadcastLikeTheApp(ctx, templates.single(), relays, { uploads })

            // Several posts: one JSON object, so each is sent before the outcome is told.
            val posts =
                templates.map { template ->
                    val signed: Event = ctx.signer.sign(template)
                    val targets = ActionSupport.relaysLikeTheApp(ctx, signed) + relays
                    signed to if (targets.isEmpty()) emptyMap() else ctx.publish(signed, targets)
                }
            if (posts.all { (_, ack) -> ack.isEmpty() }) return RawEventSupport.noRelays()
            val outcome = mapOf("posts" to posts.map { (signed, ack) -> mapOf("event_id" to signed.id, "kind" to signed.kind) + RawEventSupport.ackFields(ack) }) + uploads
            // `posts` says which did go out: a retry of the whole command would post those twice.
            posts.forEach { (signed, ack) -> RawEventSupport.publishGuard(ack, signed.id, outcome)?.let { return it } }
            Output.emit(outcome)
            return 0
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val user = args.positionalOrNull(0)
        val kinds =
            args.flag("type")?.let { types ->
                types
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .flatMap { TYPES[it] ?: throw IllegalArgumentException("--type expects ${TYPES.keys.joinToString("|")}, got '$it'") }
            } ?: TYPES.values.flatten()
        val limit = args.intFlag("limit", 50, min = 1)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()

        val open = if (user == null) Context.open(dataDir) else Context.openOrAnonymous(dataDir)
        open.use { ctx ->
            ctx.prepare()
            val pubkey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val filter = Filter(kinds = kinds, authors = listOf(pubkey), limit = limit)
            val posts = ActionSupport.collectFrom<Event>(ctx, args, pubkey, filter).sortedByDescending { it.createdAt }.take(limit)
            Output.emit(mapOf("pubkey" to pubkey, "count" to posts.size, "posts" to posts.map(::describe)))
            return 0
        }
    }

    private fun describe(event: Event): Map<String, Any?> {
        val files =
            if (event is FileMetadataEvent) {
                listOf(mapOf("url" to event.url(), "type" to event.mimeType(), "sha256" to event.hash(), "dim" to event.dimensions()?.toString(), "alt" to event.alt()))
            } else {
                event.imetas().map { file ->
                    fun property(name: String) = file.properties[name]?.firstOrNull()
                    mapOf("url" to file.url, "type" to property("m"), "sha256" to property("x"), "dim" to property("dim"), "alt" to property("alt"))
                }
            }
        val type = TYPES.entries.first { event.kind in it.value }.key
        return mapOf("event_id" to event.id, "kind" to event.kind, "type" to type, "short" to if (type == "video") event.kind == VideoShortEvent.KIND else null, "created_at" to event.createdAt, "caption" to event.content, "files" to files)
    }
}
