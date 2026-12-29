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

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/**
 * The moves on a task, signed and broadcast from [Account]: each publishes the task's next
 * version under the patron's `d`. The patron signs at its own address; the arbiter and the worker
 * sign at theirs, as the other Catallax apps do, and readers take the newest one
 * `CatallaxTaskEvent.canUpdate` allows. [task] is the version that counts
 * (`CatallaxTaskState.task`), so a move builds on the latest one whoever signed it.
 */
object CatallaxTaskActions {
    /** Who the account is on [task]. */
    enum class Role { PATRON, ARBITER, WORKER, NONE }

    fun roleOf(
        me: HexKey,
        task: CatallaxTaskEvent,
    ): Role =
        when (me) {
            task.patronKey() -> Role.PATRON
            task.arbiter()?.pubKey -> Role.ARBITER
            task.worker()?.pubKey -> Role.WORKER
            else -> Role.NONE
        }

    /** The patron gives the task to [worker] (one of the bidders) and marks it in progress. */
    suspend fun assignWorker(
        account: Account,
        task: CatallaxTaskEvent,
        worker: HexKey,
    ) = publish(account, CatallaxTemplates.moveTask(task, CatallaxTaskStatus.IN_PROGRESS, worker = worker))

    /** The patron or the arbiter takes the task back from its worker; it returns to funded, or proposed if it never was. */
    suspend fun unassignWorker(
        account: Account,
        task: CatallaxTaskEvent,
    ): Boolean {
        val back = if (task.fundingReceiptIds().isNotEmpty()) CatallaxTaskStatus.FUNDED else CatallaxTaskStatus.PROPOSED
        return publish(account, CatallaxTemplates.moveTask(task, back, worker = null))
    }

    /**
     * The patron or the arbiter cites the zap receipts that funded the escrow and marks the task
     * funded, unless it is further along.
     */
    suspend fun recordFunding(
        account: Account,
        task: CatallaxTaskEvent,
        receipts: List<HexKey>,
    ): Boolean {
        val status = task.status()
        val next = if (status == null || status == CatallaxTaskStatus.PROPOSED || status == CatallaxTaskStatus.OPEN) CatallaxTaskStatus.FUNDED else status
        return publish(account, CatallaxTemplates.moveTask(task, next, fundingReceipts = receipts))
    }

    /** Moves the task to [status], keeping its worker: the worker marks it submitted, the arbiter funded. */
    suspend fun markStatus(
        account: Account,
        task: CatallaxTaskEvent,
        status: CatallaxTaskStatus,
    ) = publish(account, CatallaxTemplates.moveTask(task, status))

    /**
     * The patron withdraws a task nobody works on yet: a `cancelled` conclusion, which this app
     * and Canvasstr read, and the task marked concluded, which the reference client reads.
     */
    suspend fun cancel(
        account: Account,
        task: CatallaxTaskEvent,
    ): Boolean {
        val concluded = runCatchingCancellable { account.signAndComputeBroadcast(CatallaxTemplates.conclusion(task, account.signer.pubKey, CatallaxResolution.CANCELLED, null)) }.isSuccess
        return concluded && publish(account, CatallaxTemplates.moveTask(task, CatallaxTaskStatus.CONCLUDED))
    }

    private suspend fun publish(
        account: Account,
        template: EventTemplate<CatallaxTaskEvent>,
    ): Boolean = runCatchingCancellable { account.signAndComputeBroadcast(template) }.isSuccess
}
