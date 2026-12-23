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
import com.vitorpamplona.amethyst.commons.communities.actions.CommunityTemplates
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.ModeratorTag
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.RelayTag

/**
 * `amy community <define|approve>` — NIP-72 moderated communities, built by commons'
 * [CommunityTemplates] (what `Account.sendCommunityDefinition` and `approveCommunityPost`
 * publish in the app), sent where the app sends them.
 */
object CommunityCommands {
    val USAGE: String =
        """
        |amy community — NIP-72 moderated communities
        |
        |  community define --d ID --name N [--description D] [--image URL] [--rules R]
        |      [--moderators USER,USER] [--community-relays URL,URL]   define or edit (34550)
        |  community approve COMMUNITY EVENT        a moderator approves a post (4550)
        |
        |COMMUNITY is an naddr1…, 34550:<pubkey>:<d> or the d of one of yours; EVENT a note/nevent/hex id.
        |--relay URL[,URL] overrides the targets.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "community",
            tail,
            "community <define|approve>",
            mapOf(
                "define" to { rest -> define(dataDir, rest) },
                "approve" to { rest -> approve(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun define(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val dTag = args.flag("d")?.trim()?.ifBlank { null } ?: return Output.error("bad_args", "community define needs --d")
        val name = args.flag("name")?.trim()?.ifBlank { null } ?: return Output.error("bad_args", "community define needs --name")
        val description = args.flag("description").orEmpty()
        val image = args.flag("image")
        val rules = args.flag("rules")
        val moderatorsArg = args.flag("moderators")
        val relaysArg = args.flag("community-relays")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val moderators =
                moderatorsArg
                    ?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.map { ModeratorTag(ctx.requireUserHex(it), null, "moderator") }
                    .orEmpty()
            val relays =
                relaysArg
                    ?.split(',')
                    ?.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it.trim()) }
                    ?.map { RelayTag(it) }
            val targets = RawEventSupport.relayFlag(args).ifEmpty { ctx.outboxRelays() }
            args.rejectUnknown("relay")
            val signed = ctx.signer.sign(CommunityTemplates.definition(name, description, moderators, image, rules, relays, dTag))
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "address" to signed.address().toValue()))
        }
    }

    private suspend fun approve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val communityArg = args.positional(0, "community")
        val postArg = args.positional(1, "event")
        val postId = GitSupport.resolveEventId(postArg) ?: return Output.error("bad_args", "EVENT is a note/nevent/64-hex id")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val ref =
                RawEventSupport.resolveAddress(communityArg, CommunityDefinitionEvent.KIND, ctx.identity.pubKeyHex)
                    ?: return@use Output.error("bad_args", "COMMUNITY is an naddr1…, 34550:<pubkey>:<d> or your community's d")
            val community = ActionSupport.load(ctx, ref, args) as? CommunityDefinitionEvent ?: return@use Output.error("not_found", "no community at ${ref.address.toValue()}")
            if (ctx.identity.pubKeyHex !in community.moderatorKeys()) return@use Output.error("bad_args", "you are not a moderator of this community")
            val post: Event = GitSupport.fetchEvent(ctx, postId, args) ?: return@use Output.error("not_found", "no event $postArg")
            val inbox = ActionSupport.inboxesOf(ctx, args, listOf(post.pubKey))
            val targets = RawEventSupport.relayFlag(args).ifEmpty { CommunityTemplates.approvalRelays(ctx.outboxRelays(), community, ref.relays, inbox) }
            args.rejectUnknown("relay")
            val signed = ctx.signer.sign(CommunityTemplates.approval(EventHintBundle(post), EventHintBundle(community)))
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "community" to ref.address.toValue(), "post" to post.id))
        }
    }
}
