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
import com.vitorpamplona.amethyst.cli.commands.lists.ListSupport
import com.vitorpamplona.amethyst.cli.commands.lists.MuteCommands
import com.vitorpamplona.amethyst.commons.moderation.actions.ReportTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtagAlts
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import com.vitorpamplona.quartz.nip56Reports.ReportEvent
import com.vitorpamplona.quartz.nip56Reports.ReportType

/**
 * `amy report …` and `amy label …` — NIP-56 reports and NIP-32 labels, built by commons'
 * [ReportTemplates] (the app's report dialog and label action), and who made them. A report goes to
 * your outbox, as the app sends it; a label where the app broadcasts it.
 */
object ReportCommand {
    private val TYPES = ReportType.entries.filter { it != ReportType.EXPLICIT }.joinToString("|") { it.code }

    val USAGE: String =
        """
        |report EVENT|USER $TYPES [REASON] [--block] [--again] [--relay URL]
        |        a NIP-56 report; --block also mutes the author. One of the same type you already sent is
        |        not sent again, unless --again
        |report list EVENT|USER [--follows]
        |        who reported it, for what; --follows: only people you follow
        """.trimMargin()

    val LABEL_USAGE: String =
        """
        |label EVENT|USER LABEL[,LABEL…] [--namespace NS] [--comment TEXT] [--relay URL]
        |        a NIP-32 label: a hashtag, unless --namespace names another vocabulary
        |label list EVENT|USER [--follows]
        |        the labels on it, and who put them there
        |label find HASHTAG
        |        what the people you follow labeled with a hashtag
        """.trimMargin()

    private fun isUser(target: String) = target.startsWith("npub1") || target.startsWith("nprofile1") || target.contains('@')

    private fun help(
        rest: Array<String>,
        usage: String,
    ): Boolean = (rest.firstOrNull() in setOf("--help", "-h", "help")).also { if (it) System.err.println(usage) }

    suspend fun report(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (help(rest, USAGE)) return 0
        if (rest.firstOrNull() == "list") return reports(dataDir, rest.drop(1).toTypedArray())
        val args = ListSupport.args(rest, positionals = 3)
        val target = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        val type = args.positionalOrNull(1)?.let { ReportTemplates.parseType(it) } ?: return Output.error("bad_args", USAGE)
        val reason = args.positionalOrNull(2).orEmpty()
        val block = args.bool("block")
        val again = args.bool("again")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.editing(dataDir) { ctx ->
            val event = if (isUser(target)) null else ActionSupport.event(ctx, args, target) ?: return@editing Output.error("not_found", "no event $target (name a user as npub, nprofile or NIP-05)")
            val author = event?.pubKey ?: ctx.requireUserHex(target)
            // Built first: a mute list that can't be read stops this before the report is out.
            val mute = if (block) MuteCommands.muteOf(ctx, args, author, timeoutMs) else null

            val sent = if (again) null else ReportTemplates.alreadyReported(ownReports(ctx, event, author, relays, timeoutMs), author, event, type)
            if (sent != null) {
                val fields = mapOf("kind" to sent.kind, "type" to type.code, "event_id" to sent.id, "already_reported" to true, "changed" to false)
                Output.emit(fields + mute?.publish(relays).orEmpty())
                return@editing 0
            }
            val template = if (event == null) ReportTemplates.reportUser(author, type, reason) else ReportTemplates.report(event, type, reason)
            // The app mines a report when the user's proof-of-work setting for reports is on.
            val account = ctx.account()
            val signed: Event = NotePostFlags.powSigner(ctx.signer, null, ReportEvent.KIND) { account.powDifficultyFor(ReportEvent.KIND) }.sign(template)
            val targets = relays.ifEmpty { ActionSupport.accountOutbox(ctx) }
            if (targets.isEmpty()) return@editing RawEventSupport.noRelays()
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "type" to type.code, "changed" to true)) { mute?.publish(relays).orEmpty() }
        }
    }

    /** The user's own reports naming [author]; those stored when no relay answers, since a second report harms nothing. */
    private suspend fun ownReports(
        ctx: Context,
        event: Event?,
        author: HexKey,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): List<ReportEvent> {
        val filter = Filter(kinds = listOf(ReportEvent.KIND), authors = listOf(ctx.identity.pubKeyHex), tags = mapOf("p" to listOf(event?.pubKey ?: author)))
        ctx.drain((ctx.outboxRelays() + relays).associateWith { listOf(filter) }, timeoutMs)
        return ctx.store.query(filter)
    }

    /** An event or a user as `list` looks for what others say about it. */
    private class Target(
        val event: Event?,
        val id: HexKey?,
        val user: HexKey?,
    ) {
        val address = (event as? AddressableEvent)?.address()?.toValue()

        fun tagSets(): List<Map<String, List<String>>> = listOfNotNull(id?.let { mapOf("e" to listOf(it)) }, address?.let { mapOf("a" to listOf(it)) }, user?.let { mapOf("p" to listOf(it)) })

        fun fields(): Map<String, Any?> = mapOf("target" to (user ?: address ?: id), "target_type" to if (user != null) "user" else "event")
    }

    private suspend fun targetOf(
        ctx: Context,
        args: Args,
        ref: String,
        timeoutMs: Long,
    ): Target {
        if (isUser(ref)) return Target(null, null, ctx.requireUserHex(ref))
        val event = ListSupport.locate(ctx, args, ref, timeoutMs)?.event
        // An id alone is enough to ask about; only an address needs its event.
        val id = event?.id ?: GitSupport.resolveEventId(ref) ?: throw ListSupport.notFound("event $ref")
        return Target(event, id, null)
    }

    private class Statements(
        val events: List<Event>,
        val follows: Set<HexKey>,
    )

    /**
     * Every event of [kind] about [target]: from our own relays, its author's, and the ones the
     * people we follow write to, since a report or a label is only sent to its author's outbox.
     */
    private suspend fun about(
        ctx: Context,
        kind: Int,
        target: Target,
        followsOnly: Boolean,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Statements {
        val follows = follows(ctx, timeoutMs, required = followsOnly)
        val filters = target.tagSets().map { Filter(kinds = listOf(kind), tags = it, limit = 500) }
        val perRelay = HashMap<NormalizedRelayUrl, List<Filter>>()
        ListSupport.writersPerRelay(ctx, follows, timeoutMs).forEach { (relay, people) -> perRelay[relay] = filters.map { it.copy(authors = people.sorted()) } }
        if (!followsOnly) {
            val open = ctx.inboxRelays() + ctx.outboxRelays() + ctx.indexRelays() + relays + (target.user ?: target.event?.pubKey)?.let { ctx.readRelaysOf(it) }.orEmpty()
            open.forEach { perRelay[it] = filters }
        } else {
            relays.forEach { perRelay[it] = filters }
        }
        val served = perRelay.isNotEmpty() && ctx.drainResult(perRelay, timeoutMs).anyRelayServed
        val found = filters.flatMap { ctx.store.query<Event>(it) }.distinctBy { it.id }.filter { !followsOnly || it.pubKey in follows }
        if (found.isEmpty() && !served && perRelay.isNotEmpty()) throw ListSupport.noneServed()
        return Statements(found.sortedByDescending { it.createdAt }, follows)
    }

    /** Who we follow. When the answer is about them alone it is [required]: an unread list then fails instead of counting nobody. */
    private suspend fun follows(
        ctx: Context,
        timeoutMs: Long,
        required: Boolean,
    ): Set<HexKey> {
        val me = ctx.identity.pubKeyHex
        val newest =
            if (required) {
                ListSupport.read(ctx, me, listOf(ContactListEvent.KIND), emptySet(), timeoutMs).firstOrNull()
            } else {
                ListSupport.newestOf(ctx, me, ContactListEvent.KIND, timeoutMs)
            }
        val list = newest as? ContactListEvent
        return list?.verifiedFollowKeySet().orEmpty() - me
    }

    private fun by(
        event: Event,
        role: String,
        follows: Set<HexKey>,
    ): Map<String, Any?> = mapOf("event_id" to event.id, role to event.pubKey, "npub" to event.pubKey.hexToByteArray().toNpub(), "followed" to (event.pubKey in follows), "created_at" to event.createdAt)

    private suspend fun reports(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val ref = args.positional(0, "EVENT|USER")
        val followsOnly = args.bool("follows")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val target = targetOf(ctx, args, ref, timeoutMs)
            val found = about(ctx, ReportEvent.KIND, target, followsOnly, relays, timeoutMs)
            val rows =
                found.events.filterIsInstance<ReportEvent>().map { report ->
                    val types =
                        if (target.user != null) {
                            report.reportedAuthor().filter { it.pubKey == target.user }.mapNotNull { it.type }
                        } else {
                            report.reportedPost().filter { it.eventId == target.id }.mapNotNull { it.type } + report.reportedAddresses().filter { it.address.toValue() == target.address }.mapNotNull { it.type }
                        }
                    by(report, "reporter", found.follows) +
                        mapOf(
                            "type" to types.firstOrNull()?.code,
                            "reason" to report.content.ifBlank { null },
                            "reported_event_id" to report.reportedPostIds().firstOrNull(),
                        )
                }
            Output.emit(
                target.fields() +
                    mapOf(
                        "count" to rows.size,
                        "reporter_count" to rows.distinctBy { it["reporter"] }.size,
                        "followed_reporter_count" to rows.filter { it["followed"] == true }.distinctBy { it["reporter"] }.size,
                        "by_type" to rows.groupingBy { it["type"] as String? ?: "unknown" }.eachCount(),
                        "reports" to rows,
                    ),
            )
            0
        }
    }

    suspend fun label(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (help(rest, LABEL_USAGE)) return 0
        when (rest.firstOrNull()) {
            "list" -> return labels(dataDir, rest.drop(1).toTypedArray())
            "find" -> return labeledWith(dataDir, rest.drop(1).toTypedArray())
        }
        val args = ListSupport.args(rest, positionals = 2)
        val target = args.positionalOrNull(0) ?: return Output.error("bad_args", LABEL_USAGE)
        val labels = args.positionalOrNull(1)?.split(',') ?: return Output.error("bad_args", LABEL_USAGE)
        val namespace = args.flag("namespace")?.trim()
        val comment = args.flag("comment").orEmpty()
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(namespace == null || namespace.isNotEmpty()) { "--namespace cannot be blank" }
        val vocabulary = namespace ?: LabelEvent.HASHTAG_NAMESPACE
        return ListSupport.editing(dataDir) { ctx ->
            val user = if (isUser(target)) ctx.requireUserHex(target) else null
            val template =
                if (user != null) {
                    val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
                    notes.addUsers(listOf(user), fetchMissing = true)
                    ReportTemplates.userLabels(user, notes.user(user).bestRelayHint(), labels, vocabulary, comment)
                } else {
                    val event = ActionSupport.event(ctx, args, target) ?: return@editing Output.error("not_found", "no event $target (name a user as npub, nprofile or NIP-05)")
                    val hinted = ActionSupport.hinted(ctx, event)
                    if (labels.size == 1 && namespace == null && comment.isBlank()) ReportTemplates.hashtagLabel(hinted, labels[0]) else ReportTemplates.eventLabels(hinted, labels, vocabulary, comment)
                } ?: return@editing Output.error("bad_args", "an empty label")
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { signed ->
                val label = signed as LabelEvent
                mapOf("labeled" to (user ?: label.labeledEvents().firstOrNull()), "namespace" to vocabulary, "labels" to label.labels().map { it.label })
            })
        }
    }

    private fun labelRow(
        label: LabelEvent,
        follows: Set<HexKey>,
    ): Map<String, Any?> =
        by(label, "labeler", follows) +
            mapOf(
                "labels" to label.labels().map { mapOf("label" to it.label, "namespace" to it.namespace) },
                "comment" to label.content.ifBlank { null },
            )

    private suspend fun labels(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val ref = args.positional(0, "EVENT|USER")
        val followsOnly = args.bool("follows")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val target = targetOf(ctx, args, ref, timeoutMs)
            val found = about(ctx, LabelEvent.KIND, target, followsOnly, relays, timeoutMs)
            val rows = found.events.filterIsInstance<LabelEvent>().map { labelRow(it, found.follows) }
            Output.emit(target.fields() + mapOf("count" to rows.size, "labels" to rows))
            0
        }
    }

    /** `label find HASHTAG`: the follows' labels, each asked of the relays its author writes to, as the app's hashtag feed does. */
    private suspend fun labeledWith(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val hashtag = args.positional(0, "HASHTAG").trim().removePrefix("#")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(hashtag.isNotEmpty()) { "an empty hashtag" }
        return ListSupport.reading(dataDir) { ctx ->
            val follows = follows(ctx, timeoutMs, required = true)
            val filter = Filter(kinds = listOf(LabelEvent.KIND), tags = mapOf("l" to hashtagAlts(hashtag).sorted()), limit = 500)
            val perRelay = ListSupport.writersPerRelay(ctx, follows, timeoutMs).mapValues { (_, people) -> listOf(filter.copy(authors = people.sorted())) } + relays.associateWith { listOf(filter) }
            if (perRelay.isNotEmpty()) ctx.drain(perRelay, timeoutMs)
            val rows =
                ctx.store
                    .query<LabelEvent>(filter.copy(limit = null))
                    .filter { it.pubKey in follows && hashtag.lowercase() in it.hashtagAssociations() }
                    .sortedByDescending { it.createdAt }
                    .map { labelRow(it, follows) + mapOf("events" to it.labeledEvents(), "addresses" to it.labeledAddresses(), "users" to it.labeledPubKeys()) }
            Output.emit(mapOf("hashtag" to hashtag.lowercase(), "follow_count" to follows.size, "count" to rows.size, "labels" to rows))
            0
        }
    }
}
