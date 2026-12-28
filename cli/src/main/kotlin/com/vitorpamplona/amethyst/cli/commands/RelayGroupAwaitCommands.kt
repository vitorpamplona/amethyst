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
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay

/** `relaygroup await …`: poll a group's relay until something happened there; exit 124 when it didn't in time. */
internal object RelayGroupAwaitCommands {
    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "relaygroup await",
            tail,
            "relaygroup await <message|member|metadata> ADDRESS|RELAY GID",
            mapOf(
                "message" to { rest -> message(dataDir, rest) },
                "member" to { rest -> member(dataDir, rest) },
                "metadata" to { rest -> metadata(dataDir, rest) },
            ),
        )

    /** Calls [check] every two seconds until it returns the result to print, or [timeoutSecs] passed. */
    private suspend fun poll(
        timeoutSecs: Long,
        what: String,
        check: suspend () -> Map<String, Any?>?,
    ): Int {
        val deadline = System.nanoTime() + timeoutSecs * 1_000_000_000L
        while (true) {
            check()?.let {
                Output.emit(it)
                return 0
            }
            if (System.nanoTime() >= deadline) throw AwaitTimeout("$what within ${timeoutSecs}s")
            delay(POLL_MS)
        }
    }

    private fun timeout(args: Args): Long = args.longFlag("timeout", 30L, min = 1)

    private suspend fun message(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup await message ${GroupArg.USAGE} [--match TEXT] [--timeout S]")
        val match = args.flag("match")
        val timeoutSecs = timeout(args)
        args.rejectUnknown()
        // With --match a message already there counts, so a script that is a moment late still sees it.
        val since = if (match == null) TimeUtils.now() else 0L
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            RelayGroupSupport.isBuzz(target)
            val notes = OneShotNoteCache(NoteSupport.access(ctx), READ_MS)
            val channel = notes.cache.getOrCreateRelayGroupChannel(groupId)
            poll(timeoutSecs, if (match == null) "no new message in ${groupId.id}" else "no message matching '$match' in ${groupId.id}") {
                ChatSupport.load(ctx, notes, RelayGroupReadCommands.timelineFilters(groupId, WINDOW), READ_MS)
                val found =
                    ChatSupport.messages(channel, WINDOW).lastOrNull { note ->
                        (note.createdAt() ?: 0L) >= since && (match == null || note.event?.content?.contains(match) == true)
                    }
                found?.let { target.fields() + ChatSupport.messageJson(it, ChatSupport.renderContext(ctx, listOf(it), READ_MS)) }
            }
        }
    }

    private suspend fun member(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup await member ${GroupArg.USAGE} [USER] [--timeout S]")
        val user = args.positionalOrNull(group.next)
        val timeoutSecs = timeout(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            val pubkey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            poll(timeoutSecs, "$pubkey is not a member of ${groupId.id}") {
                val state = RelayGroupSupport.state(ctx, target, READ_MS)
                if (pubkey !in state.people) return@poll null
                target.fields() +
                    mapOf(
                        "pubkey" to pubkey,
                        "membership" to if (state.admins.any { it.pubKey == pubkey }) "admin" else "member",
                        "roles" to
                            state.admins
                                .firstOrNull { it.pubKey == pubkey }
                                ?.roles
                                .orEmpty(),
                    )
            }
        }
    }

    private suspend fun metadata(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup await metadata ${GroupArg.USAGE} [--name N] [--timeout S]")
        val name = args.flag("name")
        val timeoutSecs = timeout(args)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            // Without --name anything that replaces what is there now counts, a first version included.
            val before = if (name == null) RelayGroupSupport.state(ctx, target, READ_MS).metadata?.id else null
            poll(timeoutSecs, if (name == null) "the metadata of ${groupId.id} did not change" else "${groupId.id} is not named '$name'") {
                val metadata = RelayGroupSupport.state(ctx, target, READ_MS).metadata ?: return@poll null
                val done = if (name != null) metadata.name() == name else metadata.id != before
                if (!done) return@poll null
                RelayGroupReadCommands.metadataFields(groupId.relayUrl, metadata) + mapOf("created_at" to metadata.createdAt)
            }
        }
    }

    private const val POLL_MS = 2_000L
    private const val READ_MS = 4_000L
    private const val WINDOW = 50
}
