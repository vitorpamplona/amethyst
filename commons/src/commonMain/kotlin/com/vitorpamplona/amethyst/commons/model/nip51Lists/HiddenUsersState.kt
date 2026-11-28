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
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.EventTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.HashtagTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import com.vitorpamplona.quartz.utils.DualCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
    var transientHiddenUsers: MutableStateFlow<Set<String>> = MutableStateFlow(setOf())

    private fun assembleLiveHiddenUsers(
        blockList: List<MuteTag>,
        muteList: List<MuteTag>,
        transientHiddenUsers: Set<String>,
        listWords: Set<String>,
        showSensitiveContent: Boolean?,
        maxHashtagLimit: Int,
    ): LiveHiddenUsers {
        val hiddenUsers = blockList.mapNotNullTo(mutableSetOf()) { if (it is UserTag) it.pubKey else null } + muteList.mapNotNull { if (it is UserTag) it.pubKey else null }
        val hiddenWords = blockList.mapNotNullTo(mutableSetOf()) { if (it is WordTag) it.word else null } + muteList.mapNotNull { if (it is WordTag) it.word else null }
        val hiddenHashtags = blockList.mapNotNullTo(mutableSetOf()) { if (it is HashtagTag) it.hashtag.lowercase() else null } + muteList.mapNotNull { if (it is HashtagTag) it.hashtag.lowercase() else null }
        val mutedThreads = muteList.mapNotNullTo(mutableSetOf()) { if (it is EventTag) it.eventId else null }

        return LiveHiddenUsers(
            showSensitiveContent = showSensitiveContent,
            hiddenWordsMatcher = matcherFor(hiddenWords, listWords),
            hiddenUsersHashCodes = hiddenUsers.mapTo(HashSet()) { it.hashCode() },
            spammersHashCodes = transientHiddenUsers.mapTo(HashSet()) { it.hashCode() },
            hiddenUsers = hiddenUsers,
            spammers = transientHiddenUsers,
            hiddenWords = hiddenWords,
            hiddenHashtags = hiddenHashtags,
            maxHashtagLimit = maxHashtagLimit,
            mutedThreads = mutedThreads,
            listWords = listWords,
        )
    }

    // Only the words: a set version that changes its title alone must not rebuild the hidden users.
    private val appliedListWordsFlow = subscribedMuteSets.map(::appliedListWords).distinctUntilChanged()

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

    // Spam detection changes the transient users about once a second while a busy feed loads:
    // reuse the matcher while the words stay the same instead of building it again. The same
    // instance also keeps the profiles' remembered results and lets equal values compare equal.
    // Only the flow below reaches it, through assembleLiveHiddenUsers, one emission at a time.
    private var lastMatcher: BuiltMatcher? = null

    private fun matcherFor(
        ownWords: Set<String>,
        listWords: Set<String>,
    ): HiddenWordsMatcher {
        lastMatcher?.let { if (it.listWords == listWords && it.ownWords == ownWords) return it.matcher }
        return HiddenWordsMatcher.of(ownWords, listWords).also { lastMatcher = BuiltMatcher(ownWords, listWords, it) }
    }

    val flow: StateFlow<LiveHiddenUsers> =
        combine(
            blockList,
            muteList,
            transientHiddenUsers,
            appliedListWordsFlow,
            securitySettingsFlow,
        ) { blockList, muteList, transientHiddenUsers, listWords, (showSensitiveContent, maxHashtagLimit) ->
            assembleLiveHiddenUsers(blockList, muteList, transientHiddenUsers, listWords, showSensitiveContent, maxHashtagLimit)
        }.onStart {
            emit(
                assembleLiveHiddenUsers(
                    blockList.value,
                    muteList.value,
                    transientHiddenUsers.value,
                    appliedListWords(subscribedMuteSets.value),
                    settings.syncedSettings.security.showSensitiveContent.value,
                    settings.syncedSettings.security.maxHashtagLimit.value,
                ),
            )
        }.flowOn(Dispatchers.IO)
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

    fun isHidden(pubkeyHex: HexKey) = pubkeyHex in transientHiddenUsers.value

    companion object {
        /** The words of the [sets] whose state applies, in their order. */
        fun appliedListWords(sets: List<SubscribedMuteSet>): Set<String> {
            val words = LinkedHashSet<String>()
            sets.forEach { words.addAll(it.appliedWords) }
            return words
        }

        /**
         * The terms [HiddenWordsMatcher] is built from, for [ownWords] and then [listWords]: one
         * per lowercased word, so a word that differs only in case between two sources is matched
         * once, with the cases of its first spelling.
         */
        fun matcherTerms(
            ownWords: Set<String>,
            listWords: Set<String>,
        ): List<DualCase> {
            val seen = HashSet<String>(ownWords.size + listWords.size)
            val terms = ArrayList<DualCase>(ownWords.size + listWords.size)
            val add = { word: String ->
                val lowercase = word.lowercase()
                if (seen.add(lowercase)) terms.add(DualCase(lowercase, word.uppercase()))
            }
            ownWords.forEach(add)
            listWords.forEach(add)
            return terms
        }
    }
}
