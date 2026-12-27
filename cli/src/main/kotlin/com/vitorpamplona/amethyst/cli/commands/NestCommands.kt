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
import com.vitorpamplona.amethyst.commons.nests.actions.NestTemplates
import com.vitorpamplona.amethyst.commons.nests.actions.RoomParticipantActions
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.tags.StatusTag
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.ROLE

/**
 * `amy nest <create|edit|close|presence|hand|react|role|remove>` — NIP-53 audio rooms (kind
 * 30312) and what happens in them, built by commons' [NestTemplates] and
 * [RoomParticipantActions], the code behind the app's create / edit sheets, presence publisher,
 * reaction bar and host actions. amy publishes the events; it does not join the audio (that is
 * `nestsClient`'s MoQ session).
 */
object NestCommands {
    val USAGE: String =
        """
        |amy nest — NIP-53 audio rooms
        |
        |  nest create --name N --service URL --endpoint URL   open a room (kind 30312) you host
        |      [--summary S] [--image URL] [--starts UNIX]      (--starts schedules it: status planned)
        |  nest edit ROOM [--name N] [--summary S] [--image URL] [--service URL] [--endpoint URL]
        |      [--status live|planned|ended]
        |  nest close ROOM                                     end the room (status ended)
        |  nest presence ROOM [--hand] [--muted|--unmuted]     your presence (kind 10312)
        |      [--publishing] [--onstage]
        |  nest hand ROOM up|down                              raise or lower your hand
        |  nest react ROOM EMOJI                               a reaction (repeats allowed)
        |  nest role ROOM USER speaker|moderator|listener      the host sets a participant's role
        |  nest remove ROOM USER                               the host drops a participant
        |
        |ROOM is an naddr1… or 30312:<pubkey>:<d>; USER an npub or hex key.
        |Writes go to the room's relays plus your outbox; --relay URL[,URL] overrides.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "nest",
            tail,
            "nest <create|edit|close|presence|hand|react|role|remove>",
            mapOf(
                "create" to { rest -> create(dataDir, rest) },
                "edit" to { rest -> edit(dataDir, rest) },
                "close" to { rest -> withRoom(dataDir, Args(rest)) { ctx, room -> ctx.send(NestTemplates.close(room)) } },
                "presence" to { rest -> presence(dataDir, rest) },
                "hand" to { rest -> hand(dataDir, rest) },
                "react" to { rest -> react(dataDir, rest) },
                "role" to { rest -> role(dataDir, rest) },
                "remove" to { rest -> remove(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val room =
            NestTemplates.Room(
                name = args.flag("name").orEmpty(),
                summary = args.flag("summary").orEmpty(),
                imageUrl = args.flag("image").orEmpty(),
                serviceUrl = args.flag("service").orEmpty(),
                endpointUrl = args.flag("endpoint").orEmpty(),
            )
        val startsAt = args.futureFlag("starts")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        NestTemplates.problem(room, startsAt)?.let { return Output.error("bad_args", problemText(it)) }
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val outbox = ctx.outboxRelays()
            val targets = relays.ifEmpty { outbox }
            // The app writes the host's outbox as the room's relays: so does amy.
            val signed = ctx.signer.sign(NestTemplates.create(room, ctx.signer.pubKey, outbox.toList(), startsAt))
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "address" to signed.address().toValue(), "status" to signed.status()?.code))
        }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val name = args.flag("name")
        val summary = args.flag("summary")
        val image = args.flag("image")
        val service = args.flag("service")
        val endpoint = args.flag("endpoint")
        val newStatus =
            args.flag("status")?.let { raw -> StatusTag.STATUS.entries.firstOrNull { it.code.equals(raw, true) } ?: return Output.error("bad_args", "--status live|planned|ended") }
        return withRoom(dataDir, args) { ctx, room ->
            val current = NestTemplates.roomOf(room)
            val edited =
                NestTemplates.Room(
                    name = name ?: current.name,
                    summary = summary ?: current.summary,
                    imageUrl = image ?: current.imageUrl,
                    serviceUrl = service ?: current.serviceUrl,
                    endpointUrl = endpoint ?: current.endpointUrl,
                )
            val status = newStatus ?: room.status() ?: StatusTag.STATUS.LIVE
            NestTemplates.problem(edited)?.let { return@withRoom Output.error("bad_args", problemText(it)) }
            ctx.send(NestTemplates.edit(room, edited, status))
        }
    }

    private suspend fun presence(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val isMuted = args.bool("muted")
        val isUnmuted = args.bool("unmuted")
        if (isMuted && isUnmuted) return Output.error("bad_args", "give --muted or --unmuted, not both")
        val muted =
            if (isMuted) {
                true
            } else if (isUnmuted) {
                false
            } else {
                null
            }
        val hand = args.bool("hand")
        val publishing = args.bool("publishing")
        val onstage = args.bool("onstage")
        return withRoom(dataDir, args) { ctx, room ->
            val template =
                NestTemplates.presence(
                    room,
                    handRaised = hand,
                    muted = muted,
                    publishing = publishing.takeIf { it },
                    onstage = onstage.takeIf { it },
                )
            ctx.send(template)
        }
    }

    private suspend fun hand(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val up =
            when (args.positionalOrNull(1)?.lowercase()) {
                "up" -> true
                "down" -> false
                else -> return Output.error("bad_args", "nest hand ROOM up|down")
            }
        return withRoom(dataDir, args) { ctx, room ->
            ctx.send(NestTemplates.presence(room, handRaised = up))
        }
    }

    private suspend fun react(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val reaction = args.positionalOrNull(1)?.takeIf { it.isNotBlank() } ?: return Output.error("bad_args", "nest react ROOM EMOJI")
        return withRoom(dataDir, args) { ctx, room ->
            ctx.send(NestTemplates.reactAllowingRepeat(EventHintBundle<Event>(room), reaction))
        }
    }

    private suspend fun role(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val (_, user, roleArg) = args.firstPositionals(3, "nest role ROOM USER speaker|moderator|listener")
        val newRole =
            when (roleArg.lowercase()) {
                "speaker" -> ROLE.SPEAKER
                "moderator" -> ROLE.MODERATOR
                "listener", "participant" -> null
                else -> return Output.error("bad_args", "role must be speaker, moderator or listener")
            }
        return withRoom(dataDir, args) { ctx, room ->
            val target = ctx.requireUserHex(user)
            val template =
                (if (newRole == null) RoomParticipantActions.demoteToListener(room, target) else RoomParticipantActions.setRole(room, target, newRole))
                    ?: return@withRoom Output.error("no_change", "nothing to change: the host keeps the host role, and a listener is already one")
            ctx.send(template)
        }
    }

    private suspend fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val (_, user) = args.firstPositionals(2, "nest remove ROOM USER")
        return withRoom(dataDir, args) { ctx, room ->
            val template =
                RoomParticipantActions.removeParticipant(room, ctx.requireUserHex(user))
                    ?: return@withRoom Output.error("no_change", "not a participant, or the host")
            ctx.send(template)
        }
    }

    /** Loads the room the first positional names, then runs [block] with it. The caller has read everything else from [args]. */
    private suspend fun withRoom(
        dataDir: DataDir,
        args: Args,
        block: suspend (RoomCall, MeetingSpaceEvent) -> Int,
    ): Int {
        val ref = ActionSupport.address(args.positional(0, "room")) ?: return Output.error("bad_args", "ROOM is an naddr1… or 30312:<pubkey>:<d>")
        if (ref.address.kind != MeetingSpaceEvent.KIND) return Output.error("bad_args", "not an audio room (kind ${MeetingSpaceEvent.KIND})")
        RawEventSupport.rejectUnknown(args)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val room = ActionSupport.load(ctx, ref, args) as? MeetingSpaceEvent ?: return@use Output.error("not_found", "no room at ${ref.address.toValue()}")
            val targets = RawEventSupport.relayFlag(args).ifEmpty { room.relays().toSet() + ref.relays + ctx.outboxRelays() }
            block(RoomCall(ctx, room, targets), room)
        }
    }

    /** Where a room's events go: its own relays, the naddr's and the user's outbox (or `--relay`). */
    private class RoomCall(
        val ctx: Context,
        val room: MeetingSpaceEvent,
        val targets: Set<NormalizedRelayUrl>,
    ) {
        suspend fun requireUserHex(user: String) = ctx.requireUserHex(user)

        suspend fun <T : Event> send(template: EventTemplate<T>): Int {
            val signed = ctx.signer.sign(template)
            return RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "room" to room.address().toValue()))
        }
    }

    private fun problemText(problem: NestTemplates.Problem): String =
        when (problem) {
            NestTemplates.Problem.NO_NAME -> "--name is required"
            NestTemplates.Problem.SERVICE_NOT_HTTP -> "--service must be an http(s) URL"
            NestTemplates.Problem.ENDPOINT_NOT_HTTP -> "--endpoint must be an http(s) URL"
            NestTemplates.Problem.START_IN_PAST -> "--starts is in the past"
        }
}
