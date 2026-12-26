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
@file:OptIn(ExperimentalCoroutinesApi::class)

package com.vitorpamplona.amethyst.commons.relays.settings

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RelaySettingsEditorTest {
    private val a = NormalizedRelayUrl("wss://a.example/")
    private val b = NormalizedRelayUrl("wss://b.example/")
    private val c = NormalizedRelayUrl("wss://c.example/")

    private class FakeLists(
        start: RelaysByJob,
    ) : RelayJobLists {
        val lists = MutableStateFlow(start)
        val defaults = MutableStateFlow<Map<RelayJob, Set<NormalizedRelayUrl>>>(emptyMap())
        val saves = mutableListOf<Pair<RelayListUnit, RelaysByJob>>()

        /** Private relays the signer has not decrypted yet: only a save's own read sees them. */
        var locked: RelaysByJob = emptyMap()

        /** Jobs whose private part could not be decrypted. */
        var unreadable: Set<RelayJob> = emptySet()
        var failure: Exception? = null

        override fun current(job: RelayJob) = lists.value[job].orEmpty()

        override fun isReadable(job: RelayJob) = job !in unreadable

        override suspend fun listed(job: RelayJob) = (current(job) + locked[job].orEmpty()).distinct()

        override fun changes(job: RelayJob): Flow<*> = lists.map { it[job].orEmpty() }

        override val assumedDefaults: Flow<Map<RelayJob, Set<NormalizedRelayUrl>>> = defaults

        override suspend fun save(
            unit: RelayListUnit,
            relays: RelaysByJob,
        ) {
            failure?.let { throw it }
            saves += unit to relays
            lists.value += relays
        }
    }

    private fun CoroutineScope.launcher(): (suspend () -> Unit) -> Unit = { save -> launch { val _ = runCatching { save() } } }

    private fun TestScope.editor(account: FakeLists) = RelaySettingsEditor(account, backgroundScope, backgroundScope.launcher()).also { runCurrent() }

    private fun TestScope.settle() {
        advanceTimeBy(5_000)
        runCurrent()
    }

    @Test
    fun editShowsAtOnceAndSavesAfterTheQuietPeriod() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.SEARCH to listOf(a)))
            val editor = editor(account)

            editor.add(RelayJob.SEARCH, b)
            assertEquals(listOf(a, b), editor.lists.value[RelayJob.SEARCH])
            runCurrent()
            assertTrue(account.saves.isEmpty())

            settle()
            assertEquals(listOf(RelayListUnit.SEARCH to mapOf(RelayJob.SEARCH to listOf(a, b))), account.saves)
        }

    @Test
    fun outboxAndInboxAreSavedTogether() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.OUTBOX to listOf(a), RelayJob.INBOX to listOf(b)))
            val editor = editor(account)

            editor.add(RelayJob.OUTBOX, c)
            settle()

            assertEquals(listOf(RelayListUnit.NIP65 to mapOf(RelayJob.OUTBOX to listOf(a, c), RelayJob.INBOX to listOf(b))), account.saves)
        }

    @Test
    fun undoBeforeTheSavePublishesNothing() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.SEARCH to listOf(a, b)))
            val editor = editor(account)

            editor.remove(RelayJob.SEARCH, a)
            editor.undo(assertNotNull(editor.lastEdit.value))
            settle()

            assertEquals(listOf(a, b), editor.lists.value[RelayJob.SEARCH])
            assertNull(editor.lastEdit.value)
            assertTrue(account.saves.isEmpty())
        }

    @Test
    fun undoAfterTheSavePublishesTheOldListAgain() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.SEARCH to listOf(a, b)))
            val editor = editor(account)

            editor.remove(RelayJob.SEARCH, a)
            settle()
            editor.undo(assertNotNull(editor.lastEdit.value))
            settle()

            assertEquals(listOf(listOf(b), listOf(a, b)), account.saves.map { it.second[RelayJob.SEARCH] })
        }

    @Test
    fun undoOfAnOlderEditDoesNothing() =
        runTest {
            val editor = editor(FakeLists(mapOf(RelayJob.SEARCH to listOf(a, b))))

            editor.remove(RelayJob.SEARCH, a)
            val older = assertNotNull(editor.lastEdit.value)
            editor.add(RelayJob.SEARCH, c)
            editor.undo(older)

            assertEquals(listOf(b, c), editor.lists.value[RelayJob.SEARCH])
        }

    @Test
    fun blockTakesEveryJobAwayAndOneUndoGivesThemBack() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.OUTBOX to listOf(a, b), RelayJob.SEARCH to listOf(a)))
            val editor = editor(account)

            editor.block(a)
            settle()
            assertEquals(listOf(b), account.current(RelayJob.OUTBOX))
            assertEquals(emptyList(), account.current(RelayJob.SEARCH))
            assertEquals(listOf(a), account.current(RelayJob.BLOCKED))

            editor.undo(assertNotNull(editor.lastEdit.value))
            settle()
            assertEquals(listOf(a, b), account.current(RelayJob.OUTBOX))
            assertEquals(listOf(a), account.current(RelayJob.SEARCH))
            assertEquals(emptyList(), account.current(RelayJob.BLOCKED))
        }

    @Test
    fun givingABlockedRelayAJobUnblocksIt() =
        runTest {
            val editor = editor(FakeLists(mapOf(RelayJob.BLOCKED to listOf(a, b))))

            editor.add(RelayJob.INBOX, a)

            assertEquals(listOf(a), editor.lists.value[RelayJob.INBOX])
            assertEquals(listOf(b), editor.lists.value[RelayJob.BLOCKED])
        }

    @Test
    fun replaceKeepsThePlaceAndNeverDuplicates() =
        runTest {
            val editor = editor(FakeLists(mapOf(RelayJob.INBOX to listOf(a, b), RelayJob.SEARCH to listOf(a, b))))

            editor.replace(RelayJob.INBOX, a, c)
            assertEquals(listOf(c, b), editor.lists.value[RelayJob.INBOX])

            editor.replace(RelayJob.SEARCH, a, b)
            assertEquals(listOf(b), editor.lists.value[RelayJob.SEARCH])
        }

    @Test
    fun aDragIsOneSaveAndOneUndo() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.INBOX to listOf(a, b, c)))
            val editor = editor(account)

            editor.move(RelayJob.INBOX, 0, 1)
            editor.move(RelayJob.INBOX, 1, 2)
            assertEquals(listOf(b, c, a), editor.lists.value[RelayJob.INBOX])
            settle()
            assertEquals(1, account.saves.size)

            editor.undo(assertNotNull(editor.lastEdit.value))
            assertEquals(listOf(a, b, c), editor.lists.value[RelayJob.INBOX])
        }

    @Test
    fun changesFromElsewhereShowUnlessAnEditIsWaiting() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.SEARCH to listOf(a)))
            val editor = editor(account)

            account.lists.value += mapOf(RelayJob.SEARCH to listOf(a, b))
            runCurrent()
            assertEquals(listOf(a, b), editor.lists.value[RelayJob.SEARCH])

            editor.remove(RelayJob.SEARCH, a)
            account.lists.value += mapOf(RelayJob.SEARCH to listOf(a, b, c))
            runCurrent()
            assertEquals(listOf(b), editor.lists.value[RelayJob.SEARCH])
            settle()
            // The removed relay is out, and the one added elsewhere meanwhile stays.
            assertEquals(listOf(b, c), account.current(RelayJob.SEARCH))
            assertEquals(listOf(b, c), editor.lists.value[RelayJob.SEARCH])
        }

    @Test
    fun aFailedSavePutsTheAccountsListBack() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.SEARCH to listOf(a))).apply { failure = IllegalStateException("signer said no") }
            val editor = editor(account)

            editor.add(RelayJob.SEARCH, b)
            settle()

            assertEquals(listOf(a), editor.lists.value[RelayJob.SEARCH])
            assertNull(editor.lastEdit.value)
        }

    @Test
    fun flushSavesWithoutWaiting() =
        runTest {
            val account = FakeLists(emptyMap())
            val editor = editor(account)

            editor.add(RelayJob.DM_INBOX, a)
            editor.flush()
            runCurrent()

            assertEquals(listOf(a), account.current(RelayJob.DM_INBOX))
        }

    @Test
    fun aRelayTheSignerHadNotDecryptedYetSurvivesAnEdit() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.BLOCKED to listOf(a))).apply { locked = mapOf(RelayJob.BLOCKED to listOf(b)) }
            val editor = editor(account)

            editor.remove(RelayJob.BLOCKED, a)
            editor.block(c)
            settle()

            assertEquals(listOf(c, b), account.current(RelayJob.BLOCKED))
            assertEquals(listOf(c, b), editor.lists.value[RelayJob.BLOCKED])
        }

    @Test
    fun undoAfterTheSaveOfAJobOnDefaultsGoesBackToTheDefaults() =
        runTest {
            val account = FakeLists(emptyMap()).apply { defaults.value = mapOf(RelayJob.SEARCH to setOf(b)) }
            val editor = editor(account)

            editor.add(RelayJob.SEARCH, a)
            settle()
            editor.undo(assertNotNull(editor.lastEdit.value))
            settle()

            // Empty would mean "search nowhere".
            assertEquals(RelayJob.SEARCH.defaults.toList(), account.current(RelayJob.SEARCH))
        }

    @Test
    fun undoBeforeTheSaveOfAJobOnDefaultsPublishesNothing() =
        runTest {
            val account = FakeLists(emptyMap()).apply { defaults.value = mapOf(RelayJob.SEARCH to setOf(b)) }
            val editor = editor(account)

            editor.add(RelayJob.SEARCH, a)
            editor.undo(assertNotNull(editor.lastEdit.value))
            settle()

            assertTrue(account.saves.isEmpty())
            assertEquals(emptyList(), editor.lists.value[RelayJob.SEARCH])
        }

    @Test
    fun aFirstOutboxKeepsTheInboxDefaults() =
        runTest {
            val account = FakeLists(emptyMap()).apply { defaults.value = mapOf(RelayJob.OUTBOX to setOf(b), RelayJob.INBOX to setOf(b)) }
            val editor = editor(account)

            editor.add(RelayJob.OUTBOX, a)
            settle()

            assertEquals(listOf(a), account.current(RelayJob.OUTBOX))
            assertEquals(RelayJob.INBOX.defaults.toList(), account.current(RelayJob.INBOX))
        }

    @Test
    fun aChangeThatArrivedDuringAnUndoneEditShows() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.SEARCH to listOf(a)))
            val editor = editor(account)

            editor.remove(RelayJob.SEARCH, a)
            account.lists.value += mapOf(RelayJob.SEARCH to listOf(a, b))
            runCurrent()
            editor.undo(assertNotNull(editor.lastEdit.value))
            settle()

            assertTrue(account.saves.isEmpty())
            assertEquals(listOf(a, b), editor.lists.value[RelayJob.SEARCH])
        }

    @Test
    fun undoIsGoneOnceTheListChangedElsewhere() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.SEARCH to listOf(a, b)))
            val editor = editor(account)

            editor.remove(RelayJob.SEARCH, a)
            settle()
            assertNotNull(editor.lastEdit.value)
            account.lists.value += mapOf(RelayJob.SEARCH to listOf(b, c))
            runCurrent()

            assertNull(editor.lastEdit.value)
        }

    @Test
    fun aHeldDragIsNotSavedUntilTheDrop() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.INBOX to listOf(a, b, c)))
            val editor = editor(account)

            editor.drag(RelayJob.INBOX, true)
            editor.move(RelayJob.INBOX, 0, 1)
            settle()
            assertTrue(account.saves.isEmpty())
            editor.move(RelayJob.INBOX, 1, 2)
            editor.drag(RelayJob.INBOX, false)
            settle()
            assertEquals(1, account.saves.size)

            editor.undo(assertNotNull(editor.lastEdit.value))
            assertEquals(listOf(a, b, c), editor.lists.value[RelayJob.INBOX])
        }

    @Test
    fun flushAndWaitReturnsWithTheListsSaved() =
        runTest {
            val account = FakeLists(emptyMap())
            val editor = editor(account)

            editor.add(RelayJob.DM_INBOX, a)
            editor.flushAndWait()

            assertEquals(listOf(a), account.current(RelayJob.DM_INBOX))
        }

    @Test
    fun addingToAJobOnDefaultsSavesOnlyThatRelay() =
        runTest {
            val account = FakeLists(emptyMap()).apply { defaults.value = mapOf(RelayJob.SEARCH to setOf(b, c)) }
            val editor = editor(account)

            editor.add(RelayJob.SEARCH, a)
            settle()

            assertEquals(listOf(a), account.current(RelayJob.SEARCH))
        }

    @Test
    fun useDefaultsReplacesTheListWithOnesTheCheckupAccepts() =
        runTest {
            val editor = editor(FakeLists(mapOf(RelayJob.DM_INBOX to listOf(a))))

            editor.useDefaults(RelayJob.DM_INBOX)

            assertEquals(RelayJob.DM_INBOX.defaults.toList(), editor.lists.value[RelayJob.DM_INBOX])
            assertEquals(RelayEditKind.DEFAULTS, editor.lastEdit.value?.kind)
        }

    @Test
    fun aListTheSignerCouldNotReadAgainKeepsItsRelays() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.BLOCKED to listOf(a, b)))
            val editor = editor(account)

            // A newer version arrives and the signer fails to decrypt it: only its public part shows.
            account.unreadable = setOf(RelayJob.BLOCKED)
            account.locked = mapOf(RelayJob.BLOCKED to listOf(a, b))
            account.lists.value = emptyMap()
            runCurrent()
            assertEquals(listOf(a, b), editor.lists.value[RelayJob.BLOCKED])

            editor.block(c)
            settle()
            assertEquals(listOf(a, b, c), account.current(RelayJob.BLOCKED))
        }

    @Test
    fun aRelayShownOnceButNotRemovedIsNeverTakenOut() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.SEARCH to listOf(a, b)))
            val editor = editor(account)

            account.locked = mapOf(RelayJob.SEARCH to listOf(a, b))
            account.lists.value = emptyMap()
            runCurrent()
            editor.add(RelayJob.SEARCH, c)
            settle()

            assertEquals(setOf(a, b, c), account.current(RelayJob.SEARCH).toSet())
        }

    @Test
    fun givingAndTakingBackTheFirstOutboxPublishesNothing() =
        runTest {
            val account = FakeLists(emptyMap()).apply { defaults.value = mapOf(RelayJob.OUTBOX to setOf(b), RelayJob.INBOX to setOf(b)) }
            val editor = editor(account)

            editor.add(RelayJob.OUTBOX, a)
            editor.remove(RelayJob.OUTBOX, a)
            settle()

            assertTrue(account.saves.isEmpty())
            assertEquals(emptyList(), editor.lists.value[RelayJob.INBOX])
        }

    @Test
    fun undoingThatRemovalStillKeepsTheInboxDefaults() =
        runTest {
            val account = FakeLists(emptyMap()).apply { defaults.value = mapOf(RelayJob.OUTBOX to setOf(b), RelayJob.INBOX to setOf(b)) }
            val editor = editor(account)

            editor.add(RelayJob.OUTBOX, a)
            editor.remove(RelayJob.OUTBOX, a)
            settle()
            editor.undo(assertNotNull(editor.lastEdit.value))
            settle()

            assertEquals(listOf(a), account.current(RelayJob.OUTBOX))
            assertEquals(RelayJob.INBOX.defaults.toList(), account.current(RelayJob.INBOX))
        }

    @Test
    fun usingTheDefaultsUnblocksThem() =
        runTest {
            val blocked = RelayJob.DM_INBOX.defaults.first()
            val account = FakeLists(mapOf(RelayJob.BLOCKED to listOf(blocked, a)))
            val editor = editor(account)

            editor.useDefaults(RelayJob.DM_INBOX)
            settle()

            assertEquals(RelayJob.DM_INBOX.defaults.toList(), account.current(RelayJob.DM_INBOX))
            assertEquals(listOf(a), account.current(RelayJob.BLOCKED))
        }

    @Test
    fun aFailedSaveKeepsTheOrderSavedBefore() =
        runTest {
            val account = FakeLists(mapOf(RelayJob.SEARCH to listOf(a, b)))
            val editor = editor(account)

            editor.move(RelayJob.SEARCH, 0, 1)
            settle()
            // The account's flows hold sets: they don't report a new order.
            account.lists.value = mapOf(RelayJob.SEARCH to listOf(a, b))
            runCurrent()
            account.failure = IllegalStateException("refused")
            editor.add(RelayJob.SEARCH, c)
            settle()

            assertEquals(listOf(b, a), editor.lists.value[RelayJob.SEARCH])
        }
}
