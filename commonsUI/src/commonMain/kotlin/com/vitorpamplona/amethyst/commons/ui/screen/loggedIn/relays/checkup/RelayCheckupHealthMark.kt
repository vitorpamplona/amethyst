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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckup
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kept
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_mark_description
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/*
 * The last Checkup's verdict on a relay row of the relay settings: a dot, plus the verdict's word
 * when it is a problem. A pure read of [RelayCheckup.state]; it never starts a check.
 */

/** What the last Checkup said about one relay in one role. */
@Immutable
data class RelayHealthMark(
    val verdict: RelayVerdict,
    val snoozed: Boolean,
) {
    /** A snoozed problem goes grey, like the Checkup's own snoozed rows. */
    val status: CheckStatus get() = if (snoozed) CheckStatus.NOT_TESTED else verdict.status

    /** True when the row spells the verdict out next to the dot. */
    val isProblem: Boolean get() = !snoozed && (verdict.status == CheckStatus.WARN || verdict.status == CheckStatus.BAD)
}

/**
 * [relay]'s mark in [role] from the last finished check of that relay; null when it was never
 * checked in that role, is being checked right now, or was not tested.
 */
fun RelayCheckupState.healthMarkOf(
    relay: NormalizedRelayUrl,
    role: RelayRole,
): RelayHealthMark? {
    val result = relays[relay] ?: return null
    if (result.phase != RelayCheckPhase.DONE) return null
    val verdict = result.perRole[role]?.verdict ?: return null
    if (verdict == RelayVerdict.NOT_TESTED) return null
    return RelayHealthMark(verdict, isSnoozed(relay, role))
}

/** Watches only [relay]'s mark in [role], so a running Checkup does not recompose every row. */
@Composable
fun rememberRelayHealthMark(
    checkup: RelayCheckup,
    relay: NormalizedRelayUrl,
    role: RelayRole,
): RelayHealthMark? {
    val flow = remember(checkup, relay, role) { checkup.state.map { it.healthMarkOf(relay, role) }.distinctUntilChanged() }
    val mark by flow.collectAsStateWithLifecycle(checkup.state.value.healthMarkOf(relay, role))
    return mark
}

/**
 * The dot of [mark], with the verdict's word for a warning or a problem ("Offline"). Tapping it
 * opens the relay's report.
 */
@Composable
fun RelayHealthMarkChip(
    mark: RelayHealthMark,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringRes(mark.verdict.labelRes())
    // "Last checkup: Paid · kept" for a problem the user chose to keep, the report's own wording.
    val verdictText = if (mark.snoozed) label + " · " + stringRes(Res.string.relay_checkup_kept) else label
    val description = stringRes(Res.string.relay_checkup_mark_description, verdictText)
    val color = mark.status.color()
    val shape = RoundedCornerShape(50)
    Surface(
        shape = shape,
        color = if (mark.isProblem) color.copy(alpha = 0.15f) else Color.Transparent,
        modifier =
            modifier
                .padding(start = 6.dp)
                .clip(shape)
                .clickable(onClick = onClick)
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (mark.isProblem) 7.dp else 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            StatusDot(mark.status)
            if (mark.isProblem) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = color,
                    maxLines = 1,
                )
            }
        }
    }
}
