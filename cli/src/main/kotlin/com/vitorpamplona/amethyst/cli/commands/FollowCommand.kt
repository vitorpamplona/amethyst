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
import com.vitorpamplona.amethyst.commons.actions.FollowActions
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent

/**
 * `amy follow <user>` and `amy unfollow <user>` — update the active
 * account's NIP-02 kind:3 contact list.
 *
 * Both build on the newest kind:3 known (the store's, or what the outbox relays serve
 * now), so follows from another client are preserved, with the app's own
 * read-modify-write ([FollowActions], which `Kind3FollowListState` calls): a new
 * follow carries the user's best relay hint, and the list goes to the full outbox
 * the app sends its lists to.
 *
 * Identifier formats accepted by `<user>`: npub / nprofile / 64-hex /
 * `name@domain.tld` — same set [Context.requireUserHex] handles.
 */
object FollowCommand {
    val USAGE: String =
        """
        |amy follow / unfollow — update the NIP-02 kind:3 contact list
        |
        |  follow USER [--timeout SECS]               add USER to your contact list
        |  unfollow USER [--timeout SECS]             remove USER from your contact list
        |                                              (USER: npub|nprofile|hex|name@domain)
        """.trimMargin()

    suspend fun follow(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = run(dataDir, rest, FollowOp.FOLLOW)

    suspend fun unfollow(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = run(dataDir, rest, FollowOp.UNFOLLOW)

    private enum class FollowOp { FOLLOW, UNFOLLOW }

    private suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
        op: FollowOp,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        if (rest.isEmpty()) {
            val verb = if (op == FollowOp.FOLLOW) "follow" else "unfollow"
            return Output.error("bad_args", "$verb <user> [--timeout SECS]")
        }
        val userArg = rest[0]
        val args = Args(rest.drop(1).toTypedArray())
        val timeoutSecs = args.longFlag("timeout", 8L)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = ctx.requireUserHex(userArg)
            val self = ctx.identity.pubKeyHex
            if (target == self) {
                return Output.error("bad_args", "cannot follow/unfollow yourself")
            }

            val outbox = ctx.outboxRelays()
            if (outbox.isEmpty()) {
                return Output.error("no_relays", "no outbox relays configured; run `amy relay add` or `amy create`")
            }

            // The base is the newest list we know: the store's copy or what our outbox serves now
            // (the app builds on its cache, which its live subscription keeps current).
            val latest = listOfNotNull(fetchLatestContactList(ctx, self, outbox, timeoutSecs * 1000), storedContactList(ctx, self)).maxByOrNull { it.createdAt }
            val previouslyFollowed = latest?.isFollowing(target) ?: false

            // The app's follow: Kind3FollowListState builds with FollowActions and the followed
            // user's bestRelayHint, read from their relay list.
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutSecs * 1000)
            if (op == FollowOp.FOLLOW) notes.addUsers(listOf(target), fetchMissing = true)
            val newEvent: ContactListEvent? =
                when (op) {
                    FollowOp.FOLLOW -> FollowActions.buildFollow(ctx.signer, target, latest, notes.user(target).bestRelayHint())
                    FollowOp.UNFOLLOW -> FollowActions.buildUnfollow(ctx.signer, target, latest)
                }

            // No-op cases: already following / not following.
            if (newEvent == null || newEvent.id == latest?.id) {
                Output.emit(
                    mapOf(
                        "target" to target,
                        "op" to op.name.lowercase(),
                        "changed" to false,
                        "previously_followed" to previouslyFollowed,
                        "based_on" to latest?.id,
                        "follow_count" to (latest?.verifiedFollowKeySet()?.size ?: 0),
                    ),
                )
                return 0
            }

            // Where the app sends its lists (sendMyPublicAndPrivateOutbox): the full outbox.
            val ack = ctx.publish(newEvent, NoteSupport.planner(ctx, notes).computeMyListRelays())
            RawEventSupport.publishGuard(ack, newEvent.id)?.let { return it }
            Output.emit(
                mapOf(
                    "target" to target,
                    "op" to op.name.lowercase(),
                    "changed" to true,
                    "previously_followed" to previouslyFollowed,
                    "event_id" to newEvent.id,
                    "created_at" to newEvent.createdAt,
                    "based_on" to latest?.id,
                    "follow_count" to newEvent.verifiedFollowKeySet().size,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** Our kind:3 as the local store holds it, if any. */
    private suspend fun storedContactList(
        ctx: Context,
        pubKey: HexKey,
    ): ContactListEvent? = ctx.store.query<ContactListEvent>(Filter(kinds = listOf(ContactListEvent.KIND), authors = listOf(pubKey), limit = 1)).firstOrNull()

    /**
     * Fetch the freshest kind:3 for [pubKey] from [relays]. Returns null when
     * no relay surfaces one within the timeout. We never trust the local
     * store alone for the base event — a stale read here would silently drop
     * follows the user made from another client.
     */
    private suspend fun fetchLatestContactList(
        ctx: Context,
        pubKey: HexKey,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): ContactListEvent? {
        if (relays.isEmpty()) return null
        val filter = Filter(kinds = listOf(ContactListEvent.KIND), authors = listOf(pubKey), limit = 1)
        val received = ctx.drain(relays.associateWith { listOf(filter) }, timeoutMs)
        return received
            .mapNotNull { (_, ev) -> ev as? ContactListEvent }
            .filter { it.pubKey == pubKey }
            .maxByOrNull { it.createdAt }
    }
}
