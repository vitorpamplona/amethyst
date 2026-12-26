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
package com.vitorpamplona.amethyst.commons.lists.quietFollows

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.PeopleList
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip02FollowList.tags.ContactTag
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The blocks the screen shows, by how long they have been silent. */
enum class QuietBucket {
    SIX_TO_TWELVE_MONTHS,
    ONE_TO_TWO_YEARS,
    OVER_TWO_YEARS,

    /**
     * No relay held anything signed by them. Often a relay problem rather than a closed account,
     * so nobody in it is selected until the user says so.
     */
    NO_POSTS_FOUND,
    ;

    val selectedByDefault: Boolean get() = this != NO_POSTS_FOUND
}

/** Where Move sends people. */
@Immutable
sealed interface QuietDestination {
    val title: String

    data class Existing(
        val dTag: String,
        override val title: String,
    ) : QuietDestination

    /** A list that does not exist yet: created, with the people in it, on the first move. */
    data class NewList(
        override val title: String,
    ) : QuietDestination
}

/** What was done to some of the quiet follows, kept so it can be undone exactly. */
@Immutable
sealed interface QuietOutcome {
    val id: Long
    val users: List<User>

    /** The kind 3 entries removed, relay hints and petnames included, to put back on undo. */
    val unfollowedContacts: List<ContactTag>

    data class Unfollowed(
        override val id: Long,
        override val users: List<User>,
        override val unfollowedContacts: List<ContactTag>,
    ) : QuietOutcome

    data class Moved(
        override val id: Long,
        override val users: List<User>,
        val dTag: String,
        val listTitle: String,
        /** Who this move put in the list; the ones already there stay on undo. */
        val addedToList: List<User>,
        override val unfollowedContacts: List<ContactTag>,
        val unfollowed: Boolean,
    ) : QuietOutcome
}

@Immutable
data class QuietPerson(
    val user: User,
    /** When they last signed anything, or null when no relay held anything by them. */
    val lastEventAt: Long?,
    val selected: Boolean,
)

@Immutable
data class QuietGroup(
    val bucket: QuietBucket,
    /** The people of this block not acted on yet. */
    val people: List<QuietPerson>,
) {
    val selectedCount: Int get() = people.count { it.selected }
}

@Immutable
data class QuietFollowsUiState(
    val isChecking: Boolean = true,
    val checked: Int = 0,
    val total: Int = 0,
    /** The blocks that still have someone in them. */
    val groups: List<QuietGroup> = emptyList(),
    /** Everyone selected, across the blocks: what Move and Unfollow act on. */
    val selected: List<User> = emptyList(),
    val destination: QuietDestination = QuietDestination.NewList(""),
    /** What was done on this screen, oldest first, each with its own undo. */
    val outcomes: List<QuietOutcome> = emptyList(),
    val busy: Boolean = false,
    /** Follows no relay answered for: never listed as quiet, offered a retry instead. */
    val unreachable: Int = 0,
    /** Follows seen posting within the last [QUIET_AFTER_MONTHS] months. */
    val active: Int = 0,
    val keepFollowing: Boolean = false,
    val addPrivately: Boolean = true,
) {
    /** The people still listed, without the ones already moved or unfollowed. */
    val quietCount: Int get() = groups.sumOf { it.people.size }
}

private const val SECONDS_PER_MONTH = 2_629_746L // 30.44 days

/** How long someone has to be silent to be listed. */
internal const val QUIET_AFTER_MONTHS = 6

/** How long activity results gather before the screen hears of them. */
private const val ACTIVITY_FLUSH_MS = 200L

/**
 * Finds the follows who stopped posting and lets the user move them to a people list, or unfollow
 * them, with an undo per action.
 *
 * The UI calls the suspending actions inside `launchSigner`, which reports signer errors.
 */
@Stable
class QuietFollowsViewModel : ViewModel() {
    private lateinit var account: Account

    private data class State(
        val follows: Set<HexKey> = emptySet(),
        val activity: Map<HexKey, FollowActivity> = emptyMap(),
        val isChecking: Boolean = true,
        /** People whose selection differs from their block's default. */
        val toggled: Set<HexKey> = emptySet(),
        val destination: QuietDestination = QuietDestination.NewList(""),
        val outcomes: List<QuietOutcome> = emptyList(),
        val busy: Boolean = false,
        val keepFollowing: Boolean = false,
        val addPrivately: Boolean = true,
        val nextOutcomeId: Long = 0,
    )

    private val state = MutableStateFlow(State())
    private var checkJob: Job? = null

    /** Two moves to the same new list at once must make one list, not two. */
    private val creating = Mutex()
    private val createdLists = HashMap<String, String>()

    val uiState: StateFlow<QuietFollowsUiState> =
        state
            .map { it.toUi(TimeUtils.now()) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), QuietFollowsUiState())

    /**
     * People lists Move can target, refreshed as they change. The block list is a people list too,
     * but moving someone there blocks them: it is not offered.
     */
    lateinit var peopleLists: StateFlow<List<PeopleList>>
        private set

    /**
     * @param defaultListName the name of the list offered when the user has none of that name yet
     * ("Dormant", translated).
     */
    fun init(
        account: Account,
        defaultListName: String,
    ) {
        if (this::account.isInitialized) return
        this.account = account
        state.update { it.copy(destination = QuietDestination.NewList(defaultListName)) }

        val lists = account.followSets.uiListFlow
        peopleLists =
            lists
                .map { it.withoutBlockList() }
                .stateIn(viewModelScope, SharingStarted.Eagerly, lists.value.withoutBlockList())

        // Lists load after the screen opens, and one may be made elsewhere meanwhile: a list of
        // that name, once known, is where people go instead of a second one.
        viewModelScope.launch {
            peopleLists.collect { lists ->
                val match = lists.byTitle(defaultListName) ?: return@collect
                adopt(QuietDestination.NewList(defaultListName), QuietDestination.Existing(match.identifierTag, match.title))
            }
        }

        // The follow list may still be on its way when the screen opens, and changes as people are
        // moved or followed again: whoever is new to it is checked.
        viewModelScope.launch {
            account.kind3FollowList.flow.collect { kind3 ->
                val follows = kind3.authors
                val loaded = follows.isNotEmpty() || account.kind3FollowList.getFollowListEvent() != null
                val before = state.value
                state.update { it.copy(follows = follows) }
                if (!loaded) return@collect

                val unchecked = follows.filterTo(HashSet()) { it !in before.activity }
                when {
                    // Nothing asked yet: the first check, even of nobody, ends the waiting.
                    checkJob == null -> check(unchecked)

                    // Restarting a running check asks again only about who has no answer yet.
                    unchecked.any { it !in before.follows } -> check(unchecked)
                }
            }
        }
    }

    private fun List<PeopleList>.withoutBlockList() = filter { it.identifierTag != FollowSetEvent.BLOCK_LIST_D_TAG }

    private fun List<PeopleList>.byTitle(title: String) = firstOrNull { it.title.equals(title, ignoreCase = true) }

    /** Points Move at [made] if it was about to make [planned]. */
    private fun adopt(
        planned: QuietDestination.NewList,
        made: QuietDestination.Existing,
    ) = state.update {
        val d = it.destination
        if (d is QuietDestination.NewList && d.title.equals(planned.title, ignoreCase = true)) it.copy(destination = made) else it
    }

    /** The newest event the cache already holds by each of [authors]. */
    private fun cachedActivity(
        authors: Set<HexKey>,
        notAfter: Long,
    ): Map<HexKey, Long> {
        val newest = HashMap<HexKey, Long>()

        fun see(
            pubKey: HexKey,
            createdAt: Long,
        ) {
            if (pubKey !in authors || createdAt > notAfter) return
            val before = newest[pubKey]
            if (before == null || createdAt > before) newest[pubKey] = createdAt
        }
        account.cache.notes.forEach { _, note -> note.event?.let { see(it.pubKey, it.createdAt) } }
        account.cache.addressables.forEach { _, note -> note.event?.let { see(it.pubKey, it.createdAt) } }
        return newest
    }

    private fun check(authors: Set<HexKey>) {
        checkJob?.cancel()
        state.update { it.copy(isChecking = true, activity = it.activity - authors) }
        checkJob =
            viewModelScope.launch(Dispatchers.IO) {
                val now = TimeUtils.now()
                // Posting within the threshold means active: nothing more to learn about them.
                val activeSince = now - QUIET_AFTER_MONTHS * SECONDS_PER_MONTH

                // What the app already has settles most follows at once: the people in the
                // user's feed. Only the rest are asked about.
                val cached = cachedActivity(authors, now + 3600)
                val activeInCache = cached.filterValues { it >= activeSince }
                if (activeInCache.isNotEmpty()) {
                    state.update { s -> s.copy(activity = s.activity + activeInCache.mapValues { FollowActivity.Seen(it.value) }) }
                }
                val toAsk = authors - activeInCache.keys

                val relaysPerAuthor = HashMap<HexKey, MutableSet<NormalizedRelayUrl>>()
                account.followsPerRelay.value.forEach { (relay, relayAuthors) ->
                    relayAuthors.forEach { if (it in toAsk) relaysPerAuthor.getOrPut(it) { mutableSetOf() }.add(relay) }
                }
                val fallback = (account.indexRelays() + account.searchOnlyRelays()).take(6).toSet()

                // Hundreds of answers arrive in bursts: one screen update per burst, not per author.
                val updates = Channel<Pair<HexKey, FollowActivity>>(Channel.UNLIMITED)
                val flusher =
                    launch {
                        while (true) {
                            val first = updates.receiveCatching().getOrNull() ?: break
                            delay(ACTIVITY_FLUSH_MS)
                            val burst = HashMap<HexKey, FollowActivity>()
                            burst[first.first] = first.second
                            while (true) {
                                val next = updates.tryReceive().getOrNull() ?: break
                                burst[next.first] = next.second
                            }
                            state.update { it.copy(activity = it.activity + burst) }
                        }
                    }

                if (toAsk.isNotEmpty()) {
                    FollowActivityChecker(account.client).check(toAsk, relaysPerAuthor, fallback, activeSince) { author, activity ->
                        updates.trySend(author to activity.withCached(cached[author]))
                    }
                }
                updates.close()
                flusher.join()
                state.update { it.copy(isChecking = false) }
            }
    }

    /** Asks again about the follows no relay answered for. */
    fun retryUnreachable() {
        val unreachable =
            state.value.activity
                .filterValues { it is FollowActivity.Unreachable }
                .keys
        if (unreachable.isNotEmpty()) check(unreachable)
    }

    fun setKeepFollowing(keep: Boolean) = state.update { it.copy(keepFollowing = keep) }

    fun setAddPrivately(private: Boolean) = state.update { it.copy(addPrivately = private) }

    fun setDestination(destination: QuietDestination) = state.update { it.copy(destination = destination) }

    fun toggle(user: User) =
        state.update {
            val key = user.pubkeyHex
            it.copy(toggled = if (key in it.toggled) it.toggled - key else it.toggled + key)
        }

    /** Selects everyone in [group], or nobody when everyone already is. */
    fun toggleGroup(group: QuietGroup) =
        state.update {
            val select = group.people.any { p -> !p.selected }
            val default = group.bucket.selectedByDefault
            val keys = group.people.map { p -> p.user.pubkeyHex }
            // Selected is the default flipped by being toggled.
            it.copy(toggled = if (select == default) it.toggled - keys.toSet() else it.toggled + keys)
        }

    private suspend fun runBusy(action: suspend () -> Unit) {
        // Claimed in one step, so a double tap cannot start a second action.
        var claimed = false
        state.update {
            claimed = !it.busy
            if (claimed) it.copy(busy = true) else it
        }
        if (!claimed) return
        try {
            action()
        } finally {
            state.update { it.copy(busy = false) }
        }
    }

    /** Keeps what [build] makes, under a fresh id, as the latest action. */
    private fun record(build: (id: Long) -> QuietOutcome) =
        state.update {
            it.copy(outcomes = it.outcomes + build(it.nextOutcomeId), nextOutcomeId = it.nextOutcomeId + 1)
        }

    /** Unfollows [users] and returns their kind 3 entries, read first so undo can restore them. */
    private suspend fun unfollowKeepingContacts(users: List<User>): List<ContactTag> {
        val contacts = account.kind3FollowList.contactsOf(users)
        account.unfollow(users)
        return contacts
    }

    /** Unfollows [users], the people selected on screen. */
    suspend fun unfollow(users: List<User>) {
        if (users.isEmpty()) return
        runBusy {
            val contacts = unfollowKeepingContacts(users)
            record { id -> QuietOutcome.Unfollowed(id, users, contacts) }
        }
    }

    /** Moves [users], the people selected on screen, to the destination; unfollows them unless kept. */
    suspend fun move(users: List<User>) {
        if (users.isEmpty()) return
        runBusy {
            val current = state.value
            val destination = current.destination
            val (dTag, added) =
                when (destination) {
                    is QuietDestination.Existing -> {
                        destination.dTag to account.addUsersToPeopleList(users, destination.dTag, current.addPrivately)
                    }

                    is QuietDestination.NewList -> {
                        creating.withLock {
                            // A list of that name made here, or already there (typed again, or
                            // loaded since), gets the people instead of a second list.
                            val made = createdLists[destination.title.lowercase()] ?: peopleLists.value.byTitle(destination.title)?.identifierTag
                            if (made != null) {
                                made to account.addUsersToPeopleList(users, made, current.addPrivately)
                            } else {
                                val dTag = account.createPeopleListWith(destination.title, users, current.addPrivately)
                                createdLists[destination.title.lowercase()] = dTag
                                // The list exists now: the next move adds to it, even if this one's
                                // unfollow below fails.
                                adopt(destination, QuietDestination.Existing(dTag, destination.title))
                                dTag to users
                            }
                        }
                    }
                }

            val contacts =
                if (current.keepFollowing) {
                    emptyList()
                } else {
                    try {
                        unfollowKeepingContacts(users)
                    } catch (e: Throwable) {
                        // The list already holds them: that half is kept as done, still
                        // followed, so Undo can take them out of it again.
                        record { id -> QuietOutcome.Moved(id, users, dTag, destination.title, added, emptyList(), unfollowed = false) }
                        throw e
                    }
                }
            record { id ->
                QuietOutcome.Moved(id, users, dTag, destination.title, added, contacts, unfollowed = !current.keepFollowing)
            }
        }
    }

    suspend fun undo(outcome: QuietOutcome) {
        if (state.value.outcomes.none { it.id == outcome.id }) return
        runBusy {
            if (outcome is QuietOutcome.Moved && outcome.addedToList.isNotEmpty()) {
                account.removeUsersFromPeopleList(outcome.addedToList, outcome.dTag)
            }
            if (outcome.unfollowedContacts.isNotEmpty()) account.followContacts(outcome.unfollowedContacts)
            state.update { s -> s.copy(outcomes = s.outcomes.filter { it.id != outcome.id }) }
        }
    }

    private fun State.toUi(now: Long): QuietFollowsUiState {
        val handled = HashSet<HexKey>()
        outcomes.forEach { o -> o.users.forEach { handled.add(it.pubkeyHex) } }
        val people = HashMap<QuietBucket, MutableList<QuietPerson>>()
        var active = 0

        for (author in follows) {
            if (author in handled) continue
            val a = activity[author]
            val bucket =
                when (a) {
                    is FollowActivity.Seen -> {
                        val quiet = quietBucketFor(a.lastEventAt, now)
                        if (quiet == null) {
                            active++
                            continue
                        }
                        quiet
                    }

                    FollowActivity.NothingFound -> {
                        QuietBucket.NO_POSTS_FOUND
                    }

                    else -> {
                        continue
                    }
                }
            val user = account.cache.getOrCreateUser(author)
            val selected = bucket.selectedByDefault != (author in toggled)
            people.getOrPut(bucket) { mutableListOf() }.add(QuietPerson(user, (a as? FollowActivity.Seen)?.lastEventAt, selected))
        }

        val groups =
            QuietBucket.entries.mapNotNull { bucket ->
                val members = people[bucket] ?: return@mapNotNull null
                QuietGroup(bucket, members.sortedWith(compareBy<QuietPerson> { it.lastEventAt ?: 0 }.thenBy { it.user.pubkeyHex }))
            }

        return QuietFollowsUiState(
            isChecking = isChecking,
            checked = follows.count { it in activity },
            total = follows.size,
            groups = groups,
            selected = groups.flatMap { g -> g.people.filter { it.selected }.map { it.user } },
            destination = destination,
            outcomes = outcomes,
            busy = busy,
            unreachable = activity.count { it.value is FollowActivity.Unreachable },
            active = active,
            keepFollowing = keepFollowing,
            addPrivately = addPrivately,
        )
    }
}

/** [this], told also of the newest event the cache held, signed at [cachedAt]. */
private fun FollowActivity.withCached(cachedAt: Long?): FollowActivity =
    when {
        cachedAt == null -> this
        this is FollowActivity.Seen -> if (cachedAt > lastEventAt) FollowActivity.Seen(cachedAt) else this
        this is FollowActivity.NothingFound -> FollowActivity.Seen(cachedAt)
        else -> this
    }

/** The block someone silent since [lastEventAt] falls in, or null if they posted recently. */
internal fun quietBucketFor(
    lastEventAt: Long,
    now: Long,
): QuietBucket? {
    val months = (now - lastEventAt) / SECONDS_PER_MONTH
    return when {
        months < QUIET_AFTER_MONTHS -> null
        months >= 24 -> QuietBucket.OVER_TWO_YEARS
        months >= 12 -> QuietBucket.ONE_TO_TWO_YEARS
        else -> QuietBucket.SIX_TO_TWELVE_MONTHS
    }
}
