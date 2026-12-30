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
package com.vitorpamplona.amethyst.commons.catallax.create

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import com.vitorpamplona.amethyst.commons.catallax.actions.CatallaxTemplates
import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxTaskState
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.model.composer.EditedEvent
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.arbiter.tags.CatallaxFeeType
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/** A comma- or space-separated topic field as tags. */
internal fun parseTopics(text: String): List<String> =
    text
        .split(',', ' ', '\n')
        .map { it.trim().removePrefix("#") }
        .filter { it.isNotEmpty() }

/** A sats field as a positive amount, or null. */
internal fun parseSats(text: String): Long? = text.filter { it.isDigit() }.toLongOrNull()?.takeIf { it > 0 }

/**
 * The bounty composer: a new task (kind 33401), or an edit of one the user posted. An edit keeps
 * every tag the form does not show (another app's campaign tags, its zap goal, the worker).
 */
class CatallaxTaskComposerViewModel : ViewModel() {
    private lateinit var account: Account

    val title = mutableStateOf("")
    val description = mutableStateOf("")
    val requirements = mutableStateOf("")
    val amount = mutableStateOf("")
    val deadline = mutableStateOf<Long?>(null)
    val arbiterService = mutableStateOf<CatallaxArbiterEvent?>(null)

    /**
     * The arbiter of the task being edited, when the form can't offer it as a service: the task
     * names its arbiter without a service, or the service is not on this device. Kept until the
     * user picks another, so saving an edit never drops the arbiter (and its escrow).
     */
    val keptArbiter = mutableStateOf<HexKey?>(null)
    private var keptService: ATag? = null
    val topics = mutableStateOf("")
    val url = mutableStateOf("")

    /** A new task funded by anyone through a NIP-75 zap goal, instead of by the patron alone. */
    val crowdfund = mutableStateOf(false)
    val isPublishing = mutableStateOf(false)

    private val edited = EditedEvent({ it as? CatallaxTaskEvent })

    val isEditing: Boolean get() = edited.isEditing

    fun init(account: Account) {
        if (!::account.isInitialized) this.account = account
    }

    fun loadForEdit(address: Address) {
        val task = edited.open(address) ?: return
        title.value = task.title().orEmpty()
        description.value = task.description().orEmpty()
        requirements.value = task.requirements().orEmpty()
        amount.value = task.amountInSats()?.toString().orEmpty()
        deadline.value = task.deadline()
        arbiterService.value = task.arbiterService()?.let { LocalCache.addressables.get(Address(it.kind, it.pubKeyHex, it.dTag))?.event as? CatallaxArbiterEvent }
        if (arbiterService.value == null) {
            keptArbiter.value = task.arbiter()?.pubKey
            keptService = task.arbiterService()
        }
        topics.value = task.topics().filter { it != "catallax" }.joinToString(", ")
        url.value = task.url().orEmpty()
    }

    /** Starts a new task with the service at [address] chosen, when this device has it. */
    fun preselectArbiter(address: String) {
        if (edited.isEditing || arbiterService.value != null) return
        val at = Address.parse(address) ?: return
        arbiterService.value = LocalCache.addressables.get(at)?.event as? CatallaxArbiterEvent
    }

    /** What the worker is paid from [amount] after the chosen arbiter's fee; null without one. */
    fun workerPayout(): Long? {
        val sats = parseSats(amount.value) ?: return null
        val service = arbiterService.value ?: return null
        return service.feeInSats(sats)?.let { sats - it }
    }

    fun chooseArbiterService(service: CatallaxArbiterEvent?) {
        arbiterService.value = service
        keptArbiter.value = null
        keptService = null
    }

    /** The arbiter services this device knows, newest first, for the picker. */
    fun knownArbiterServices(): List<CatallaxArbiterEvent> =
        LocalCache.addressables
            .filterIntoSet(CatallaxArbiterEvent.KIND) { _, note -> note.event is CatallaxArbiterEvent }
            .mapNotNull { it.event as? CatallaxArbiterEvent }
            .sortedByDescending { it.createdAt }

    /** Whether [service] takes a task of the amount typed so far. */
    fun accepts(service: CatallaxArbiterEvent): Boolean {
        val sats = parseSats(amount.value) ?: return true
        return (service.minAmountInSats()?.let { sats >= it } ?: true) && (service.maxAmountInSats()?.let { sats <= it } ?: true)
    }

    fun isValid() = title.value.isNotBlank() && parseSats(amount.value) != null && !edited.isMissing

    suspend fun publish(): Boolean {
        if (!isValid()) return false
        isPublishing.value = true
        try {
            val service = arbiterService.value
            val details =
                CatallaxTemplates.TaskDetails(
                    title = title.value,
                    description = description.value,
                    requirements = requirements.value,
                    amountInSats = parseSats(amount.value) ?: return false,
                    deadline = deadline.value,
                    arbiter = service?.arbiter()?.pubKey ?: service?.pubKey ?: keptArbiter.value,
                    arbiterService = service?.let { ATag(it.kind, it.pubKey, it.dTag(), null) } ?: keptService?.takeIf { keptArbiter.value != null },
                    topics = parseTopics(topics.value),
                    url = url.value,
                )
            val original = edited.newest()
            if (original != null) {
                // The arbiter or the worker may have moved the task since: edit the version that counts.
                val current = CatallaxTaskEvent.latestAuthorized(original.patronAddress(), CatallaxTaskState.versions(original)) ?: original
                return runCatchingCancellable { account.signAndComputeBroadcast(CatallaxTemplates.editTask(current, details)) }.isSuccess
            }
            val patron = account.signer.pubKey
            val dTag = CatallaxTemplates.slug(details.title)
            return runCatchingCancellable {
                val goal =
                    if (crowdfund.value) {
                        account.signAndComputeBroadcast(
                            CatallaxTemplates.crowdfundGoal(
                                patron,
                                dTag,
                                details,
                                account.outboxRelays.flow.value
                                    .toList(),
                            ),
                        )
                    } else {
                        null
                    }
                account.signAndComputeBroadcast(CatallaxTemplates.newTask(patron, details, dTag = dTag, crowdfundGoal = goal?.id))
            }.isSuccess
        } finally {
            isPublishing.value = false
        }
    }
}

/** The arbiter service composer: a new kind-33400 announcement, or an edit of the user's own. */
class CatallaxArbiterComposerViewModel : ViewModel() {
    private lateinit var account: Account

    val name = mutableStateOf("")
    val about = mutableStateOf("")
    val policyText = mutableStateOf("")
    val policyUrl = mutableStateOf("")
    val feeType = mutableStateOf(CatallaxFeeType.PERCENTAGE)

    /** Sats when flat; a percentage (5 for 5 %) when a percentage, written as the draft's 0..1 fraction. */
    val fee = mutableStateOf("")
    val minAmount = mutableStateOf("")
    val maxAmount = mutableStateOf("")
    val topics = mutableStateOf("")
    val url = mutableStateOf("")
    val isPublishing = mutableStateOf(false)

    private val edited = EditedEvent({ it as? CatallaxArbiterEvent })

    val isEditing: Boolean get() = edited.isEditing

    fun init(account: Account) {
        if (!::account.isInitialized) this.account = account
    }

    fun loadForEdit(address: Address) {
        val service = edited.open(address) ?: return
        name.value = service.name().orEmpty()
        about.value = service.about().orEmpty()
        policyText.value = service.policyText().orEmpty()
        policyUrl.value = service.policyUrl().orEmpty()
        service.feeType()?.let { feeType.value = it }
        fee.value =
            when (service.feeType()) {
                CatallaxFeeType.PERCENTAGE -> service.feeFraction()?.let { formatPercentNumber(it * 100) }.orEmpty()
                else -> service.flatFeeInSats()?.toString().orEmpty()
            }
        minAmount.value = service.minAmountInSats()?.toString().orEmpty()
        maxAmount.value = service.maxAmountInSats()?.toString().orEmpty()
        topics.value = service.topics().filter { it != "catallax" }.joinToString(", ")
        url.value = service.url().orEmpty()
    }

    /** The fee as the draft writes it: sats, or the fraction 0..1. Null when the field does not parse. */
    fun feeAmount(): String? =
        when (feeType.value) {
            CatallaxFeeType.FLAT -> {
                fee.value
                    .trim()
                    .toLongOrNull()
                    ?.takeIf { it >= 0 }
                    ?.toString()
            }

            CatallaxFeeType.PERCENTAGE -> {
                fee.value
                    .trim()
                    .removeSuffix("%")
                    .replace(',', '.')
                    .toDoubleOrNull()
                    ?.takeIf { it in 0.0..100.0 }
                    ?.let { formatFraction(it / 100) }
            }
        }

    /** What the arbiter earns on a bounty of [sats] at the fee typed so far; null when it does not parse. */
    fun earningsOn(sats: Long): Long? {
        val amount = feeAmount() ?: return null
        return when (feeType.value) {
            CatallaxFeeType.FLAT -> amount.toLongOrNull()
            CatallaxFeeType.PERCENTAGE -> amount.toDoubleOrNull()?.let { (sats * it).toLong() }
        }
    }

    fun isValid() = name.value.isNotBlank() && feeAmount() != null && !edited.isMissing

    suspend fun publish(): Boolean {
        if (!isValid()) return false
        isPublishing.value = true
        try {
            val details =
                CatallaxTemplates.ArbiterDetails(
                    name = name.value,
                    about = about.value,
                    policyText = policyText.value,
                    policyUrl = policyUrl.value,
                    feeType = feeType.value,
                    feeAmount = feeAmount() ?: return false,
                    minAmountInSats = parseSats(minAmount.value),
                    maxAmountInSats = parseSats(maxAmount.value),
                    topics = parseTopics(topics.value),
                    url = url.value,
                )
            val template = CatallaxTemplates.arbiterService(account.signer.pubKey, details, edited.newest())
            return runCatchingCancellable { account.signAndComputeBroadcast(template) }.isSuccess
        } finally {
            isPublishing.value = false
        }
    }

    private fun formatPercentNumber(value: Double): String {
        val rounded = kotlin.math.round(value * 100) / 100
        return if (rounded == kotlin.math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
    }

    private fun formatFraction(value: Double): String {
        // Four decimals is a hundredth of a percent; trailing zeros dropped ("0.05", not "0.0500").
        val scaled = kotlin.math.round(value * 10000).toLong()
        val whole = scaled / 10000
        val frac = (scaled % 10000).toString().padStart(4, '0').trimEnd('0')
        return if (frac.isEmpty()) whole.toString() else "$whole.$frac"
    }
}

/** A worker's bid on a task: what they ask, when they will deliver, and their pitch. */
class CatallaxBidViewModel : ViewModel() {
    private lateinit var account: Account

    val amount = mutableStateOf("")
    val eta = mutableStateOf<Long?>(null)
    val message = mutableStateOf("")
    val isPublishing = mutableStateOf(false)

    fun init(
        account: Account,
        task: CatallaxTaskEvent,
    ) {
        if (!::account.isInitialized) {
            this.account = account
            if (amount.value.isEmpty()) amount.value = task.amountInSats()?.toString().orEmpty()
        }
    }

    fun isValid() = parseSats(amount.value) != null && message.value.isNotBlank()

    suspend fun publish(task: CatallaxTaskEvent): Boolean {
        if (!isValid()) return false
        isPublishing.value = true
        try {
            val template = CatallaxTemplates.bid(task, null, message.value, parseSats(amount.value) ?: return false, eta.value)
            return runCatchingCancellable { account.signAndComputeBroadcast(template) }.isSuccess
        } finally {
            isPublishing.value = false
        }
    }
}

/**
 * The arbiter's ruling on a task: how it ended, notes, and the receipts of the payout (the zap
 * to the worker, or the refund to the patron): the ones paid from the task's card ([prefill]), or
 * pasted from a wallet.
 */
class CatallaxConcludeViewModel : ViewModel() {
    private lateinit var account: Account

    val resolution = mutableStateOf(CatallaxResolution.SUCCESSFUL)
    val details = mutableStateOf("")
    val receipts = mutableStateOf("")
    val isPublishing = mutableStateOf(false)

    fun init(account: Account) {
        if (!::account.isInitialized) this.account = account
    }

    /**
     * Fills the receipts with the zaps on the task that paid the worker or refunded the patron,
     * so a payout made from the task's card needs no pasting.
     */
    fun prefill(state: CatallaxTaskState) {
        if (receipts.value.isBlank() && state.payouts.isNotEmpty()) {
            receipts.value = state.payouts.joinToString("\n") { it.receiptId }
        }
    }

    /** The receipt ids typed (hex event ids), one per line or comma. */
    fun receiptIds(): List<HexKey> =
        receipts.value
            .split(',', ' ', '\n')
            .map { it.trim().lowercase() }
            .filter { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
            .distinct()

    suspend fun publish(task: CatallaxTaskEvent): Boolean {
        isPublishing.value = true
        try {
            val template = CatallaxTemplates.conclusion(task, account.signer.pubKey, resolution.value, details.value, receiptIds())
            return runCatchingCancellable { account.signAndComputeBroadcast(template) }.isSuccess
        } finally {
            isPublishing.value = false
        }
    }
}
