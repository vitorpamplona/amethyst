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
package com.vitorpamplona.amethyst.commons.catallax

import com.vitorpamplona.amethyst.commons.catallax.actions.CatallaxTaskActions
import com.vitorpamplona.amethyst.commons.catallax.actions.CatallaxTemplates
import com.vitorpamplona.amethyst.commons.catallax.create.CatallaxArbiterComposerViewModel
import com.vitorpamplona.amethyst.commons.catallax.create.CatallaxTaskComposerViewModel
import com.vitorpamplona.amethyst.commons.catallax.create.parseSats
import com.vitorpamplona.amethyst.commons.catallax.create.parseTopics
import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxTaskState
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.arbiter.tags.CatallaxFeeType
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.conclusion.campaignFinal
import com.vitorpamplona.quartz.catallax.conclusion.contribution
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxContribution
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.campaign
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxFundingType
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatallaxTemplatesTest {
    private val patron = NostrSignerSync(KeyPair())
    private val arbiter = NostrSignerSync(KeyPair())
    private val worker = NostrSignerSync(KeyPair())
    private val stranger = NostrSignerSync(KeyPair())

    private fun details(withArbiter: Boolean = true) =
        CatallaxTemplates.TaskDetails(
            title = "Design a landing page!",
            description = "For the project",
            requirements = "Figma file",
            amountInSats = 50_000,
            deadline = 1_900_000_000,
            arbiter = if (withArbiter) arbiter.pubKey else null,
            arbiterService = if (withArbiter) ATag(CatallaxArbiterEvent.KIND, arbiter.pubKey, "svc", null) else null,
            topics = listOf("#design", "web"),
            url = "https://example.com",
        )

    private fun newTask(withArbiter: Boolean = true): CatallaxTaskEvent = patron.sign(CatallaxTemplates.newTask(patron.pubKey, details(withArbiter), now = 1000))

    @Test
    fun newTaskWithAnArbiterRoutesZapsToTheEscrow() {
        val task = newTask()
        assertEquals("Design a landing page!", task.title())
        assertEquals(50_000L, task.amountInSats())
        assertEquals(CatallaxTaskStatus.PROPOSED, task.status())
        assertEquals(arbiter.pubKey, task.arbiter()?.pubKey)
        assertTrue(task.zapsFundEscrow())
        assertTrue(task.dTag().startsWith("design-a-landing-page-"), task.dTag())
        assertTrue("design" in task.topics() && "web" in task.topics(), task.topics().toString())
        assertEquals("https://example.com/", task.url())
    }

    @Test
    fun aTaskWithoutAnArbiterIsPaidByItsAuthor() {
        val task = newTask(withArbiter = false)
        assertNull(task.arbiter()?.pubKey?.takeIf { it != patron.pubKey })
    }

    @Test
    fun editKeepsTheAddressAndMovesForwardInTime() {
        val task = newTask()
        val edited: CatallaxTaskEvent = patron.sign(CatallaxTemplates.editTask(task, details().copy(title = "New title", amountInSats = 60_000), now = 500))
        assertEquals(task.dTag(), edited.dTag())
        assertEquals("New title", edited.title())
        assertEquals(60_000L, edited.amountInSats())
        assertTrue(edited.createdAt > task.createdAt)
        assertTrue(edited.zapsFundEscrow())
    }

    @Test
    fun editChangesOrClearsTheLink() {
        val task = newTask()
        val moved: CatallaxTaskEvent = patron.sign(CatallaxTemplates.editTask(task, details().copy(url = "https://b.example/"), now = 2000))
        assertEquals(listOf("https://b.example/"), moved.tags.filter { it[0] == "r" }.map { it[1] })
        val cleared: CatallaxTaskEvent = patron.sign(CatallaxTemplates.editTask(task, details().copy(url = ""), now = 2000))
        assertNull(cleared.url())
    }

    @Test
    fun assigningAndUnassigningAWorker() {
        val task = newTask()
        val assigned: CatallaxTaskEvent = patron.sign(CatallaxTemplates.moveTask(task, CatallaxTaskStatus.IN_PROGRESS, worker = worker.pubKey, now = 2000))
        assertEquals(worker.pubKey, assigned.worker()?.pubKey)
        assertEquals(CatallaxTaskStatus.IN_PROGRESS, assigned.status())
        assertEquals(arbiter.pubKey, assigned.arbiter()?.pubKey)

        val unassigned: CatallaxTaskEvent = patron.sign(CatallaxTemplates.moveTask(assigned, CatallaxTaskStatus.FUNDED, worker = null, now = 3000))
        assertNull(unassigned.worker())
    }

    @Test
    fun recordingFundingCitesTheReceipts() {
        val task = newTask()
        val receipt = "a".repeat(64)
        val funded: CatallaxTaskEvent = patron.sign(CatallaxTemplates.moveTask(task, CatallaxTaskStatus.FUNDED, fundingReceipts = listOf(receipt), now = 2000))
        assertEquals(listOf(receipt), funded.fundingReceiptIds())
        assertEquals(CatallaxTaskStatus.FUNDED, funded.status())
    }

    @Test
    fun arbiterServiceWritesTheFeeAndKeepsItsAddressOnEdit() {
        val details =
            CatallaxTemplates.ArbiterDetails(
                name = "Fair Judge",
                about = "Ten years judging",
                policyText = "I read everything",
                policyUrl = null,
                feeType = CatallaxFeeType.PERCENTAGE,
                feeAmount = "0.05",
                minAmountInSats = 1000,
                maxAmountInSats = null,
                topics = emptyList(),
                url = null,
            )
        val service: CatallaxArbiterEvent = arbiter.sign(CatallaxTemplates.arbiterService(arbiter.pubKey, details, now = 1000))
        assertEquals("Fair Judge", service.name())
        assertEquals(0.05, service.feeFraction())
        assertEquals(1000L, service.minAmountInSats())

        val edited: CatallaxArbiterEvent = arbiter.sign(CatallaxTemplates.arbiterService(arbiter.pubKey, details.copy(name = "Fairer Judge"), service, now = 10))
        assertEquals(service.dTag(), edited.dTag())
        assertTrue(edited.createdAt > service.createdAt)
    }

    @Test
    fun aPercentageFieldIsWrittenAsTheDraftsFraction() {
        val model = CatallaxArbiterComposerViewModel()
        model.feeType.value = CatallaxFeeType.PERCENTAGE
        model.fee.value = "5"
        assertEquals("0.05", model.feeAmount())
        model.fee.value = "2,5%"
        assertEquals("0.025", model.feeAmount())
        model.fee.value = "150"
        assertNull(model.feeAmount())
        model.feeType.value = CatallaxFeeType.FLAT
        model.fee.value = "100"
        assertEquals("100", model.feeAmount())
    }

    @Test
    fun theFormsPreviewWhatTheWorkerGetsAndWhatTheArbiterEarns() {
        val details =
            CatallaxTemplates.ArbiterDetails(
                name = "Preview Judge",
                about = null,
                policyText = null,
                policyUrl = null,
                feeType = CatallaxFeeType.PERCENTAGE,
                feeAmount = "0.05",
                minAmountInSats = null,
                maxAmountInSats = null,
                topics = emptyList(),
                url = null,
            )
        val service: CatallaxArbiterEvent = arbiter.sign(CatallaxTemplates.arbiterService(arbiter.pubKey, details, now = 1000))
        LocalCache.justConsume(service, null, true)

        // "Post a bounty" on an arbiter's card opens the form with that arbiter chosen.
        val task = CatallaxTaskComposerViewModel()
        task.preselectArbiter(service.address().toValue())
        assertEquals(service.id, task.arbiterService.value?.id)
        assertNull(task.workerPayout())
        task.amount.value = "100000"
        assertEquals(95_000L, task.workerPayout())

        val flat: CatallaxArbiterEvent = arbiter.sign(CatallaxTemplates.arbiterService(arbiter.pubKey, details.copy(feeType = CatallaxFeeType.FLAT, feeAmount = "2000"), now = 1001))
        task.chooseArbiterService(flat)
        assertEquals(98_000L, task.workerPayout())

        val form = CatallaxArbiterComposerViewModel()
        form.fee.value = "5"
        assertEquals(5_000L, form.earningsOn(100_000))
        form.feeType.value = CatallaxFeeType.FLAT
        form.fee.value = "2000"
        assertEquals(2_000L, form.earningsOn(100_000))
        form.fee.value = "abc"
        assertNull(form.earningsOn(100_000))
    }

    @Test
    fun editingATaskWhoseArbiterIsNoServiceHereKeepsTheArbiter() =
        runTest {
            // The patron is their own arbiter, with no service: the picker can't offer it.
            val task: CatallaxTaskEvent = patron.sign(CatallaxTemplates.newTask(patron.pubKey, details(withArbiter = false).copy(arbiter = patron.pubKey), now = 1000))
            LocalCache.justConsume(task, null, true)
            val model = CatallaxTaskComposerViewModel()
            model.loadForEdit(task.address())
            assertEquals(patron.pubKey, model.keptArbiter.value)
            assertNull(model.arbiterService.value)

            model.chooseArbiterService(null)
            assertNull(model.keptArbiter.value)
        }

    @Test
    fun formFieldParsing() {
        assertEquals(21000L, parseSats("21,000"))
        assertNull(parseSats("0"))
        assertEquals(listOf("nostr", "design"), parseTopics("#nostr, design"))
    }

    private fun taskNote(task: CatallaxTaskEvent) = AddressableNote(task.address()).apply { event = task }

    private fun replyNote(
        event: Event,
        to: Note,
    ) = Note(event.id).also {
        it.event = event
        it.replyTo = listOf(to)
        to.addReply(it)
    }

    @Test
    fun theArbitersConclusionConcludesTheTask() {
        val task = newTask()
        val note = taskNote(task)
        assertEquals(CatallaxTaskStatus.PROPOSED, CatallaxTaskState.of(note)?.status)

        // Anyone can publish a 3402 naming the task: a stranger's does not count.
        val fake: CatallaxTaskConclusionEvent = stranger.sign(CatallaxTemplates.conclusion(task, stranger.pubKey, CatallaxResolution.CANCELLED, null, now = 2000))
        replyNote(fake, note)
        assertNull(CatallaxTaskState.of(note)?.conclusion)

        val real: CatallaxTaskConclusionEvent = arbiter.sign(CatallaxTemplates.conclusion(task, arbiter.pubKey, CatallaxResolution.SUCCESSFUL, "Great work", now = 3000))
        assertTrue(task.id in real.referencedEventIds())
        replyNote(real, note)
        val state = assertNotNull(CatallaxTaskState.of(note))
        assertEquals(CatallaxTaskStatus.CONCLUDED, state.status)
        assertEquals(CatallaxResolution.SUCCESSFUL, state.conclusion?.resolution())
        assertTrue(!state.isOpen)
    }

    @Test
    fun theNewestBidOfEachBidderCounts() {
        val task = newTask()
        val note = taskNote(task)
        val first: CommentEvent = worker.sign(CatallaxTemplates.bid(task, null, "I can do it", 40_000, null, now = 2000))
        val second: CommentEvent = worker.sign(CatallaxTemplates.bid(task, null, "Cheaper", 35_000, 1_800_000_000, now = 3000))
        val other: CommentEvent = stranger.sign(CatallaxTemplates.bid(task, null, "Me too", 50_000, null, now = 2500))
        listOf(first, second, other).forEach { replyNote(it, note) }

        val bids = assertNotNull(CatallaxTaskState.of(note)).bids
        assertEquals(2, bids.size)
        assertEquals(35_000L, bids.first { it.bidder == worker.pubKey }.bid.amountInSats())
        assertEquals("Cheaper", bids.first { it.bidder == worker.pubKey }.message)
    }

    @Test
    fun theArbitersAndTheWorkersCopiesMoveThePatronsCard() {
        // Each test signs fresh keys, so the copies in the shared LocalCache are this test's own.
        val task = newTask()
        LocalCache.justConsume(task, null, true)
        val assigned: CatallaxTaskEvent = patron.sign(CatallaxTemplates.moveTask(task, CatallaxTaskStatus.IN_PROGRESS, worker = worker.pubKey, now = 2000))
        LocalCache.justConsume(assigned, null, true)
        val home = LocalCache.getAddressableNoteIfExists(task.patronAddress())!!

        // The worker marks it submitted the way the reference client does: under the patron's d, with its own key.
        val submitted: CatallaxTaskEvent = worker.sign(CatallaxTemplates.moveTask(assigned, CatallaxTaskStatus.SUBMITTED, now = 3000))
        LocalCache.justConsume(submitted, null, true)
        val copy = LocalCache.getAddressableNoteIfExists(submitted.address())!!

        assertEquals(CatallaxTaskStatus.SUBMITTED, CatallaxTaskState.of(home)?.status)
        // The worker's copy reads as the same task, and only the patron's note gets a card.
        assertEquals(home, CatallaxTaskState.of(copy)?.home)
        assertTrue(CatallaxTaskState.isCard(home))
        assertFalse(CatallaxTaskState.isCard(copy))

        // A stranger's copy does not move it.
        val hijack: CatallaxTaskEvent = stranger.sign(CatallaxTemplates.moveTask(submitted, CatallaxTaskStatus.CONCLUDED, now = 4000))
        LocalCache.justConsume(hijack, null, true)
        assertEquals(CatallaxTaskStatus.SUBMITTED, CatallaxTaskState.of(home)?.status)
        assertEquals(CatallaxTaskActions.Role.WORKER, CatallaxTaskActions.roleOf(worker.pubKey, CatallaxTaskState.of(home)!!.task))
        assertTrue(CatallaxTaskState.hasRole(home, assigned, worker.pubKey))

        // The arbiter takes the worker off: the Mine tab no longer lists it for the worker.
        val removed: CatallaxTaskEvent = arbiter.sign(CatallaxTemplates.moveTask(submitted, CatallaxTaskStatus.FUNDED, worker = null, now = 5000))
        LocalCache.justConsume(removed, null, true)
        assertFalse(CatallaxTaskState.hasRole(home, assigned, worker.pubKey))
        assertTrue(CatallaxTaskState.hasRole(home, assigned, arbiter.pubKey))
    }

    @Test
    fun aConclusionOnACopyPointsAtThePatronsAddress() {
        val task = newTask()
        val funded: CatallaxTaskEvent = arbiter.sign(CatallaxTemplates.moveTask(task, CatallaxTaskStatus.FUNDED, now = 2000))
        val conclusion: CatallaxTaskConclusionEvent = arbiter.sign(CatallaxTemplates.conclusion(funded, arbiter.pubKey, CatallaxResolution.CANCELLED, null, now = 3000))
        assertEquals(task.patronAddress().toValue(), conclusion.taskAddressId())
        assertEquals(patron.pubKey, conclusion.patron()?.pubKey)
    }

    @Test
    fun aCrowdfundedTaskAndItsGoalNameEachOther() {
        val d = CatallaxTemplates.slug("Design a landing page!")
        val goal = patron.sign(CatallaxTemplates.crowdfundGoal(patron.pubKey, d, details(), emptyList(), now = 1000))
        val task: CatallaxTaskEvent = patron.sign(CatallaxTemplates.newTask(patron.pubKey, details(), now = 1000, dTag = d, crowdfundGoal = goal.id))
        assertEquals(goal.id, task.zapGoalId())
        assertEquals(CatallaxFundingType.CROWDFUNDING, task.fundingType())
        assertEquals(task.patronAddress().toValue(), goal.tags.first { it[0] == "a" }[1])
        assertEquals(listOf(arbiter.pubKey), goal.tags.filter { it[0] == "zap" }.map { it[1] })
        assertEquals(50_000_000L, goal.amount())
    }

    @Test
    fun aCampaignClosesOnlyOnItsFinalRuling() {
        val campaign: CatallaxTaskEvent =
            patron.sign(
                CatallaxTaskEvent.build(PTag(patron.pubKey), "Curate restaurants", 10_000, arbiter = PTag(patron.pubKey), createdAt = 1000) {
                    campaign("curation")
                },
            )
        val note = taskNote(campaign)
        val accepted: CatallaxTaskConclusionEvent =
            patron.sign(
                CatallaxTaskConclusionEvent.build(ATag(campaign.kind, patron.pubKey, campaign.dTag(), null), CatallaxResolution.SUCCESSFUL, PTag(patron.pubKey), PTag(patron.pubKey), PTag(worker.pubKey), createdAt = 2000) {
                    contribution(CatallaxContribution(Address(39998, worker.pubKey, "list-item"), null))
                },
            )
        replyNote(accepted, note)
        val state = CatallaxTaskState.of(note)!!
        assertTrue(state.isOpen)
        // The feeds' cheap check agrees with the full state.
        assertTrue(CatallaxTaskState.isOpen(note))
        assertEquals(listOf(accepted), state.contributionRulings)

        val final: CatallaxTaskConclusionEvent =
            patron.sign(
                CatallaxTaskConclusionEvent.build(ATag(campaign.kind, patron.pubKey, campaign.dTag(), null), CatallaxResolution.SUCCESSFUL, PTag(patron.pubKey), PTag(patron.pubKey), createdAt = 3000) {
                    campaignFinal(true)
                },
            )
        replyNote(final, note)
        assertFalse(CatallaxTaskState.of(note)!!.isOpen)
        assertFalse(CatallaxTaskState.isOpen(note))
    }
}
