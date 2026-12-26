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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.util

import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.math.roundToLong

/** The browser's IANA time zone ("America/Sao_Paulo"). */
internal fun browserTimeZoneId(): String = js("new Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'")

/** How many seconds the browser's own zone is ahead of UTC at [epochSeconds]. */
internal fun browserUtcOffsetSeconds(epochSeconds: Long): Long = (timezoneOffsetMinutes(jsEpochMillis(epochSeconds)) * -60).roundToLong()

// Minutes behind UTC, hence the sign above.
private fun timezoneOffsetMinutes(epochMillis: Double): Double = js("new Date(epochMillis).getTimezoneOffset()")

/** An IANA zone other than the browser's own. JS has no offset lookup for one, so its wall clock is read back. */
internal class BrowserTimeZone private constructor(
    private val format: ZoneClock,
) {
    /** How many seconds this zone is ahead of UTC at [epochSeconds]. */
    fun utcOffsetSeconds(epochSeconds: Long): Long = zoneOffsetSeconds(format, jsEpochMillis(epochSeconds)).roundToLong()

    companion object {
        /** The zone named [id], or null when this browser doesn't know it. */
        fun of(id: String): BrowserTimeZone? = zoneClock(id)?.let { BrowserTimeZone(it) }
    }
}

private external interface ZoneClock : JsAny

private fun zoneClock(id: String): ZoneClock? =
    js(
        """(() => {
            if (!id) return null
            try {
                return new Intl.DateTimeFormat('en-US', {
                    timeZone: id, calendar: 'gregory', numberingSystem: 'latn', hourCycle: 'h23',
                    era: 'short', year: 'numeric', month: 'numeric', day: 'numeric',
                    hour: 'numeric', minute: 'numeric', second: 'numeric'
                })
            } catch (e) {
                return null
            }
        })()""",
    )

private fun zoneOffsetSeconds(
    format: ZoneClock,
    epochMillis: Double,
): Double =
    js(
        """(() => {
            // A day inside a Date's range, so the wall clock fits one too.
            const instant = Math.max(-8.6399e15, Math.min(8.6399e15, epochMillis))
            const at = {}
            for (const part of format.formatToParts(instant)) at[part.type] = part.value
            const wall = new Date(0)
            wall.setUTCFullYear(at.era === 'BC' ? 1 - at.year : at.year, at.month - 1, at.day)
            wall.setUTCHours(at.hour % 24, at.minute, at.second)
            return wall.getTime() / 1000 - Math.floor(instant / 1000)
        })()""",
    )
