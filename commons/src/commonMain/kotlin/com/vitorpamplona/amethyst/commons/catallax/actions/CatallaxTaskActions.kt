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
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/**
 * The patron's moves on a task, signed and broadcast from [Account]: each publishes the task's
 * next version. Only the patron can replace a task (it is their address), so callers offer these
 * to the patron alone.
 */
object CatallaxTaskActions {
    /** Gives the task to [worker] (one of the bidders) and marks it in progress. */
    suspend fun assignWorker(
        account: Account,
        task: CatallaxTaskEvent,
        worker: HexKey,
    ) = publish(account, CatallaxTemplates.moveTask(task, CatallaxTaskStatus.IN_PROGRESS, worker = worker))

    /** Takes the task back from its worker; it returns to funded, or proposed if it never was. */
    suspend fun unassignWorker(
        account: Account,
        task: CatallaxTaskEvent,
    ): Boolean {
        val back = if (task.fundingReceiptIds().isNotEmpty()) CatallaxTaskStatus.FUNDED else CatallaxTaskStatus.PROPOSED
        return publish(account, CatallaxTemplates.moveTask(task, back, worker = null))
    }

    /** Cites the zap receipts that funded the escrow and marks the task funded, unless it is further along. */
    suspend fun recordFunding(
        account: Account,
        task: CatallaxTaskEvent,
        receipts: List<HexKey>,
    ): Boolean {
        val status = task.status()
        val next = if (status == null || status == CatallaxTaskStatus.PROPOSED || status == CatallaxTaskStatus.OPEN) CatallaxTaskStatus.FUNDED else status
        return publish(account, CatallaxTemplates.moveTask(task, next, fundingReceipts = receipts))
    }

    /** Moves the task to [status], keeping its worker. */
    suspend fun markStatus(
        account: Account,
        task: CatallaxTaskEvent,
        status: CatallaxTaskStatus,
    ) = publish(account, CatallaxTemplates.moveTask(task, status))

    private suspend fun publish(
        account: Account,
        template: EventTemplate<CatallaxTaskEvent>,
    ): Boolean = runCatchingCancellable { account.signAndComputeBroadcast(template) }.isSuccess
}
