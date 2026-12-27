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
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.newRelayGroupInviteCode
import com.vitorpamplona.amethyst.commons.model.relayGroupArchiveTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupDeleteEventsTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupInviteTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupPutUsersTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupShareLink
import com.vitorpamplona.amethyst.commons.model.relayGroupStatus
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
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupPinnedEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupEditMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupRemoveUserEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupUpdatePinListEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzAdminAddsTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzGroupHandleTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzMentionableTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzUnlistedTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.EventPin
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupIdTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupPin

/**
 * Moderator/admin write verbs for a relay group (the relay is the final authority
 * and rejects a request from someone lacking the role). All pinned to the group's
 * host relay.
 */
object RelayGroupModerationCommands {
    /**
     * `relaygroup edit RELAY GROUP_ID [--name N] [--about A] [--picture URL] [--banner URL]
     * [--parent GID|--root] [--private|--public] [--closed|--open] …` → 9002.
     *
     * A kind-9002 edit re-asserts the whole group metadata ("all the fields of group-metadata"), so
     * sending only one field would silently reset the rest (e.g. `--closed` on a private group would
     * drop `private` and leak it public; a rename would drop the picture, banner, subgroup links and
     * any tag we don't model). To avoid that we read the group's current 39000 metadata and merge:
     * every field keeps its current value unless the caller explicitly changes it, and unknown tags
     * (`livekit`, `supported_kinds`, …) ride along verbatim.
     */
    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("root"))
        val usage = "relaygroup edit RELAY GROUP_ID [--name N] [--about A] [--picture URL] [--banner URL] [--parent GID|--root] [--children GID,GID] [--private|--public] [--closed|--open] [--hidden|--visible] [--restricted|--unrestricted] [--topics T,T] [--geohash G] [--admin-adds true|false] [--unlisted true|false] [--handle H] [--mentionable true|false]"
        val group = RelayGroupSupport.groupId(args, usage)
        val relay = group.relayUrl
        val groupId = group.id
        val adminAdds = RelayGroupSupport.trueFalse("admin-adds", args.flag("admin-adds"))
        val unlisted = RelayGroupSupport.trueFalse("unlisted", args.flag("unlisted"))
        val mentionable = RelayGroupSupport.trueFalse("mentionable", args.flag("mentionable"))
        val handle =
            args.flag("handle")?.let {
                BuzzGroupHandleTag.normalize(it)
                    ?: return Output.error("bad_args", "a handle is 1-${BuzzGroupHandleTag.MAX_LENGTH} characters of a-z, 0-9 and -, not '$it'")
            }
        val name = args.flag("name")
        val about = args.flag("about")
        val picture = args.flag("picture")
        val banner = args.flag("banner")
        val parent = args.flag("parent")
        val toRoot = args.bool("root")
        if (parent != null && toRoot) return Output.error("bad_args", "pass one of --parent and --root, not both")
        val children =
            args
                .flag("children")
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
        val setPrivate = RelayGroupSupport.eitherOr(args, "private", "public")
        val setClosed = RelayGroupSupport.eitherOr(args, "closed", "open")
        val setHidden = RelayGroupSupport.eitherOr(args, "hidden", "visible")
        val setRestricted = RelayGroupSupport.eitherOr(args, "restricted", "unrestricted")
        val topics = args.flag("topics")?.let(RelayGroupSupport::topics)
        val geohashes = args.flag("geohash")?.let(RelayGroupSupport::geohashes)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The edit re-asserts every field, so without the current ones it would erase them, and
            // only the relay's own 39000 counts: a stray one must not be copied into the group.
            val meta =
                RelayGroupSupport.state(ctx, group, 6_000).metadata
                    ?: return Output.error("not_found", "could not read the group's current metadata for $groupId on ${relay.url}; nothing was changed")
            val isPrivate = setPrivate ?: meta.isPrivate()
            val isClosed = setClosed ?: meta.isClosed()
            val isHidden = setHidden ?: meta.isHidden()
            val isRestricted = setRestricted ?: meta.isRestricted()
            // Subgroups: the relay refuses an edit missing a `child`, so --children orders, never drops.
            if (children != null && children.toSet() != meta.children().toSet()) {
                return Output.error("bad_args", "--children must name each of the group's subgroups once: ${meta.children().joinToString(",").ifEmpty { "it has none" }}")
            }

            // A kind-9002 re-asserts the whole metadata, so omitted fields must be carried over
            // from the current 39000 — otherwise editing only a flag would wipe name/about/tags.
            // Except on Buzz, whose `t` tags are the channel type and labels (echoing them gets the
            // edit refused) and whose relay-internal tags a channel admin may not set.
            val isBuzz = BuzzChannelLabels.looksLikeBuzzGroupStateOfAnyVersion(meta)
            if (unlisted != null && !isBuzz) return Output.error("bad_args", "--unlisted is a Buzz channel setting; ${relay.url} does not look like a Buzz relay")
            if (adminAdds != null && !isBuzz) return Output.error("bad_args", "--admin-adds is a Buzz channel setting; ${relay.url} does not look like a Buzz relay")
            if (topics != null && isBuzz) return Output.error("bad_args", "Buzz channels have labels, not topics; ${relay.url} is a Buzz relay")
            if ((handle != null || mentionable != null) && !isBuzz) return Output.error("bad_args", "--handle and --mentionable are Buzz group settings; ${relay.url} does not look like a Buzz relay")
            val edit =
                GroupEditMetadataEvent.buildEdit(
                    groupId,
                    currentMetadata = meta,
                    isBuzz = isBuzz,
                    name = name ?: meta.name(),
                    about = about ?: meta.about(),
                    picture = picture ?: meta.picture(),
                    banner = banner ?: meta.banner(),
                    status = relayGroupStatus(isPrivate, isClosed, isHidden, isRestricted),
                    hashtags = topics ?: meta.hashtags(),
                    geohashes = geohashes ?: meta.geohashes().maxByOrNull { it.length }?.let { listOf(it) } ?: emptyList(),
                    // Subgroups: a 9002 without `parent` re-roots the group and one missing a `child` is
                    // rejected, so keep both unless the caller re-parents (--parent) or detaches (--root).
                    parent = if (toRoot) null else parent ?: meta.parent(),
                    children = children ?: meta.children(),
                    buzzLabels = null,
                )
            // Buzz's settings: an absent tag leaves the setting as it is (NOSTR.md).
            val extra =
                listOfNotNull(
                    adminAdds?.let(BuzzAdminAddsTag::assemble),
                    unlisted?.let(BuzzUnlistedTag::assemble),
                    handle?.let(BuzzGroupHandleTag::assemble),
                    mentionable?.let(BuzzMentionableTag::assemble),
                )
            val template =
                if (extra.isEmpty()) {
                    edit
                } else {
                    EventTemplate<GroupEditMetadataEvent>(edit.createdAt, edit.kind, edit.tags + extra, edit.content)
                }
            val signed = ctx.signer.sign(template)
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "group_id" to groupId,
                    "relay" to relay.url,
                    "private" to isPrivate,
                    "closed" to isClosed,
                    "hidden" to isHidden,
                    "restricted" to isRestricted,
                    "admin_adds" to (adminAdds ?: meta.buzzAdminAdds()),
                    "unlisted" to (unlisted ?: meta.buzzUnlisted()),
                    "handle" to (handle ?: meta.buzzGroupHandle()),
                    "mentionable" to (mentionable ?: meta.isBuzzMentionableGroup()),
                    "published" to ack.values.any { it.accepted },
                ),
            )
            return 0
        }
    }

    /** `relaygroup archive|unarchive RELAY GROUP_ID` → a 9002 with Buzz's `archived`; the group and its messages stay. */
    suspend fun archive(
        dataDir: DataDir,
        rest: Array<String>,
        archived: Boolean,
    ): Int {
        val args = Args(rest)
        val groupId = RelayGroupSupport.groupId(args, "relaygroup ${if (archived) "archive" else "unarchive"} RELAY GROUP_ID")
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // On a plain NIP-29 relay this 9002 would be a whole-metadata edit with every field empty.
            if (!RelayGroupSupport.isBuzz(ctx, groupId.relayUrl)) return@use Output.error("bad_args", "archiving is a Buzz channel setting; ${groupId.relayUrl.url} does not look like a Buzz relay")
            RelayGroupSupport.send(ctx, groupId, relayGroupArchiveTemplate(groupId.id, archived), mapOf("archived" to archived))
        }
    }

    /**
     * `relaygroup pin|unpin RELAY GROUP_ID REF` → 9010 update-pin-list. NIP-29 replaces the whole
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
        val usage = "relaygroup $verb RELAY GROUP_ID REF"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val ref = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val target = GroupPin.fromReference(ref) ?: return Output.error("bad_args", "not an event id, nevent, naddr or kind:pubkey:d: $ref")
        args.rejectUnknown()
        args.rejectExtraPositionals(3)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val info = ctx.relayInfo(relay)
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
            return 0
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
     * `relaygroup pins RELAY GROUP_ID [--timeout SECS]`: the group's pinned messages, in the relay's
     * display order. NIP-29 reads the relay-signed 39005 by `#d`; Buzz the NIP-PM 30623 by `#h`. Only
     * a list signed by the relay's NIP-11 `self` key counts, when the relay names one.
     */
    suspend fun pins(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup pins RELAY GROUP_ID [--timeout SECS]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val timeoutMs = (args.flag("timeout")?.toLongOrNull() ?: 6) * 1000
        args.rejectUnknown("timeout")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val info = ctx.relayInfo(relay)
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
            return 0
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
     * `relaygroup delete-event RELAY GROUP_ID EVENT[,EVENT…]`: the app's moderator removal
     * (kind 9005, [relayGroupDeleteEventsTemplate]) of messages from the group; the host checks the
     * sender may (a moderator, or the author).
     */
    suspend fun deleteEvents(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "relaygroup delete-event RELAY GROUP_ID EVENT_ID[,EVENT_ID…]"
        val args = Args(rest)
        val groupId = RelayGroupSupport.groupId(args, usage)
        val refs = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val ids =
            refs
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { ChatSupport.eventId(it) ?: return Output.error("bad_args", "not an event id: $it") }
        if (ids.isEmpty()) return Output.error("bad_args", usage)
        args.rejectUnknown()
        args.rejectExtraPositionals(3)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            RelayGroupSupport.send(ctx, groupId, relayGroupDeleteEventsTemplate(groupId.id, ids))
        }
    }

    /**
     * `relaygroup invite RELAY GROUP_ID [--code CODE]`: the app's invite dialog. An open group needs
     * only its link; for a closed one (or with --code) a code is minted (9009) and rides in the link.
     */
    suspend fun invite(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val groupId = RelayGroupSupport.groupId(args, "relaygroup invite RELAY GROUP_ID [--code CODE]")
        val asked = args.flag("code")?.trim()
        if (asked != null && asked.isEmpty()) return Output.error("bad_args", "an empty invite code")
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val state = RelayGroupSupport.state(ctx, groupId, 6_000)
            // Without the metadata there is no telling whether the group needs a code.
            if (asked == null && state.metadata == null) state.requireFound()
            val code = asked ?: if (state.metadata?.isClosed() != false) newRelayGroupInviteCode() else null
            val naddr = state.channel.toNAddr()
            val fields = mapOf("code" to code, "naddr" to naddr, "link" to naddr?.let { relayGroupShareLink(it, code) })
            if (code == null) {
                Output.emit(mapOf("event_id" to null, "group_id" to groupId.id, "relay" to groupId.relayUrl.url) + fields + mapOf("published" to false))
                return@use 0
            }
            RelayGroupSupport.send(ctx, groupId, relayGroupInviteTemplate(groupId.id, code), fields)
        }
    }

    private fun users(args: Args): List<String> =
        args
            .positionalOrNull(2)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    /**
     * `relaygroup put-user RELAY GROUP_ID USER[,USER…] [--role admin|moderator] [--buzz-role ROLE]` → 9000.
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
        val usage = "relaygroup put-user RELAY GROUP_ID USER[,USER…] [--role admin|moderator] [--buzz-role owner|admin|member|guest|bot|writer]"
        val groupId = RelayGroupSupport.groupId(args, usage)
        val users = users(args).ifEmpty { return Output.error("bad_args", usage) }
        val roles =
            args
                .flag("role")
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() } ?: emptyList()
        val buzzRole = args.flag("buzz-role")?.trim()?.lowercase()
        if (buzzRole != null && buzzRole !in BUZZ_ROLES) return Output.error("bad_args", usage)
        args.rejectUnknown()
        args.rejectExtraPositionals(3)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val pubkeys = users.map { ctx.requireUserHex(it) }.distinct()
            // Buzz's own clients send it one user per event, so whether it applies more is not known.
            if (pubkeys.size > 1 && RelayGroupSupport.isBuzz(ctx, groupId.relayUrl)) return@use Output.error("bad_args", "on a Buzz relay, name one user per put-user")
            RelayGroupSupport.send(
                ctx,
                groupId,
                relayGroupPutUsersTemplate(groupId.id, pubkeys, roles, buzzRole),
                mapOf("pubkey" to pubkeys.first(), "pubkeys" to pubkeys, "roles" to roles, "buzz_role" to buzzRole),
            ) { mapOf("pending" to it.isPendingRequest()) }
        }
    }

    /** `relaygroup remove-user RELAY GROUP_ID USER[,USER…]` → 9001. */
    suspend fun removeUser(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup remove-user RELAY GROUP_ID USER[,USER…]"
        val groupId = RelayGroupSupport.groupId(args, usage)
        val users = users(args).ifEmpty { return Output.error("bad_args", usage) }
        args.rejectUnknown()
        args.rejectExtraPositionals(3)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val pubkeys = users.map { ctx.requireUserHex(it) }.distinct()
            if (pubkeys.size > 1 && RelayGroupSupport.isBuzz(ctx, groupId.relayUrl)) return@use Output.error("bad_args", "on a Buzz relay, name one user per remove-user")
            RelayGroupSupport.send(ctx, groupId, GroupRemoveUserEvent.build(groupId.id, pubkeys), mapOf("pubkey" to pubkeys.first(), "pubkeys" to pubkeys)) {
                mapOf("pending" to it.isPendingRequest())
            }
        }
    }
}
