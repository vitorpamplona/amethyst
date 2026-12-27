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
import com.vitorpamplona.amethyst.commons.badges.actions.BadgeTemplates
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip58Badges.accepted.AcceptedBadgeSetEvent
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent

/**
 * `amy badge <define|award|accept|unaccept>` — NIP-58 badges, built by commons' [BadgeTemplates]
 * (what `Account.sendBadgeDefinition`, `sendBadgeAward`, `addAcceptedBadge` and
 * `removeAcceptedBadge` publish in the app), sent where the app sends them.
 */
object BadgeCommands {
    private const val READ_TIMEOUT_MS = 8_000L

    /** The `d` of the legacy (kind 30008) list of accepted badges; other sets of that kind are not it. */
    private const val LEGACY_LIST = "profile_badges"

    val USAGE: String =
        """
        |amy badge — NIP-58 badges
        |
        |  badge define --id ID [--name N] [--image URL] [--description D]   a badge definition (30009)
        |  badge award DEFINITION USER[,USER]        award it (kind 8) to npubs / hex keys
        |  badge accept AWARD                        show an award on your profile (profile badges)
        |  badge unaccept AWARD                      take it off
        |
        |DEFINITION is an naddr1…, 30009:<pubkey>:<id> or the id of one of yours; AWARD a note/nevent/hex id.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "badge",
            tail,
            "badge <define|award|accept|unaccept>",
            mapOf(
                "define" to { rest -> define(dataDir, rest) },
                "award" to { rest -> award(dataDir, rest) },
                "accept" to { rest -> accept(dataDir, rest, accept = true) },
                "unaccept" to { rest -> accept(dataDir, rest, accept = false) },
            ),
            help = USAGE,
        )

    private suspend fun define(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val id = args.flag("id")?.trim()?.ifBlank { null } ?: return Output.error("bad_args", "badge define needs --id")
        val template = BadgeTemplates.definition(id, args.flag("name"), args.flag("image"), null, args.flag("description"))
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val targets = RawEventSupport.relayFlag(args).ifEmpty { ctx.outboxRelays() }
            RawEventSupport.rejectUnknown(args)
            val signed = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "address" to signed.address().toValue()))
        }
    }

    private suspend fun award(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val definitionArg = args.positional(0, "definition")
        val usersArg = args.positional(1, "users")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val ref =
                RawEventSupport.resolveAddress(definitionArg, BadgeDefinitionEvent.KIND, ctx.identity.pubKeyHex)
                    ?: return@use Output.error("bad_args", "DEFINITION is an naddr1…, 30009:<pubkey>:<id> or your badge's id")
            val definition = ActionSupport.load(ctx, ref, args) as? BadgeDefinitionEvent ?: return@use Output.error("not_found", "no badge definition at ${ref.address.toValue()}")
            val awardees =
                usersArg
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .map { PTag(ctx.requireUserHex(it)) }
            val template = BadgeTemplates.award(definition, awardees) ?: return@use Output.error("bad_args", "no one to award")
            val targets = RawEventSupport.relayFlag(args).ifEmpty { BadgeTemplates.awardRelays(ctx.outboxRelays(), ActionSupport.inboxesOf(ctx, args, awardees.map { it.pubKey })) }
            RawEventSupport.rejectUnknown(args)
            val signed = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "badge" to ref.address.toValue(), "awardees" to awardees.map { it.pubKey }))
        }
    }

    private suspend fun accept(
        dataDir: DataDir,
        rest: Array<String>,
        accept: Boolean,
    ): Int {
        val args = Args(rest)
        val awardRef = args.positional(0, "award")
        val awardId = GitSupport.resolveEventId(awardRef) ?: return Output.error("bad_args", "AWARD is a note/nevent/64-hex id")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            // The current list: the profile badges event, else the legacy accepted-badge set, as the app reads it.
            val relays = RawEventSupport.relayFlag(args)
            val profileRead = OwnLists.read<ProfileBadgesEvent>(ctx, ProfileBadgesEvent.KIND, READ_TIMEOUT_MS, relays = relays)
            val profile = profileRead.latest
            // The profile event wins when there is one, so the legacy set is only read without it.
            val legacyRead = if (profile == null) OwnLists.read<AcceptedBadgeSetEvent>(ctx, AcceptedBadgeSetEvent.KIND, READ_TIMEOUT_MS, dTag = LEGACY_LIST, relays = relays) else null
            val legacy = legacyRead?.latest
            if (legacy == null) listOfNotNull(profileRead, legacyRead).firstOrNull { it.unknown }?.let { return@use it.refuse("list of accepted badges") }
            val current = profile?.acceptedBadges() ?: legacy?.acceptedBadges() ?: emptyList()
            val latest = maxOf(profile?.createdAt ?: 0L, legacy?.createdAt ?: 0L)
            val template =
                if (accept) {
                    val award = GitSupport.fetchEvent(ctx, awardId, args) as? BadgeAwardEvent ?: return@use Output.error("not_found", "no badge award $awardRef")
                    if (award.awardees().none { it.pubKey == me }) return@use Output.error("bad_args", "that award is not to you")
                    val defAddress = award.awardDefinition().firstOrNull()?.let { RawEventSupport.AddressRef(it, emptySet()) } ?: return@use Output.error("bad_args", "the award names no badge")
                    val definition = ActionSupport.load(ctx, defAddress, args) as? BadgeDefinitionEvent ?: return@use Output.error("not_found", "no badge definition for that award")
                    BadgeTemplates.accept(current, award, definition, latest)
                } else {
                    BadgeTemplates.unaccept(current, awardId, latest)
                } ?: return@use Output.error("no_change", if (accept) "already on your profile" else "not on your profile")
            val targets = RawEventSupport.relayFlag(args).ifEmpty { ctx.outboxRelays() }
            RawEventSupport.rejectUnknown(args)
            val signed = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "badges" to signed.acceptedBadges().size))
        }
    }
}
