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

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_all_good
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_card_body
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_checking
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_find_a_relay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_needs_attention
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_start
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/*
 * Ways into the Checkup and the Finder from the relay settings (plan §4 and §5 entry points).
 */

/** The "Check my relays" card on top of the relay settings, with the last run's result once there is one. */
@Composable
fun RelayCheckupEntryCard(
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    val state by accountViewModel.relayCheckup.state.collectAsStateWithLifecycle()
    RelayCheckupEntryCard(state, modifier) { nav.nav(Route.RelayCheckup) }
}

@Composable
internal fun RelayCheckupEntryCard(
    state: RelayCheckupState,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val hasReport = state.phase == CheckupPhase.DONE && state.relays.isNotEmpty()
    CheckupCard(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                if (state.phase == CheckupPhase.RUNNING) {
                    CheckupSpinner()
                } else {
                    // The same checklist before and after a run: tinted and badged by the last result once there is one.
                    val status = if (hasReport) state.overallStatus() else null
                    Icon(
                        MaterialSymbols.Checklist,
                        contentDescription = null,
                        tint = status?.color() ?: MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    if (status != null) {
                        StatusDot(
                            status,
                            Modifier
                                .align(Alignment.BottomEnd)
                                .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                            size = 10.dp,
                        )
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(stringRes(Res.string.relay_checkup_start), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val problems = state.problemCount
                val line =
                    when {
                        state.phase == CheckupPhase.RUNNING -> {
                            pluralStringRes(Res.plurals.relay_checkup_checking, state.relays.size, state.relays.size)
                        }

                        hasReport -> {
                            val verdict =
                                if (problems == 0) {
                                    stringRes(Res.string.relay_checkup_all_good)
                                } else {
                                    pluralStringRes(Res.plurals.relay_checkup_needs_attention, problems, problems)
                                }
                            listOfNotNull(verdict, checkedAgo(state.finishedAt)).joinToString(" · ")
                        }

                        else -> {
                            stringRes(Res.string.relay_checkup_card_body)
                        }
                    }
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasReport && problems > 0) state.overallStatus().color() else MaterialTheme.colorScheme.grayText,
                )
            }
            Icon(MaterialSymbols.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.grayText)
        }
    }
}

/** The small "Find a relay" button in a relay list's header, opening the Finder for [role]. */
@Composable
fun FindRelayButton(
    role: RelayRole,
    nav: INav,
) {
    TextButton(onClick = { nav.nav(Route.RelayFinder(role)) }) {
        Text(stringRes(Res.string.relay_checkup_find_a_relay))
    }
}
