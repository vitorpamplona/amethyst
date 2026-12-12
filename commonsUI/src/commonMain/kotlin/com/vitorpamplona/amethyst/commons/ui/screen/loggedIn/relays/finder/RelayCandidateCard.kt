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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.finder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.ReplaceableState
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.relays.finder.CandidateSource
import com.vitorpamplona.amethyst.commons.relays.finder.RelayCandidate
import com.vitorpamplona.amethyst.commons.relays.finder.RoleFit
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_finder_add
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_connects
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_holds
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_login_to_read
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_open_read
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_own_write
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_paid
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_replaceables
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_sample
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_search
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_stranger_dm
import com.vitorpamplona.amethyst.commons.resources.relay_finder_check_stranger_write
import com.vitorpamplona.amethyst.commons.resources.relay_finder_details
import com.vitorpamplona.amethyst.commons.resources.relay_finder_free
import com.vitorpamplona.amethyst.commons.resources.relay_finder_in_your_list
import com.vitorpamplona.amethyst.commons.resources.relay_finder_paid
import com.vitorpamplona.amethyst.commons.resources.relay_finder_save_failed
import com.vitorpamplona.amethyst.commons.resources.relay_finder_source_known
import com.vitorpamplona.amethyst.commons.resources.relay_finder_source_nip66
import com.vitorpamplona.amethyst.commons.resources.relay_finder_test
import com.vitorpamplona.amethyst.commons.resources.relay_finder_testing
import com.vitorpamplona.amethyst.commons.resources.relay_finder_use_instead
import com.vitorpamplona.amethyst.commons.resources.relay_finder_used_by_follows
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_ms
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_no
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_of
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_ok_in
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_refused
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_refused_anonymous
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_served
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_yes
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.GalleryUnloaded
import com.vitorpamplona.amethyst.commons.ui.note.RenderRelayIcon
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.redColorOnSecondSurface
import com.vitorpamplona.amethyst.commons.ui.theme.subtleBorder
import com.vitorpamplona.amethyst.commons.ui.theme.warningColorOnSecondSurface
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.toHttp
import kotlinx.collections.immutable.toImmutableList

private val CardShape = RoundedCornerShape(12.dp)
private val CandidateIconModifier = Modifier.size(40.dp).clip(CircleShape)
private const val MAX_FACES = 3
private val ButtonPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)

/** One candidate relay: who uses it, how well it fits the role, its test results and the actions. */
@Composable
fun RelayCandidateCard(
    candidate: RelayCandidate,
    role: RelayRole,
    replacing: Boolean,
    saveFailed: Boolean,
    onUse: () -> Unit,
    onTest: () -> Unit,
    onDetails: () -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CardShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.subtleBorder),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val display = LocalDisplaySettings.current
                RenderRelayIcon(
                    displayUrl = candidate.relay.displayUrl(),
                    iconUrl = candidate.info?.icon ?: (candidate.relay.toHttp() + "favicon.ico"),
                    loadProfilePicture = display.showProfilePictures,
                    loadRobohash = display.loadRobohash,
                    pingInMs = pingOf(candidate),
                    iconModifier = CandidateIconModifier,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = candidate.relay.displayUrl(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    CandidateSubLine(candidate, accountViewModel, nav)
                }
                Spacer(Modifier.width(8.dp))
                if (candidate.inMyList) {
                    Pill(stringRes(Res.string.relay_finder_in_your_list), MaterialTheme.colorScheme.primary)
                } else {
                    Pill(stringRes(candidate.fit.label()), fitColor(candidate.fit))
                }
            }

            if (candidate.fit == RoleFit.POOR && candidate.failing.isNotEmpty()) {
                Text(
                    text = stringRes(candidate.failing.first().failureLabel(role)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.warningColorOnSecondSurface,
                    modifier = Modifier.padding(start = 50.dp, top = 4.dp),
                )
            }

            val lines = checkLines(candidate, role)
            if (lines.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    lines.forEach { CheckLineRow(it) }
                }
            }

            if (candidate.testing) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            if (saveFailed) {
                Text(
                    text = stringRes(Res.string.relay_finder_save_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!candidate.inMyList) {
                    Button(onClick = onUse, contentPadding = ButtonPadding) {
                        Text(stringRes(if (replacing) Res.string.relay_finder_use_instead else Res.string.relay_finder_add))
                    }
                }
                OutlinedButton(onClick = onTest, enabled = !candidate.testing, contentPadding = ButtonPadding) {
                    Text(stringRes(if (candidate.testing) Res.string.relay_finder_testing else Res.string.relay_finder_test))
                }
                TextButton(onClick = onDetails, contentPadding = ButtonPadding) {
                    Text(stringRes(Res.string.relay_finder_details))
                }
            }
        }
    }
}

private fun pingOf(candidate: RelayCandidate): Int =
    (candidate.result?.connectMs?.toLong() ?: candidate.liveness?.rttMs)
        ?.coerceIn(0, Int.MAX_VALUE.toLong())
        ?.toInt() ?: 0

@Composable
private fun CandidateSubLine(
    candidate: RelayCandidate,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val price =
        when (candidate.paid) {
            true -> stringRes(Res.string.relay_finder_paid)
            false -> stringRes(Res.string.relay_finder_free)
            null -> null
        }
    val origin =
        when {
            candidate.followsUsing > 0 -> pluralStringRes(Res.plurals.relay_finder_used_by_follows, candidate.followsUsing, candidate.followsUsing)
            candidate.inMyList -> null
            CandidateSource.KNOWN in candidate.sources -> stringRes(Res.string.relay_finder_source_known)
            CandidateSource.NIP66 in candidate.sources -> stringRes(Res.string.relay_finder_source_nip66)
            else -> null
        }
    val text = listOfNotNull(origin, price).joinToString(" · ")

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        if (candidate.followSample.isNotEmpty()) {
            val faces = remember(candidate.followSample) { candidate.followSample.take(MAX_FACES).toImmutableList() }
            GalleryUnloaded(faces, Modifier, accountViewModel, nav, maxPictures = MAX_FACES)
            Spacer(Modifier.width(6.dp))
        }
        if (text.isNotEmpty()) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.grayText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Pill(
    text: String,
    color: Color,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1,
        modifier =
            Modifier
                .clip(CircleShape)
                .background(color.copy(alpha = 0.14f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun fitColor(fit: RoleFit): Color =
    when (fit) {
        RoleFit.GREAT, RoleFit.GOOD -> MaterialTheme.colorScheme.allGoodColor
        RoleFit.POOR -> MaterialTheme.colorScheme.warningColorOnSecondSurface
        RoleFit.UNKNOWN -> MaterialTheme.colorScheme.grayText
    }

@Composable
private fun statusColor(status: CheckStatus): Color =
    when (status) {
        CheckStatus.GOOD -> MaterialTheme.colorScheme.allGoodColor
        CheckStatus.WARN -> MaterialTheme.colorScheme.warningColorOnSecondSurface
        CheckStatus.BAD -> MaterialTheme.colorScheme.redColorOnSecondSurface
        CheckStatus.RUNNING -> MaterialTheme.colorScheme.primary
        CheckStatus.NOT_TESTED -> MaterialTheme.colorScheme.grayText
    }

/** One line of a tested candidate: a status dot, what was checked and what came back. */
class CheckLine(
    val status: CheckStatus,
    val label: String,
    val value: String,
)

@Composable
private fun CheckLineRow(line: CheckLine) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 50.dp)) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(statusColor(line.status)),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = line.label,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = line.value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
            maxLines = 1,
        )
    }
}

/** The candidate's checks for [role] as lines, plus its price when it is paid. */
@Composable
private fun checkLines(
    candidate: RelayCandidate,
    role: RelayRole,
): List<CheckLine> {
    val result = candidate.result
    val checks = if (result == null) emptyList() else result.common + (result.perRole[role]?.checks ?: emptyList())
    val lines = checks.mapNotNull { checkLine(it, role) }.toMutableList()
    if (candidate.paid == true) {
        val price = candidate.info?.priceText() ?: stringRes(Res.string.relay_finder_paid)
        lines.add(CheckLine(CheckStatus.WARN, stringRes(Res.string.relay_finder_check_paid), price))
    }
    return lines
}

@Composable
private fun checkLine(
    check: RelayCheck,
    role: RelayRole,
): CheckLine? =
    when (check) {
        is RelayCheck.Connects -> {
            val value = check.connectMs?.let { stringRes(Res.string.relay_finder_value_ms, it) } ?: stringRes(check.reach.label())
            CheckLine(check.status, stringRes(Res.string.relay_finder_check_connects), value)
        }

        is RelayCheck.Write -> {
            val label =
                when {
                    !check.asStranger -> Res.string.relay_finder_check_own_write
                    role == RelayRole.DM_INBOX -> Res.string.relay_finder_check_stranger_dm
                    else -> Res.string.relay_finder_check_stranger_write
                }
            val elapsed = check.elapsedMs
            val value =
                if (check.outcome == WriteOutcome.ACCEPTED && elapsed != null) {
                    stringRes(Res.string.relay_finder_value_ok_in, elapsed)
                } else {
                    stringRes(check.outcome.label())
                }
            CheckLine(check.status, stringRes(label), value)
        }

        is RelayCheck.Anonymous -> {
            if (check.shouldRefuse) {
                val value =
                    if (check.served == 0 && check.refusedMessage != null) {
                        stringRes(Res.string.relay_finder_value_refused_anonymous)
                    } else {
                        pluralStringRes(Res.plurals.relay_finder_value_served, check.served, check.served)
                    }
                CheckLine(check.status, stringRes(Res.string.relay_finder_check_login_to_read), value)
            } else {
                val value =
                    if (check.served == 0 && check.refusedMessage != null) {
                        stringRes(Res.string.relay_finder_value_refused)
                    } else {
                        pluralStringRes(Res.plurals.relay_finder_value_served, check.served, check.served)
                    }
                CheckLine(check.status, stringRes(Res.string.relay_finder_check_open_read), value)
            }
        }

        is RelayCheck.Search -> {
            CheckLine(check.status, stringRes(Res.string.relay_finder_check_search), stringRes(if (check.supportsNip50) Res.string.relay_finder_value_yes else Res.string.relay_finder_value_no))
        }

        is RelayCheck.Holds -> {
            CheckLine(check.status, stringRes(Res.string.relay_finder_check_holds), stringRes(Res.string.relay_finder_value_of, check.found, check.expected))
        }

        is RelayCheck.Replaceables -> {
            val current = check.kinds.values.count { it == ReplaceableState.CURRENT }
            CheckLine(check.status, stringRes(Res.string.relay_finder_check_replaceables), stringRes(Res.string.relay_finder_value_of, current, check.kinds.size))
        }

        is RelayCheck.Sample -> {
            CheckLine(check.status, stringRes(Res.string.relay_finder_check_sample), pluralStringRes(Res.plurals.relay_finder_value_served, check.events, check.events))
        }

        // NIP-11 shows as the fit pill and the price line.
        is RelayCheck.Info -> {
            null
        }
    }
