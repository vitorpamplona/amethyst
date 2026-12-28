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
import com.vitorpamplona.amethyst.commons.actions.notes.signTemplate
import com.vitorpamplona.amethyst.commons.model.composer.EditorTemplate
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy notes post [TEXT|-] [--file PATH|--edit] [composer flags] [--private|--anonymous|--at] [--dry-run]
 * [--relay URL …]`: a short note, built by the app composer's own `NotePostBuilder`: its `NewMessageTagger`
 * (bare `npub`/`note` words become `nostr:` references, cited users are `p`-tagged), its `messageTags`
 * (`t`, `r`, `q`) and every option the composer offers ([NotePostFlags]), then sent as [NoteDelivery]
 * says. A proof of work (`--pow`, or the account's settings) is mined first; mining blocks the
 * invocation and `--pow-timeout` aborts with exit 124, publishing nothing. Replies and quotes are their
 * own verbs: `notes reply` / `notes quote`.
 */
object PostCommand {
    const val USAGE = "notes post [TEXT|-] [--file PATH|--edit] ${NotePostFlags.USAGE} ${NoteDelivery.USAGE} [--relay URL …]"

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        // Args first, then the positional, so flags may appear anywhere
        // (`amy notes post --relay X "hi"` posts "hi", not "--relay").
        val args = Args(rest, booleanFlags = setOf("edit"))
        val textArg = TextArg.at(args, 0)
        val edit = args.bool("edit")
        // Strictly validated like every other `--relay` in amy: a malformed
        // entry is a bad_args failure, not a silent drop.
        val extraRelays = RawEventSupport.relayFlag(args)
        val flags = NotePostFlags.parse(args)
        val delivery = NoteDelivery.parse(args)
        args.rejectUnknown()
        if (edit) EditorCompose.check(textArg)
        val text = if (edit) "" else flags.textOf(textArg, "post text")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            if (!delivery.isPrivate && ctx.outboxRelays().isEmpty() && extraRelays.isEmpty()) {
                return Output.error("no_relays", "no outbox relays configured; pass --relay or run `amy relay add`")
            }
            val notes = OneShotNoteCache(NoteSupport.access(ctx))

            suspend fun post(message: String): Int = delivery.send(ctx, notes, delivery.compose(ctx, notes, flags, message), flags.pow, extraRelays)
            if (!edit) return post(text)
            if (!ctx.signer.isWriteable()) return Output.error("read_only", "this account can't sign (npub-only login)")
            delivery.lookUp(ctx, notes, flags)
            val page = EditorTemplate.page("Write your note above this line and save. Leave it empty to post nothing.")
            return EditorCompose.compose(page, EditorTemplate::read, keep = delivery.dryRun) { post(it) }
        }
    }

    /**
     * Signs [template], mined at `--pow` when the app's policy mines its kind. Null (after
     * reporting `timeout`) when `--pow-timeout` ran out: nothing may be published then.
     */
    suspend fun signMined(
        ctx: Context,
        flags: NotePostFlags,
        template: EventTemplate<out Event>,
    ): Pair<Event, Long?>? {
        val signer = flags.signer(ctx.signer, template.kind)
        if (signer === ctx.signer) return ctx.signer.signTemplate(template) to null
        val startedAt = System.nanoTime()
        return try {
            val signed = withContext(Dispatchers.Default) { signer.signTemplate(template) }
            val millis = (System.nanoTime() - startedAt) / 1_000_000
            System.err.println("mined in ${millis}ms")
            signed to millis
        } catch (e: CancellationException) {
            Output.error("timeout", "pow: did not reach ${flags.pow?.target} bits within ${flags.pow?.timeoutSec}s; nothing was published")
            null
        }
    }
}
