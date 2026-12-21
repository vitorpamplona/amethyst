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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.RemovalPlan
import com.vitorpamplona.amethyst.commons.relays.checkup.RemovalResult
import com.vitorpamplona.amethyst.commons.relays.checkup.ReportEntry
import com.vitorpamplona.amethyst.commons.relays.checkup.ReportTier
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleSummary
import com.vitorpamplona.amethyst.commons.relays.checkup.emptyRoles
import com.vitorpamplona.amethyst.commons.relays.checkup.entries
import com.vitorpamplona.amethyst.commons.relays.checkup.fixCount
import com.vitorpamplona.amethyst.commons.relays.checkup.listsOutdated
import com.vitorpamplona.amethyst.commons.relays.checkup.listsOutdatedOn
import com.vitorpamplona.amethyst.commons.relays.checkup.optionalEmptyRoles
import com.vitorpamplona.amethyst.commons.relays.checkup.tierOf
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_advice_empty
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_list_again
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_copy_missing
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_copy_n_missing
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_find_a_relay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_findability_title
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_hero_fix
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_hero_no_answer
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_lists_outdated_on
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_log_in
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_no_answer_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_open_payment
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_optional_private_home
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_pill_up_to_date
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_remove_body
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_remove_failed
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_remove_kept
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_remove_no_answer
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_remove_title
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_removed
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_removing
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_replace_private
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_replace_relay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_ring_fraction
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_section_fix
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_section_lists
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_section_no_answer
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_section_notes
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_try_again
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.coroutines.launch

/*
 * The report, said once. Each relay shows in one group, the one that says what to do about it:
 * "To fix" (one action each), "Didn't respond" (one "Remove from my lists" for all of them), and
 * "Good to know" (nothing to fix: a relay that only takes people it trusts, or an optional empty list).
 * "Your lists" then shows every list as a row of dots, opened for its relays and its "Find a relay".
 */

/** The report's cards, as items of the caller's list: the phone's column, or the wide layout's left pane. */
internal fun LazyListScope.reportSections(
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    /** The relay the wide layout shows beside the sections: its row is marked. */
    selected: NormalizedRelayUrl? = null,
) {
    item(key = "hero") { ReportHeadline(state) }
    val entries = state.entries()
    val fix = entries.filter { it.tier == ReportTier.FIX }
    val noAnswer = entries.filter { it.tier == ReportTier.NO_ANSWER }
    val notes = entries.filter { it.tier == ReportTier.NOTE }
    val empty = state.emptyRoles()
    if (fix.isNotEmpty() || empty.isNotEmpty() || state.listsOutdated) {
        item(key = "fix") { FixCard(state, fix, empty, actions, iconOf, selected) }
    }
    if (noAnswer.isNotEmpty()) item(key = "no-answer") { NoAnswerCard(noAnswer, actions, iconOf, selected) }
    val suggestions = state.optionalEmptyRoles()
    if (notes.isNotEmpty() || suggestions.isNotEmpty()) item(key = "notes") { NotesCard(notes, suggestions, actions, iconOf, selected) }
    item(key = "lists") { ListsCard(state, actions, iconOf) }
}

// ---------------------------------------------------------------------------------------------
// The headline
// ---------------------------------------------------------------------------------------------

/**
 * How the relays did, in one line: "2 things to fix", or "3 relays didn't respond" when nothing
 * else is wrong, over "12 of 17 relays working". Everything that works is the all-healthy finish.
 */
@Composable
internal fun ReportHeadline(state: RelayCheckupState) {
    val entries = remember(state) { state.entries() }
    val fix = remember(state) { state.fixCount() }
    val noAnswer = entries.count { it.tier == ReportTier.NO_ANSWER }
    if (fix == 0 && noAnswer == 0) {
        AllHealthyHero(state)
        return
    }
    val checked = entries.filter { it.tier != ReportTier.NOT_TESTED }
    val working = checked.count { it.tier == ReportTier.FINE || it.tier == ReportTier.NOTE }
    val status =
        when {
            fix == 0 -> CheckStatus.NOT_TESTED
            entries.any { e -> e.tier == ReportTier.FIX && e.issues.any { it.verdict.status == CheckStatus.BAD } } -> CheckStatus.BAD
            else -> CheckStatus.WARN
        }
    Surface(
        shape = CheckupCardShape,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth().clip(CheckupCardShape).background(heroBrush(status)),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ProgressRing(working, checked.size, status, stringRes(Res.string.relay_checkup_ring_fraction, working, checked.size), size = 56.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (fix > 0) pluralStringRes(Res.plurals.relay_checkup_hero_fix, fix, fix) else pluralStringRes(Res.plurals.relay_checkup_hero_no_answer, noAnswer, noAnswer),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                val line =
                    listOfNotNull(
                        if (fix > 0 && noAnswer > 0) pluralStringRes(Res.plurals.relay_checkup_hero_no_answer, noAnswer, noAnswer) else null,
                        summaryLine(working, checked.size, state.finishedAt),
                    ).joinToString(" · ")
                Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.grayText)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// To fix
// ---------------------------------------------------------------------------------------------

@Composable
private fun FixCard(
    state: RelayCheckupState,
    fix: List<ReportEntry>,
    empty: List<RoleSummary>,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    selected: NormalizedRelayUrl?,
) {
    CheckupCard {
        CardTitle(stringRes(Res.string.relay_checkup_section_fix))
        var first = true
        val divider = @Composable {
            if (!first) SectionDivider()
            first = false
        }
        if (state.listsOutdated) {
            divider()
            ReportRow(
                leading = { IconBadge(MaterialSymbols.AccountCircle, CheckStatus.WARN, size = RowIconSize) },
                title = stringRes(Res.string.relay_checkup_findability_title),
                line = state.listsOutdatedOn.size.let { pluralStringRes(Res.plurals.relay_checkup_lists_outdated_on, it, it) },
                lineStatus = CheckStatus.WARN,
                action = { SendLatestListsButton(actions) },
            )
        }
        empty.forEach { summary ->
            divider()
            ReportRow(
                leading = { RoleIconBadge(summary.role, summary.status, size = RowIconSize) },
                title = stringRes(summary.role.titleRes()),
                line = stringRes(Res.string.relay_checkup_advice_empty),
                lineStatus = summary.status,
                action = if (summary.role.findable) ({ FixButtons { TonalFix(stringRes(Res.string.relay_checkup_find_a_relay)) { actions.findRelay(summary.role) } } }) else null,
            )
        }
        fix.forEach { entry ->
            key(entry.relay) {
                divider()
                val worst = entry.issues.first()
                ReportRow(
                    leading = { CheckupRelayIcon(entry.relay, entry.result.iconUrl(entry.relay, iconOf), RowIconSize) },
                    title = entry.relay.displayUrl(),
                    line = issuesLine(entry),
                    lineStatus = worst.verdict.status,
                    supporting = rolesIfOneIssue(entry),
                    onClick = { actions.openReport(entry.relay) },
                    selected = entry.relay == selected,
                    action = { OneFix(entry.result, worst, actions) },
                )
            }
        }
    }
}

/**
 * The one thing to do about a problem, from the report's list: the rest (keep it, check again)
 * waits in the relay's own report.
 */
@Composable
internal fun OneFix(
    result: RelayResult,
    roleResult: RelayRoleResult,
    actions: RelayCheckupActions,
) {
    FixButtons { OneFixButton(result, roleResult, actions) }
}

/** [OneFix]'s button alone, for a row that adds its own text buttons beside it. */
@Composable
internal fun OneFixButton(
    result: RelayResult,
    roleResult: RelayRoleResult,
    actions: RelayCheckupActions,
) {
    val relay = result.relay
    val role = roleResult.role
    val replace = stringRes(Res.string.relay_checkup_replace_relay, relay.displayUrl())
    run {
        when (roleResult.verdict) {
            RelayVerdict.MISSING_DATA, RelayVerdict.STALE -> {
                val missing = roleResult.holds?.missing ?: 0
                if (missing > 0) {
                    TonalFix(pluralStringRes(Res.plurals.relay_checkup_copy_n_missing, missing, grouped(missing))) { actions.copyMissing(relay, role) }
                } else if (roleResult.holds != null) {
                    TonalFix(stringRes(Res.string.relay_checkup_copy_missing)) { actions.copyMissing(relay, role) }
                } else {
                    TonalFix(replace) { actions.findReplacement(role, relay) }
                }
            }

            RelayVerdict.LEAKY, RelayVerdict.PUBLIC -> {
                TonalFix(stringRes(Res.string.relay_checkup_replace_private)) { actions.findReplacement(role, relay) }
            }

            RelayVerdict.PAID -> {
                val paymentsUrl = result.common.firstNotNullOfOrNull { (it as? RelayCheck.Info)?.paymentsUrl }
                if (paymentsUrl != null) {
                    TonalFix(stringRes(Res.string.relay_checkup_open_payment)) { actions.openUrl(paymentsUrl) }
                } else {
                    TonalFix(replace) { actions.findReplacement(role, relay) }
                }
            }

            RelayVerdict.NEEDS_LOGIN -> {
                if (role.servesStrangers()) {
                    TonalFix(replace) { actions.findReplacement(role, relay) }
                } else {
                    TonalFix(stringRes(Res.string.relay_checkup_log_in)) { actions.logIn(relay) }
                }
            }

            RelayVerdict.OFFLINE -> {
                RemoveRelaysButton(setOf(relay), actions)
            }

            RelayVerdict.GOOD, RelayVerdict.SLOW, RelayVerdict.TRUSTED_ONLY, RelayVerdict.STRANGERS_PAY, RelayVerdict.PARTIAL_INDEX, RelayVerdict.NOT_PRIVATE, RelayVerdict.NO_DELETE, RelayVerdict.NOT_TESTED -> {}

            RelayVerdict.READ_ONLY, RelayVerdict.NOT_DELIVERED, RelayVerdict.POOR_INDEX -> {
                TonalFix(replace) { actions.findReplacement(role, relay) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Didn't respond
// ---------------------------------------------------------------------------------------------

@Composable
private fun NoAnswerCard(
    entries: List<ReportEntry>,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    selected: NormalizedRelayUrl?,
) {
    CheckupCard {
        CardTitle(stringRes(Res.string.relay_checkup_section_no_answer)) {
            Text(entries.size.toString(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.grayText)
        }
        CardSubtitle(stringRes(Res.string.relay_checkup_no_answer_sub))
        Spacer(Modifier.height(4.dp))
        entries.forEach { entry ->
            key(entry.relay) {
                CompactRelayRow(entry.relay, entry.result.iconUrl(entry.relay, iconOf), rolesOf(entry.issues), selected = entry.relay == selected) { actions.openReport(entry.relay) }
            }
        }
        FixButtons {
            RemoveRelaysButton(entries.mapTo(LinkedHashSet()) { it.relay }, actions)
            TertiaryFix(stringRes(Res.string.relay_checkup_try_again)) { entries.forEach { actions.recheck(it.relay) } }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Good to know
// ---------------------------------------------------------------------------------------------

/**
 * Relays that work, with something worth knowing, then [suggestions]: empty lists the app works
 * without, with what adding a relay there gives. Nothing here needs fixing.
 */
@Composable
private fun NotesCard(
    entries: List<ReportEntry>,
    suggestions: List<RoleSummary>,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    selected: NormalizedRelayUrl?,
) {
    CheckupCard {
        CardTitle(stringRes(Res.string.relay_checkup_section_notes), leading = { Icon(MaterialSymbols.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) })
        entries.forEachIndexed { index, entry ->
            key(entry.relay) {
                if (index > 0) SectionDivider()
                ReportRow(
                    leading = { CheckupRelayIcon(entry.relay, entry.result.iconUrl(entry.relay, iconOf), RowIconSize) },
                    title = entry.relay.displayUrl(),
                    line = issuesLine(entry),
                    lineStatus = null,
                    supporting = rolesIfOneIssue(entry),
                    onClick = { actions.openReport(entry.relay) },
                    selected = entry.relay == selected,
                )
            }
        }
        suggestions.forEachIndexed { index, summary ->
            key(summary.role) {
                if (index > 0 || entries.isNotEmpty()) SectionDivider()
                ReportRow(
                    leading = { RoleIconBadge(summary.role, CheckStatus.NOT_TESTED, size = RowIconSize) },
                    title = stringRes(summary.role.titleRes()),
                    line = if (summary.role == RelayRole.PRIVATE_HOME) stringRes(Res.string.relay_checkup_optional_private_home) else null,
                    lineStatus = null,
                    action = if (summary.role.findable) ({ FixButtons { TonalFix(stringRes(Res.string.relay_checkup_find_a_relay)) { actions.findRelay(summary.role) } } }) else null,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Your lists
// ---------------------------------------------------------------------------------------------

private val ListLabelWidth = 124.dp

/**
 * Every list as one row of dots, a dot per relay and a dashed one per free slot up to the ideal 3.
 * A tap opens the list: its relays, "Find a relay" and "Check this list again".
 */
@Composable
private fun ListsCard(
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
) {
    CheckupCard {
        CardTitle(stringRes(Res.string.relay_checkup_section_lists))
        Spacer(Modifier.height(4.dp))
        state.shownRoles().forEach { summary ->
            key(summary.role) { ListRow(summary, state, actions, iconOf) }
        }
        if (!state.listsOutdated && state.findability.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconBadge(MaterialSymbols.AccountCircle, CheckStatus.GOOD, size = 24.dp)
                Text(stringRes(Res.string.relay_checkup_findability_title), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(stringRes(Res.string.relay_checkup_pill_up_to_date), style = MaterialTheme.typography.bodySmall, color = CheckStatus.GOOD.color())
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListRow(
    summary: RoleSummary,
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
) {
    val role = summary.role
    var open by remember(role) { mutableStateOf(false) }
    val members = summary.relays.mapNotNull { state.relays[it] }
    val slots = ((role.idealCount ?: 0) - summary.relays.size).coerceAtLeast(0)
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { open = !open }
                    .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.width(ListLabelWidth), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoleIconBadge(role, CheckStatus.NOT_TESTED, size = 24.dp)
                Text(stringRes(role.shortRes()), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FlowRow(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                members.forEach { result ->
                    key(result.relay) {
                        GlanceDot(
                            status = listDotStatus(state, result, role),
                            pending = false,
                            description = result.relay.displayUrl(),
                            onClick = null,
                        )
                    }
                }
                repeat(slots) { EmptySlotDot() }
            }
            Icon(
                if (open) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.grayText,
            )
        }
        if (open) {
            Column(Modifier.fillMaxWidth().padding(start = 32.dp, bottom = 4.dp)) {
                members.forEach { result ->
                    key(result.relay) {
                        val roleResult = result.perRole[role]
                        CompactRelayRow(
                            relay = result.relay,
                            iconUrl = result.iconUrl(result.relay, iconOf),
                            line = roleResult?.let { stringRes(it.verdict.labelRes()) },
                            lineColor = listDotStatus(state, result, role).color(),
                        ) { actions.openReport(result.relay) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (role.findable) TertiaryFix(stringRes(Res.string.relay_checkup_find_a_relay)) { actions.findRelay(role) }
                    TertiaryFix(stringRes(Res.string.relay_checkup_check_list_again)) { actions.start(setOf(role)) }
                }
            }
        }
    }
}

/** A relay's dot in a list: green when it works (notes too), gray when it never answered, the problem's colour otherwise. */
private fun listDotStatus(
    state: RelayCheckupState,
    result: RelayResult,
    role: RelayRole,
): CheckStatus {
    val roleResult = result.perRole[role] ?: return CheckStatus.NOT_TESTED
    return when (state.tierOf(result.relay, roleResult)) {
        ReportTier.FIX -> roleResult.verdict.status
        ReportTier.FINE, ReportTier.NOTE -> if (state.isSnoozed(result.relay, role)) CheckStatus.NOT_TESTED else CheckStatus.GOOD
        ReportTier.NO_ANSWER, ReportTier.NOT_TESTED -> CheckStatus.NOT_TESTED
    }
}

// ---------------------------------------------------------------------------------------------
// Removing relays
// ---------------------------------------------------------------------------------------------

/**
 * "Remove from my lists" for [relays]: asks first (what comes out of which list, what stays),
 * then says how it went.
 */
@Composable
internal fun RemoveRelaysButton(
    relays: Set<NormalizedRelayUrl>,
    actions: RelayCheckupActions,
) {
    val scope = rememberCoroutineScope()
    var confirming by remember { mutableStateOf<RemovalPlan?>(null) }
    var removing by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<RemovalResult?>(null) }
    Column {
        TonalFix(if (removing) stringRes(Res.string.relay_checkup_removing) else stringRes(Res.string.relay_checkup_remove_no_answer)) {
            if (!removing) confirming = actions.planRemoval(relays)
        }
        done?.let { RemovalLine(it) }
    }
    confirming?.let { plan ->
        RemoveRelaysDialog(
            plan = plan,
            onConfirm = {
                confirming = null
                removing = true
                scope.launch {
                    try {
                        done = actions.removeRelays(plan)
                    } finally {
                        removing = false
                    }
                }
            },
            onDismiss = { confirming = null },
        )
    }
}

@Composable
private fun RemovalLine(result: RemovalResult) {
    val removed = result.removed.size
    if (removed > 0) {
        Text(pluralStringRes(Res.plurals.relay_checkup_removed, removed, removed), style = MaterialTheme.typography.bodySmall, color = CheckStatus.GOOD.color())
    }
    if (result.failed.isNotEmpty()) {
        Text(stringRes(Res.string.relay_checkup_remove_failed, rolesLine(result.failed)), style = MaterialTheme.typography.bodySmall, color = CheckStatus.BAD.color())
    }
}

@Composable
private fun RemoveRelaysDialog(
    plan: RemovalPlan,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.relay_checkup_remove_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringRes(Res.string.relay_checkup_remove_body), style = MaterialTheme.typography.bodyMedium)
                plan.relays.forEach { relay ->
                    val lists = plan.removals.filterValues { relay in it }.keys
                    Column {
                        Text(relay.displayUrl(), style = MaterialTheme.typography.bodyLarge)
                        Text(rolesLine(lists), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
                    }
                }
                if (plan.keptLast.isNotEmpty()) {
                    Text(
                        stringRes(Res.string.relay_checkup_remove_kept, rolesLine(plan.keptLast.keys)),
                        style = MaterialTheme.typography.bodySmall,
                        color = CheckStatus.WARN.color(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !plan.isEmpty) { Text(stringRes(Res.string.remove)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

// ---------------------------------------------------------------------------------------------
// Rows
// ---------------------------------------------------------------------------------------------

private val RowIconSize = 32.dp
private val RowGap = 12.dp

/** The wide layout's mark on the row whose relay shows in the side pane. */
@Composable
private fun Modifier.selectedBackground(selected: Boolean): Modifier =
    if (selected) {
        clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)).padding(horizontal = 6.dp)
    } else {
        this
    }

@Composable
private fun SectionDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

/** "Outbox · Inbox": the lists a group of problems is in. */
@Composable
private fun rolesOf(issues: List<RelayRoleResult>): String = rolesLine(issues.map { it.role }.toSet())

/**
 * What [entry]'s row says. One finding is one line, with its lists under it ([rolesIfOneIssue]). A
 * relay with a different finding per list says each on its own line, after the lists it is about.
 */
@Composable
private fun issuesLine(entry: ReportEntry): String {
    val groups = entry.issues.groupBy { it.verdict }.values
    if (groups.size == 1) return evidenceLine(entry.result, entry.issues.first())
    return groups.map { rolesOf(it) + " · " + evidenceLine(entry.result, it.first()) }.joinToString("\n")
}

/** The lists under a row with one finding; null when [issuesLine] already names them. */
@Composable
private fun rolesIfOneIssue(entry: ReportEntry): String? = if (entry.issues.distinctBy { it.verdict }.size == 1) rolesOf(entry.issues) else null

/**
 * One thing in a section: an icon, a title, the line that says what is going on, the lists it
 * is in, and at most one action under it.
 */
@Composable
private fun ReportRow(
    leading: @Composable () -> Unit,
    title: String,
    line: String?,
    lineStatus: CheckStatus?,
    supporting: String? = null,
    onClick: (() -> Unit)? = null,
    selected: Boolean = false,
    action: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().selectedBackground(selected).padding(vertical = 8.dp)) {
        Row(
            modifier =
                if (onClick != null) {
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
                } else {
                    Modifier.fillMaxWidth()
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RowGap),
        ) {
            leading()
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (line != null) {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (lineStatus == CheckStatus.WARN || lineStatus == CheckStatus.BAD) lineStatus.color() else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (supporting != null) {
                    Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (onClick != null) Icon(MaterialSymbols.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.grayText)
        }
        if (action != null) {
            Column(Modifier.fillMaxWidth().padding(start = RowIconSize + RowGap), content = action)
        }
    }
}

/** A relay as one short line: icon, name, and a gray line beside it. */
@Composable
private fun CompactRelayRow(
    relay: NormalizedRelayUrl,
    iconUrl: String?,
    line: String?,
    lineColor: Color? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectedBackground(selected)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CheckupRelayIcon(relay, iconUrl, 24.dp)
        Text(relay.displayUrl(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (line != null) {
            Text(line, style = MaterialTheme.typography.bodySmall, color = lineColor ?: MaterialTheme.colorScheme.grayText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        } else {
            Spacer(Modifier.weight(1f))
        }
    }
}
