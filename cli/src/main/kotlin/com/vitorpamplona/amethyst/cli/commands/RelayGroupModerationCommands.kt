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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.FlagAlias
import com.vitorpamplona.amethyst.cli.KindInput
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.RelayGroupLivekit
import com.vitorpamplona.amethyst.commons.model.BuzzGroupSettings
import com.vitorpamplona.amethyst.commons.model.RelayGroupChanges
import com.vitorpamplona.amethyst.commons.model.RelayGroupKinds
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.newRelayGroupInviteCode
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupEditBase
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupRead
import com.vitorpamplona.amethyst.commons.model.relayGroupArchiveTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupDeleteEventsTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupEditTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupInviteTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupPutUsersTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupShareLink
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.ChannelPinsEvent
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.PinMessageEvent
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.UnpinMessageEvent
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_ROLES
import com.vitorpamplona.quartz.buzz.workspace.BuzzChannelLabels
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupPinnedEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupEditMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupRemoveUserEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupUpdatePinListEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzGroupHandleTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.EventPin
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupIdTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupPin

/**
 * Moderator/admin write verbs for a relay group (the relay is the final authority
 * and rejects a request from someone lacking the role). All pinned to the group's
 * host relay via [publishScoped] or a direct publish.
 */
object RelayGroupModerationCommands {
    /**
     * `relaygroup edit ADDRESS [--name N] …` → 9002.
     *
     * A kind-9002 edit re-asserts the whole group metadata ("all the fields of group-metadata"), so
     * sending only one field would reset the rest: `--closed` on a private group would leak it public.
     * The group's current 39000 is read first and the changes merged into it
     * ([RelayGroupChanges]), and nothing is published when that read failed ([RelayGroupEditBase]).
     */
    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("root"), aliases = mapOf("kind" to FlagAlias("supported-kinds")))
        val usage =
            "relaygroup edit ${GroupArg.USAGE} [--name N] [--about A] [--picture URL] [--banner URL] [--parent GID|--orphan] [--children GID,GID] [--topics T,T] [--geohash G] " +
                "[--private|--public] [--closed|--open] [--hidden|--visible] [--restricted|--unrestricted] [--livekit|--no-livekit] " +
                "[--supported-kinds K,K|--all-kinds] [--accept-unverified] [--force] [--admin-adds true|false] [--unlisted true|false] [--handle H] [--mentionable true|false] [--timeout S]"
        val group = GroupArg.read(args, usage)
        val buzz =
            BuzzGroupSettings(
                adminAdds = RelayGroupSupport.trueFalse("admin-adds", args.flag("admin-adds")),
                unlisted = RelayGroupSupport.trueFalse("unlisted", args.flag("unlisted")),
                handle =
                    args.flag("handle")?.let {
                        BuzzGroupHandleTag.normalize(it) ?: throw BadArgs("a handle is 1-${BuzzGroupHandleTag.MAX_LENGTH} characters of a-z, 0-9 and -, not '$it'")
                    },
                mentionable = RelayGroupSupport.trueFalse("mentionable", args.flag("mentionable")),
            )
        val newParent = args.flag("parent")
        val root = args.bool("root")
        val toRoot = args.bool("orphan") || root
        if (toRoot && newParent != null) throw BadArgs("give --parent or --orphan, not both")
        // An empty list is a value here: a group that takes no kind at all.
        val kinds = args.listFlagOrNull("supported-kinds")?.map { KindInput.parse(it, "--supported-kinds") }
        val allKinds = args.bool("all-kinds")
        if (allKinds && kinds != null) throw BadArgs("give --supported-kinds or --all-kinds, not both")
        val changes =
            RelayGroupChanges(
                name = args.flag("name"),
                about = args.flag("about"),
                picture = args.flag("picture"),
                banner = args.flag("banner"),
                isPrivate = RelayGroupSupport.eitherOr(args, "private", "public"),
                isClosed = RelayGroupSupport.eitherOr(args, "closed", "open"),
                isHidden = RelayGroupSupport.eitherOr(args, "hidden", "visible"),
                isRestricted = RelayGroupSupport.eitherOr(args, "restricted", "unrestricted"),
                livekit = RelayGroupSupport.eitherOr(args, "livekit", "no-livekit"),
                supportedKinds = if (allKinds || kinds != null) RelayGroupKinds(kinds?.distinct()) else null,
                parent = newParent,
                toRoot = toRoot,
                children = args.listFlagOrNull("children")?.distinct(),
                buzz = buzz,
            )
        // An empty value clears them.
        val topics = args.listFlagOrNull("topics")?.let(RelayGroupSupport::topics)
        val geohashes = args.flag("geohash")?.let(RelayGroupSupport::geohashes)
        val acceptUnverified = args.bool("accept-unverified")
        val force = args.bool("force")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (changes == RelayGroupChanges() && topics == null && geohashes == null) throw BadArgs("nothing to change: $usage")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                val relay = target.relay
                val read = RelayGroupReadCommands.readGroup(ctx, target, timeoutMs, metadataOnly = true)
                val meta =
                    when (val base = RelayGroupEditBase.of(read, acceptUnverified, force)) {
                        is RelayGroupEditBase.Use -> base.metadata
                        is RelayGroupEditBase.Refused -> return refusedEdit(target, read, base)
                    }

                // On Buzz the `t` tags are the channel type and labels (echoing them gets the edit
                // refused) and relay-internal tags may not be set by a channel admin.
                val isBuzz =
                    BuzzChannelLabels.looksLikeBuzzGroupStateOfAnyVersion(meta) ||
                        (meta == null && (BuzzRelayDialect.isBuzz(relay) || BuzzRelayDialect.looksLikeBuzzRelay(relay, target.relayInfo())))
                refuseForDialect(changes, isBuzz, relay)?.let { throw BadArgs(it) }
                if (topics != null && isBuzz) throw BadArgs("Buzz channels have labels, not topics; ${relay.url} is a Buzz relay")
                val dropped = changes.missingChildren(meta)
                if (dropped.isNotEmpty()) throw BadArgs("--children sets the order and must name every child; missing: ${dropped.joinToString(", ")}")
                val strangers = if (meta == null) emptyList() else changes.children.orEmpty() - meta.children().toSet()
                if (strangers.isNotEmpty()) throw BadArgs("--children orders the group's own subgroups; not one of them: ${strangers.joinToString(", ")}")
                if (changes.livekit == true) {
                    RelayGroupLivekit(ctx.okhttp).unsupportedReason(relay)?.let { return Output.error("livekit_unsupported", "${relay.url} does not run LiveKit rooms: $it") }
                }

                val edit = editTemplate(target.id, meta, isBuzz, changes, topics, geohashes)
                if (isBuzz && GroupEditMetadataEvent.changesNothingOnBuzz(edit)) {
                    Output.emit(target.fields() + mapOf("unchanged" to true, "edited_from" to meta?.id, "published" to false))
                    return 0
                }
                val signed = ctx.signer.sign(edit)
                val ack = ctx.publish(signed, setOf(relay))
                RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
                val status = changes.status(meta)
                Output.emit(
                    mapOf("event_id" to signed.id) + target.fields() +
                        mapOf(
                            "private" to (GroupMetadataEvent.GroupStatus.PRIVATE in status),
                            "closed" to (GroupMetadataEvent.GroupStatus.CLOSED in status),
                            "hidden" to (GroupMetadataEvent.GroupStatus.HIDDEN in status),
                            "restricted" to (GroupMetadataEvent.GroupStatus.RESTRICTED in status),
                            "livekit" to (changes.livekit ?: (meta?.hasLivekit() == true)),
                            "supported_kinds" to (changes.supportedKinds ?: RelayGroupKinds(meta?.supportedKinds())).kinds,
                            "admin_adds" to (buzz.adminAdds ?: meta?.buzzAdminAdds()),
                            "unlisted" to (buzz.unlisted ?: meta?.buzzUnlisted()),
                            "handle" to (buzz.handle ?: meta?.buzzGroupHandle()),
                            "mentionable" to (buzz.mentionable ?: meta?.isBuzzMentionableGroup()),
                            // What the edit was merged into: null when --force wrote it from the flags alone.
                            "edited_from" to meta?.id,
                            "published" to ack.values.any { it.accepted },
                        ),
                )
                0
            }
        }
    }

    /** [RelayGroupChanges.toTemplate], with new [topics] and [geohashes] where given. */
    private fun editTemplate(
        groupId: String,
        current: GroupMetadataEvent?,
        isBuzz: Boolean,
        changes: RelayGroupChanges,
        topics: List<String>?,
        geohashes: List<String>?,
    ): EventTemplate<GroupEditMetadataEvent> {
        if (topics == null && geohashes == null) return changes.toTemplate(groupId, current, isBuzz)
        return relayGroupEditTemplate(
            groupId = groupId,
            current = current,
            isBuzz = isBuzz,
            name = changes.name ?: current?.name(),
            about = changes.about ?: current?.about(),
            picture = changes.picture ?: current?.picture(),
            banner = changes.banner ?: current?.banner(),
            status = changes.status(current),
            hashtags = topics ?: current?.hashtags().orEmpty(),
            // A 39000 lists every prefix of its geohash; the edit rebuilds them from the longest.
            geohashes = geohashes ?: listOfNotNull(current?.geohashes()?.maxByOrNull { it.length }),
            parent = if (changes.toRoot) null else changes.parent ?: current?.parent(),
            children = changes.children ?: current?.children().orEmpty(),
            livekit = changes.livekit,
            supportedKinds = changes.supportedKinds,
            buzz = changes.buzz,
        )
    }

    private fun refusedEdit(
        target: GroupTarget,
        read: RelayGroupRead,
        refused: RelayGroupEditBase.Refused,
    ): Int {
        val nothing = "nothing was published, as the edit would reset every field you didn't name"
        val failure = refused.failure
        return when {
            failure != null -> {
                failure.report(target.relay, "the current metadata of ${target.id}", nothing)
            }

            refused.why == RelayGroupEditBase.Why.MISSING -> {
                Output.error("not_found", "${target.relay.url} has no metadata for ${target.id}; nothing was published (--force writes it from the flags alone)")
            }

            read is RelayGroupRead.Unverified -> {
                RelayGroupReadCommands.unverified(target, read, nothing)
            }

            else -> {
                Output.error("unverified", "${target.relay.url} names no key, so nothing proves the metadata of ${target.id} is its own; nothing was published (--accept-unverified merges into it anyway)")
            }
        }
    }

    /** Why [changes] can't be made on this kind of relay, or null. */
    private fun refuseForDialect(
        changes: RelayGroupChanges,
        isBuzz: Boolean,
        relay: NormalizedRelayUrl,
    ): String? {
        if (isBuzz) {
            val nip29 =
                changes.isHidden != null || changes.isRestricted != null || changes.livekit != null || changes.supportedKinds != null || changes.children != null
            return if (nip29) "--hidden, --restricted, --livekit, --supported-kinds and --children (and their opposites) are NIP-29 settings; ${relay.url} is a Buzz relay" else null
        }
        val buzz = changes.buzz
        val onlyBuzz =
            listOfNotNull(
                "--unlisted".takeIf { buzz.unlisted != null },
                "--admin-adds".takeIf { buzz.adminAdds != null },
                "--handle".takeIf { buzz.handle != null },
                "--mentionable".takeIf { buzz.mentionable != null },
            )
        return if (onlyBuzz.isEmpty()) null else "${onlyBuzz.joinToString(", ")}: a Buzz setting; ${relay.url} does not look like a Buzz relay"
    }

    /** `relaygroup archive|unarchive ADDRESS` → a 9002 with Buzz's `archived`; the group and its messages stay. */
    suspend fun archive(
        dataDir: DataDir,
        rest: Array<String>,
        archived: Boolean,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup ${if (archived) "archive" else "unarchive"} ${GroupArg.USAGE}")
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            // On a plain NIP-29 relay this 9002 would be a whole-metadata edit with every field empty.
            if (!RelayGroupSupport.isBuzz(target)) return@use Output.error("bad_args", "archiving is a Buzz channel setting; ${groupId.relayUrl.url} does not look like a Buzz relay")
            RelayGroupSupport.send(ctx, groupId, relayGroupArchiveTemplate(groupId.id, archived), mapOf("archived" to archived))
        }
    }

    /**
     * `relaygroup pin|unpin ADDRESS REF` → 9010 update-pin-list. NIP-29 replaces the whole
     * list, so this reads the group's current kind-39005 and re-submits it with REF added (at the
     * end) or removed — every other pin, `e` or `a`, kept verbatim. REF is an event (`note1`,
     * `nevent1`, 64-hex → `e`) or an addressable event (`naddr1`, `kind:pubkey:d` → `a`).
     *
     * The 39005 is only trusted when signed by the relay's NIP-11 `self` key, and a read that did not
     * reach EOSE aborts instead of being taken as "no pins" — publishing a full replacement from a
     * failed read would wipe every existing pin.
     */
    suspend fun pin(
        dataDir: DataDir,
        rest: Array<String>,
        pin: Boolean,
    ): Int {
        val args = Args(rest)
        val verb = if (pin) "pin" else "unpin"
        val usage = "relaygroup $verb ${GroupArg.USAGE} REF"
        val group = GroupArg.read(args, usage)
        val ref = args.positionalOrNull(group.next) ?: throw BadArgs(usage)
        val target = GroupPin.fromReference(ref) ?: return Output.error("bad_args", "not an event id, nevent, naddr or kind:pubkey:d: $ref")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { found ->
                val relay = found.relay
                val groupId = found.id
                val info = found.relayInfo()
                if (BuzzRelayDialect.isBuzz(relay) || BuzzRelayDialect.looksLikeBuzzRelay(relay, info)) {
                    return buzzPin(ctx, relay, info?.self, groupId, target, pin)
                }
                // NIP-29: the 39005 is "signed by the relay keypair … as stated by the NIP-11 `self`".
                // Without that key we cannot tell the real list from a forged one, so do not rewrite it.
                val relayKey =
                    info?.self
                        ?: return Output.error("no_relay_key", "could not read the NIP-11 self pubkey of ${relay.url}; refusing to rewrite the pin list")
                val filter =
                    Filter(
                        kinds = listOf(GroupPinnedEvent.KIND),
                        authors = listOf(relayKey),
                        tags = mapOf("d" to listOf(groupId)),
                        limit = 1,
                    )
                val current =
                    when (val read = readPinList(ctx.drainResult(mapOf(relay to listOf(filter)), 6_000), relay, relayKey)) {
                        is PinListRead.Found -> read.pins
                        is PinListRead.Failed -> return Output.error(read.code, read.detail)
                    }

                val updated =
                    if (pin) {
                        if (current.any { it.ref == target.ref }) current else current + target
                    } else {
                        current.filter { it.ref != target.ref }
                    }

                val signed = ctx.signer.sign(GroupUpdatePinListEvent.build(groupId, updated))
                val ack = ctx.publish(signed, setOf(relay))
                RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
                Output.emit(
                    mapOf(
                        "event_id" to signed.id,
                        "group_id" to groupId,
                        "relay" to relay.url,
                        "pins" to updated.map { it.ref },
                        "changed" to (updated.map { it.ref } != current.map { it.ref }),
                        "published" to ack.values.any { it.accepted },
                    ),
                )
                0
            }
        }
    }

    /**
     * Buzz (NIP-PM): one kind-40010 pin or 40011 unpin command naming the message; the relay
     * applies it and republishes the channel's relay-signed 30623, read back here for the output.
     * Buzz refuses NIP-29's 9010 as an unknown kind, and pins messages by id only.
     */
    private suspend fun buzzPin(
        ctx: Context,
        relay: NormalizedRelayUrl,
        relayKey: HexKey?,
        groupId: String,
        target: GroupPin,
        pin: Boolean,
    ): Int {
        val eventId = (target as? EventPin)?.eventId ?: return Output.error("bad_args", "a Buzz channel pins messages by event id (note1/nevent1/hex), not by address: ${target.ref}")
        val template = if (pin) PinMessageEvent.build(groupId, eventId) else UnpinMessageEvent.build(groupId, eventId)
        val signed = ctx.signer.sign(template)
        val ack = ctx.publish(signed, setOf(relay))
        RawEventSupport.publishGuard(ack, signed.id, extra = mapOf("group_id" to groupId, "dialect" to "buzz"))?.let { return it }
        val pins = (readPinList(ctx.drainResult(mapOf(relay to listOf(buzzPinListFilter(groupId, relayKey))), 6_000), relay, relayKey) as? PinListRead.Found)?.pins
        Output.emit(
            mapOf(
                "event_id" to signed.id,
                "kind" to signed.kind,
                "group_id" to groupId,
                "relay" to relay.url,
                "dialect" to "buzz",
                "target" to eventId,
                "pins" to pins?.map { it.ref },
                "pins_verified" to (relayKey != null),
                "published" to ack.values.any { it.accepted },
            ),
        )
        return 0
    }

    /** A Buzz channel's NIP-PM pin list: read by `#h`, which names the channel under NIP-CL (a `#d` read gets no new lists). */
    private fun buzzPinListFilter(
        groupId: String,
        relayKey: HexKey?,
    ) = Filter(
        kinds = listOf(ChannelPinsEvent.KIND),
        authors = relayKey?.let { listOf(it) },
        tags = mapOf(GroupIdTag.TAG_NAME to listOf(groupId)),
        limit = 1,
    )

    /**
     * `relaygroup pins ADDRESS [--timeout SECS]`: the group's pinned messages, in the relay's
     * display order. NIP-29 reads the relay-signed 39005 by `#d`; Buzz the NIP-PM 30623 by `#h`. Only
     * a list signed by the relay's NIP-11 `self` key counts, when the relay names one.
     */
    suspend fun pins(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup pins ${GroupArg.USAGE} [--timeout SECS]")
        val timeoutMs = args.timeoutMs(6)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { found ->
                val relay = found.relay
                val groupId = found.id
                val info = found.relayInfo()
                val relayKey = info?.self
                val isBuzz = BuzzRelayDialect.isBuzz(relay) || BuzzRelayDialect.looksLikeBuzzRelay(relay, info)
                val filter =
                    if (isBuzz) {
                        buzzPinListFilter(groupId, relayKey)
                    } else {
                        Filter(kinds = listOf(GroupPinnedEvent.KIND), authors = relayKey?.let { listOf(it) }, tags = mapOf("d" to listOf(groupId)), limit = 1)
                    }
                val pins =
                    when (val read = readPinList(ctx.drainResult(mapOf(relay to listOf(filter)), timeoutMs), relay, relayKey)) {
                        is PinListRead.Found -> read.pins
                        is PinListRead.Failed -> return Output.error(read.code, read.detail)
                    }
                Output.emit(
                    mapOf(
                        "group_id" to groupId,
                        "relay" to relay.url,
                        "dialect" to if (isBuzz) "buzz" else "nip29",
                        "pins" to pins.map { it.ref },
                        "count" to pins.size,
                        // False when the relay names no NIP-11 `self`: the list then came from whoever
                        // signed the newest one, and nothing proves it is the relay's.
                        "verified" to (relayKey != null),
                    ),
                )
                0
            }
        }
    }

    /** The outcome of reading a group's current kind-39005 before a read-merge-write. */
    internal sealed interface PinListRead {
        class Found(
            val pins: List<GroupPin>,
        ) : PinListRead

        class Failed(
            val code: String,
            val detail: String,
        ) : PinListRead
    }

    /**
     * The latest relay-signed 39005 in [result]; an empty list only when the relay answered (EOSE)
     * and had none. With no [relayKey] any author's list is read, so a caller that reads it must say
     * it is unverified and one that rewrites the list must refuse (see [pin]). A timeout maps to `timeout` (exit 124), any other unanswered read to
     * `fetch_failed` (exit 1).
     */
    internal fun readPinList(
        result: FetchAllResult,
        relay: NormalizedRelayUrl,
        relayKey: HexKey?,
    ): PinListRead {
        val latest =
            result.events
                .map { it.second }
                .filter { it is GroupPinnedEvent || it is ChannelPinsEvent }
                .filter { relayKey == null || it.pubKey == relayKey }
                .maxByOrNull { it.createdAt }
        return when {
            latest is GroupPinnedEvent -> PinListRead.Found(latest.pins())
            latest is ChannelPinsEvent -> PinListRead.Found(latest.pinnedMessageIds().map(::EventPin))
            result.anyRelayServed -> PinListRead.Found(emptyList())
            relay in result.stalled -> PinListRead.Failed("timeout", "${relay.url} did not answer the pin-list read; refusing to overwrite pins")
            else -> PinListRead.Failed("fetch_failed", "could not read the pin list from ${relay.url} (${result.doneReasons[relay] ?: "no answer"}); refusing to overwrite pins")
        }
    }

    /**
     * `relaygroup delete-event ADDRESS EVENT[,EVENT…]`: the app's moderator removal
     * (kind 9005, [relayGroupDeleteEventsTemplate]) of messages from the group; the host checks the
     * sender may (a moderator, or the author).
     */
    suspend fun deleteEvents(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "relaygroup delete-event ${GroupArg.USAGE} EVENT_ID[,EVENT_ID…]"
        val args = Args(rest)
        val group = GroupArg.read(args, usage)
        val refs = args.positionalOrNull(group.next) ?: throw BadArgs(usage)
        val ids =
            refs
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { ChatSupport.eventId(it) ?: return Output.error("bad_args", "not an event id: $it") }
        if (ids.isEmpty()) return Output.error("bad_args", usage)
        return publishScoped(dataDir, args, group) { groupId -> relayGroupDeleteEventsTemplate(groupId, ids) }
    }

    /**
     * `relaygroup invite ADDRESS [--code CODE]`: the app's invite dialog. An open group needs
     * only its link; for a closed one (or with --code) a code is minted (9009) and rides in the link.
     */
    suspend fun invite(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup invite ${GroupArg.USAGE} [--code CODE]")
        val asked = args.flag("code")?.trim()
        if (asked != null && asked.isEmpty()) return Output.error("bad_args", "an empty invite code")
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            val state = RelayGroupSupport.state(ctx, target, 6_000)
            // Without the metadata there is no telling whether the group needs a code.
            if (asked == null && state.metadata == null) {
                state.requireFound()
                return@use Output.error("not_found", "${target.relay.url} shows no metadata for ${target.id}, so whether it needs a code is unknown; name one with --code")
            }
            val code = asked ?: if (state.metadata?.isClosed() != false) newRelayGroupInviteCode() else null
            val naddr = state.channel.toNAddr()
            val fields = mapOf("code" to code, "naddr" to naddr, "link" to naddr?.let { relayGroupShareLink(it, code) })
            if (code == null) {
                Output.emit(mapOf("event_id" to null) + target.fields() + fields + mapOf("published" to false))
                return@use 0
            }
            RelayGroupSupport.send(ctx, groupId, relayGroupInviteTemplate(groupId.id, code), fields)
        }
    }

    /** The users named after [group], a comma between them. */
    private fun users(
        args: Args,
        group: GroupArg,
    ): List<String> =
        args
            .positionalOrNull(group.next)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    /**
     * `relaygroup put-user ADDRESS USER[,USER…] [--role admin|moderator] [--buzz-role ROLE]` → 9000.
     *
     * Buzz ignores the roles in the `p` tag and reads only a top-level `role` tag
     * (owner|admin|member|guest|bot|writer); `--buzz-role` sets it. Without it a Buzz relay makes no
     * role change: an existing member keeps their role and a newcomer joins as `member`.
     */
    suspend fun putUser(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup put-user ${GroupArg.USAGE} USER[,USER…] [--role admin|moderator] [--buzz-role owner|admin|member|guest|bot|writer]"
        val group = GroupArg.read(args, usage)
        val users = users(args, group).ifEmpty { return Output.error("bad_args", usage) }
        val roles = args.listFlag("role")
        val buzzRole = args.flag("buzz-role")?.trim()?.lowercase()
        if (buzzRole != null && buzzRole !in BUZZ_ROLES) return Output.error("bad_args", usage)
        args.rejectUnknown()

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            val pubkeys = users.map { ctx.requireUserHex(it) }.distinct()
            // Buzz's own clients send it one user per event, so whether it applies more is not known.
            if (pubkeys.size > 1 && RelayGroupSupport.isBuzz(target)) return@use Output.error("bad_args", "on a Buzz relay, name one user per put-user")
            RelayGroupSupport.send(
                ctx,
                groupId,
                relayGroupPutUsersTemplate(groupId.id, pubkeys, roles, buzzRole),
                mapOf("pubkey" to pubkeys.first(), "pubkeys" to pubkeys, "roles" to roles, "buzz_role" to buzzRole),
            ) { mapOf("pending" to it.isPendingRequest()) }
        }
    }

    /** `relaygroup remove-user ADDRESS USER[,USER…]` → 9001. */
    suspend fun removeUser(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup remove-user ${GroupArg.USAGE} USER[,USER…]"
        val group = GroupArg.read(args, usage)
        val users = users(args, group).ifEmpty { return Output.error("bad_args", usage) }
        args.rejectUnknown()

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            val pubkeys = users.map { ctx.requireUserHex(it) }.distinct()
            if (pubkeys.size > 1 && RelayGroupSupport.isBuzz(target)) return@use Output.error("bad_args", "on a Buzz relay, name one user per remove-user")
            RelayGroupSupport.send(ctx, groupId, GroupRemoveUserEvent.build(groupId.id, pubkeys), mapOf("pubkey" to pubkeys.first(), "pubkeys" to pubkeys)) {
                mapOf("pending" to it.isPendingRequest())
            }
        }
    }
}
