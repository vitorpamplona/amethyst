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
package com.vitorpamplona.amethyst.commons.model.nip01Core

import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenWordsMatcher
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.metadata.UserMetadata
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * An author's profile is scanned once per matcher and profile version. The tests see whether
 * it was scanned again by changing the scanned [UserMetadata] in place, which no production code
 * does after the profile is stored: a remembered result does not see the change, a scan does.
 */
class UserMetadataCacheHiddenWordsTest {
    private val pubKey = "c".repeat(64)
    private var version = 0L

    private val author = User(pubKey) { Note(it.toValue()) }

    private fun newProfile(about: String): UserMetadata =
        UserMetadata().apply { this.about = about }.also {
            author.updateUserInfo(it, MetadataEvent("meta-$version", pubKey, version++, emptyArray(), "{}", "sig"))
        }

    private fun choices(matcher: HiddenWordsMatcher) =
        LiveHiddenUsers(
            showSensitiveContent = null,
            hiddenWordsMatcher = matcher,
            hiddenUsersHashCodes = emptySet(),
            spammersHashCodes = emptySet(),
        )

    private fun noteByAuthor(id: Int) =
        Note(id.toString().padStart(64, '0')).also {
            it.event = TextNoteEvent(it.idHex, pubKey, 1_700_000_000L, emptyArray(), "an ordinary note", "sig")
            it.author = author
        }

    private val metadata get() = author.metadata()

    @Test
    fun aSecondNoteByTheSameAuthorDoesNotRescan() {
        val words = choices(HiddenWordsMatcher.of(setOf("airdrop")))
        val profile = newProfile("free airdrop")
        assertTrue(noteByAuthor(1).isHiddenFor(words))

        profile.about = "nothing here"
        assertTrue(noteByAuthor(2).isHiddenFor(words), "the remembered result, not a second scan")
    }

    @Test
    fun aNewProfileVersionRescansAndCanFlipTheAnswerBothWays() {
        val matcher = HiddenWordsMatcher.of(setOf("airdrop"))
        newProfile("free airdrop")
        assertTrue(metadata.anyPropertyContains(matcher))

        newProfile("nothing here")
        assertFalse(metadata.anyPropertyContains(matcher), "a version without the word")

        newProfile("AIRDROP again")
        assertTrue(metadata.anyPropertyContains(matcher), "and one with it")
    }

    @Test
    fun aNewMatcherRescans() {
        val before = HiddenWordsMatcher.of(setOf("airdrop"))
        val profile = newProfile("free airdrop")
        assertTrue(metadata.anyPropertyContains(before))

        profile.about = "nothing here"
        assertTrue(metadata.anyPropertyContains(before), "still remembered for the same matcher")
        assertFalse(metadata.anyPropertyContains(HiddenWordsMatcher.of(setOf("airdrop"))), "the words changed: a new matcher scans")
    }

    @Test
    fun noWordsOrNoProfileMatchNothing() {
        assertFalse(metadata.anyPropertyContains(HiddenWordsMatcher.of(setOf("airdrop"))), "no profile loaded")
        newProfile("free airdrop")
        assertFalse(metadata.anyPropertyContains(HiddenWordsMatcher.EMPTY), "no words")
        assertFalse(noteByAuthor(1).isHiddenFor(choices(HiddenWordsMatcher.EMPTY)), "no words, no note hidden")
    }
}
