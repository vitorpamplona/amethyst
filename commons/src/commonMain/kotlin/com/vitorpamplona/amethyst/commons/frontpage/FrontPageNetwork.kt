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
package com.vitorpamplona.amethyst.commons.frontpage

import com.vitorpamplona.amethyst.commons.routstr.RoutstrErrors
import com.vitorpamplona.amethyst.commons.routstr.RoutstrFailure
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.nipFAAgentKeys.tags.AgentKeyTag

/** Why the writer failed, for the UI to put in words (commons has no strings). */
enum class WriterFailure {
    REJECTED,
    NO_CREDIT,
    RATE_LIMITED,
    UNKNOWN_MODEL,
    UNREACHABLE,
    EMPTY,
    HTTP,
    UNSUPPORTED,

    /** The answer stopped before the page was done: an error frame, a `finish_reason` other than `stop`, or no end at all. */
    CUT_OFF,

    /** The key's URL breaks NIP-FA's https rule, so the key was never sent. */
    INSECURE_URL,

    /** A Routstr node's 402 `insufficient_balance`: the key works, its balance is too low for this model. */
    LOW_BALANCE,

    /** A Routstr node's 401 `key_not_found`: the key belongs to another node. */
    KEY_NOT_ON_NODE,

    /** A Routstr node's 424: its own provider is down. Nothing was spent. */
    UPSTREAM_DOWN,

    /** A Routstr node's 503 `payment_settlement_failed`: it charged and withheld the answer. Never resent on its own. */
    SETTLEMENT_FAILED,

    /**
     * The provider account reached the spending limit its owner set (Anthropic's 400 "You have
     * reached your specified API usage limits"). Every call fails until it resets
     * ([WriterException.resumesAt], when the provider said) or the owner raises it.
     */
    SPEND_LIMIT,
}

class WriterException(
    val failure: WriterFailure,
    val status: Int? = null,
    /** What the provider said, trimmed; shown only for [WriterFailure.HTTP]. */
    val providerSaid: String = "",
    /** For [WriterFailure.LOW_BALANCE]: the sats to top up, when the node said. */
    val shortfallSats: Long? = null,
    /** For [WriterFailure.SPEND_LIMIT]: when the provider said the key works again, unix seconds. */
    val resumesAt: Long? = null,
) : Exception("Writer failed: $failure ${status ?: ""}")

fun failureFor(status: Int): WriterFailure =
    when (status) {
        401, 403 -> WriterFailure.REJECTED
        402 -> WriterFailure.NO_CREDIT
        429 -> WriterFailure.RATE_LIMITED
        404 -> WriterFailure.UNKNOWN_MODEL
        424 -> WriterFailure.UPSTREAM_DOWN
        else -> WriterFailure.HTTP
    }

/**
 * [status] with the error [body] read: a Routstr node's codes (`insufficient_balance`,
 * `key_not_found`, `payment_settlement_failed`, `UPSTREAM_UNAVAILABLE`, in `{error}` or
 * `{detail:{error}}`) say more than the status does. Any other provider reads as [failureFor].
 */
fun writerExceptionFor(
    status: Int,
    body: String,
): WriterException {
    val said =
        body
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(160)
    val routstr = RoutstrErrors.parse(status, body)
    val message = routstr.message.orEmpty()
    val failure =
        when {
            isSpendLimit(message) -> WriterFailure.SPEND_LIMIT
            isOutOfCredit(routstr.code, message) -> WriterFailure.NO_CREDIT
            routstr.code.equals("insufficient_balance", ignoreCase = true) -> WriterFailure.LOW_BALANCE
            routstr.code.equals("key_not_found", ignoreCase = true) -> WriterFailure.KEY_NOT_ON_NODE
            routstr.failure == RoutstrFailure.PAYMENT_SETTLEMENT_FAILED -> WriterFailure.SETTLEMENT_FAILED
            routstr.code.equals("upstream_unavailable", ignoreCase = true) -> WriterFailure.UPSTREAM_DOWN
            routstr.code.equals("upstream_rate_limit", ignoreCase = true) -> WriterFailure.RATE_LIMITED
            else -> failureFor(status)
        }
    return WriterException(
        failure,
        status,
        said,
        routstr.shortfallSats.takeIf { failure == WriterFailure.LOW_BALANCE },
        spendLimitResumesAt(message).takeIf { failure == WriterFailure.SPEND_LIMIT },
    )
}

/** Anthropic's 400 when the account's own spend limit is reached: "You have reached your specified API usage limits. You will regain access on 2026-12-01 at 00:00 UTC." */
internal fun isSpendLimit(message: String): Boolean = message.contains("specified API usage limits", ignoreCase = true)

/**
 * Out of prepaid credit, said in a status that doesn't: OpenAI's 429 `insufficient_quota` (not a
 * rate limit, so waiting a minute doesn't help) and Anthropic's 400 "Your credit balance is too low".
 */
internal fun isOutOfCredit(
    code: String?,
    message: String,
): Boolean = code.equals("insufficient_quota", ignoreCase = true) || message.contains("credit balance is too low", ignoreCase = true)

private val REGAIN_ACCESS = Regex("""regain access on (\d{4})-(\d{2})-(\d{2}) at (\d{2}):(\d{2}) UTC""", RegexOption.IGNORE_CASE)

/** The "regain access on 2026-12-01 at 00:00 UTC" of an Anthropic spend-limit message, as unix seconds; null when it isn't there. */
internal fun spendLimitResumesAt(message: String): Long? {
    val (y, mo, d, h, mi) = REGAIN_ACCESS.find(message)?.destructured ?: return null
    val month = mo.toInt()
    val day = d.toInt()
    if (month !in 1..12 || day !in 1..31 || h.toInt() > 23 || mi.toInt() > 59) return null
    return daysFromCivil(y.toInt(), month, day) * 86_400L + h.toInt() * 3_600L + mi.toInt() * 60L
}

/** Days since 1970-01-01 of a proleptic Gregorian date (Howard Hinnant's days_from_civil). */
private fun daysFromCivil(
    year: Int,
    month: Int,
    day: Int,
): Long {
    val y = (if (month <= 2) year - 1 else year).toLong()
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val mp = (month + 9) % 12
    val doy = (153 * mp + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097 + doe - 719_468
}

/** The models `GET {url}/models` lists for this key, with prices where it gives them; ranking them is [rankModels]'s job. */
expect suspend fun IRoleBasedHttpClientBuilder.listAgentModels(key: AgentKeyTag): List<AgentModel>

/**
 * One Chat Completions call, streamed so the reader sees the model think and the page arrive
 * ([onEvent]: sent, first byte, reasoning, text); non-streamed when the provider refuses a stream,
 * said with [WriterEvent.AllAtOnce] before the whole answer comes. [maxTokens] and [effort] go
 * out as [chatRequestBody] maps them; a provider that refuses the request outright (400 or 422)
 * while it carries them is asked once more without them, as before they existed. A call with
 * pictures is sent once: what is refused there is a picture, which the caller asks about apart.
 * @throws WriterException
 */
expect suspend fun IRoleBasedHttpClientBuilder.chatComplete(
    key: AgentKeyTag,
    model: String,
    messages: List<ChatMessage>,
    maxTokens: Int? = null,
    effort: WritingEffort = WritingEffort.STANDARD,
    onEvent: (WriterEvent) -> Unit,
): Written
