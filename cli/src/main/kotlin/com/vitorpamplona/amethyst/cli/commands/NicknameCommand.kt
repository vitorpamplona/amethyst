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

import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.commands.lists.ListSupport
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent

/**
 * `amy nickname …` — the private name and note the user keeps about someone, in their own NIP-85
 * contact card (kind 30382, encrypted to themselves). Edited by commons' `UserAssertionsState`, as
 * the app's nickname dialog does, on top of the newest card, whose other marks are kept.
 */
object NicknameCommand {
    val USAGE: String =
        """
        |amy nickname — private names for people (your own kind 30382 cards, encrypted to you)
        |
        |  nickname set USER [NAME] [--summary TEXT]   name them, note something about them, or both;
        |                                              what you leave out stays, an empty value clears it
        |  nickname show USER
        |  nickname clear USER                         forget both
        |  nickname list                               everyone you named
        |
        |Every verb takes --relay URL[,URL] and --timeout SECS (default 8).
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "nickname",
            tail,
            "nickname <set|show|clear|list>",
            mapOf(
                "set" to { rest -> set(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "clear" to { rest -> clear(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun set(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 2)
        val userArg = args.positional(0, "USER")
        val name = args.positionalOrNull(1)
        val summary = args.flag("summary")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(name != null || summary != null) { "nickname set needs a NAME, --summary or both" }
        return ListSupport.editing(dataDir) { ctx ->
            val user = ctx.requireUserHex(userArg)
            save(ctx, user, relays, timeoutMs) { before -> Card(value(name, before.name), value(summary, before.summary)) }
        }
    }

    private fun value(
        typed: String?,
        before: String?,
    ): String? = if (typed == null) before else typed.trim().ifEmpty { null }

    private suspend fun clear(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val userArg = args.positional(0, "USER")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.editing(dataDir) { ctx -> save(ctx, ctx.requireUserHex(userArg), relays, timeoutMs) { Card(null, null) } }
    }

    private data class Card(
        val name: String?,
        val summary: String?,
    )

    private fun cardFilter(users: List<HexKey>?) = Filter(kinds = listOf(UserAssertionEvent.KIND), tags = users?.let { mapOf("d" to it) })

    /** What the user's newest card about [user] says; fails when its encrypted part can't be read. */
    private suspend fun read(
        ctx: Context,
        card: UserAssertionEvent?,
    ): Card {
        if (card == null) return Card(null, null)
        val cards = ctx.account().userAssertions.decryptionCache
        if (card.content.isNotBlank() && cards.cachedPrivateCards.privateTags(card) == null) {
            throw CliFailure("decrypt_failed", "could not read your card about ${card.aboutUser()}; nothing was changed")
        }
        return Card(cards.petName(card), cards.summary(card))
    }

    private suspend fun save(
        ctx: Context,
        user: HexKey,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
        change: (Card) -> Card,
    ): Int {
        val current = ActionSupport.newestOwn(ctx, cardFilter(listOf(user)).copy(limit = 1), relays, timeoutMs) as? UserAssertionEvent
        val account = ctx.account()
        // The account edits the card its cache holds, so the newest one goes there first.
        current?.let { ctx.graph.cache.justConsume(it, null, true) }
        val before = read(ctx, current)
        val after = change(before)
        val fields = mapOf("pubkey" to user, "npub" to npub(user), "nickname" to after.name, "summary" to after.summary, "based_on" to current?.id)
        if (after == before) {
            Output.emit(fields + mapOf("event_id" to current?.id, "changed" to false))
            return 0
        }
        val signed = account.userAssertions.updatePetNameAndSummary(user, after.name, after.summary)
        return ActionSupport.sendSigned(ctx, signed, relays) { fields + ("changed" to true) }
    }

    private fun npub(user: HexKey) = user.hexToByteArray().toNpub()

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val userArg = args.positional(0, "USER")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val user = ctx.requireUserHex(userArg)
            val current = ListSupport.read(ctx, ctx.identity.pubKeyHex, listOf(UserAssertionEvent.KIND), relays, timeoutMs, user).firstOrNull() as? UserAssertionEvent
            val card = read(ctx, current)
            Output.emit(mapOf("pubkey" to user, "npub" to npub(user), "nickname" to card.name, "summary" to card.summary, "event_id" to current?.id, "created_at" to current?.createdAt))
            0
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 0)
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            // An account that also publishes scores has a card per scored user: only the encrypted ones can hold a name.
            val cards = ListSupport.read(ctx, ctx.identity.pubKeyHex, listOf(UserAssertionEvent.KIND), relays, timeoutMs).filterIsInstance<UserAssertionEvent>().filter { it.content.isNotBlank() }
            var unreadable = 0
            val rows =
                cards.mapNotNull { event ->
                    val card =
                        try {
                            read(ctx, event)
                        } catch (e: CliFailure) {
                            unreadable++
                            return@mapNotNull null
                        }
                    if (card.name == null && card.summary == null) return@mapNotNull null
                    val user = event.aboutUser()
                    mapOf("pubkey" to user, "npub" to if (user.length == 64) npub(user) else null, "nickname" to card.name, "summary" to card.summary, "event_id" to event.id, "created_at" to event.createdAt)
                }
            Output.emit(mapOf("count" to rows.size, "nicknames" to rows.sortedBy { it["nickname"]?.toString()?.lowercase() ?: "\uffff" }, "unreadable" to unreadable))
            0
        }
    }
}
