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
package com.vitorpamplona.amethyst.commons.model.marmotGroups

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceGroupBlobs
import com.vitorpamplona.quartz.marmot.mip02Welcome.WelcomeEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What to do with a Marmot Welcome (an invitation into an MLS group) that just arrived. */
enum class MarmotWelcomeAction {
    /** Join now: the user accepted it, or someone the user trusts sent it. */
    JOIN,

    /** Keep it as a pending invite until the user accepts or declines it. */
    HOLD,

    /** Drop it: the user declined it, or its sender is hidden. */
    IGNORE,
}

/**
 * Whether a Welcome joins right away. Joining publishes a fresh KeyPackage, subscribes to the
 * group's relays and posts an "added to" notification, so a stranger must not be able to make it
 * happen: only the user's own accounts (a device link) and people the user follows join directly.
 *
 * [inviter] is the key that signed the NIP-59 seal around the Welcome, the only proven sender
 * (the rumor inside is unsigned and the gift wrap's key is a throwaway). Null when the Welcome
 * came without a seal: unknown, so it waits for the user.
 *
 * [heldBefore]: this Welcome already waited for the user. Following its sender afterwards does not
 * answer it: only the user's accept joins it.
 */
fun decideMarmotWelcome(
    inviter: HexKey?,
    ownKey: HexKey,
    isFollowing: (HexKey) -> Boolean,
    isHidden: (HexKey) -> Boolean,
    declined: Boolean,
    acceptedByUser: Boolean,
    heldBefore: Boolean = false,
): MarmotWelcomeAction =
    when {
        acceptedByUser -> MarmotWelcomeAction.JOIN
        declined -> MarmotWelcomeAction.IGNORE
        inviter == null -> MarmotWelcomeAction.HOLD
        inviter == ownKey -> MarmotWelcomeAction.JOIN
        isHidden(inviter) -> MarmotWelcomeAction.IGNORE
        heldBefore -> MarmotWelcomeAction.HOLD
        isFollowing(inviter) -> MarmotWelcomeAction.JOIN
        else -> MarmotWelcomeAction.HOLD
    }

/** A Welcome waiting for the user's answer. */
@Immutable
data class PendingMarmotWelcome(
    val welcome: WelcomeEvent,
    /** Who sealed it ([decideMarmotWelcome]); null when unknown. */
    val inviter: HexKey?,
    val receivedAt: Long,
    /**
     * The follow list had loaded when this was held. False only for an invite that arrived before
     * it did: that one is decided again once it loads ([MarmotWelcomeInbox.followsLoaded]).
     */
    val followsKnown: Boolean = true,
)

/** How this device came into a Marmot group, as [MarmotGroupChatroom.isKnown] reads it. */
@Immutable
@Serializable
data class MarmotJoinRecord(
    /** Who sealed the Welcome that brought us in, when known. */
    val inviter: HexKey? = null,
    /** The user accepted the invite by hand. */
    val accepted: Boolean = false,
)

/**
 * Marmot invitations waiting for the user, and what the user decided about earlier ones.
 *
 * Pending invites live in memory: relays re-deliver the last two days of gift wraps on every
 * subscription, so an unanswered invite comes back here after a restart. The answers do not: the
 * declined Welcome ids and how each group was joined are kept in [blobs] (encrypted at rest).
 */
class MarmotWelcomeInbox(
    private val blobs: DeviceGroupBlobs?,
    private val maxPending: Int = MAX_PENDING,
) {
    private val mutex = Mutex()
    private var loaded = false

    private val _pending = MutableStateFlow<List<PendingMarmotWelcome>>(emptyList())
    val pending: StateFlow<List<PendingMarmotWelcome>> = _pending.asStateFlow()

    private val declined = MutableStateFlow<Set<HexKey>>(emptySet())

    /** Welcomes held for the user's answer, kept so that a re-delivery after a restart still waits. */
    private val held = MutableStateFlow<Set<HexKey>>(emptySet())
    private val _joins = MutableStateFlow<Map<HexKey, MarmotJoinRecord>>(emptyMap())
    val joins: StateFlow<Map<HexKey, MarmotJoinRecord>> = _joins.asStateFlow()

    @Serializable
    private class Stored(
        val declined: List<String> = emptyList(),
        val joins: Map<String, MarmotJoinRecord> = emptyMap(),
        val held: List<String> = emptyList(),
    )

    /** Reads the saved answers once; later calls do nothing. */
    suspend fun load() =
        mutex.withLock {
            if (loaded) return@withLock
            loaded = true
            val bytes =
                try {
                    blobs?.load(RECORD)
                } catch (e: Exception) {
                    Log.w(TAG, "could not read the Marmot invite answers", e)
                    null
                } ?: return@withLock
            val stored =
                try {
                    json.decodeFromString(Stored.serializer(), bytes.decodeToString())
                } catch (e: Exception) {
                    Log.w(TAG, "unreadable Marmot invite answers", e)
                    return@withLock
                }
            declined.update { it + stored.declined }
            held.update { it + stored.held }
            _joins.update { stored.joins + it }
        }

    fun isDeclined(welcomeId: HexKey): Boolean = welcomeId in declined.value

    /** [welcomeId] already waited for the user ([decideMarmotWelcome]'s `heldBefore`). */
    fun wasHeld(welcomeId: HexKey): Boolean = welcomeId in held.value

    /**
     * Keeps [welcome] as a pending invite; a re-delivery of the same one changes nothing. Held with
     * [followsKnown], it is remembered as held, so following its sender later does not join it.
     */
    suspend fun hold(
        welcome: WelcomeEvent,
        inviter: HexKey?,
        followsKnown: Boolean = true,
        now: Long = TimeUtils.now(),
    ) {
        _pending.update { list ->
            if (list.any { it.welcome.id == welcome.id }) {
                list
            } else {
                // Newest first; past the cap the oldest unanswered invites fall off (they come
                // back with the next re-delivery of their wrap, if it is still on the relays).
                (listOf(PendingMarmotWelcome(welcome, inviter, now, followsKnown)) + list).take(maxPending)
            }
        }
        if (followsKnown && welcome.id !in held.value) {
            // Bounded like the saved copy: the oldest entries are the ones relays stopped sending.
            held.update { (it + welcome.id).let { all -> if (all.size > MAX_DECLINED) all.drop(all.size - MAX_DECLINED).toSet() else all } }
            save()
        }
    }

    /**
     * The follow list has loaded: hands back the invites that arrived before it did, to be decided
     * again, and from now on treats the rest of them as held.
     */
    suspend fun followsLoaded(): List<PendingMarmotWelcome> {
        val early = _pending.value.filter { !it.followsKnown }
        if (early.isEmpty()) return early
        val ids = early.mapTo(HashSet()) { it.welcome.id }
        _pending.update { list -> list.filterNot { it.welcome.id in ids } }
        return early
    }

    fun pendingFor(welcomeId: HexKey): PendingMarmotWelcome? = _pending.value.firstOrNull { it.welcome.id == welcomeId }

    /** Takes [welcomeId] off the pending list, for the user's accept. */
    fun take(welcomeId: HexKey): PendingMarmotWelcome? {
        var taken: PendingMarmotWelcome? = null
        _pending.update { list ->
            taken = list.firstOrNull { it.welcome.id == welcomeId }
            list.filterNot { it.welcome.id == welcomeId }
        }
        return taken
    }

    /** The user said no to [welcomeId]: it leaves the list and is ignored when re-delivered. */
    suspend fun decline(welcomeId: HexKey) {
        take(welcomeId)
        declined.update { it + welcomeId }
        // The decline answers it for good: no need to remember it as held too.
        held.update { it - welcomeId }
        save()
    }

    /** Records how this device came into [nostrGroupId]. */
    suspend fun recordJoin(
        nostrGroupId: HexKey,
        record: MarmotJoinRecord,
    ) {
        _joins.update { it + (nostrGroupId to record) }
        save()
    }

    fun joinRecord(nostrGroupId: HexKey): MarmotJoinRecord? = _joins.value[nostrGroupId]

    private suspend fun save() {
        val target = blobs ?: return
        // The newest declines are the ones a relay still re-delivers; keep a bounded record.
        val stored = Stored(declined.value.toList().takeLast(MAX_DECLINED), _joins.value, held.value.toList().takeLast(MAX_DECLINED))
        try {
            mutex.withLock { target.save(RECORD, json.encodeToString(Stored.serializer(), stored).encodeToByteArray()) }
        } catch (e: Exception) {
            Log.w(TAG, "could not save the Marmot invite answers", e)
        }
    }

    companion object {
        private const val TAG = "MarmotWelcomeInbox"
        const val RECORD = "marmot_welcome_answers"
        const val MAX_PENDING = 50
        const val MAX_DECLINED = 1000
        private val json = Json { ignoreUnknownKeys = true }
    }
}
