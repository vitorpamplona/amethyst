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
package com.vitorpamplona.amethyst.commons.catallax.actions

import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.arbiter.tags.CatallaxFeeType
import com.vitorpamplona.quartz.catallax.bid.CatallaxBid
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.escrowToArbiter
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxFundingType
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.random.Random

/**
 * Every Catallax event Amethyst writes (nostr-protocol/nips#1714): arbiter services (33400),
 * tasks (33401) and their updates, bids (NIP-22 comments) and conclusions (3402). The app's
 * screens and `amy` both call these, so what one publishes the other can read.
 */
object CatallaxTemplates {
    /** What a patron fills in for a task. Amounts in sats, times in Unix seconds. */
    data class TaskDetails(
        val title: String,
        val description: String?,
        val requirements: String?,
        val amountInSats: Long,
        val deadline: Long?,
        val arbiter: HexKey?,
        val arbiterService: ATag?,
        val topics: List<String>,
        val url: String?,
    )

    /** What an arbiter fills in for its service. [feeAmount] is sats when flat, 0..1 when a percentage. */
    data class ArbiterDetails(
        val name: String,
        val about: String?,
        val policyText: String?,
        val policyUrl: String?,
        val feeType: CatallaxFeeType,
        val feeAmount: String,
        val minAmountInSats: Long?,
        val maxAmountInSats: Long?,
        val topics: List<String>,
        val url: String?,
    )

    /**
     * A new task by [patron]. With an arbiter, every zap on the task goes to that arbiter (a zap
     * split), so zapping the task is how it is funded.
     */
    fun newTask(
        patron: HexKey,
        details: TaskDetails,
        now: Long = TimeUtils.now(),
        dTag: String = slug(details.title),
        crowdfundGoal: HexKey? = null,
    ): EventTemplate<CatallaxTaskEvent> {
        val arbiter = details.arbiter?.let { PTag(it) }
        return CatallaxTaskEvent.build(
            patron = PTag(patron),
            title = details.title.trim(),
            amountInSats = details.amountInSats,
            description = details.description?.trim()?.ifEmpty { null },
            requirements = details.requirements?.trim()?.ifEmpty { null },
            deadline = details.deadline,
            arbiter = arbiter,
            arbiterService = details.arbiterService,
            topics = cleanTopics(details.topics),
            url = details.url?.trim()?.ifEmpty { null },
            fundingType = crowdfundGoal?.let { CatallaxFundingType.CROWDFUNDING },
            zapGoal = crowdfundGoal,
            dTag = dTag,
            createdAt = now,
        ) {
            arbiter?.let { escrowToArbiter(it) }
        }
    }

    /**
     * The NIP-75 goal that crowdfunds a new task at [dTag]: anyone zaps it, every zap goes to the
     * arbiter's escrow (the patron's own when the task has no arbiter). Sign it first and pass its
     * id to [newTask], the way the reference client and grantless link the two.
     */
    fun crowdfundGoal(
        patron: HexKey,
        dTag: String,
        details: TaskDetails,
        relays: List<NormalizedRelayUrl>,
        now: Long = TimeUtils.now(),
    ): EventTemplate<ZapGoalEvent> =
        CatallaxTaskEvent.crowdfundGoal(
            task = Address(CatallaxTaskEvent.KIND, patron, dTag),
            title = details.title.trim(),
            amountInSats = details.amountInSats,
            arbiter = PTag(details.arbiter ?: patron),
            relays = relays,
            closedAt = details.deadline,
            createdAt = now,
        )

    /**
     * The patron's edit of [current]: new text, amount, deadline, arbiter or topics. A task that
     * had no arbiter and gets one starts routing its zaps to them.
     */
    fun editTask(
        current: CatallaxTaskEvent,
        details: TaskDetails,
        now: Long = TimeUtils.now(),
    ): EventTemplate<CatallaxTaskEvent> {
        val newArbiter = details.arbiter?.let { PTag(it) }
        val gainsArbiter = current.arbiter() == null && newArbiter != null && current.zapSplitSetupIsEmpty()
        return CatallaxTaskEvent.update(
            current = current,
            title = details.title.trim(),
            description = details.description?.trim()?.ifEmpty { null },
            requirements = details.requirements?.trim()?.ifEmpty { null },
            deadline = details.deadline,
            amountInSats = details.amountInSats,
            arbiter = newArbiter,
            arbiterService = details.arbiterService,
            topics = cleanTopics(details.topics),
            url = details.url?.trim()?.ifEmpty { null },
            createdAt = nextCreatedAt(current, now),
        ) {
            if (gainsArbiter) escrowToArbiter(newArbiter)
        }
    }

    /** The patron moves [current] to [status], assigning [worker] (or unassigning with null) and citing [fundingReceipts]. */
    fun moveTask(
        current: CatallaxTaskEvent,
        status: CatallaxTaskStatus,
        worker: HexKey? = current.worker()?.pubKey,
        fundingReceipts: List<HexKey> = emptyList(),
        now: Long = TimeUtils.now(),
    ): EventTemplate<CatallaxTaskEvent> =
        CatallaxTaskEvent.update(
            current = current,
            status = status,
            worker = worker?.let { key -> current.worker()?.takeIf { it.pubKey == key } ?: PTag(key) },
            addFundingReceipts = fundingReceipts,
            createdAt = nextCreatedAt(current, now),
        )

    /** An arbiter service by [arbiter], new or, with [original], its next version at the same address. */
    fun arbiterService(
        arbiter: HexKey,
        details: ArbiterDetails,
        original: CatallaxArbiterEvent? = null,
        now: Long = TimeUtils.now(),
    ): EventTemplate<CatallaxArbiterEvent> =
        CatallaxArbiterEvent.build(
            arbiter = original?.arbiter() ?: PTag(arbiter),
            name = details.name.trim(),
            feeType = details.feeType,
            feeAmount = details.feeAmount.trim(),
            about = details.about?.trim()?.ifEmpty { null },
            policyText = details.policyText?.trim()?.ifEmpty { null },
            policyUrl = details.policyUrl?.trim()?.ifEmpty { null },
            minAmountInSats = details.minAmountInSats,
            maxAmountInSats = details.maxAmountInSats,
            topics = cleanTopics(details.topics),
            url = details.url?.trim()?.ifEmpty { null },
            dTag = original?.dTag() ?: slug(details.name),
            createdAt = original?.let { maxOf(now, it.createdAt + 1) } ?: now,
        )

    /** A worker's bid on [task]: a comment with what they ask and when they will deliver. */
    fun bid(
        task: CatallaxTaskEvent,
        taskRelay: NormalizedRelayUrl?,
        message: String,
        amountInSats: Long,
        eta: Long?,
        now: Long = TimeUtils.now(),
    ): EventTemplate<CommentEvent> = CatallaxBid.build(EventHintBundle(task, taskRelay), message.trim(), amountInSats, eta, now)

    /**
     * The arbiter's ruling on [task]: how it ended, its notes and the receipts of what was paid
     * out, citing the version of the task it judged.
     */
    fun conclusion(
        task: CatallaxTaskEvent,
        arbiter: HexKey,
        resolution: CatallaxResolution,
        details: String?,
        payoutReceipts: List<HexKey> = emptyList(),
        now: Long = TimeUtils.now(),
    ): EventTemplate<CatallaxTaskConclusionEvent> =
        CatallaxTaskConclusionEvent.build(
            task = ATag(task.kind, task.patronKey(), task.dTag(), null),
            resolution = resolution,
            patron = task.patron() ?: PTag(task.patronKey()),
            arbiter = PTag(arbiter),
            worker = task.worker(),
            details = details?.trim()?.ifEmpty { null },
            payoutReceiptIds = payoutReceipts,
            taskVersionId = task.id,
            createdAt = now,
        )

    /**
     * The draft's `d` tag advice: a slug of the title, made unique with a short suffix
     * ("landing-page-design-48213").
     */
    fun slug(title: String): String {
        val base =
            title
                .lowercase()
                .map { if (it.isLetterOrDigit() && it.code < 128) it else '-' }
                .joinToString("")
                .split('-')
                .filter { it.isNotEmpty() }
                .joinToString("-")
                .take(48)
                .trimEnd('-')
                .ifEmpty { "task" }
        return "$base-${Random.nextInt(100000, 999999)}"
    }

    private fun cleanTopics(topics: List<String>) =
        topics
            .map { it.trim().removePrefix("#").lowercase() }
            .filter { it.isNotEmpty() && it != "catallax" }
            .distinct()

    private fun nextCreatedAt(
        current: CatallaxTaskEvent,
        now: Long,
    ) = maxOf(now, current.createdAt + 1)

    private fun CatallaxTaskEvent.zapSplitSetupIsEmpty() = tags.none { it.getOrNull(0) == "zap" }
}
