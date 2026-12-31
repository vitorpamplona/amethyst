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

import com.vitorpamplona.amethyst.commons.search.calendar.ZoneOffsets
import com.vitorpamplona.amethyst.commons.util.BrowserTimeZone
import com.vitorpamplona.amethyst.commons.util.browserTimeZoneId
import com.vitorpamplona.amethyst.commons.util.browserUtcOffsetSeconds
import com.vitorpamplona.quartz.nipFBScheduledTasks.CronZone

actual object FrontPageClock {
    private val local = OffsetFrontPageClock { browserUtcOffsetSeconds(it) }

    actual fun dayKey(epochSec: Long): String = local.dayKey(epochSec)

    actual fun nextRun(
        nowEpochSec: Long,
        hour: Int,
        minute: Int,
    ): Long = local.nextRun(nowEpochSec, hour, minute)

    actual fun todayAt(
        nowEpochSec: Long,
        hour: Int,
        minute: Int,
    ): Long = local.todayAt(nowEpochSec, hour, minute)

    actual fun localZone(): String? = browserTimeZoneId().takeIf { cronZone(it) != null }

    actual fun cronZone(zone: String?): CronZone? =
        OffsetFrontPageClock.cronZone(zone) { name ->
            BrowserTimeZone.of(name)?.let { known -> ZoneOffsets { known.utcOffsetSeconds(it) } }
        }
}
