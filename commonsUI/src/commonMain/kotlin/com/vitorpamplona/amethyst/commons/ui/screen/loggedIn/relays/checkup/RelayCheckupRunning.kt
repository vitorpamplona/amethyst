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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_checking
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_done_count
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_section_done
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_section_now
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_section_up_next
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText

/*
 * Screen B: a check in progress. Results stream in relay by relay; every relay mid-check says in
 * plain words what it is doing, which doubles as why the check exists.
 */

@Composable
internal fun CheckupRunningList(
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    contentPadding: PaddingValues,
) {
    // Every publish replaces one relay's result and keeps the others' instances, so the rows below
    // (one composable per relay) skip unless their own relay changed.
    val all = remember(state.relays) { state.relays.values.toList() }
    val now = remember(all) { all.filter { it.phase != RelayCheckPhase.DONE && it.phase != RelayCheckPhase.WAITING } }
    val waiting = remember(all) { all.filter { it.phase == RelayCheckPhase.WAITING } }
    val done = remember(all) { all.filter { it.phase == RelayCheckPhase.DONE } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "progress") { RunningProgressCard(all.size, done.size) }
        if (now.isNotEmpty()) {
            item(key = "now-label") { SectionLabel(stringRes(Res.string.relay_checkup_section_now)) }
            item(key = "now") {
                CheckupCard {
                    now.forEachIndexed { index, relay ->
                        if (index > 0) RowDivider()
                        key(relay.relay) { NowRow(relay, iconOf) }
                    }
                }
            }
        }
        if (done.isNotEmpty()) {
            item(key = "done-label") { SectionLabel(stringRes(Res.string.relay_checkup_section_done)) }
            item(key = "done") {
                CheckupCard {
                    done.forEachIndexed { index, relay ->
                        if (index > 0) RowDivider()
                        key(relay.relay) { DoneRow(relay, iconOf, actions) }
                    }
                }
            }
        }
        if (waiting.isNotEmpty()) {
            item(key = "waiting-label") { SectionLabel(stringRes(Res.string.relay_checkup_section_up_next)) }
            item(key = "waiting") {
                CheckupCard {
                    waiting.forEachIndexed { index, relay ->
                        if (index > 0) RowDivider()
                        key(relay.relay) { WaitingRow(relay, iconOf) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NowRow(
    relay: RelayResult,
    iconOf: RelayIconUrl,
) {
    CheckupRelayRow(
        relay = relay.relay,
        iconUrl = relay.iconUrl(relay.relay, iconOf),
        line = phaseLine(relay),
        trailing = {
            if (relay.progress == null) {
                CheckupSpinner()
            }
        },
        below =
            relay.progress?.let { progress ->
                {
                    LinearProgressIndicator(
                        progress = { if (progress.total == 0) 0f else progress.done.toFloat() / progress.total },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            },
    )
}

@Composable
private fun DoneRow(
    relay: RelayResult,
    iconOf: RelayIconUrl,
    actions: RelayCheckupActions,
) {
    val worst = relay.worst
    CheckupRelayRow(
        relay = relay.relay,
        iconUrl = relay.iconUrl(relay.relay, iconOf),
        line = doneLine(relay),
        lineStatus = worst.status,
        onClick = { actions.openReport(relay.relay) },
        trailing = { VerdictPill(worst) },
    )
}

@Composable
private fun WaitingRow(
    relay: RelayResult,
    iconOf: RelayIconUrl,
) {
    CheckupRelayRow(
        relay = relay.relay,
        iconUrl = relay.iconUrl(relay.relay, iconOf),
        line = rolesLine(relay.roles),
    )
}

@Composable
private fun RowDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

@Composable
internal fun RunningProgressCard(
    total: Int,
    done: Int,
) {
    CheckupCard {
        CardTitle(pluralStringRes(Res.plurals.relay_checkup_checking, total, total)) {
            Text(
                stringRes(Res.string.relay_checkup_done_count, done),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.grayText,
            )
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { if (total == 0) 0f else done.toFloat() / total },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** "Posts · Reach you · Invites" */
@Composable
internal fun rolesLine(roles: Collection<RelayRole>): String =
    RelayRole.CHECKUP_ORDER
        .filter { it in roles }
        .map { stringRes(it.shortRes()) }
        .joinToString(" · ")

/** A finished relay in one line: its roles when all is well, else its worst role and what is wrong there. */
@Composable
internal fun doneLine(relay: RelayResult): String {
    val worst = relay.worstRoleResult()
    return if (worst == null || worst.verdict == RelayVerdict.GOOD || worst.verdict.status == CheckStatus.NOT_TESTED) {
        rolesLine(relay.roles)
    } else {
        stringRes(worst.role.shortRes()) + " · " + evidenceLine(relay, worst)
    }
}
