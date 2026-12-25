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
package com.vitorpamplona.amethyst.commons.model.nip01UserMetadata

import com.vitorpamplona.amethyst.commons.model.nip01UserMetadata.IdentityProofs.Field
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IdentityProofsTest {
    private val message = "https://discord.com/channels/1/2/3"
    private val loaded = IdentityProofs("", "", "https://gist.github.com/alice/gist", "", "al", message)

    @Test
    fun anUntouchedPlatformIsLeftAlone() {
        assertTrue(loaded.changedSince(loaded, published = true).isEmpty())
        assertEquals(IdentityProofs(github = ""), loaded.copy(github = "").changedSince(loaded, published = true))
        assertEquals(IdentityProofs(discordUsername = "bob", discord = message), loaded.copy(discordUsername = "bob").changedSince(loaded, published = true))
    }

    @Test
    fun accountsOnlyKind0HoldsAreAllPublished() {
        assertEquals(IdentityProofs(github = loaded.github, discordUsername = "al", discord = message), loaded.changedSince(loaded, published = false))
        val none = IdentityProofs("", "", "", "", "", "")
        assertTrue(none.changedSince(none, published = false).isEmpty())
    }

    @Test
    fun aProofThatCannotBeReadIsAProblemUnlessItWasThere() {
        assertEquals(emptySet(), loaded.problems(loaded))
        assertEquals(setOf(Field.GITHUB, Field.BLUESKY), loaded.copy(github = "alice", bluesky = "bsky.app/alice").problems(loaded))
        assertEquals(emptySet(), IdentityProofs("", "", "", "", "", "").problems(loaded))

        val odd = loaded.copy(github = "alice")
        assertEquals(emptySet(), odd.problems(odd))
    }

    @Test
    fun discordNeedsItsNameAndItsMessage() {
        val empty = IdentityProofs("", "", "", "", "", "")
        assertEquals(setOf(Field.DISCORD_USERNAME), empty.copy(discord = message).problems(empty))
        assertEquals(setOf(Field.DISCORD), empty.copy(discordUsername = "al").problems(empty))
        assertEquals(emptySet(), empty.copy(discordUsername = "al", discord = message).problems(empty))
    }
}
