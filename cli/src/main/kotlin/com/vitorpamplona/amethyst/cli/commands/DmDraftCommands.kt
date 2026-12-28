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
import com.vitorpamplona.amethyst.cli.FlagAlias
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.drafts.actions.DraftTemplates
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip37Drafts.privateOutbox.PrivateOutboxRelayListEvent
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/**
 * `dm draft`: messages not sent yet, as the DM composer autosaves them: a NIP-37 draft (kind:31234,
 * encrypted to ourselves) on the private outbox relays, which the app shows in its room.
 */
object DmDraftCommands {
    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "draft",
            tail,
            "dm draft <save|list|delete> …",
            help = DmCommands.USAGE,
            routes =
                mapOf(
                    "save" to { rest -> save(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "delete" to { rest -> delete(dataDir, rest) },
                ),
        )

    /** Where drafts live: `--relay`, else the private outbox (kind:10013). Empty when there is neither. */
    private suspend fun relays(
        ctx: Context,
        given: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> {
        if (given.isNotEmpty()) return given
        val list = ctx.latestReplaceable(ctx.identity.pubKeyHex, PrivateOutboxRelayListEvent.KIND) as? PrivateOutboxRelayListEvent
        return DraftTemplates.relays(list?.relays(ctx.signer).orEmpty(), emptyList())
    }

    private fun noRelays() = Output.error("no_relays", "you have no private outbox relays (kind 10013), where drafts are kept; pass --relay URL")

    /** Our DM drafts at [relays] and in the store, newest first, with the message each holds. */
    private suspend fun drafts(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        dTag: String? = null,
    ): List<Pair<DraftWrapEvent, BaseDMGroupEvent>> {
        val filter = Filter(kinds = listOf(DraftWrapEvent.KIND), authors = listOf(ctx.identity.pubKeyHex), tags = dTag?.let { mapOf("d" to listOf(it)) })
        val answered = ctx.drainResult(relays.associateWith { listOf(filter) })
        if (!answered.anyRelayServed) System.err.println("[amy] none of your private outbox relays answered; showing only what this machine already had")
        return ctx.store
            .query<DraftWrapEvent>(filter)
            .groupBy { it.dTag() }
            .values
            .map { versions -> versions.maxBy { it.createdAt } }
            .filterNot { it.isDeleted() }
            .sortedByDescending { it.createdAt }
            .mapNotNull { wrap ->
                val message = runCatchingCancellable { wrap.decryptInnerEvent(ctx.signer) }.getOrNull() as? BaseDMGroupEvent
                message?.let { wrap to it }
            }
    }

    private suspend fun save(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = DmCommands.BOOLEAN_FLAGS, aliases = DmCommands.EXPIRE_ALIAS + ("draft-tag" to FlagAlias("tag")))
        val flags = DmCommands.TextFlags.parse(args)
        val given = args.flag("tag")?.trim()?.ifBlank { null }
        val relayFlag = RawEventSupport.relayFlag(args)
        val usage = "dm draft save R[,R…] TEXT|-|--file PATH [--draft-tag TAG]"
        val (recipientInput, textArg) = DmCommands.recipientAndText(args, flags) ?: return Output.error("bad_args", usage)
        args.rejectUnknown()
        if (flags.pow != null) return Output.error("bad_args", "--pow applies when the message is sent, not to its draft")
        val text = textArg.orNull() ?: return Output.error("bad_args", usage)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val targets = relays(ctx, relayFlag)
            if (targets.isEmpty()) return noRelays()
            val previous =
                given?.let {
                    ActionSupport.newestOwn(ctx, Filter(kinds = listOf(DraftWrapEvent.KIND), tags = mapOf("d" to listOf(it))), extra = targets) as? DraftWrapEvent
                }
            if (previous != null && !previous.isDeleted() && previous.decryptInnerEvent(ctx.signer) !is BaseDMGroupEvent) {
                return Output.error("bad_args", "the draft '$given' is not a DM; saving here would overwrite it")
            }
            val tag = given ?: RandomInstance.randomChars(16)
            val composed = DmCommands.compose(ctx, recipientInput, text, flags)
            val draft = DraftTemplates.wrap(tag, composed.template, ctx.signer)
            return RawEventSupport.publishAndEmit(
                ctx,
                draft.wrap,
                targets,
                mapOf(
                    "kind" to draft.wrap.kind,
                    "draft_tag" to tag,
                    "address" to draft.wrap.address().toValue(),
                    "room" to (draft.rumor as BaseDMGroupEvent).chatroomKey(ctx.signer.pubKey).users.sorted(),
                    "overwrote" to (previous != null && !previous.isDeleted()),
                ),
            )
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relayFlag = RawEventSupport.relayFlag(args)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val from = relays(ctx, relayFlag)
            if (from.isEmpty()) return noRelays()
            val rows =
                drafts(ctx, from).mapNotNull { (wrap, message) ->
                    val row = decryptedRow(message, "", "", ctx.signer.pubKey) ?: return@mapNotNull null
                    mapOf("draft_tag" to wrap.dTag(), "saved_at" to wrap.createdAt) + (row.toJson() - setOf("wrap_id", "relay", "event_id"))
                }
            Output.emit(mapOf("count" to rows.size, "drafts" to rows))
            return 0
        }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relayFlag = RawEventSupport.relayFlag(args)
        val tag = args.positional(0, "tag")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val targets = relays(ctx, relayFlag)
            if (targets.isEmpty()) return noRelays()
            if (drafts(ctx, targets, tag).isEmpty()) return Output.error("not_found", "you have no DM draft '$tag'")
            val deleted = DraftTemplates.delete(tag, ctx.signer)
            val emptied = ctx.publish(deleted.emptied, targets)
            RawEventSupport.publishGuard(emptied, deleted.emptied.id)?.let { return it }
            return RawEventSupport.publishAndEmit(ctx, deleted.request, targets, mapOf("kind" to deleted.request.kind, "draft_tag" to tag, "deleted" to true))
        }
    }
}
