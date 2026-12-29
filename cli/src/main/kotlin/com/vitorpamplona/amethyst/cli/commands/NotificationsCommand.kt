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
import com.vitorpamplona.amethyst.cli.lnurlTransport
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationItem
import com.vitorpamplona.amethyst.commons.moderation.notifications.effectiveAuthorPubKey
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.NotificationsLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.loadHiddenUsers
import com.vitorpamplona.amethyst.commons.rendering.RenderSupport
import com.vitorpamplona.amethyst.commons.rendering.json.JsonEventFormatter
import com.vitorpamplona.amethyst.commons.service.lnurl.HttpLnurlEndpointResolver
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * `amy notifications [--type reply,mention,reaction,repost,zap,…|all] [--from USER] [--limit N]
 * [--since TS] [--until TS] [--timeout SECS]` — what other people did that
 * involves you: replies, mentions, reactions and reposts of your notes, zaps, and by name what else
 * the app's Notifications tab shows ([NotificationsLoader.ACTIVITY_KINDS]; `all` for everything).
 * Whoever and whatever the mute and block lists hide is left out, as in the app.
 *
 * Loaded by commons' [NotificationsLoader] (the Desktop inbox's subscription filter,
 * its "is this really for me" rule and the shared classifier) and rendered by the
 * shared renderer. DMs are left to `amy dm list`, which can decrypt them.
 */
object NotificationsCommand {
    private val TYPES = NotificationsLoader.TYPES

    private val USAGE =
        """
        |amy notifications — replies, mentions, reactions, reposts, zaps and more aimed at you
        |
        |  notifications [--type T,…|all] [--from USER] [--limit N] [--since TS] [--until TS] [--timeout SECS]
        |
        |  Without --type: ${TYPES.joinToString(",")}
        |  By name:        ${(NotificationsLoader.ALL_TYPES - TYPES).joinToString(",")}
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        if (args.help) return Output.help(USAGE)
        val limit = args.intFlag("limit", 50, min = 1)
        val since = args.sinceFlag()
        val until = args.untilFlag()
        val types =
            args
                .listFlagOrNull("type")
                ?.map { it.lowercase() }
                ?.toSet()
                ?.let { if ("all" in it) NotificationsLoader.ALL_TYPES + (it - "all") else it }
                ?: TYPES
        val fromArg = args.flag("from")
        (types - NotificationsLoader.ALL_TYPES).firstOrNull()?.let { return Output.error("bad_args", "unknown --type '$it' (expected ${NotificationsLoader.ALL_TYPES.joinToString(",")} or all)") }
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val access = NoteSupport.access(ctx)
            val relays = ctx.nip65ReadRelays() + ctx.outboxRelays()

            val from = fromArg?.let { ctx.requireUserHex(it) }
            val notes = OneShotNoteCache(access, timeoutMs)

            suspend fun hides(
                item: NotificationItem,
                hidden: LiveHiddenUsers,
            ): Boolean {
                val author = item.effectiveAuthorPubKey
                return (from != null && author != from) || author in hidden.hiddenUsers || author in hidden.spammers || notes.add(item.event)?.isHiddenFor(hidden) == true
            }

            // Receipts are judged as LocalCache judges them (NIP-57 Appendix F): forged ones are dropped.
            val receiptCheck = NotificationsLoader.receiptCheck(access, HttpLnurlEndpointResolver(ctx.lnurlTransport()), timeoutMs)
            val items =
                coroutineScope {
                    // The mutes are asked for beside the notifications, not before them.
                    val hidden = async { loadHiddenUsers(access, notes, me, ctx.signer.takeIf { it.isWriteable() }, timeoutMs) }
                    NotificationsLoader.load(access, me, relays, ctx.outboxRelays(), limit, since, until, types, timeoutMs, receiptCheck) { hides(it, hidden.await()) }
                }
            val renderCtx =
                ProfileLoader.renderContext(access, items.map { it.effectiveAuthorPubKey } + items.map { it.event.pubKey }, fetchMissing = true, timeoutMs = timeoutMs)

            Output.emit(
                mapOf(
                    "pubkey" to me,
                    "queried_relays" to relays.map { it.url },
                    "count" to items.size,
                    "notifications" to
                        items.map { item ->
                            mapOf(
                                "type" to item.type,
                                "from" to JsonEventFormatter.author(RenderSupport.authorRef(item.effectiveAuthorPubKey, renderCtx)),
                            ) + (item as? NotificationItem.Zap)?.verified?.let { mapOf("verified" to it) }.orEmpty() +
                                NoteSupport.render(item.event, renderCtx, includeBody = false)
                        },
                ),
            )
            return 0
        }
    }
}
