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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.metadata.UserMetadata
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The hidden-note placeholder names a subscribed list only when one of its words is the reason the
 * note is hidden, and nothing else (a block, a muted thread or hashtag, sensitive content, an own
 * word) hides it too.
 */
class HiddenWordSourceTest {
    private val author = "a".repeat(64)
    private val curator = "c".repeat(64)
    private val rootId = "1".repeat(64)
    private var nextId = 0

    private fun set(
        dTag: String,
        vararg words: String,
        title: String = dTag,
        state: SubscribedMuteSet.State = SubscribedMuteSet.State.Loaded,
    ) = SubscribedMuteSet(
        address = Address(MuteSetEvent.KIND, curator, dTag),
        relayHint = null,
        title = title,
        description = null,
        words = words.toList(),
        rawWordCount = words.size,
        createdAt = 1L,
        state = state,
    )

    private val spam = set("spam", "airdrop", "giveaway")
    private val phishing = set("phishing", "claim-now", "giveaway")
    private val sets = listOf(spam, phishing)

    /** What [HiddenUsersState] would build from [ownWords] and [subscribedSets]. */
    private fun choices(
        ownWords: Set<String> = emptySet(),
        subscribedSets: List<SubscribedMuteSet> = sets,
    ): LiveHiddenUsers {
        val listWords = HiddenUsersState.appliedListWords(subscribedSets)
        return LiveHiddenUsers(
            showSensitiveContent = null,
            hiddenWordsCase = HiddenUsersState.matcherTerms(ownWords, listWords),
            hiddenUsersHashCodes = emptySet(),
            spammersHashCodes = emptySet(),
            hiddenWords = ownWords,
            listWords = listWords,
        )
    }

    private fun note(
        content: String = "hello",
        tags: Array<Array<String>> = emptyArray(),
        pubKey: String = author,
        profileAbout: String? = null,
    ): Note {
        val id = (nextId++).toString().padStart(64, '0')
        return Note(id).also { note ->
            note.event = TextNoteEvent(id, pubKey, 1_700_000_000L, tags, content, "sig")
            if (profileAbout != null) note.author = user(pubKey, profileAbout)
        }
    }

    private fun user(
        pubKey: String,
        about: String,
    ) = User(pubKey) { Note(it.toValue()) }.also {
        it.updateUserInfo(
            UserMetadata().apply { this.about = about },
            MetadataEvent("meta-$pubKey", pubKey, 0L, emptyArray(), "{}", "sig"),
        )
    }

    private fun repostOf(target: Note): Note {
        val id = (nextId++).toString().padStart(64, '0')
        return Note(id).also {
            it.event = RepostEvent(id, "b".repeat(64), 1_700_000_000L, arrayOf(arrayOf("e", target.idHex)), "", "sig")
            it.replyTo = listOf(target)
        }
    }

    // --- Only a list word hides it ---

    @Test
    fun aListWordAloneNamesItsSetAndTheWord() = assertEquals(HiddenWordSource(spam, "airdrop"), note("free AIRDROP today").hiddenWordSource(choices(), sets))

    @Test
    fun whenTwoSetsMatchTheFirstInListOrderIsNamed() {
        assertEquals(HiddenWordSource(spam, "giveaway"), note("a giveaway").hiddenWordSource(choices(), sets))
        assertEquals(HiddenWordSource(phishing, "giveaway"), note("a giveaway").hiddenWordSource(choices(subscribedSets = sets.reversed()), sets.reversed()))
    }

    @Test
    fun aWordOnlyInAHashtagIsStillAttributed() = assertEquals(HiddenWordSource(phishing, "claim-now"), note(tags = arrayOf(arrayOf("t", "claim-now"))).hiddenWordSource(choices(), sets))

    @Test
    fun aWordOnlyInTheAuthorsProfileIsStillAttributed() = assertEquals(HiddenWordSource(spam, "airdrop"), note(profileAbout = "daily airdrop alerts").hiddenWordSource(choices(), sets))

    @Test
    fun aRepostOfANoteAListHidNamesThatList() = assertEquals(HiddenWordSource(spam, "airdrop"), repostOf(note("airdrop")).hiddenWordSource(choices(), sets))

    // --- Something else hides it ---

    @Test
    fun aBlockedAuthorIsTheReason() {
        val blocked = choices().copy(hiddenUsersHashCodes = setOf(author.hashCode()), hiddenUsers = setOf(author))
        assertNull(note("airdrop").hiddenWordSource(blocked, sets))
    }

    @Test
    fun aSpammerIsTheReason() {
        val flagged = choices().copy(spammersHashCodes = setOf(author.hashCode()), spammers = setOf(author))
        assertNull(note("airdrop").hiddenWordSource(flagged, sets))
    }

    @Test
    fun aMutedThreadIsTheReason() = assertNull(note("airdrop", arrayOf(arrayOf("e", rootId, "", "root"))).hiddenWordSource(choices().copy(mutedThreads = setOf(rootId)), sets))

    @Test
    fun aMutedHashtagIsTheReason() = assertNull(note("airdrop", arrayOf(arrayOf("t", "crypto"))).hiddenWordSource(choices().copy(hiddenHashtags = setOf("crypto")), sets))

    @Test
    fun hiddenSensitiveContentIsTheReason() = assertNull(note("airdrop", arrayOf(arrayOf("content-warning", "nsfw"))).hiddenWordSource(choices().copy(showSensitiveContent = false), sets))

    @Test
    fun anOwnWordBeatsAListWord() {
        assertNull(note("airdrop and moon").hiddenWordSource(choices(ownWords = setOf("Moon")), sets))
        assertNull(note("airdrop").hiddenWordSource(choices(ownWords = setOf("airdrop")), sets), "a word in both is the account's own")
    }

    @Test
    fun aRepostOfANoteByABlockedAuthorIsNotBlamedOnAList() {
        val blocked = choices().copy(hiddenUsersHashCodes = setOf(author.hashCode()), hiddenUsers = setOf(author))
        assertNull(repostOf(note("airdrop")).hiddenWordSource(blocked, sets))
    }

    // --- Nothing hides it ---

    @Test
    fun aNoteThatIsNotHiddenHasNoSource() = assertNull(note("good morning").hiddenWordSource(choices(), sets))

    @Test
    fun aSetThatDoesNotApplyIsNeverNamed() {
        val notApplied = listOf(set("gone", "airdrop", state = SubscribedMuteSet.State.Unavailable), set("big", "airdrop", state = SubscribedMuteSet.State.OverLimit))
        assertNull(note("airdrop").hiddenWordSource(choices(subscribedSets = notApplied), notApplied))
    }

    // --- Consistency with isHiddenFor ---

    @Test
    fun aSourceIsNamedOnlyForANoteThatIsHidden() {
        val blockedAuthor = "d".repeat(64)
        val base = choices(ownWords = setOf("moon"))
        val all =
            base.copy(
                hiddenUsersHashCodes = setOf(blockedAuthor.hashCode()),
                hiddenUsers = setOf(blockedAuthor),
                mutedThreads = setOf(rootId),
                hiddenHashtags = setOf("crypto"),
                showSensitiveContent = false,
            )
        val notes =
            listOf(
                note("good morning"),
                note("airdrop"),
                note("moon"),
                note("airdrop moon"),
                note("airdrop", pubKey = blockedAuthor),
                note("airdrop", arrayOf(arrayOf("e", rootId, "", "root"))),
                note("airdrop", arrayOf(arrayOf("t", "crypto"))),
                note("airdrop", arrayOf(arrayOf("content-warning", ""))),
                note(tags = arrayOf(arrayOf("t", "giveaway"))),
                note(profileAbout = "claim-now"),
                note(profileAbout = "nothing to see"),
                repostOf(note("airdrop")),
                repostOf(note("good morning")),
                repostOf(note("airdrop", pubKey = blockedAuthor)),
            )

        listOf(base, all).forEach { choices ->
            notes.forEach { note ->
                val source = note.hiddenWordSource(choices, sets)
                if (source != null) assertTrue(note.isHiddenFor(choices), "${note.event?.content} is named but not hidden")
            }
        }
        // The table exercises both answers.
        assertTrue(notes.any { it.hiddenWordSource(all, sets) != null })
        assertFalse(notes.all { it.hiddenWordSource(base, sets) != null })
    }
}
