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
import com.vitorpamplona.amethyst.commons.livestreams.dal.LiveStreamsFeedFilter
import com.vitorpamplona.amethyst.commons.nip53LiveActivities.LiveActivityTopZappersAggregator
import com.vitorpamplona.amethyst.commons.nip53LiveActivities.ZapContribution
import com.vitorpamplona.amethyst.commons.relayClient.channel.filterMessagesToLiveActivities
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip53LiveActivities.makeLiveActivitiesFilter
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip53LiveActivities.LiveStreamLike
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingRoomEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent

/**
 * `amy live list|show|chat` — NIP-53 live streams (kind 30311) and scheduled meetings (30313), with
 * the Live Streams screen's own filters and order, and one stream's top zappers as its page counts them.
 */
object LiveCommands {
    val USAGE: String =
        """
        |amy live — NIP-53 live streams
        |
        |  live list [SCOPE] [--status live|planned|ended]   live first, then planned, then ended
        |      [--limit N] [--timeout SECS]                   (audio rooms are in `amy nest list`)
        |  live show STREAM [--top N]                        one stream, its people and top zappers
        |  live chat send|list STREAM …                      its chat (see `amy chat --help`)
        |
        |STREAM is an naddr1… or 30311:<pubkey>:<d>. SCOPE is one of --mine, --following (the
        |default), --global, --author USER, --hashtag T or --geohash G. --relay URL[,URL] overrides.
        """.trimMargin()

    private val KINDS = listOf(LiveActivitiesEvent.KIND, MeetingRoomEvent.KIND)
    private val STATUSES = listOf("live", "planned", "ended")

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "live",
            tail,
            "live <list|show|chat>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "chat" to { rest -> ChatCommands.dispatch(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val scope = ListScope.parse(args)
        val status = args.flag("status")?.trim()?.lowercase()
        require(status == null || status in STATUSES) { "--status live|planned|ended" }
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val found = scope.load(ctx, { makeLiveActivitiesFilter(it, null) })
            val streams = found.addressables(KINDS) { note -> status == null || statusOf(note.event) == status }
            val rows = LiveStreamsFeedFilter.sortStreams(streams, found.authors.orEmpty()).take(scope.limit).mapNotNull { it.event }
            Output.emit(found.fields() + mapOf("count" to rows.size, "streams" to rows.map { row(it) }))
            0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = ActionSupport.address(args.positional(0, "stream"))
        if (ref == null || ref.address.kind !in KINDS) {
            val room = ref?.address?.kind == MeetingSpaceEvent.KIND
            return Output.error("bad_args", if (room) "an audio room: use `amy nest show`" else "STREAM is an naddr1… or 30311:<pubkey>:<d>")
        }
        val top = args.intFlag("top", LiveActivityTopZappersAggregator.DEFAULT_LIMIT)
        require(top >= 0) { "--top must be >= 0" }
        val extra = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val stream = ActionSupport.load(ctx, ref, args) ?: return@use Output.error("not_found", "no stream at ${ref.address.toValue()}")

            // Its chat, zaps, raids and clips, read as the stream's page reads them.
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            notes.add(stream)
            val channel = notes.cache.getOrCreateLiveChannel(ref.address)
            (extra + ref.relays + ctx.outboxRelays()).forEach { channel.addRelay(it) }
            ChatSupport.loadAllPages(ctx, notes, filterMessagesToLiveActivities(channel, null), timeoutMs)
            val activity = ChatSupport.messages(channel, Int.MAX_VALUE)
            val zaps = activity.mapNotNull { ZapContribution.of(it) }.distinctBy { it.receiptId }
            Output.emit(
                row(stream) +
                    mapOf(
                        "chat_messages" to activity.count { it.event?.kind == LiveActivitiesChatMessageEvent.KIND },
                        "zaps" to zaps.size,
                        "zapped_sats" to zaps.sumOf { it.sats },
                        "top_zappers" to
                            LiveActivityTopZappersAggregator.aggregate(zaps, top).map {
                                mapOf("pubkey" to it.bucketKey.takeIf { _ -> !it.isAnonymous }, "anonymous" to it.isAnonymous, "sats" to it.totalSats)
                            },
                    ),
            )
            0
        }
    }

    private fun statusOf(event: Event?): String? =
        when (event) {
            is LiveActivitiesEvent -> event.status()?.code
            is MeetingRoomEvent -> event.status()?.code
            else -> null
        }

    private fun row(event: Event): Map<String, Any?> {
        val common =
            mapOf(
                "id" to event.id,
                "kind" to event.kind,
                "address" to (event as AddressableEvent).address().toValue(),
                "naddr" to ActionSupport.naddr(event),
                "author" to event.pubKey,
                "status" to statusOf(event),
                "created_at" to event.createdAt,
            )
        val stream = event as? LiveStreamLike ?: return common
        return common +
            mapOf(
                "title" to stream.title(),
                "summary" to stream.summary(),
                "image" to stream.image(),
                "streaming" to stream.streaming(),
                "starts" to stream.starts(),
                "participants" to stream.participants().map { mapOf("pubkey" to it.pubKey, "role" to it.role) },
            ) +
            when (event) {
                is LiveActivitiesEvent -> {
                    mapOf(
                        "recording" to event.recording(),
                        "ends" to event.ends(),
                        "current_participants" to event.currentParticipants(),
                        "total_participants" to event.totalParticipants(),
                        "goal" to event.goalEventId(),
                        "pinned" to event.pinned(),
                        "relays" to event.relays().map { it.url },
                    )
                }

                is MeetingRoomEvent -> {
                    mapOf(
                        "room" to event.interactiveRoom()?.address?.toValue(),
                        "recording" to event.recording(),
                        "ends" to event.ends(),
                        "current_participants" to event.currentParticipants(),
                        "total_participants" to event.totalParticipants(),
                        "relays" to event.relays().map { it.url },
                    )
                }

                else -> {
                    emptyMap()
                }
            }
    }
}
