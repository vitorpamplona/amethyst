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
package com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.text.TextRange
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.ui.text.currentMentionQuery
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.metadata.UserMetadata
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * "@Lab B" typed in one burst, faster than the dropdown appears: the query reaches its second
 * word before the search has shown anyone, so whether it stays open can't hang on what the
 * dropdown showed (interop lab round 5, the audit's C1–C3 follow-up).
 */
class MentionBurstTypingTest {
    private fun user(
        n: Int,
        displayName: String,
    ): User {
        val pubKey = n.toString(16).padStart(64, '0')
        val user = User(pubKey) { Note(it.toValue()) }
        val info = UserMetadata().apply { this.displayName = displayName }
        user.updateUserInfo(info, MetadataEvent("meta-$pubKey", pubKey, 0L, emptyArray(), "{}", "sig"))
        return user
    }

    // The room's members, as the lab's chats have them.
    private val members = listOf(user(1, "Lab BZ1"), user(2, "Lab BZ2"), user(3, "Lab Owner"), user(4, "alice"))

    private fun queryAt(
        text: String,
        shown: List<User>,
    ) = TextFieldState(text, TextRange(text.length)).currentMentionQuery { term -> mentionQueryMayContinue(term, shown) { members } }

    @Test
    fun aBurstOpensTheQueryBeforeAnythingWasShown() {
        assertEquals("@Lab B", queryAt("hi @Lab B", shown = emptyList()))
        assertEquals("@Lab BZ", queryAt("hi @Lab BZ", shown = emptyList()))
        assertEquals("@Lab ", queryAt("hi @Lab ", shown = emptyList()))
    }

    @Test
    fun aQueryNoMemberCouldMatchStillCloses() {
        assertNull(queryAt("hi @Lab Z9 how", shown = emptyList()))
        assertNull(queryAt("hi @Lab Z9 how", shown = members))
        assertNull(queryAt("hi @alice how are", shown = emptyList()))
    }

    @Test
    fun whatTheDropdownShowsStillHoldsTheQuery() {
        val stranger = user(9, "Lab Bench")
        assertEquals("@Lab Be", queryAt("hi @Lab Be", shown = listOf(stranger)))
    }
}
