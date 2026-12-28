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
import com.vitorpamplona.amethyst.commons.audio.VoiceAudioReader
import com.vitorpamplona.amethyst.commons.media.actions.VoiceMessageTemplates
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nipA0VoiceMessages.AudioMeta
import com.vitorpamplona.quartz.nipA0VoiceMessages.BaseVoiceEvent
import com.vitorpamplona.quartz.nipA0VoiceMessages.VoiceEvent
import com.vitorpamplona.quartz.nipA0VoiceMessages.VoiceReplyEvent

/** `amy voice …`: NIP-A0 voice messages from a sound file, built by commons' [VoiceMessageTemplates]. */
object VoiceCommands {
    val USAGE: String =
        """
        |Voice messages (NIP-A0 kind:1222, replies kind:1244):
        |  voice post FILE [--duration SECS]           upload a sound file and post it as a voice message,
        |        [--server URL] [--mirror]               with its length and waveform (WAV is read directly,
        |        [--mime-type M] [--relay URL[,URL]]     other formats need ffmpeg, or --duration)
        |  voice reply EVENT FILE …                    answer a voice message with one (same flags)
        |  voice list [USER] [--limit N]               a user's voice messages (default: yours)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "voice",
            tail,
            "voice <post|reply|list> …",
            help = USAGE,
            routes =
                mapOf(
                    "post" to { rest -> send(dataDir, rest, reply = false) },
                    "reply" to { rest -> send(dataDir, rest, reply = true) },
                    "list" to { rest -> list(dataDir, rest) },
                ),
        )

    private suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
        reply: Boolean,
    ): Int {
        val args = Args(rest)
        val parentRef = if (reply) args.positional(0, "event") else null
        val fileIndex = if (reply) 1 else 0
        val file = MediaUploads.requireFile(args.positional(fileIndex, "file"))
        val options = MediaUploads.options(args)
        val seconds = args.flag("duration")?.let { raw -> requireNotNull(raw.toIntOrNull()?.takeIf { it > 0 }) { "--duration expects seconds, got '$raw'" } }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(fileIndex + 1)
        val type = options.mimeType ?: MediaUploads.mimeTypeOf(file)
        // An .mp4 or .webm holding only sound is still a voice message.
        require(type.startsWith("audio/") || type.startsWith("video/") || options.mimeType != null) { "${file.name} is $type, not a sound file (--mime-type says otherwise)" }

        val audio = VoiceAudioReader.read(file)
        val duration = seconds ?: audio?.durationSeconds ?: return Output.error("bad_args", "could not read the length of ${file.name}: pass --duration SECS, or install ffmpeg")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val parent =
                parentRef?.let { ref ->
                    val event = ActionSupport.event(ctx, args, ref) ?: return Output.error("not_found", "event not found: $ref")
                    (event as? BaseVoiceEvent) ?: return Output.error("not_voice", "$ref is a kind ${event.kind}, and a voice reply answers a voice message only; `notes reply` can link to the file")
                }
            val uploaded = MediaUploads.upload(ctx, file, options)
            val meta = AudioMeta(uploaded.url, uploaded.mimeType, uploaded.header.hash, duration, audio?.waveform)
            val template: EventTemplate<out Event> = if (parent == null) VoiceMessageTemplates.message(meta) else VoiceMessageTemplates.reply(meta, ActionSupport.hinted(ctx, parent))
            return ActionSupport.broadcastLikeTheApp(ctx, template, relays, {
                mapOf("url" to meta.url, "type" to meta.mimeType, "sha256" to meta.hash, "duration" to meta.duration, "waveform_points" to (meta.waveform?.size ?: 0), "reply_to" to parent?.id, "server" to uploaded.server, "metadata" to uploaded.metadata.code)
            })
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val user = args.positionalOrNull(0)
        val limit = args.intFlag("limit", 50)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val open = if (user == null) Context.open(dataDir) else Context.openOrAnonymous(dataDir)
        open.use { ctx ->
            ctx.prepare()
            val pubkey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val filter = Filter(kinds = listOf(VoiceEvent.KIND, VoiceReplyEvent.KIND), authors = listOf(pubkey), limit = limit)
            val messages =
                ActionSupport
                    .collectFrom<Event>(ctx, args, pubkey, filter)
                    .filterIsInstance<BaseVoiceEvent>()
                    .sortedByDescending { it.createdAt }
                    .take(limit)
            Output.emit(
                mapOf(
                    "pubkey" to pubkey,
                    "count" to messages.size,
                    "messages" to
                        messages.map { event ->
                            val audio = event.iMetaTags().firstOrNull()
                            mapOf(
                                "event_id" to event.id,
                                "kind" to event.kind,
                                "created_at" to event.createdAt,
                                "url" to (audio?.url ?: event.content),
                                "type" to audio?.mimeType,
                                "duration" to audio?.duration,
                                "waveform_points" to (audio?.waveform?.size ?: 0),
                                "reply_to" to (event as? VoiceReplyEvent)?.replyingTo(),
                            )
                        },
                ),
            )
            return 0
        }
    }
}
