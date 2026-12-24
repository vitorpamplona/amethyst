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
package com.vitorpamplona.amethyst.commons.hosting

import kotlin.math.roundToLong

/**
 * The data transfer the host counted for the server this billing period, as its API reports it:
 * the app never measures it itself (the host bills what it counts, not what the server thinks it
 * sent). Hosts that don't report it give none ([HostingProvider.transfer]).
 */
data class TransferUsage(
    /** What the host counted so far this period, in bytes. */
    val usedBytes: Long,
    /** What the period includes before the host bills extra, in bytes; null when it doesn't say. */
    val includedBytes: Long?,
    /** When the period started and ends, unix seconds; null when the host doesn't say, which leaves out the pace. */
    val periodStart: Long? = null,
    val periodEnd: Long? = null,
    /** True when both numbers count every server on the host account (DigitalOcean pools them). */
    val pooled: Boolean = false,
    /** What the host bills for each TB past [includedBytes], formatted, when its API says. */
    val overagePerTb: String? = null,
    /** True when the host counts a TB as 1024⁴ bytes (Hetzner's "20 TB" is 20 TiB): [formatTransfer] shows its numbers as it does. */
    val binaryUnits: Boolean = false,
) {
    /** Used over included, or null without an allowance. */
    val share: Double? get() = includedBytes?.takeIf { it > 0 }?.let { usedBytes.toDouble() / it }

    /**
     * Where the period ends at the pace so far, over the allowance, or null when the host doesn't
     * say when the period runs or it only just started (a busy first day says little of the month).
     */
    fun projectedShare(at: Long): Double? {
        val start = periodStart ?: return null
        val end = periodEnd ?: return null
        val included = includedBytes?.takeIf { it > 0 } ?: return null
        val elapsed = at - start
        if (elapsed < TransferRules.MIN_PACE_SECONDS || end <= at) return null
        return usedBytes.toDouble() * (end - start) / elapsed / included
    }
}

/** When the transfer is worth telling the owner about. The host never throttles: past the allowance it bills extra. */
object TransferRules {
    /** Most of the month's allowance is gone. */
    const val NEAR = 0.8

    /** The pace runs past the allowance by the period's end. */
    const val PACE = 1.0

    /** The pace counts only after this much of the period. */
    const val MIN_PACE_SECONDS = 3 * 24 * 60 * 60L

    /** The alert for [usage] at [at], or null when the allowance holds. */
    fun alert(
        usage: TransferUsage,
        at: Long,
    ): ServerAlert? {
        val share = usage.share ?: return null
        val projected = usage.projectedShare(at)
        if (share < NEAR && (projected == null || projected <= PACE)) return null
        return ServerAlert(
            kind = ServerAlert.Kind.TRANSFER,
            since = at,
            last = at,
            usedBytes = usage.usedBytes,
            includedBytes = usage.includedBytes,
            projectedBytes = projected?.let { p -> usage.includedBytes?.let { (it * p).toLong() } }?.takeIf { share < NEAR },
            binaryUnits = usage.binaryUnits,
        )
    }
}

/**
 * An amount of transfer as hosts write it: "850 GB", "1.5 TB", "20 TB". [binary] counts 1024 of each
 * unit, for a host that does ([TransferUsage.binaryUnits]), so its allowance reads as it sells it.
 */
fun formatTransfer(
    bytes: Long,
    binary: Boolean = false,
): String {
    val k = if (binary) 1024.0 else 1000.0
    val gb = bytes / (k * k * k)
    val (value, unit) = if (gb >= k) gb / k to "TB" else gb to "GB"
    val tenths = (value * 10).roundToLong()
    val text = if (tenths % 10 == 0L || value >= 100) "${(value).roundToLong()}" else "${tenths / 10}.${tenths % 10}"
    return "$text\u00A0$unit"
}

/** The first second of the calendar month (UTC) that holds [at], and of the next: the hosts that bill by calendar month. */
fun calendarMonthOf(at: Long): Pair<Long, Long> {
    val days = at.floorDiv(DAY)
    val (year, month) = civil(days)
    val start = daysFromCivil(year, month, 1) * DAY
    val end = (if (month == 12) daysFromCivil(year + 1, 1, 1) else daysFromCivil(year, month + 1, 1)) * DAY
    return start to end
}

/** `YYYY-MM` → that month's start and end, unix seconds UTC. */
fun calendarMonth(yearMonth: String): Pair<Long, Long>? {
    val parts = yearMonth.split('-')
    val year = parts.getOrNull(0)?.toLongOrNull() ?: return null
    val month = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 } ?: return null
    return calendarMonthOf(daysFromCivil(year, month, 1) * DAY)
}

private const val DAY = 24 * 60 * 60L

// Howard Hinnant's civil-date algorithms, days since 1970-01-01.
private fun daysFromCivil(
    year: Long,
    month: Int,
    day: Int,
): Long {
    val y = if (month <= 2) year - 1 else year
    val era = y.floorDiv(400L)
    val yoe = y - era * 400
    val mp = (month + 9) % 12
    val doy = (153 * mp + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146097 + doe - 719468
}

private fun civil(days: Long): Pair<Long, Int> {
    val z = days + 719468
    val era = z.floorDiv(146097L)
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val month = (if (mp < 10) mp + 3 else mp - 9).toInt()
    val year = yoe + era * 400 + (if (month <= 2) 1 else 0)
    return year to month
}
