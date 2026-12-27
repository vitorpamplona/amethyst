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
package com.vitorpamplona.amethyst.commons.model.nip51Lists

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEntries
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hasMoreHashtagsThan
import com.vitorpamplona.quartz.nip10Notes.threadRootIdOrSelf
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.EventTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.HashtagTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class HiddenUsersState(
    val muteList: StateFlow<List<MuteTag>>,
    val blockList: StateFlow<List<MuteTag>>,
    /** The subscribed mute sets, in subscription list order; only the rows whose state applies hide anything. */
    val subscribedMuteSets: StateFlow<List<SubscribedMuteSet>>,
    val scope: CoroutineScope,
    val settings: AccountSettings,
) {
    private val myPubKey = settings.keyPair.pubKey.toHexKey()

    var transientHiddenUsers: MutableStateFlow<Set<String>> = MutableStateFlow(setOf())

    /**
     * Users this device is muting right now. They are hidden from the tap on, while the mute list
     * is decrypted, edited, encrypted and signed (seconds with a remote signer), and stay hidden
     * until the signed list names them, or come back if the mute fails. Kept apart from
     * [transientHiddenUsers], which counts as spam on the settings screen.
     */
    val pendingHiddenUsers: MutableStateFlow<Set<String>> = MutableStateFlow(setOf())

    /**
     * The ids of the user's own notes whose deletion is being signed. They leave the screen on the
     * tap and come back if the deletion fails; a signed deletion removes them from the cache.
     */
    val pendingDeletedNotes: MutableStateFlow<Set<String>> = MutableStateFlow(setOf())

    /**
     * Users this device is unmuting or unblocking right now: shown from the tap on, while both lists
     * are edited and signed, until neither names them, or hidden again if that fails.
     */
    val pendingShownUsers: MutableStateFlow<Set<String>> = MutableStateFlow(setOf())

    /** The hides and shows being signed: they change who is hidden, so they rebuild the big sets. */
    private class PendingUsers(
        val pendingHiddenUsers: Set<String>,
        val pendingShownUsers: Set<String>,
    )

    private fun pendingUsersNow() = PendingUsers(pendingHiddenUsers.value, pendingShownUsers.value)

    private val pendingUsers = combine(pendingHiddenUsers, pendingShownUsers, ::PendingUsers)

    private fun assembleBaseHiddenUsers(
        blockList: List<MuteTag>,
        muteList: List<MuteTag>,
        pending: PendingUsers,
        lists: AppliedMuteSets,
        showSensitiveContent: Boolean?,
        maxHashtagLimit: Int,
    ): LiveHiddenUsers =
        liveHiddenUsers(
            blockList = blockList,
            muteList = muteList,
            listWords = lists.words,
            listEntries = lists.entries,
            myPubKey = myPubKey,
            showSensitiveContent = showSensitiveContent,
            maxHashtagLimit = maxHashtagLimit,
            pendingHiddenUsers = pending.pendingHiddenUsers,
            pendingShownUsers = pending.pendingShownUsers,
            matcher = ::matcherFor,
        )

    /** What the subscribed sets that apply hide, over every such set. */
    private data class AppliedMuteSets(
        val words: Set<String>,
        val entries: MuteSetEntries,
    )

    private fun appliedMuteSets(sets: List<SubscribedMuteSet>) = AppliedMuteSets(appliedListWords(sets), appliedListEntries(sets))

    // Only what they hide: a set version that changes its title alone must not rebuild the hidden users.
    private val appliedMuteSetsFlow = subscribedMuteSets.map(::appliedMuteSets).distinctUntilChanged()

    // Paired so the five-flow combine below takes all six inputs.
    private val securitySettingsFlow =
        combine(
            settings.syncedSettings.security.showSensitiveContent,
            settings.syncedSettings.security.maxHashtagLimit,
            ::Pair,
        )

    private class BuiltMatcher(
        val ownWords: Set<String>,
        val listWords: Set<String>,
        val matcher: HiddenWordsMatcher,
    )

    // Reuse the matcher while the words stay the same instead of building it again. The same
    // instance also keeps the profiles' remembered results and lets equal values compare equal.
    // Only the base flow below reaches it, through assembleBaseHiddenUsers, one emission at a time.
    private var lastMatcher: BuiltMatcher? = null

    private fun matcherFor(
        ownWords: Set<String>,
        listWords: Set<String>,
    ): HiddenWordsMatcher {
        lastMatcher?.let { if (it.listWords == listWords && it.ownWords == ownWords) return it.matcher }
        return HiddenWordsMatcher.of(ownWords, listWords).also { lastMatcher = BuiltMatcher(ownWords, listWords, it) }
    }

    private fun baseNow() =
        assembleBaseHiddenUsers(
            blockList.value,
            muteList.value,
            pendingUsersNow(),
            appliedMuteSets(subscribedMuteSets.value),
            settings.syncedSettings.security.showSensitiveContent.value,
            settings.syncedSettings.security.maxHashtagLimit.value,
        )

    /**
     * Who the lists and settings hide: the big sets (a 5,000-person mute list, the subscribed mute
     * sets). Rebuilt only when those change, not for each spam flag, so the sets keep their identity
     * across flags and comparing two values of [flow] stops at `===`.
     */
    private val baseFlow =
        combine(
            blockList,
            muteList,
            pendingUsers,
            appliedMuteSetsFlow,
            securitySettingsFlow,
        ) { blockList, muteList, pending, lists, (showSensitiveContent, maxHashtagLimit) ->
            assembleBaseHiddenUsers(blockList, muteList, pending, lists, showSensitiveContent, maxHashtagLimit)
        }

    private class SpammerHashes(
        val spammers: Set<String>,
        val hashes: Set<Int>,
    )

    // Only the flow below reaches it, one emission at a time.
    private var lastSpammerHashes = SpammerHashes(emptySet(), emptySet())

    private fun spammerHashes(spammers: Set<String>): Set<Int> {
        val last = lastSpammerHashes
        if (last.spammers === spammers) return last.hashes
        return spammers.mapTo(HashSet()) { it.hashCode() }.also { lastSpammerHashes = SpammerHashes(spammers, it) }
    }

    /** Lays what only this device knows, the spam flags and deletions being signed, over [base]. A copy of a few fields. */
    private fun withLocal(
        base: LiveHiddenUsers,
        spammers: Set<String>,
        pendingDeletedNotes: Set<String>,
    ): LiveHiddenUsers =
        if (spammers.isEmpty() && pendingDeletedNotes.isEmpty()) {
            base
        } else {
            base.copy(
                spammersHashCodes = spammerHashes(spammers),
                spammers = spammers,
                pendingDeletedNotes = pendingDeletedNotes,
            )
        }

    val flow: StateFlow<LiveHiddenUsers> =
        combine(baseFlow, transientHiddenUsers, pendingDeletedNotes, ::withLocal)
            .onStart { emit(withLocal(baseNow(), transientHiddenUsers.value, pendingDeletedNotes.value)) }
            .flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                LiveHiddenUsers(
                    showSensitiveContent = null,
                    hiddenWordsMatcher = HiddenWordsMatcher.EMPTY,
                    hiddenUsersHashCodes = emptySet(),
                    spammersHashCodes = emptySet(),
                    hiddenUsers = emptySet(),
                    spammers = emptySet(),
                    hiddenWords = emptySet(),
                ),
            )

    fun resetTransientUsers() {
        transientHiddenUsers.update {
            emptySet()
        }
    }

    fun showUser(pubkeyHex: HexKey) {
        transientHiddenUsers.update { it - pubkeyHex }
    }

    fun hideUser(pubkeyHex: HexKey) {
        transientHiddenUsers.update { it + pubkeyHex }
    }

    /** Hides all of [pubkeyHexes] in one update: one copy of the set and one new value, not one per user. */
    fun hideUsers(pubkeyHexes: Collection<HexKey>) {
        if (pubkeyHexes.isEmpty()) return
        transientHiddenUsers.update { it + pubkeyHexes }
    }

    fun isHidden(pubkeyHex: HexKey) = pubkeyHex in transientHiddenUsers.value

    /**
     * Users cleared of spam that this session knows of: the filter must not flag them again. Set
     * from the tap on, before the mark on their contact card is signed, and for an account that
     * can't sign one.
     */
    private val notSpamUsers = MutableStateFlow<Set<String>>(emptySet())

    /** Shows [pubkeyHex] and keeps the spam filter from flagging them again. */
    fun markNotSpam(pubkeyHex: HexKey) {
        notSpamUsers.update { it + pubkeyHex }
        showUser(pubkeyHex)
    }

    fun isNotSpam(pubkeyHex: HexKey) = pubkeyHex in notSpamUsers.value

    /** Hides [pubkeyHex] at once, while a mute of them is being signed. */
    fun beginHide(pubkeyHex: HexKey) {
        pendingHiddenUsers.update { it + pubkeyHex }
    }

    /** Ends what [beginHide] started: the mute list names them now, or the mute failed. */
    fun endHide(pubkeyHex: HexKey) {
        pendingHiddenUsers.update { it - pubkeyHex }
    }

    /** Shows [pubkeyHex] at once, while an unmute or unblock of them is being signed. */
    fun beginShow(pubkeyHex: HexKey) {
        pendingShownUsers.update { it + pubkeyHex }
    }

    /** Ends what [beginShow] started: neither list names them now, or the change failed. */
    fun endShow(pubkeyHex: HexKey) {
        pendingShownUsers.update { it - pubkeyHex }
    }

    /** Suspends until neither the decrypted mute list nor the block list names [pubkeyHex]. */
    suspend fun awaitShown(pubkeyHex: HexKey) {
        combine(muteList, blockList) { mute, block -> (mute + block).none { it is UserTag && it.pubKey == pubkeyHex } }.first { it }
    }

    /** Takes [noteIds] off the screen at once, while their deletion is being signed. */
    fun beginDelete(noteIds: Collection<String>) {
        if (noteIds.isNotEmpty()) pendingDeletedNotes.update { it + noteIds }
    }

    /** Ends what [beginDelete] started: the deletion failed, so the notes come back. */
    fun endDelete(noteIds: Collection<String>) {
        if (noteIds.isNotEmpty()) pendingDeletedNotes.update { it - noteIds.toSet() }
    }

    /** Suspends until the decrypted mute list names [pubkeyHex]. */
    suspend fun awaitMuted(pubkeyHex: HexKey) {
        muteList.first { list -> list.any { it is UserTag && it.pubKey == pubkeyHex } }
    }

    companion object {
        /**
         * Who and what [blockList] and [muteList] hide, with this device's [transientHiddenUsers]
         * (spam) and the hides, shows and deletions being signed. The app's hidden users, and
         * `amy`'s for its feed and thread over the same lists. [listWords] and [listEntries] are
         * what the subscribed mute sets add; they can't hide [myPubKey], the account itself.
         */
        fun liveHiddenUsers(
            blockList: List<MuteTag>,
            muteList: List<MuteTag>,
            listWords: Set<String> = emptySet(),
            listEntries: MuteSetEntries = MuteSetEntries.EMPTY,
            myPubKey: HexKey? = null,
            showSensitiveContent: Boolean? = null,
            maxHashtagLimit: Int = DEFAULT_MAX_HASHTAG_LIMIT,
            transientHiddenUsers: Set<String> = emptySet(),
            pendingHiddenUsers: Set<String> = emptySet(),
            pendingShownUsers: Set<String> = emptySet(),
            pendingDeletedNotes: Set<String> = emptySet(),
            matcher: (Set<String>, Set<String>) -> HiddenWordsMatcher = HiddenWordsMatcher::of,
        ): LiveHiddenUsers {
            val hiddenUsers =
                blockList.mapNotNullTo(mutableSetOf()) { if (it is UserTag) it.pubKey else null } +
                    muteList.mapNotNull { if (it is UserTag) it.pubKey else null } +
                    pendingHiddenUsers -
                    pendingShownUsers
            val hiddenWords = blockList.mapNotNullTo(mutableSetOf()) { if (it is WordTag) it.word else null } + muteList.mapNotNull { if (it is WordTag) it.word else null }
            val hiddenHashtags = blockList.mapNotNullTo(mutableSetOf()) { if (it is HashtagTag) it.hashtag.lowercase() else null } + muteList.mapNotNull { if (it is HashtagTag) it.hashtag.lowercase() else null }
            val mutedThreads = muteList.mapNotNullTo(mutableSetOf()) { if (it is EventTag) it.eventId else null }

            // Only what the lists add: an entry the account also has is its own. A list can't hide the
            // account from itself, and an unmute being signed shows someone a list names too.
            val added =
                if (listEntries.isEmpty()) {
                    MuteSetEntries.EMPTY
                } else {
                    MuteSetEntries(
                        users = listEntries.users - hiddenUsers - setOfNotNull(myPubKey) - pendingShownUsers,
                        hashtags = listEntries.hashtags - hiddenHashtags,
                        threads = listEntries.threads - mutedThreads,
                    )
                }
            val allHiddenUsers = hiddenUsers + added.users

            return LiveHiddenUsers(
                showSensitiveContent = showSensitiveContent,
                hiddenWordsMatcher = matcher(hiddenWords, listWords),
                hiddenUsersHashCodes = allHiddenUsers.mapTo(HashSet()) { it.hashCode() },
                spammersHashCodes = transientHiddenUsers.mapTo(HashSet()) { it.hashCode() },
                hiddenUsers = allHiddenUsers,
                spammers = transientHiddenUsers,
                hiddenWords = hiddenWords,
                hiddenHashtags = hiddenHashtags + added.hashtags,
                maxHashtagLimit = maxHashtagLimit,
                mutedThreads = mutedThreads + added.threads,
                listWords = listWords,
                listEntries = added,
                pendingDeletedNotes = pendingDeletedNotes,
            )
        }

        /**
         * Whether [hidden] hides [note] the way `Account.isAcceptable` does for its mute and block
         * lists: a hidden or spamming author, a muted thread, a note being deleted, or more
         * hashtags than the limit. For a caller without an Account (`amy notes thread`).
         */
        fun hides(
            hidden: LiveHiddenUsers,
            note: Note,
        ): Boolean {
            val event = note.event
            val author = event?.pubKey ?: note.author?.pubkeyHex
            if (author != null && (author in hidden.hiddenUsers || author in hidden.spammers)) return true
            if (note.idHex in hidden.pendingDeletedNotes) return true
            if (event == null) return false
            if (hidden.mutedThreads.isNotEmpty() && event.threadRootIdOrSelf() in hidden.mutedThreads) return true
            return hidden.maxHashtagLimit > 0 && event.hasMoreHashtagsThan(hidden.maxHashtagLimit)
        }

        /** The security setting's default: notes with more hashtags than this are hidden. */
        const val DEFAULT_MAX_HASHTAG_LIMIT = 8

        /** The words of the [sets] whose state applies, in their order. */
        fun appliedListWords(sets: List<SubscribedMuteSet>): Set<String> {
            val words = LinkedHashSet<String>()
            sets.forEach { words.addAll(it.appliedWords) }
            return words
        }

        /** The people, hashtags and threads of the [sets] whose state applies. */
        fun appliedListEntries(sets: List<SubscribedMuteSet>): MuteSetEntries = sets.fold(MuteSetEntries.EMPTY) { all, set -> all + set.appliedEntries }
    }
}
