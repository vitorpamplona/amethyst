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
package com.vitorpamplona.amethyst.commons.nip34Git.state

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitCurrentStateTest {
    private val repo1 = RelayUrlNormalizer.normalize("wss://one.example")
    private val repo2 = RelayUrlNormalizer.normalize("wss://two.example")
    private val outbox = RelayUrlNormalizer.normalize("wss://outbox.example")
    private val repoRelays = setOf(repo1, repo2)

    private fun state(
        id: String,
        at: Long,
    ) = GitRepositoryStateEvent(id.repeat(64), "a".repeat(64), at, arrayOf(arrayOf("d", "app"), arrayOf("refs/heads/main", "1".repeat(40))), "", "")

    private val old = state("1", 10)
    private val new = state("2", 20)

    @Test
    fun everyRepositoryRelayAnsweredWithTheNewest() {
        val current = GitCurrentState.of(listOf(repo1 to old, repo2 to new), listOf(new), repoRelays, repoRelays)
        assertEquals(new.id, current.signed?.event?.id)
        assertTrue(current.isCurrent)
    }

    /** The user's outbox answered and has nothing: that says nothing about the repository. */
    @Test
    fun anotherRelaysAnswerIsNoAnswerForTheRepository() {
        val current = GitCurrentState.of(emptyList(), emptyList(), repoRelays, setOf(outbox))
        assertNull(current.signed)
        assertFalse(current.isCurrent)
        assertEquals(repoRelays, current.silentRelays)
    }

    @Test
    fun oneSilentRelayMayHoldANewerState() {
        val current = GitCurrentState.of(listOf(repo1 to old), listOf(old), repoRelays, setOf(repo1, outbox))
        assertEquals(old.id, current.signed?.event?.id)
        assertEquals(setOf(repo2), current.silentRelays)
        assertFalse(current.isCurrent)
    }

    @Test
    fun aNewerStoredStateIsKeptAndSaidToBeUndelivered() {
        val current = GitCurrentState.of(listOf(repo1 to old, outbox to new), listOf(new), repoRelays, repoRelays + outbox)
        assertEquals(new.id, current.signed?.event?.id)
        assertTrue(current.undelivered)
        assertFalse(current.isCurrent)
    }

    @Test
    fun aRepositoryNobodySignedYetIsCurrent() {
        val current = GitCurrentState.of(emptyList(), emptyList(), repoRelays, repoRelays)
        assertNull(current.signed)
        assertTrue(current.isCurrent)
    }

    @Test
    fun withoutRelaysOfItsOwnAnyAnswerWillDo() {
        assertTrue(GitCurrentState.of(listOf(outbox to new), listOf(new), emptySet(), setOf(outbox)).isCurrent)
        assertFalse(GitCurrentState.of(emptyList(), listOf(new), emptySet(), emptySet()).isCurrent)
    }
}
