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
import com.vitorpamplona.amethyst.commons.actions.DeletionActions
import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent

/**
 * `amy git label TARGET LABEL[,LABEL]` — attach NIP-32 kind:1985 labels to a
 * patch, pull request, or issue (the `ngit pr label` / `issue label` surface).
 * Without `--namespace` each label is its own hashtag label (gitworkshop's, what the app's
 * triage bar writes); `--namespace N` puts them all in one event in that namespace.
 *
 * `amy git label remove TARGET LABEL[,LABEL]` takes back the ones this account added.
 */
object GitLabelCommand {
    suspend fun label(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "remove") return remove(dataDir, rest.drop(1).toTypedArray())
        val args = Args(rest)
        val ref = GitSupport.requireEventRef(args, 0, "target id")
        // No --namespace: the app's labels (gitworkshop's), one hashtag label event each.
        val namespace = args.flag("namespace")
        val labels =
            args
                .positional(1, "label[,label]")
                .split(',')
                .map { if (namespace == null) GitTemplates.normalizeLabel(it) else it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        if (labels.isEmpty()) return Output.error("bad_args", "git label requires at least one label")
        val content = args.flag("content") ?: ""
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = GitSupport.fetchEvent(ctx, ref, args) ?: return Output.error("not_found", "no event found for ${ref.input}")
            val templates =
                if (namespace == null) {
                    labels.map { GitTemplates.label(EventHintBundle(target), it) }
                } else {
                    listOf(GitTemplates.labelInNamespace(target, labels, namespace, content))
                }
            val targets = GitSupport.deliveryTargets(ctx, GitSupport.homeOf(ctx, target, args, ref.relays), args)
            val signed = templates.map { ctx.signer.sign(it) }
            val acks = ctx.publishAll(signed.map { it to targets })
            signed.zip(acks).forEach { (event, ack) -> RawEventSupport.publishGuard(ack, event.id)?.let { return it } }
            val ack = acks.first()
            Output.emit(
                mapOf(
                    "event_id" to signed.first().id,
                    "event_ids" to signed.map { it.id },
                    "kind" to LabelEvent.KIND,
                    "target" to target.id,
                    "namespace" to (namespace ?: LabelEvent.HASHTAG_NAMESPACE),
                    "labels" to labels,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /**
     * Deletes this account's label events that carry any of the named labels, then publishes again
     * the other labels those events held, as the app's label chips do.
     */
    private suspend fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireEventRef(args, 0, "target id")
        // As written, and as `git label` would have written it: "Good First" was stored either way.
        val named =
            args
                .positional(1, "label[,label]")
                .split(',')
                .map { it.trim().removePrefix("#").lowercase() }
                .filter { it.isNotEmpty() }
                .distinct()
        if (named.isEmpty()) return Output.error("bad_args", "git label remove requires at least one label")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = GitSupport.fetchEvent(ctx, ref, args) ?: return Output.error("not_found", "no event found for ${ref.input}")
            val loaded = GitReadCommands.loadItem(ctx, target, args, ref.relays)
            val filter = Filter(kinds = listOf(LabelEvent.KIND), authors = listOf(ctx.signer.pubKey), tags = mapOf("e" to listOf(target.id)))
            val labels = ctx.store.query<LabelEvent>(filter)
            val wanted = named.flatMapTo(LinkedHashSet()) { listOf(it, GitTemplates.normalizeLabel(it)) }
            val mine = GitTemplates.labelEventsToDelete(target, labels, wanted, ctx.signer.pubKey)
            val removed =
                mine
                    .flatMap { it.hashtagAssociations() }
                    .map { it.lowercase() }
                    .filter { it in wanted }
                    .distinct()
            val missing = named.filter { it !in removed && GitTemplates.normalizeLabel(it) !in removed }
            if (missing.isNotEmpty()) {
                val shown = missing.filter { name -> loaded.details.labels.any { it.equals(name, ignoreCase = true) } }
                return if (shown.isEmpty()) {
                    Output.error("not_found", "${ref.input} has no label ${missing.joinToString(", ")}")
                } else {
                    Output.error("forbidden", "${shown.joinToString(", ")} came with ${ref.input} or was added by someone else; only labels you added can be removed")
                }
            }

            val targets = GitSupport.deletionTargets(ctx, loaded.home, args)
            val deletions = DeletionActions.delete(mine, ctx.signer)
            val ack = deletions.map { ctx.publish(it, targets) }.first()
            RawEventSupport.publishGuard(ack, deletions.first().id)?.let { return it }
            val kept = GitTemplates.labelsKeptAfterRemoving(mine, wanted)
            val hint = ActionSupport.hinted(ctx, target)
            val again = kept.map { ctx.signer.sign(GitTemplates.relabel(hint, it)) }
            val delivery = GitSupport.deliveryTargets(ctx, loaded.home, args)
            again.forEach { event -> RawEventSupport.publishGuard(ctx.publish(event, delivery), event.id, mapOf("deleted" to mine.map { it.id }))?.let { return it } }
            Output.emit(
                mapOf(
                    "event_id" to deletions.first().id,
                    "target" to target.id,
                    "removed" to removed,
                    "deleted" to mine.map { it.id },
                    "kept" to kept,
                    "kept_event_ids" to again.map { it.id },
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }
}
