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
import com.vitorpamplona.amethyst.cli.AwaitTimeout
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.stores.ConcordStore
import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.quartz.concord.cord02Community.Guestbook
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChatFold
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay

/**
 * `amy concord await message|member|invite` — blocks until the community shows something, so a
 * script never sleeps and re-reads by hand. Exit 124 when `--timeout` (30 s) runs out first.
 */
object ConcordAwaitCommands {
    private const val POLL_MS = 1_500L
    private const val USAGE = "concord await <message COMMUNITY CHANNEL --match TEXT|member COMMUNITY USER|invite [--from USER] [--community ID]> [--timeout SECS]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "concord await",
            tail,
            USAGE,
            routes =
                mapOf(
                    "message" to { rest -> message(dataDir, rest) },
                    "member" to { rest -> member(dataDir, rest) },
                    "invite" to { rest -> invite(dataDir, rest) },
                ),
        )

    /** Polls [check] until it answers, or throws [AwaitTimeout] naming [what]. A check may also end the wait with an exit code. */
    private suspend fun poll(
        timeoutMs: Long,
        what: String,
        check: suspend () -> Pair<Map<String, Any?>?, Int>,
    ): Int {
        val deadline = System.currentTimeMillis() + timeoutMs
        do {
            val (hit, code) = check()
            if (hit != null) {
                Output.emit(hit)
                return 0
            }
            if (code != 0) return code
            delay(POLL_MS)
        } while (System.currentTimeMillis() < deadline)
        throw AwaitTimeout("$what within ${timeoutMs / 1000}s")
    }

    private suspend fun message(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val match = args.requireFlag("match")
        val timeoutMs = args.timeoutMs(30)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return poll(timeoutMs, "no message containing '$match'") {
                val (channel, code) = ConcordOpenChannel.open(ctx, dataDir, handle, channelRef, readOnly = true)
                val row =
                    channel?.let { open ->
                        ConcordChatFold(open.channelId).also { it.addAll(open.rumors, open.state) }.timeline(open.state).lastOrNull { match in it.content }
                    }
                val hit = row?.let { mapOf("channel" to channel.channelId, "event_id" to it.rumor.id, "author" to it.rumor.pubKey, "kind" to it.rumor.kind, "content" to it.content, "created_at" to it.rumor.createdAt) }
                hit to code
            }
        }
    }

    private suspend fun member(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val userRef = args.positional(1, "user")
        val timeoutMs = args.timeoutMs(30)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val member = ctx.requireUserHex(userRef).lowercase()
            return poll(timeoutMs, "$member did not join '$handle'") {
                val authority = ConcordChannelCommands.foldState(ctx, sc).authority
                val coalesced = Guestbook.coalesce(ConcordCommands.guestbookEntriesOf(ctx, sc), TimeUtils.nowMillis(), authority)
                val joined = ConcordActions.joinedMembers(coalesced).any { it.equals(member, ignoreCase = true) }
                (if (joined) mapOf("community_id" to sc.communityId, "member" to member, "joined_at" to coalesced[member]?.createdAt) else null) to 0
            }
        }
    }

    private suspend fun invite(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val from = args.flag("from")
        val community = args.flag("community")?.lowercase()
        val timeoutMs = args.timeoutMs(30)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val sender = from?.let { ctx.requireUserHex(it).lowercase() }
            return poll(timeoutMs, "no direct invite") {
                val view =
                    ConcordCommands
                        .visibleInvites(ctx, dataDir)
                        .firstOrNull { (sender == null || it.sender.equals(sender, ignoreCase = true)) && (community == null || it.communityId.startsWith(community, ignoreCase = true)) }
                view?.let { ConcordCommands.directInviteJson(it) } to 0
            }
        }
    }
}
