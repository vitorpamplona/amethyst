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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent

/**
 * `amy muteset …`: NIP-51 mute sets ([MuteSetEvent.KIND]), named public lists of words to hide,
 * and the account's subscription list, the sets whose words it applies. Every edit fetches the
 * newest version from the account's relays and builds on it through commons `MuteSetActions`, the
 * code the app runs; amy keeps no saved copy.
 *
 * The write verbs are in [MuteSetEditCommands], the subscription verbs in
 * [MuteSetSubscriptionCommands], the shared reads in [MuteSetSupport].
 */
object MuteSetCommands {
    val USAGE: String =
        """
        |amy muteset — mute sets: shareable lists of words, #hashtags, people and threads to hide
        |
        |  muteset list [USER]                        USER's sets (default: yours)
        |  muteset show SET                           a set's title, description, curator and words,
        |                                              and whether you subscribe to it
        |  muteset create --title T [--description D] [--words W[,W…]] [--d DTAG] [--subscribe]
        |  muteset edit SET [--title T] [--description D]
        |                                              an empty --description clears it
        |  muteset add SET WORD[,WORD…]               each word passes the app's rules or is refused
        |                                              (reported per word; exit 0 even if all are);
        |                                              #tag, npub1… and note1… add that entry instead
        |  muteset remove SET WORD[,WORD…]
        |  muteset delete SET                         NIP-09 deletion request for your set
        |  muteset subscriptions                      the sets you subscribe to, in list order, and
        |                                              whether each applies
        |  muteset subscribe SET [--relay URL]        a private entry; --relay is the hint
        |  muteset unsubscribe SET
        |
        |  SET is your set's d tag, an naddr1…, or <kind>:<pubkey>:<d>.
        |  Every verb takes --timeout SECS (default 8). A flag given twice is refused:
        |  give several values comma-separated.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "muteset",
            tail,
            "muteset <list|show|create|edit|add|remove|delete|subscriptions|subscribe|unsubscribe>",
            help = USAGE,
            routes =
                mapOf(
                    "list" to { rest -> list(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
                    "create" to { rest -> MuteSetEditCommands.create(dataDir, rest) },
                    "edit" to { rest -> MuteSetEditCommands.edit(dataDir, rest) },
                    "add" to { rest -> MuteSetEditCommands.add(dataDir, rest) },
                    "remove" to { rest -> MuteSetEditCommands.remove(dataDir, rest) },
                    "delete" to { rest -> MuteSetEditCommands.delete(dataDir, rest) },
                    "subscriptions" to { rest -> MuteSetSubscriptionCommands.subscriptions(dataDir, rest) },
                    "subscribe" to { rest -> MuteSetSubscriptionCommands.subscribe(dataDir, rest) },
                    "unsubscribe" to { rest -> MuteSetSubscriptionCommands.unsubscribe(dataDir, rest) },
                ),
        )

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest, positionals = 1)
        val userArg = args.positionalOrNull(0)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val author = userArg?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val filter = Filter(kinds = listOf(MuteSetEvent.KIND), authors = listOf(author))
            // The author's deletions too, so a set deleted since amy last saw it leaves the store.
            val deletions = Filter(kinds = listOf(DeletionRequestEvent.KIND), authors = listOf(author))
            ctx.drain(ctx.readRelaysOf(author).associateWith { listOf(filter, deletions) }, timeoutMs)
            val events =
                ctx.store
                    .query<MuteSetEvent>(filter)
                    .groupBy { it.dTag() }
                    .map { (_, versions) -> versions.maxBy { it.createdAt } }
            val sets = events.map { it to OwnedMuteSet.of(it) }.sortedWith(compareBy(OwnedMuteSet.LIST_ORDER) { it.second })
            Output.emit(
                mapOf(
                    "pubkey" to author,
                    "count" to sets.size,
                    "sets" to sets.map { (event, set) -> MuteSetSupport.summary(event, set) },
                ),
            )
            return 0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest, positionals = 1)
        val setArg = args.positional(0, "set")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val ref = MuteSetSupport.resolve(ctx, setArg) ?: return MuteSetSupport.badSet(setArg)
            val event = MuteSetSupport.fetchSet(ctx, ref, timeoutMs) ?: return MuteSetSupport.notFound(ref.address)
            val set = OwnedMuteSet.of(event)
            Output.emit(
                MuteSetSupport.summary(event, set) +
                    mapOf(
                        "mine" to (event.pubKey == ctx.identity.pubKeyHex),
                        "subscribed" to MuteSetSubscriptionCommands.isSubscribed(ctx, ref.address, timeoutMs),
                        "words" to set.distinctWords,
                    ) + MuteSetSupport.entries(set),
            )
            return 0
        }
    }
}
