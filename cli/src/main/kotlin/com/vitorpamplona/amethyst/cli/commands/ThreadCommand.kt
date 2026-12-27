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
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.LocatedEvent
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ThreadLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.alsoFrom
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.loadHiddenUsers

/**
 * `amy notes thread EVENT [--limit N] [--relay URL] [--refresh] [--timeout SECS]` — the conversation
 * EVENT belongs to, loaded and laid out by commons' [ThreadLoader], which runs the app's
 * thread screen code (its relay filters, `ThreadAssembler`, `ThreadFeedFilter` and
 * `ThreadLevelCalculator`) over the store and the relays. Notes the account's mute and block
 * lists hide keep their slot as `hidden: true`, without author or text, as the app draws them.
 */
object ThreadCommand {
    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val refInput = args.positionalOrNull(0) ?: return Output.error("bad_args", "notes thread EVENT [--limit N]")
        val refresh = args.bool("refresh")
        val extraRelays = RawEventSupport.relayFlag(args)
        val limit = args.intFlag("limit", 500, min = 0)
        if (limit <= 0) return Output.error("bad_args", "--limit must be > 0")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        val ref = EventRef.parse(refInput)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val access = NoteSupport.access(ctx).alsoFrom(extraRelays)
            val focus =
                EventLocator.locate(access, ref, refresh, timeoutMs)
                    ?: return Output.error("not_found", "event not found: $refInput")

            val result = load(ctx, access, focus, limit, timeoutMs) ?: return Output.error("not_found", "event not found (deleted): $refInput")
            Output.emit(result)
            return 0
        }
    }

    /**
     * The conversation around [focus] as `notes thread` prints it, asking only what [threadAccess]
     * allows (a NIP-29 topic's lives on its host alone); names come from the account's usual relays.
     * Null when [focus] was deleted.
     */
    suspend fun load(
        ctx: Context,
        threadAccess: OneShotRelayAccess,
        focus: LocatedEvent,
        limit: Int,
        timeoutMs: Long,
    ): Map<String, Any?>? {
        val access = NoteSupport.access(ctx)
        val loader = ThreadLoader(threadAccess, timeoutMs)
        val thread = loader.load(focus, viewer = ctx.identity.pubKeyHex) ?: return null

        // The thread screen draws what the mute and block lists hide as a hidden card: here
        // the slot stays (depth, parents) without its author or text. The focus always shows.
        val hidden =
            if (ctx.anonymous) {
                null
            } else {
                loadHiddenUsers(access, loader.notes, ctx.identity.pubKeyHex, ctx.signer.takeIf { it.isWriteable() }, timeoutMs)
            }
        val isHidden = { note: Note -> note != thread.focus && hidden != null && HiddenUsersState.hides(hidden, note) }

        val shown = thread.ordered.filter { it.event != null }.take(limit)
        val renderCtx = ProfileLoader.renderContext(access, shown.filterNot(isHidden).mapNotNull { it.event?.pubKey }, fetchMissing = true, timeoutMs = timeoutMs)
        val root = thread.root

        return mapOf(
            // Known even when no relay returned the root: it is the id the replies name.
            "root_id" to (root?.event?.id ?: root?.idHex),
            "root_found" to (root?.event != null),
            "focus_id" to focus.event.id,
            "queried_relays" to thread.queriedRelays.map { it.url }.sorted(),
            "count" to shown.size,
            "missing" to thread.ordered.count { it.event == null },
            "hidden" to shown.count(isHidden),
            "notes" to
                shown.map { note ->
                    val slot =
                        mapOf(
                            "depth" to thread.depth(note),
                            "parent_ids" to note.replyTo?.map { it.idHex }.orEmpty(),
                            "is_focus" to (note == thread.focus),
                        )
                    if (isHidden(note)) {
                        slot + mapOf("event_id" to note.idHex, "hidden" to true)
                    } else {
                        slot + NoteSupport.render(note.event!!, renderCtx, includeBody = false)
                    }
                },
        )
    }
}
