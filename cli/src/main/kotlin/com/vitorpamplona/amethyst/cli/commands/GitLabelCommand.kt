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
import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent

/**
 * `amy git label TARGET LABEL[,LABEL]` — attach NIP-32 kind:1985 labels to a
 * patch, pull request, or issue (the `ngit pr label` / `issue label` surface).
 * Without `--namespace` each label is its own hashtag label (gitworkshop's, what the app's
 * triage bar writes); `--namespace N` puts them all in one event in that namespace.
 */
object GitLabelCommand {
    suspend fun label(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val targetRef = args.positional(0, "target-event-id")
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
        val id =
            GitSupport.resolveEventId(targetRef)
                ?: return Output.error("bad_args", "expected a note/nevent/64-hex target id")
        RawEventSupport.rejectUnknown(args)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target =
                GitSupport.fetchEvent(ctx, id, args)
                    ?: return Output.error("not_found", "no event found for $targetRef")
            val templates =
                if (namespace == null) {
                    labels.map { GitTemplates.label(EventHintBundle(target), it) }
                } else {
                    listOf(GitTemplates.labelInNamespace(target, labels, namespace, content))
                }
            val repoATag = GitSupport.repositoryOf(target)
            val repo = repoATag?.let { GitSupport.fetchRepo(ctx, Address(it.kind, it.pubKeyHex, it.dTag), args) }
            val targets = GitSupport.deliveryTargets(ctx, repo, args)
            val signed = templates.map { ctx.signer.sign(it) }
            val acks = signed.map { ctx.publish(it, targets) }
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
}
