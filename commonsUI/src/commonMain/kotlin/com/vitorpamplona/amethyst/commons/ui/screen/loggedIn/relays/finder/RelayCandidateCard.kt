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

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.ReplaceableState
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.relays.finder.CandidateSource
import com.vitorpamplona.amethyst.commons.relays.finder.RelayCandidate
import com.vitorpamplona.amethyst.commons.relays.finder.RoleFit
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_finder_add
import com.vitorpamplona.amethyst.commons.resources.relay_finder_best_match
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
import com.vitorpamplona.amethyst.commons.resources.relay_finder_evidence_holds
import com.vitorpamplona.amethyst.commons.resources.relay_finder_free
import com.vitorpamplona.amethyst.commons.resources.relay_finder_in_your_list
import com.vitorpamplona.amethyst.commons.resources.relay_finder_not_checked
import com.vitorpamplona.amethyst.commons.resources.relay_finder_paid
import com.vitorpamplona.amethyst.commons.resources.relay_finder_replace
import com.vitorpamplona.amethyst.commons.resources.relay_finder_save_failed
import com.vitorpamplona.amethyst.commons.resources.relay_finder_source_known
import com.vitorpamplona.amethyst.commons.resources.relay_finder_source_nip66
import com.vitorpamplona.amethyst.commons.resources.relay_finder_test
import com.vitorpamplona.amethyst.commons.resources.relay_finder_testing
import com.vitorpamplona.amethyst.commons.resources.relay_finder_used_by_follows
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_ms
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_no
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_of
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_ok_in
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_refused
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_served
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_yes
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.GalleryUnloaded
import com.vitorpamplona.amethyst.commons.ui.note.RenderRelayIcon
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckLine
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckupCard
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckupRelayRow
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.PaidRelayIcon
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.PrimaryFix
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.SecondaryFix
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.SectionLabel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.StatusDot
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.TonalFix
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.VerdictPill
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.color
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.labelRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.toHttp
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.collections.immutable.toImmutableList

private val CandidateIconSize = 40.dp
private val CandidateIconGap = 10.dp
private val CandidateIconModifier = Modifier.size(CandidateIconSize).clip(CircleShape)

/** The test's progress and the save error sit under the URL, not under the icon. */
private val UnderUrl = Modifier.padding(start = CandidateIconSize + CandidateIconGap)
private const val MAX_FACES = 3
private val ButtonPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)

/**
 * One candidate relay: its URL with the one-tap "Add" (or "Replace"), and under it a single line
 * of evidence ("Holds 98% of your events · 120 ms · free"). Tapping the card opens the relay's
 * details; an untested relay offers "Check" as a quiet link under the button.
 */
@Composable
fun RelayCandidateCard(
    candidate: RelayCandidate,
    role: RelayRole,
    replacing: Boolean,
    saveFailed: Boolean,
    onUse: () -> Unit,
    bestMatch: Boolean = false,
    onTest: () -> Unit,
    onDetails: () -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    CheckupCard(modifier, onClick = onDetails, highlight = bestMatch) {
        if (bestMatch) {
            // The one we would pick: said in words, not only by the border.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                Icon(MaterialSymbols.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringRes(Res.string.relay_finder_best_match), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val display = LocalDisplaySettings.current
            RenderRelayIcon(
                displayUrl = candidate.relay.displayUrl(),
                iconUrl = candidate.iconUrl(),
                loadProfilePicture = display.showProfilePictures,
                loadRobohash = display.loadRobohash,
                // The latency is in the evidence line; a badge on the icon would say it twice.
                pingInMs = 0,
                iconModifier = CandidateIconModifier,
            )
            Spacer(Modifier.width(CandidateIconGap))
            // The URL and its evidence read as one block; the buttons, taller than a line of text, get
            // their own column so they don't push the two apart.
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = candidate.relay.displayUrl(),
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (candidate.paid == true) PaidRelayIcon()
                }
                EvidenceLine(candidate, role, accountViewModel, nav)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (!candidate.inMyList) {
                    val useLabel = stringRes(if (replacing) Res.string.relay_finder_replace else Res.string.relay_finder_add)
                    // A poor fit stays possible, but does not get the call to action a good one gets.
                    // The best match gets the one filled button; other good fits a softer one.
                    when {
                        candidate.fit == RoleFit.POOR -> SecondaryFix(useLabel, onUse)
                        bestMatch -> PrimaryFix(useLabel, onUse)
                        else -> TonalFix(useLabel, onUse)
                    }
                }
                if (!candidate.testing && candidate.result?.perRole?.get(role) == null) TestLink(onTest)
            }
        }

        if (candidate.testing) {
            LinearProgressIndicator(UnderUrl.padding(top = 10.dp, bottom = 4.dp).fillMaxWidth())
        }

        if (saveFailed) {
            Text(
                text = stringRes(Res.string.relay_finder_save_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = UnderUrl.padding(top = 6.dp),
            )
        }
    }
}

/**
 * The card's evidence, worst news first: why a poor fit fails, else how much of the user's data a
 * test found there, else the test's fit; before any test, how many follows use it. Then the
 * latency and the price, when known. The leading piece and the dot take the Checkup's colors.
 */
@Composable
private fun EvidenceLine(
    candidate: RelayCandidate,
    role: RelayRole,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val roleResult = candidate.result?.perRole?.get(role)
    val holds = roleResult?.holds?.takeIf { it.expected > 0 }
    var followsLead = false
    val (status, lead) =
        when {
            candidate.fit == RoleFit.POOR && candidate.failing.isNotEmpty() -> {
                candidate.fit.status() to stringRes(candidate.failing.first().failureLabel(role))
            }

            holds != null -> {
                val percent = (holds.found.toLong() * 100 / holds.expected).coerceIn(0, 100).toInt()
                holds.status to stringRes(Res.string.relay_finder_evidence_holds, percent)
            }

            roleResult != null && candidate.fit != RoleFit.UNKNOWN -> {
                candidate.fit.status() to stringRes(candidate.fit.label())
            }

            roleResult != null -> {
                roleResult.verdict.status to stringRes(roleResult.verdict.labelRes())
            }

            candidate.followsUsing > 0 -> {
                followsLead = true
                candidate.fit.status() to pluralStringRes(Res.plurals.relay_finder_used_by_follows, candidate.followsUsing, candidate.followsUsing)
            }

            CandidateSource.KNOWN in candidate.sources -> {
                candidate.fit.status() to stringRes(Res.string.relay_finder_source_known)
            }

            CandidateSource.NIP66 in candidate.sources -> {
                candidate.fit.status() to stringRes(Res.string.relay_finder_source_nip66)
            }

            else -> {
                candidate.fit.status() to stringRes(RoleFit.UNKNOWN.label())
            }
        }

    val latency = pingOf(candidate).takeIf { it > 0 }?.let { stringRes(Res.string.relay_finder_value_ms, it) }
    val price =
        when (candidate.paid) {
            // Without a price in its NIP-11, "paid" says all there is.
            true -> candidate.info?.priceText() ?: stringRes(Res.string.relay_finder_paid)

            false -> stringRes(Res.string.relay_finder_free)

            null -> null
        }
    val rest = listOfNotNull(latency, price)

    val gray = MaterialTheme.colorScheme.grayText
    val leadColor = if (status == CheckStatus.NOT_TESTED || followsLead) gray else status.color()
    val text =
        buildAnnotatedString {
            withStyle(SpanStyle(color = leadColor)) { append(lead) }
            rest.forEach {
                append(" · ")
                // A piece ("260 ms", "6,000 sats / year") wraps only at its separators.
                append(it.replace(' ', '\u00A0'))
            }
        }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        // Nothing known yet is no dot: a gray one on every untested relay would say nothing.
        if (status != CheckStatus.NOT_TESTED) {
            StatusDot(status)
            Spacer(Modifier.width(6.dp))
        }
        if (followsLead && candidate.followSample.isNotEmpty()) {
            val faces = remember(candidate.followSample) { candidate.followSample.take(MAX_FACES).toImmutableList() }
            GalleryUnloaded(faces, Modifier, accountViewModel, nav, maxPictures = MAX_FACES)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = gray,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** "Check" under the card's button: the quiet second action. */
@Composable
private fun TestLink(onTest: () -> Unit) {
    Text(
        text = stringRes(Res.string.relay_finder_test),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        modifier =
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = onTest)
                .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

@Composable
private fun TestButton(
    testing: Boolean,
    onTest: () -> Unit,
) {
    OutlinedButton(onClick = onTest, enabled = !testing, contentPadding = ButtonPadding) {
        Text(stringRes(if (testing) Res.string.relay_finder_testing else Res.string.relay_finder_test))
    }
}

/**
 * The relays already in the role, after the candidates: each with its latest verdict and check
 * lines for [role], from a Finder test or the account's last Checkup ([checkupResults]), or a
 * "Test" button when neither has looked at it.
 */
@Composable
fun InYourListSection(
    relays: List<RelayCandidate>,
    role: RelayRole,
    checkupResults: Map<NormalizedRelayUrl, RelayResult>,
    onTest: (NormalizedRelayUrl) -> Unit,
    onDetails: (NormalizedRelayUrl) -> Unit,
) {
    Column {
        SectionLabel(stringRes(Res.string.relay_finder_in_your_list))
        Spacer(Modifier.height(4.dp))
        CheckupCard {
            relays.forEach { candidate ->
                val result = candidate.result?.takeIf { role in it.perRole } ?: checkupResults[candidate.relay]?.takeIf { role in it.perRole }
                val roleResult = result?.perRole?.get(role)
                val lines = checkLines(result, role, candidate.paid, candidate.info)
                CheckupRelayRow(
                    relay = candidate.relay,
                    iconUrl = candidate.iconUrl(),
                    paid = candidate.paid == true,
                    line = if (roleResult == null && !candidate.testing) stringRes(Res.string.relay_finder_not_checked) else null,
                    onClick = { onDetails(candidate.relay) },
                    trailing = {
                        when {
                            roleResult != null -> VerdictPill(roleResult.verdict)
                            else -> TestButton(candidate.testing) { onTest(candidate.relay) }
                        }
                    },
                    below =
                        if (lines.isEmpty() && !candidate.testing) {
                            null
                        } else {
                            {
                                Spacer(Modifier.height(4.dp))
                                lines.forEach { CheckLine(it.status, it.label, it.value) }
                                if (candidate.testing) LinearProgressIndicator(Modifier.padding(top = 6.dp).fillMaxWidth())
                            }
                        },
                )
            }
        }
    }
}

private fun RelayCandidate.iconUrl(): String = info?.icon ?: (relay.toHttp() + "favicon.ico")

private fun pingOf(candidate: RelayCandidate): Int =
    (candidate.result?.connectMs?.toLong() ?: candidate.liveness?.rttMs)
        ?.coerceIn(0, Int.MAX_VALUE.toLong())
        ?.toInt() ?: 0

private fun RoleFit.status(): CheckStatus =
    when (this) {
        RoleFit.GREAT, RoleFit.GOOD -> CheckStatus.GOOD
        RoleFit.POOR -> CheckStatus.WARN
        RoleFit.UNKNOWN -> CheckStatus.NOT_TESTED
    }

/** One line of a tested relay: what was checked and what came back. */
private class FinderCheckLine(
    val status: CheckStatus,
    val label: String,
    val value: String?,
)

/** The checks of [result] for [role] as lines, plus the price when the relay is paid. */
@Composable
private fun checkLines(
    result: RelayResult?,
    role: RelayRole,
    paid: Boolean?,
    info: Nip11RelayInformation?,
): List<FinderCheckLine> {
    val checks = if (result == null) emptyList() else result.common + (result.perRole[role]?.checks ?: emptyList())
    val lines = checks.mapNotNull { checkLine(it, role) }.toMutableList()
    if (paid == true) {
        // Without a price in its NIP-11, "Paid" says all there is.
        val price = info?.priceText()
        lines.add(FinderCheckLine(CheckStatus.WARN, stringRes(Res.string.relay_finder_check_paid), price))
    }
    return lines
}

@Composable
private fun servedOrRefused(check: RelayCheck.Anonymous): String =
    if (check.served == 0 && check.refusedMessage != null) {
        stringRes(Res.string.relay_finder_value_refused)
    } else {
        pluralStringRes(Res.plurals.relay_finder_value_served, check.served, check.served)
    }

@Composable
private fun checkLine(
    check: RelayCheck,
    role: RelayRole,
): FinderCheckLine? =
    when (check) {
        is RelayCheck.Connects -> {
            val value = check.connectMs?.let { stringRes(Res.string.relay_finder_value_ms, it) } ?: stringRes(check.reach.label())
            FinderCheckLine(check.status, stringRes(Res.string.relay_finder_check_connects), value)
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
            FinderCheckLine(check.status, stringRes(label), value)
        }

        // The label says what the role wants; the value only says what the relay did.
        is RelayCheck.Anonymous -> {
            val label = if (check.shouldRefuse) Res.string.relay_finder_check_login_to_read else Res.string.relay_finder_check_open_read
            FinderCheckLine(check.status, stringRes(label), servedOrRefused(check))
        }

        is RelayCheck.Search -> {
            FinderCheckLine(check.status, stringRes(Res.string.relay_finder_check_search), stringRes(if (check.supportsNip50) Res.string.relay_finder_value_yes else Res.string.relay_finder_value_no))
        }

        is RelayCheck.Holds -> {
            FinderCheckLine(check.status, stringRes(Res.string.relay_finder_check_holds), stringRes(Res.string.relay_finder_value_of, check.found, check.expected))
        }

        is RelayCheck.Replaceables -> {
            // Only bonus kinds (a search relay's profile): nothing required to show.
            if (check.kinds.isEmpty()) {
                null
            } else {
                val current = check.kinds.values.count { it == ReplaceableState.CURRENT }
                FinderCheckLine(check.status, stringRes(Res.string.relay_finder_check_replaceables), stringRes(Res.string.relay_finder_value_of, current, check.kinds.size))
            }
        }

        is RelayCheck.Sample -> {
            FinderCheckLine(check.status, stringRes(Res.string.relay_finder_check_sample), pluralStringRes(Res.plurals.relay_finder_value_served, check.events, check.events))
        }

        // NIP-11 shows as the fit pill and the price line.
        is RelayCheck.Info -> {
            null
        }

        // The fit criteria (delivers, keeps others out, lets you delete, follows' lists) show these as warnings.
        is RelayCheck.Delivered, is RelayCheck.LoggedInStranger, is RelayCheck.Deletion, is RelayCheck.OthersVisible, is RelayCheck.FollowsLists -> {
            null
        }
    }
