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
package com.vitorpamplona.amethyst.commons.polls

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.toDoubleValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val ZERO = BigDecimal(0)

@Stable
data class PollOption(
    val option: Int,
    val descriptor: String,
    var zappedValue: MutableState<BigDecimal> = mutableStateOf(ZERO),
    var tally: MutableState<Float> = mutableFloatStateOf(0f),
    var consensusThreadhold: MutableState<Boolean> = mutableStateOf(false),
    var zappedByLoggedIn: MutableState<Boolean> = mutableStateOf(false),
)

@Stable
class PollNoteViewModel : ViewModel() {
    private lateinit var account: Account
    private var pollNote: Note? = null

    private var rules: ZapPollRules? = null
    private val valueMaximum: Long? get() = rules?.maximum
    private val valueMinimum: Long? get() = rules?.minimum

    private var totalZapped: BigDecimal = ZERO
    private var wasZappedByLoggedInAccount: Boolean = false

    var canZap = mutableStateOf(false)
    var tallies: List<PollOption> = emptyList()

    fun init(acc: Account) {
        account = acc
    }

    fun load(note: Note?) {
        if (pollNote != note) {
            pollNote = note
            rules = ZapPollRules(pollNote?.event as ZapPollEvent)

            totalZapped = ZERO
            wasZappedByLoggedInAccount = false

            canZap.value = checkIfCanZap()

            tallies = rules?.options?.map { (option, text) -> PollOption(option, text) } ?: emptyList()
        }
    }

    fun refreshTallies() {
        viewModelScope.launch(Dispatchers.IO) {
            val rules = rules ?: return@launch
            val receipts =
                pollNote
                    ?.zaps
                    ?.values
                    ?.mapNotNull { it?.event as? ZapReceiptEvent }
                    .orEmpty()
            totalZapped = rules.totalSats(receipts)
            wasZappedByLoggedInAccount = false
            wasZappedByLoggedInAccount = account.zaps.calculateIfNoteWasZappedByAccount(pollNote, 0)
            canZap.value = checkIfCanZap()

            tallies.forEach {
                val zappedValue = rules.satsOn(it.option, receipts)
                val share = rules.share(zappedValue, totalZapped)

                it.zappedValue.value = zappedValue
                it.tally.value = share.toFloat()
                it.consensusThreadhold.value = rules.reachesConsensus(share)
                it.zappedByLoggedIn.value = account.userProfile().let { it1 -> cachedIsPollOptionZappedBy(it.option, it1) }
            }
        }
    }

    fun checkIfCanZap(): Boolean {
        val account = account
        val note = pollNote ?: return false
        return account.userProfile() != note.author && !wasZappedByLoggedInAccount
    }

    fun isVoteAmountAtomic() = rules?.isFixedPrice() == true

    fun isPollClosed(): Boolean = rules?.isClosed() == true

    fun voteAmountPlaceHolderText(sats: String): String =
        when {
            valueMinimum == null && valueMaximum == null -> sats
            valueMinimum == null -> "1—$valueMaximum $sats"
            valueMaximum == null -> ">$valueMinimum $sats"
            else -> "$valueMinimum—$valueMaximum $sats"
        }

    fun inputVoteAmountLong(textAmount: String) =
        if (textAmount.isEmpty()) {
            null
        } else {
            try {
                textAmount.toLong()
            } catch (e: Exception) {
                null
            }
        }

    fun isValidInputVoteAmount(amount: BigDecimal?): Boolean = amount != null && rules?.isValidAmount(amount.toDoubleValue()) != false

    fun isValidInputVoteAmount(amount: Long?): Boolean = amount != null && rules?.isValidAmount(amount.toDouble()) != false

    suspend fun isPollOptionZappedBy(
        option: Int,
        user: User,
        afterTimeInSeconds: Long,
    ): Boolean = pollNote?.isZappedBy(option, user, afterTimeInSeconds, account) == true

    fun cachedIsPollOptionZappedBy(
        option: Int,
        user: User,
    ): Boolean =
        pollNote!!.zaps.any {
            val zapEvent = it.value?.event as? ZapReceiptEvent
            val privateZapAuthor =
                (it.key.event as? ZapRequestEvent)?.let {
                    account.privateZapsDecryptionCache.cachedPrivateZap(it)
                }
            zapEvent?.zappedPollOption() == option &&
                (it.key.author?.pubkeyHex == user.pubkeyHex || privateZapAuthor?.pubKey == user.pubkeyHex)
        }

    fun createZapOptionsThatMatchThePollingParameters(zapPaymentChoices: List<Long>): List<Long> {
        val options =
            zapPaymentChoices
                .filter { isValidInputVoteAmount(it) }
                .toMutableList()
        if (options.isEmpty()) {
            valueMinimum?.let { minimum ->
                valueMaximum?.let { maximum ->
                    if (minimum != maximum) {
                        options.add(((minimum + maximum) / 2))
                    }
                }
            }
        }
        valueMinimum?.let { options.add(it) }
        valueMaximum?.let { options.add(it) }

        return options.toSet().sorted()
    }
}
