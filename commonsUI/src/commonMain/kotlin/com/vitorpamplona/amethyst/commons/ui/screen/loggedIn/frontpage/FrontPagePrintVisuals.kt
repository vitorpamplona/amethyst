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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.frontpage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageClock
import com.vitorpamplona.amethyst.commons.frontpage.PrintStep
import com.vitorpamplona.amethyst.commons.frontpage.WriterFailure
import com.vitorpamplona.amethyst.commons.frontpage.dayOfWeek
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.front_page_charged
import com.vitorpamplona.amethyst.commons.resources.front_page_hop_key
import com.vitorpamplona.amethyst.commons.resources.front_page_hop_model
import com.vitorpamplona.amethyst.commons.resources.front_page_hop_page
import com.vitorpamplona.amethyst.commons.resources.front_page_hop_provider
import com.vitorpamplona.amethyst.commons.resources.front_page_not_charged
import com.vitorpamplona.amethyst.commons.resources.front_page_track_check
import com.vitorpamplona.amethyst.commons.resources.front_page_track_desks
import com.vitorpamplona.amethyst.commons.resources.front_page_track_publish
import com.vitorpamplona.amethyst.commons.resources.front_page_track_rank
import com.vitorpamplona.amethyst.commons.resources.front_page_track_write
import com.vitorpamplona.amethyst.commons.ui.components.visual.HopChain
import com.vitorpamplona.amethyst.commons.ui.components.visual.StepTrack
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.TrackStep
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.note.DateSkeletonFormatter
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A print's five stages as a track: rank, read the desks, write, check, publish. The current one
 * rings; the ones before it are ticked. It sits over the step's own line ("Reading the desks · 3
 * of 8"), so how far along the print is reads before the words do.
 */
@Composable
fun PrintTrack(
    step: PrintStep,
    modifier: Modifier = Modifier,
) {
    val current =
        when (step) {
            PrintStep.Probe -> 0
            is PrintStep.Pull -> 1
            is PrintStep.Write -> 2
            is PrintStep.Check -> 3
        }
    StepTrack(
        steps =
            listOf(
                TrackStep(MaterialSymbols.Search, stringRes(Res.string.front_page_track_rank)),
                TrackStep(MaterialSymbols.MoveToInbox, stringRes(Res.string.front_page_track_desks)),
                TrackStep(MaterialSymbols.EditNote, stringRes(Res.string.front_page_track_write)),
                TrackStep(MaterialSymbols.FactCheck, stringRes(Res.string.front_page_track_check)),
                TrackStep(MaterialSymbols.Public, stringRes(Res.string.front_page_track_publish)),
            ),
        current = current,
        modifier = modifier,
    )
}

/**
 * Where a failed print broke, as the path it takes: your key → the provider → the model → the
 * page, with the broken link in red. Null for a failure that is not on that path (this device
 * can't print at all).
 */
private fun WriterFailure.brokenAfter(): Int? =
    when (this) {
        WriterFailure.REJECTED,
        WriterFailure.NO_CREDIT,
        WriterFailure.LOW_BALANCE,
        WriterFailure.KEY_NOT_ON_NODE,
        WriterFailure.INSECURE_URL,
        WriterFailure.SPEND_LIMIT,
        WriterFailure.RATE_LIMITED,
        WriterFailure.UNREACHABLE,
        -> 0

        WriterFailure.UNKNOWN_MODEL,
        WriterFailure.UPSTREAM_DOWN,
        WriterFailure.HTTP,
        WriterFailure.SETTLEMENT_FAILED,
        -> 1

        WriterFailure.EMPTY,
        WriterFailure.CUT_OFF,
        -> 2

        WriterFailure.UNSUPPORTED -> null
    }

/**
 * Whether the failure cost money, only where it is known: the key never left this device, the
 * provider was never reached, or the node's provider was down (nothing spent), against a Routstr
 * node that charged and withheld the page. Null where it can't be told from here.
 */
private fun WriterFailure.charged(): Boolean? =
    when (this) {
        WriterFailure.INSECURE_URL, WriterFailure.UNREACHABLE, WriterFailure.UPSTREAM_DOWN -> false
        WriterFailure.SETTLEMENT_FAILED -> true
        else -> null
    }

/** A failed print's path with its broken link, and the Charged / Not charged chip when it is known. */
@Composable
fun PrintFailureChain(
    failure: WriterFailure,
    modifier: Modifier = Modifier,
) {
    val broken = failure.brokenAfter() ?: return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HopChain(
            hops =
                listOf(
                    TrackStep(MaterialSymbols.Key, stringRes(Res.string.front_page_hop_key)),
                    TrackStep(MaterialSymbols.Storage, stringRes(Res.string.front_page_hop_provider)),
                    TrackStep(MaterialSymbols.SmartToy, stringRes(Res.string.front_page_hop_model)),
                    TrackStep(MaterialSymbols.AutoMirrored.Article, stringRes(Res.string.front_page_hop_page)),
                ),
            brokenAfter = broken,
        )
        when (failure.charged()) {
            true -> {
                TonedPill(symbol = MaterialSymbols.Paid, label = stringRes(Res.string.front_page_charged), tone = VisualTone.BAD)
            }

            false -> {
                TonedPill(symbol = MaterialSymbols.MoneyOff, label = stringRes(Res.string.front_page_not_charged), tone = VisualTone.GOOD)
            }

            null -> {}
        }
    }
}

/**
 * The week as seven dots, Monday first in ISO order but named in the reader's language, the days
 * the schedule prints filled: "every weekday" or "Mon, Wed, Fri" seen at once.
 */
@Composable
fun ScheduleDayStrip(
    weekdays: Set<Int>?,
    ink: Color,
    modifier: Modifier = Modifier,
) {
    val letters =
        remember {
            val format = DateSkeletonFormatter("EEEEE")
            val noon = FrontPageClock.todayAt(TimeUtils.now(), 12, 0)
            val today = dayOfWeek(FrontPageClock.dayKey(noon)) ?: 1
            (1..7).map { format.format((noon + (it - today) * 86_400L) * 1000) }
        }
    val on = MaterialTheme.colorScheme.primary
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        letters.forEachIndexed { i, letter ->
            val printing = weekdays == null || (i + 1) in weekdays
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .then(if (printing) Modifier.background(on) else Modifier.border(1.dp, ink.copy(alpha = 0.35f), CircleShape)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    letter,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (printing) FontWeight.Bold else FontWeight.Normal,
                    color = if (printing) MaterialTheme.colorScheme.onPrimary else ink.copy(alpha = 0.6f),
                )
            }
        }
    }
}
