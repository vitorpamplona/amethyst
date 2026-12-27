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
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.actions.notes.signTemplate
import com.vitorpamplona.amethyst.commons.model.composer.EditorTemplate
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip13Pow.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy notes post [TEXT|-] [--file PATH|--edit] [--dry-run] [composer flags] [--relay URL …]` — publish a short note to the user's
 * outbox relays, built by the app composer's own `NotePostBuilder`: its `NewMessageTagger`
 * (bare `npub`/`note` words become `nostr:` references, cited users are `p`-tagged), its
 * `messageTags` (`t`, `r`, `q`) and every option the composer offers ([NotePostFlags]: content
 * warning, expiration, geohash, zap splits, zapraiser, subject, custom emoji, imeta, a NIP-88
 * poll), then `BroadcastRelayPlanner` routing (our outbox plus the inboxes of everyone it
 * cites). `--pow` mines a NIP-13 proof of work first; mining blocks the invocation and
 * `--pow-timeout` aborts with exit 124, publishing nothing. Replies and quotes are their own
 * verbs: `notes reply` / `notes quote`.
 */
object PostCommand {
    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        // Args first, then the positional — so flags may appear anywhere
        // (`amy notes post --relay X "hi"` posts "hi", not "--relay").
        val args = Args(rest, booleanFlags = setOf("edit"))
        val textArg = TextArg.at(args, 0)
        val edit = args.bool("edit")
        val dryRun = args.bool("dry-run")

        // Strictly validated like every other `--relay` in amy — a malformed
        // entry is a bad_args failure, not a silent drop.
        val extraRelays = RawEventSupport.relayFlag(args)
        val flags = NotePostFlags.parse(args)
        args.rejectUnknown()
        if (edit) EditorCompose.check(textArg)
        val text = if (edit) "" else textArg.orStdin("note text")
        if (!edit && text.isBlank()) return Output.error("bad_args", "post text must not be blank")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            if (ctx.outboxRelays().isEmpty() && extraRelays.isEmpty()) {
                return Output.error("no_relays", "no outbox relays configured; pass --relay or run `amy relay add`")
            }

            // The composer's path: its builder over the trimmed text, its tags, its routing.
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            flags.pollOptions().forEach { notes.loadMentions(it) }
            // Everything the flags name is resolved before the editor opens.
            val options = flags.applyTo(NotePostOptions(""), ctx, notes)

            suspend fun post(message: String): Int {
                notes.loadMentions(message)
                val template =
                    NotePostBuilder(notes.cache, emojiTags = flags::emojiTags).build(options.copy(message = message))
                        ?: return Output.error("bad_args", "nothing to post")

                val (signed, powMillis) = signMined(ctx, flags, template) ?: return 124
                val planner = NoteSupport.planner(ctx, notes)
                notes.addUsers(signed.taggedUserIds(), fetchMissing = true)
                val mine = notes.addMine(signed) ?: return Output.error("runtime", "could not cache ${signed.id}")
                return NoteOutput.send(
                    ctx,
                    signed,
                    planner.computeRelayListToBroadcast(mine) + extraRelays,
                    dryRun,
                    mapOf(
                        "event_id" to signed.id,
                        "kind" to signed.kind,
                        "created_at" to signed.createdAt,
                        "content" to signed.content,
                        "tags" to signed.tags.map { it.toList() },
                        "pow" to if (flags.pow != null) signed.pow() else null,
                        "pow_target" to flags.pow?.target,
                        "pow_millis" to powMillis,
                    ),
                )
            }

            if (!edit) return post(text.trim())
            if (!ctx.signer.isWriteable()) return Output.error("read_only", "this account can't sign (npub-only login)")
            val page = EditorTemplate.page("Write your note above this line and save. Leave it empty to post nothing.")
            return EditorCompose.compose(page, EditorTemplate::read, keep = dryRun) { post(it) }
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
