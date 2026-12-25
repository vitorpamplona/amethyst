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
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenWordsMatcher
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The hidden-note placeholder names a subscribed list only when one of its words is the reason the
 * note is hidden, and nothing else (a block, a muted thread or hashtag, sensitive content, an own
 * word) hides it too.
 */
class HiddenWordSourceTest {
    private val author = "a".repeat(64)
    private val rootId = "1".repeat(64)
    private var lastId = 0

    private fun nextId() = (lastId++).toString().padStart(64, '0')

    private val spam = subscribedSet("spam", "airdrop", "giveaway")
    private val phishing = subscribedSet("phishing", "claim-now", "giveaway")
    private val sets = listOf(spam, phishing)

    /** What [HiddenUsersState] would build from [ownWords] and [subscribedSets]. */
    private fun choices(
        ownWords: Set<String> = emptySet(),
        subscribedSets: List<SubscribedMuteSet> = sets,
    ): LiveHiddenUsers {
        val listWords = HiddenUsersState.appliedListWords(subscribedSets)
        return LiveHiddenUsers(
            showSensitiveContent = null,
            hiddenWordsMatcher = HiddenWordsMatcher.of(ownWords, listWords),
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
        val id = nextId()
        return Note(id).also { note ->
            note.event = TextNoteEvent(id, pubKey, 1_700_000_000L, tags, content, "sig")
            if (profileAbout != null) note.author = userWithAbout(pubKey, profileAbout)
        }
    }

    private fun repostOf(target: Note): Note {
        val id = nextId()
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

    private val authorBlocked get() = choices().copy(hiddenUsersHashCodes = setOf(author.hashCode()), hiddenUsers = setOf(author))

    @Test
    fun aBlockedAuthorIsTheReason() = assertNull(note("airdrop").hiddenWordSource(authorBlocked, sets))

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
    fun aRepostOfANoteByABlockedAuthorIsNotBlamedOnAList() = assertNull(repostOf(note("airdrop")).hiddenWordSource(authorBlocked, sets))

    // --- Nothing hides it ---

    @Test
    fun aNoteThatIsNotHiddenHasNoSource() = assertNull(note("good morning").hiddenWordSource(choices(), sets))

    @Test
    fun aSetThatDoesNotApplyIsNeverNamed() {
        val notApplied = listOf(subscribedSet("gone", "airdrop", state = SubscribedMuteSet.State.Unavailable), subscribedSet("big", "airdrop", state = SubscribedMuteSet.State.OverLimit))
        assertNull(note("airdrop").hiddenWordSource(choices(subscribedSets = notApplied), notApplied))
    }

    // --- Consistency with isHiddenFor ---

    @Test
    fun aSourceIsNamedOnlyForANoteThatIsHidden() {
        val blockedAuthor = "d".repeat(64)
        val ownWordOnly = choices(ownWords = setOf("moon"))
        val everyReason =
            ownWordOnly.copy(
                hiddenUsersHashCodes = setOf(blockedAuthor.hashCode()),
                hiddenUsers = setOf(blockedAuthor),
                mutedThreads = setOf(rootId),
                hiddenHashtags = setOf("crypto"),
                showSensitiveContent = false,
            )

        /** A note, and whether a list is named for it with only an own word set, and with every reason set. */
        class Row(
            val label: String,
            val note: Note,
            val namedWithOwnWordOnly: Boolean,
            val namedWithEveryReason: Boolean,
        )
        val table =
            listOf(
                Row("clean", note("good morning"), false, false),
                Row("list word", note("airdrop"), true, true),
                Row("own word", note("moon"), false, false),
                Row("own and list word", note("airdrop moon"), false, false),
                Row("blocked author", note("airdrop", pubKey = blockedAuthor), true, false),
                Row("muted thread", note("airdrop", arrayOf(arrayOf("e", rootId, "", "root"))), true, false),
                Row("muted hashtag", note("airdrop", arrayOf(arrayOf("t", "crypto"))), true, false),
                Row("sensitive", note("airdrop", arrayOf(arrayOf("content-warning", ""))), true, false),
                Row("list word in a hashtag", note(tags = arrayOf(arrayOf("t", "giveaway"))), true, true),
                Row("list word in the profile", note(profileAbout = "claim-now"), true, true),
                Row("clean profile", note(profileAbout = "nothing to see"), false, false),
                Row("repost of a list word", repostOf(note("airdrop")), true, true),
                Row("repost of a clean note", repostOf(note("good morning")), false, false),
                Row("repost of a blocked author", repostOf(note("airdrop", pubKey = blockedAuthor)), true, false),
            )

        table.forEach { row ->
            listOf(ownWordOnly to row.namedWithOwnWordOnly, everyReason to row.namedWithEveryReason).forEach { (choices, named) ->
                val source = row.note.hiddenWordSource(choices, sets)
                assertEquals(named, source != null, row.label)
                if (source != null) assertTrue(row.note.isHiddenFor(choices), "${row.label} is named but not hidden")
            }
        }
    }

    @Test
    fun aRepostOfANoteWhoseHashtagOrAuthorHasAListWordNamesTheList() {
        assertEquals(HiddenWordSource(phishing, "claim-now"), repostOf(note(tags = arrayOf(arrayOf("t", "claim-now")))).hiddenWordSource(choices(), sets))
        assertEquals(HiddenWordSource(spam, "airdrop"), repostOf(note(profileAbout = "airdrop hunter")).hiddenWordSource(choices(), sets))
    }
}
