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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.marmotGroup

import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.marmot_system_group_name_removed
import com.vitorpamplona.amethyst.commons.resources.marmot_system_group_name_removed_passive
import com.vitorpamplona.amethyst.commons.resources.marmot_system_group_renamed
import com.vitorpamplona.amethyst.commons.resources.marmot_system_group_renamed_passive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A `group_renamed` row whose new name is empty is the name being cleared, as White Noise does
 * with `groups update --name ""`. It must not read "renamed the group to " (round-5 Marmot bug 2).
 */
class MarmotRenameCaptionTest {
    @Test
    fun anEmptyNameReadsAsTheNameRemoved() {
        assertEquals(Res.string.marmot_system_group_name_removed to listOf("Lab WN1"), groupRenamedCaption("", "Lab WN1"))
        assertEquals(Res.string.marmot_system_group_name_removed_passive to emptyList(), groupRenamedCaption("", null))
        assertEquals(Res.string.marmot_system_group_name_removed to listOf("Lab WN1"), groupRenamedCaption("  ", "Lab WN1"))
    }

    @Test
    fun aNameReadsAsARename() {
        assertEquals(Res.string.marmot_system_group_renamed to listOf("Lab WN1", "New"), groupRenamedCaption("New", "Lab WN1"))
        assertEquals(Res.string.marmot_system_group_renamed_passive to listOf("New"), groupRenamedCaption("New", null))
    }

    @Test
    fun aRowWithoutANameFallsBackToItsText() {
        assertNull(groupRenamedCaption(null, "Lab WN1"))
    }
}
