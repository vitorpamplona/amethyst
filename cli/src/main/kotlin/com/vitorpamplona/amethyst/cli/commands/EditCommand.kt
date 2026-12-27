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
import com.vitorpamplona.amethyst.commons.edits.actions.EditTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.quartz.experimental.edits.TextNoteModificationEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip40Expiration.isExpired

/**
 * `amy edit EVENT TEXT [--summary WHY]`: a NIP-41 edit built by commons' [EditTemplates] (the
 * app's edit screen): yours replaces the text, anyone else's is a proposal that notifies the author.
 * `edit list EVENT` shows both, `edit accept PROPOSAL` publishes a proposal's text as your own edit.
 */
object EditCommand {
    const val USAGE = "edit EVENT TEXT|- [--summary WHY] [--relay URL] | edit list EVENT | edit accept PROPOSAL [--relay URL]"

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        when (rest.firstOrNull()) {
            "list" -> list(dataDir, rest.drop(1).toTypedArray())
            "accept" -> accept(dataDir, rest.drop(1).toTypedArray())
            else -> edit(dataDir, rest)
        }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        val text = ActionSupport.text(args, 1) ?: return Output.error("bad_args", USAGE)
        val summary = args.flag("summary")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val original = ActionSupport.event(ctx, args, target) ?: return@use Output.error("not_found", "no event $target")
            val notify = EditTemplates.notifyFor(original, ctx.identity.pubKeyHex)
            val template = EditTemplates.edit(original, text, notify, summary) ?: return@use Output.error("bad_args", "an empty edit")
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("edited" to original.id, "proposal" to (notify != null)) })
        }
    }

    /** The author's edits of EVENT, newest first, the text it reads as now, and what others propose. */
    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positionalOrNull(0) ?: return Output.error("bad_args", "edit list EVENT")
        val refresh = args.bool("refresh")
        val timeoutMs = args.timeoutMs(8)
        val chosen = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val ref = EventRef.parse(target)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val access = NoteSupport.access(ctx)
            ref.filter.ids?.forEach { PrivateNotes.refuseToAsk(ctx, it) }
            val located = EventLocator.locate(access, ref, refresh, timeoutMs) ?: return@use Output.error("not_found", "event not found: $target")
            val original = located.event
            val filter = Filter(kinds = listOf(TextNoteModificationEvent.KIND), tags = mapOf("e" to listOf(original.id)))
            val relays = chosen.ifEmpty { located.seenOn + EventLocator.authorOutboxRelays(access, original.pubKey, timeoutMs) + ctx.outboxRelays() + ctx.bootstrapRelays() }
            val (edits, proposals) =
                NoteSupport
                    .read(ctx, filter, relays, timeoutMs)
                    .filterIsInstance<TextNoteModificationEvent>()
                    .filter { it.editedNoteId() == original.id && !it.isExpired() }
                    .sortedByDescending { it.createdAt }
                    .partition { it.pubKey == original.pubKey }
            Output.emit(
                mapOf(
                    "event_id" to original.id,
                    "author" to original.pubKey,
                    "original_text" to original.content,
                    "latest_text" to (edits.firstOrNull()?.content ?: original.content),
                    "edits" to edits.map(::describe),
                    "proposals" to proposals.map(::describe),
                    "queried_relays" to relays.map { it.url },
                ),
            )
            0
        }
    }

    private fun describe(edit: TextNoteModificationEvent) = mapOf("event_id" to edit.id, "author" to edit.pubKey, "created_at" to edit.createdAt, "content" to edit.content, "summary" to edit.summary())

    private suspend fun accept(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positionalOrNull(0) ?: return Output.error("bad_args", "edit accept PROPOSAL [--relay URL]")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val proposal = ActionSupport.event(ctx, args, input) as? TextNoteModificationEvent ?: return@use Output.error("not_found", "no edit proposal $input")
            val originalId = proposal.editedNoteId() ?: return@use Output.error("bad_args", "$input names no note")
            val original = ActionSupport.event(ctx, args, originalId) ?: return@use Output.error("not_found", "the edited note $originalId was not found")
            if (original.pubKey != ctx.identity.pubKeyHex) return@use Output.error("forbidden", "only the author of ${original.id} can accept an edit of it")
            if (proposal.pubKey == original.pubKey) return@use Output.error("no_change", "that is your own edit already")
            val template = EditTemplates.edit(original, proposal.content, summary = proposal.summary()) ?: return@use Output.error("bad_args", "an empty edit")
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("edited" to original.id, "accepted" to proposal.id, "proposal" to false) })
        }
    }
}
