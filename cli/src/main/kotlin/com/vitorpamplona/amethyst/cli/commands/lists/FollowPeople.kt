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
package com.vitorpamplona.amethyst.cli.commands.lists

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.commands.ActionSupport
import com.vitorpamplona.amethyst.cli.commands.NoteSupport
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import com.vitorpamplona.amethyst.commons.actions.FollowActions
import com.vitorpamplona.amethyst.commons.followPacks.membersToFollow
import com.vitorpamplona.amethyst.commons.lists.quietFollows.FollowActivity
import com.vitorpamplona.amethyst.commons.lists.quietFollows.FollowActivityChecker
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QUIET_AFTER_MONTHS
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietBucket
import com.vitorpamplona.amethyst.commons.lists.quietFollows.SECONDS_PER_MONTH
import com.vitorpamplona.amethyst.commons.lists.quietFollows.quietBucketFor
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The people in the kind-3 contact list: `follow USER…`, `unfollow USER…`, `follow list`,
 * `follow quiet` and `pack follow`.
 *
 * An edit builds on the newest list the outbox relays serve, so follows from another client are kept,
 * with the app's own read-modify-write ([FollowActions], which `Kind3FollowListState` calls): one new
 * version however many people it is about, a new follow carrying the user's best relay hint, sent to
 * the full outbox the app sends its lists to.
 */
internal object FollowPeople {
    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
        following: Boolean,
    ): Int {
        val args = ListSupport.args(rest)
        val refs = ListSupport.words(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        val op = if (following) "follow" else "unfollow"
        require(refs.isNotEmpty()) { "$op USER… [--timeout SECS]" }
        return ListSupport.editing(dataDir) { ctx ->
            val targets = refs.map { ctx.requireUserHex(it) }.distinct()
            require(ctx.identity.pubKeyHex !in targets) { "cannot follow/unfollow yourself" }
            save(ctx, args, targets, following, timeoutMs, mapOf("op" to op) + if (targets.size == 1) mapOf("target" to targets[0]) else emptyMap())
        }
    }

    /** Follows (or unfollows) [targets] in one new kind 3, or says that nothing changed. */
    private suspend fun save(
        ctx: Context,
        args: Args,
        targets: List<HexKey>,
        following: Boolean,
        timeoutMs: Long,
        fields: Map<String, Any?>,
    ): Int {
        if (RawEventSupport.requireOutbox(ctx) == null) return RawEventSupport.noRelays()
        // It stops here when no relay answers: a follow would otherwise replace the whole list with
        // the entries being added.
        val latest = ActionSupport.newestOwn(ctx, args, Filter(kinds = listOf(ContactListEvent.KIND), limit = 1), timeoutMs = timeoutMs) as? ContactListEvent
        val followed = latest?.verifiedFollowKeySet().orEmpty()
        val changing = targets.filter { (it in followed) != following }

        // Each followed user's bestRelayHint, read from their relay list.
        val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
        val signed =
            when {
                changing.isEmpty() -> {
                    null
                }

                following -> {
                    notes.addUsers(changing, fetchMissing = true)
                    FollowActions.buildFollowBatch(ctx.signer, changing.map { it to notes.user(it).bestRelayHint() }, latest)
                }

                else -> {
                    FollowActions.buildUnfollowBatch(ctx.signer, changing.toSet(), latest)
                }
            }?.takeIf { it.id != latest?.id }

        val all =
            fields +
                mapOf(
                    "changed" to (signed != null),
                    "targets" to targets,
                    "changed_targets" to if (signed == null) emptyList() else changing,
                    "unchanged_targets" to if (signed == null) targets else targets - changing.toSet(),
                    "based_on" to latest?.id,
                    "follow_count" to (signed ?: latest)?.verifiedFollowKeySet().orEmpty().size,
                ) + if (targets.size == 1) mapOf("previously_followed" to (targets[0] in followed)) else emptyMap()
        if (signed == null) {
            Output.emit(all)
            return 0
        }
        // Where the app sends its lists (sendMyPublicAndPrivateOutbox): the full outbox.
        return RawEventSupport.publishAndEmit(ctx, signed, NoteSupport.planner(ctx, notes).computeMyListRelays(), all)
    }

    /** `pack follow PACK`: everyone in it not followed yet, the app's "Follow all". */
    suspend fun followPack(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val ref = args.positional(0, "PACK")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.editing(dataDir) { ctx ->
            val pack = ListKinds.packs.readable(ctx, ref, emptySet(), timeoutMs) as? StarterPackEvent ?: return@editing Output.error("not_found", "no follow pack $ref")
            // Nobody left out yet: `save` compares with the newest contact list.
            val members = membersToFollow(pack.linkedPubKeys(), emptySet(), ctx.identity.pubKeyHex)
            if (members.isEmpty()) return@editing Output.error("bad_args", "the pack has no one to follow")
            save(ctx, args, members, following = true, timeoutMs, mapOf("op" to "follow", "pack" to pack.address().toValue()))
        }
    }

    /** `follow list [USER]`. */
    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val userArg = args.positionalOrNull(0)
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val author = userArg?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val list = ListSupport.read(ctx, author, listOf(ContactListEvent.KIND), relays, timeoutMs).firstOrNull() as? ContactListEvent
            val follows = list?.follows().orEmpty().distinctBy { it.pubKey }
            Output.emit(
                mapOf(
                    "pubkey" to author,
                    "count" to follows.size,
                    "follows" to
                        follows.map {
                            mapOf("pubkey" to it.pubKey, "npub" to npub(it.pubKey), "relay" to it.relayUri?.url, "petname" to it.petname)
                        },
                    "event_id" to list?.id,
                    "created_at" to list?.createdAt,
                ),
            )
            0
        }
    }

    private fun npub(pubkey: HexKey) = pubkey.hexToByteArray().toNpub()

    /**
     * `follow quiet [--since DAYS]`: the follows who signed nothing for that long, oldest first, found
     * as the app's Quiet Follows screen finds them. Someone whose own relays did not answer is
     * `unreachable`, never quiet.
     */
    suspend fun quiet(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 0)
        val days = args.flag("since")?.let { raw -> requireNotNull(raw.toLongOrNull()?.takeIf { it > 0 }) { "--since expects a number of days, got '$raw'" } }
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val me = ctx.identity.pubKeyHex
            val list = ListSupport.read(ctx, me, listOf(ContactListEvent.KIND), emptySet(), timeoutMs).firstOrNull() as? ContactListEvent
            val follows = list?.verifiedFollowKeySet().orEmpty() - me
            val now = TimeUtils.now()
            val activeSince = now - (days?.let { it * TimeUtils.ONE_DAY } ?: (QUIET_AFTER_MONTHS * SECONDS_PER_MONTH))

            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            notes.addUsers(follows, fetchMissing = true)
            val relaysPerAuthor = follows.associateWith { ctx.dialable(notes.user(it).outboxRelays().orEmpty()) }
            val fallback = ctx.dialable(ctx.indexRelays().take(FALLBACK_RELAYS))
            val activity = HashMap<HexKey, FollowActivity>()
            FollowActivityChecker(ctx.client).check(follows, relaysPerAuthor, fallback, activeSince) { author, seen -> activity[author] = seen }

            val quiet =
                activity.entries.mapNotNull { (author, seen) ->
                    when (seen) {
                        is FollowActivity.Seen -> if (seen.lastEventAt < activeSince) quietRow(author, seen.lastEventAt, quietBucketFor(seen.lastEventAt, now), now) else null
                        FollowActivity.NothingFound -> quietRow(author, null, QuietBucket.NO_POSTS_FOUND, now)
                        FollowActivity.Unreachable -> null
                    }
                }
            val unreachable = follows.filter { (activity[it] ?: FollowActivity.Unreachable) == FollowActivity.Unreachable }
            Output.emit(
                mapOf(
                    "checked" to follows.size,
                    "active" to follows.size - quiet.size - unreachable.size,
                    "quiet_since" to activeSince,
                    "count" to quiet.size,
                    "quiet" to quiet.sortedBy { it["last_event_at"] as Long? ?: 0L },
                    "unreachable" to unreachable,
                ),
            )
            0
        }
    }

    private fun quietRow(
        author: HexKey,
        lastEventAt: Long?,
        bucket: QuietBucket?,
        now: Long,
    ): Map<String, Any?> =
        mapOf(
            "pubkey" to author,
            "npub" to npub(author),
            "last_event_at" to lastEventAt,
            "days" to lastEventAt?.let { (now - it) / TimeUtils.ONE_DAY },
            "bucket" to (bucket?.name?.lowercase() ?: "under_six_months"),
        )

    /** How many index relays are asked about every follow, as the app does. */
    private const val FALLBACK_RELAYS = 6
}
