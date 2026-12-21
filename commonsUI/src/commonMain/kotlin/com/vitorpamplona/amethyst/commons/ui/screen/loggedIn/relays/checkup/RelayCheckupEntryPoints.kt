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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_list
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_checking
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_find_a_relay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_not_checked
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_pill_issues
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_row_all_healthy
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_row_never_run
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/*
 * Ways into the Checkup and the Finder from the relay settings (plan §4 and §5 entry points).
 */

/**
 * The one Checkup line on top of the relay settings: "2 issues · checked 3 hours ago", "All relays
 * healthy · checked …", or "Check your relays" before the first run. Opens the Checkup.
 */
@Composable
fun RelayCheckupStatusRow(
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    val state by accountViewModel.relayCheckup.state.collectAsStateWithLifecycle()
    RelayCheckupStatusRow(state, modifier) { nav.nav(Route.RelayCheckup()) }
}

@Composable
internal fun RelayCheckupStatusRow(
    state: RelayCheckupState,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val hasReport = state.phase == CheckupPhase.DONE && state.relays.isNotEmpty()
    // The same checklist before and after a run: tinted and badged by the last result once there is one.
    val status = if (hasReport) state.overallStatus() else null
    CheckupCard(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                if (state.phase == CheckupPhase.RUNNING) {
                    CheckupSpinner()
                } else {
                    Icon(
                        MaterialSymbols.Checklist,
                        contentDescription = null,
                        tint = status?.color() ?: MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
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
            val problems = remember(state) { state.problemCount }
            val grey = MaterialTheme.colorScheme.grayText
            val line =
                when {
                    state.phase == CheckupPhase.RUNNING -> {
                        AnnotatedString(pluralStringRes(Res.plurals.relay_checkup_checking, state.relays.size, state.relays.size))
                    }

                    hasReport -> {
                        val notChecked = state.relaysNotChecked()
                        val verdict =
                            if (problems == 0 && notChecked > 0) {
                                // A stopped run: healthy so far, not "all".
                                pluralStringRes(Res.plurals.relay_checkup_not_checked, notChecked, notChecked)
                            } else if (problems == 0) {
                                stringRes(Res.string.relay_checkup_row_all_healthy)
                            } else {
                                pluralStringRes(Res.plurals.relay_checkup_pill_issues, problems, problems)
                            }
                        val verdictColor = if (problems == 0) MaterialTheme.colorScheme.onSurface else state.overallStatus().color()
                        val ago = checkedAgo(state.finishedAt)
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = verdictColor, fontWeight = FontWeight.SemiBold)) { append(verdict) }
                            if (ago != null) withStyle(SpanStyle(color = grey)) { append(" · $ago") }
                        }
                    }

                    else -> {
                        AnnotatedString(stringRes(Res.string.relay_checkup_row_never_run))
                    }
                }
            Text(
                text = line,
                style = MaterialTheme.typography.titleSmall,
                color = if (state.phase == CheckupPhase.RUNNING) grey else MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(MaterialSymbols.ChevronRight, contentDescription = null, tint = grey)
        }
    }
}

/** A list's header buttons in Relay Settings: check just this list, and find a relay for it. */
@Composable
fun RelayListButtons(
    role: RelayRole,
    nav: INav,
) {
    Column(horizontalAlignment = Alignment.End) {
        CheckListButton(role, nav)
        FindRelayButton(role, nav)
    }
}

/** Opens the Checkup checking only [role]'s relays; the rest of the report stays as it was. */
@Composable
fun CheckListButton(
    role: RelayRole,
    nav: INav,
) {
    TextButton(onClick = { nav.nav(Route.RelayCheckup(listOf(role))) }) {
        Text(stringRes(Res.string.relay_checkup_check_list))
    }
}

@Composable
fun FindRelayButton(
    role: RelayRole,
    nav: INav,
) {
    TextButton(onClick = { nav.nav(Route.RelayFinder(role)) }) {
        Text(stringRes(Res.string.relay_checkup_find_a_relay))
    }
}
