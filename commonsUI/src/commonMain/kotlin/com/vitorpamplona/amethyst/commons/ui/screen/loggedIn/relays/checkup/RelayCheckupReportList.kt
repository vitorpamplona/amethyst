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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupFailure
import com.vitorpamplona.amethyst.commons.relays.checkup.FindabilityRow
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.ReplaceableState
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleCountAdvice
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleSummary
import com.vitorpamplona.amethyst.commons.relays.checkup.SendListsResult
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_advanced
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_again
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_list_again
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_copy_missing
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_copy_n_missing
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_failure_title
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_findability_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_findability_title
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_gather_all
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_gather_all_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_intro_body
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_intro_note
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_intro_title
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_keep
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kept
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_lists_to_check
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_log_in
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_missing_on_list
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_missing_on_more
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_more_working
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_nothing_to_send
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_old_copy_on_list
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_old_copy_on_more
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_open_payment
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_open_relay_settings
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_pill_issues
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_pill_up_to_date
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_relays_working
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_replace_private
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_replace_relay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_all_good
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_send_latest
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_send_not_kept_count
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_send_not_kept_one
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_send_nothing_known
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_send_refused_count
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_send_refused_one
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_send_refused_one_plain
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_send_took_one
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_sending
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_sent_to
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_start
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_try_again
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_up_to_date
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_not_tested
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_stale
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_working_fine
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.PluralStringResource

/*
 * Screen A1: the last report, grouped by role, for phone-width windows.
 */

/** Resolves a relay's icon URL (its NIP-11 `icon`); null draws the robohash. */
typealias RelayIconUrl = (NormalizedRelayUrl) -> String?

internal fun RelayCheckupState.isBad(): Boolean =
    relays.values.any { r -> r.perRole.values.any { it.verdict.status == CheckStatus.BAD && !isSnoozed(r.relay, it.role) } } ||
        // An empty search or indexer list falls back to the app's defaults: the role's status says so.
        roles.any { it.advice == RoleCountAdvice.EMPTY && it.status == CheckStatus.BAD } ||
        findability.any { it.status == CheckStatus.BAD }

/** Relays the last run never got to (stopped, or past the per-run cap): finished with no verdict in any role. */
internal fun RelayCheckupState.relaysNotChecked(): Int = relays.values.count { r -> r.phase == RelayCheckPhase.DONE && r.perRole.values.all { it.verdict == RelayVerdict.NOT_TESTED } }

internal fun RelayCheckupState.overallStatus(): CheckStatus =
    when {
        problemCount == 0 -> CheckStatus.GOOD
        isBad() -> CheckStatus.BAD
        else -> CheckStatus.WARN
    }

/** The roles worth a card: every role with relays, and the empty ones the count advice flags. */
internal fun RelayCheckupState.shownRoles(): List<RoleSummary> {
    val byRole = roles.associateBy { it.role }
    return RelayRole.CHECKUP_ORDER.mapNotNull { role ->
        byRole[role]?.takeIf { it.relays.isNotEmpty() || it.advice != RoleCountAdvice.OK }
    }
}

/** The relay's icon from what the check read (NIP-11), else from [fallback]. */
internal fun RelayResult?.iconUrl(
    relay: NormalizedRelayUrl,
    fallback: RelayIconUrl,
): String? = this?.common?.firstNotNullOfOrNull { (it as? RelayCheck.Info)?.info?.icon } ?: fallback(relay)

@Composable
internal fun CheckupReportList(
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    onStart: () -> Unit,
    contentPadding: PaddingValues,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.failure?.let { failure -> item(key = "failure") { CheckupFailureCard(failure, actions, onStart) } }
        if (state.relays.isNotEmpty()) {
            item(key = "hero") { CheckupHeadline(state, actions) }
            item(key = "glance") { RelayGlanceCard(state, actions.openReport) }
            // Stale profile or relay lists are the first thing to fix; current ones join "Working fine".
            val findabilityStale = state.findability.any { it.status == CheckStatus.WARN || it.status == CheckStatus.BAD }
            if (findabilityStale) {
                item(key = "findability") { FindabilityCard(state.findability, actions) }
            }
            val withRelays = state.shownRoles().filter { it.relays.isNotEmpty() }
            val byTier = withRelays.groupBy { it.tier(state) }
            val withProblems = RoleCardTier.entries.filter { it != RoleCardTier.FINE }.flatMap { byTier[it].orEmpty() }
            items(withProblems, key = { "role-" + it.role.name }) { summary ->
                RoleCard(summary, state, actions, iconOf)
            }
            val counts = state.countAdviceRoles()
            if (counts.isNotEmpty()) {
                item(key = "counts") { RelayCountCard(counts, actions) }
            }
            val fine = byTier[RoleCardTier.FINE].orEmpty()
            val fineFindability = if (findabilityStale) emptyList() else state.findability
            if (fine.isNotEmpty() || fineFindability.isNotEmpty()) {
                item(key = "working-fine") { WorkingFineCard(fine, fineFindability, state, actions, iconOf) }
            }
        }
        advancedItems(actions)
    }
}

internal fun LazyListScope.advancedItems(actions: RelayCheckupActions) {
    item(key = "advanced-label") { SectionLabel(stringRes(Res.string.relay_checkup_advanced)) }
    item(key = "advanced") { GatherAllRow(actions) }
}

@Composable
internal fun GatherAllRow(actions: RelayCheckupActions) {
    CheckupCard(onClick = actions.gatherAll) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(MaterialSymbols.Sync, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(stringRes(Res.string.relay_checkup_gather_all), style = MaterialTheme.typography.bodyLarge)
                CardSubtitle(stringRes(Res.string.relay_checkup_gather_all_sub))
            }
            Icon(MaterialSymbols.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.grayText)
        }
    }
}

/** What the hero's ring counts, in words: "10 of 16 relays working · checked 2 minutes ago". */
@Composable
internal fun summaryLine(
    good: Int,
    total: Int,
    finishedAt: Long?,
): String {
    val working = pluralStringRes(Res.plurals.relay_checkup_relays_working, total, good, total)
    return listOfNotNull(working, checkedAgo(finishedAt)).joinToString(" · ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CheckupIntro(
    onStart: (Set<RelayRole>) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Every list by default; tap a chip to leave a list out of this run.
    var selected by rememberSaveable { mutableStateOf(RelayRole.CHECKUP_ORDER.map { it.name }.toSet()) }
    CheckupCard(modifier) {
        Icon(
            MaterialSymbols.Checklist,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringRes(Res.string.relay_checkup_intro_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(stringRes(Res.string.relay_checkup_intro_body), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        CardSubtitle(stringRes(Res.string.relay_checkup_intro_note))
        Spacer(Modifier.height(12.dp))
        Text(stringRes(Res.string.relay_checkup_lists_to_check), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RelayRole.CHECKUP_ORDER.forEach { role ->
                val on = role.name in selected
                FilterChip(
                    selected = on,
                    onClick = { selected = if (on) selected - role.name else selected + role.name },
                    label = { Text(stringRes(role.shortRes())) },
                    leadingIcon = { Icon(role.icon(), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { onStart(RelayRole.CHECKUP_ORDER.filterTo(LinkedHashSet()) { it.name in selected }) },
            enabled = selected.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(stringRes(Res.string.relay_checkup_start), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
internal fun CheckupFailureCard(
    failure: CheckupFailure,
    actions: RelayCheckupActions,
    onStart: () -> Unit,
) {
    CheckupCard {
        CardTitle(stringRes(Res.string.relay_checkup_failure_title)) {
            Icon(MaterialSymbols.Error, contentDescription = null, tint = CheckStatus.BAD.color())
        }
        Spacer(Modifier.height(4.dp))
        Text(stringRes(failure.messageRes()), style = MaterialTheme.typography.bodyMedium)
        FixButtons {
            if (failure == CheckupFailure.NO_RELAYS) {
                PrimaryFix(stringRes(Res.string.relay_checkup_open_relay_settings), actions.openRelaySettings)
                SecondaryFix(stringRes(Res.string.relay_checkup_try_again), onStart)
            } else {
                PrimaryFix(stringRes(Res.string.relay_checkup_try_again), onStart)
            }
        }
    }
}

/** A role's problem is lists the relay lacks or holds old copies of: old copies anywhere, or missing ones with nothing else to copy. */
private fun RelayRoleResult.listsToSend(): Boolean = (verdict == RelayVerdict.STALE || holds == null) && checks.any { check -> check is RelayCheck.Replaceables && check.kinds.values.any { it != ReplaceableState.CURRENT } }

/** How sending [relay] the latest lists went, read back from the relay afterwards. */
@Composable
internal fun SentLine(
    sent: SendListsResult,
    relay: NormalizedRelayUrl,
) {
    val name = relay.displayUrl()
    val refusal = sent.refusal?.trim()?.ifBlank { null }
    val (text, status) =
        when {
            sent.tried == 0 -> stringRes(Res.string.relay_checkup_send_nothing_known) to CheckStatus.NOT_TESTED
            sent.took > 0 -> stringRes(Res.string.relay_checkup_send_took_one, name) to CheckStatus.GOOD
            sent.notKept > 0 -> stringRes(Res.string.relay_checkup_send_not_kept_one, name) to CheckStatus.WARN
            refusal != null -> stringRes(Res.string.relay_checkup_send_refused_one, name, refusal) to CheckStatus.BAD
            else -> stringRes(Res.string.relay_checkup_send_refused_one_plain, name) to CheckStatus.BAD
        }
    Text(text, style = MaterialTheme.typography.bodySmall, color = status.color(), modifier = Modifier.padding(top = 6.dp))
}

/** The "Send latest lists" button, with what it did once it is done. */
@Composable
internal fun SendLatestListsButton(actions: RelayCheckupActions) {
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var sentTo by remember { mutableStateOf<SendListsResult?>(null) }
    FixButtons {
        PrimaryFix(
            text = if (sending) stringRes(Res.string.relay_checkup_sending) else stringRes(Res.string.relay_checkup_send_latest),
            onClick = {
                if (!sending) {
                    sending = true
                    scope.launch {
                        try {
                            sentTo = actions.republish()
                        } finally {
                            sending = false
                        }
                    }
                }
            },
        )
    }
    sentTo?.let { sent ->
        // What the relays hold now, read back after the send: who took them, who refused.
        if (sent.tried == 0) {
            CardSubtitle(stringRes(Res.string.relay_checkup_nothing_to_send), Modifier.padding(top = 4.dp))
        } else {
            Column(Modifier.padding(top = 4.dp)) {
                if (sent.took > 0) Text(pluralStringRes(Res.plurals.relay_checkup_sent_to, sent.took, sent.took), style = MaterialTheme.typography.bodySmall, color = CheckStatus.GOOD.color())
                if (sent.notKept > 0) Text(pluralStringRes(Res.plurals.relay_checkup_send_not_kept_count, sent.notKept, sent.notKept), style = MaterialTheme.typography.bodySmall, color = CheckStatus.WARN.color())
                if (sent.refused > 0) Text(pluralStringRes(Res.plurals.relay_checkup_send_refused_count, sent.refused, sent.refused), style = MaterialTheme.typography.bodySmall, color = CheckStatus.BAD.color())
            }
        }
    }
}

/** How many relays a findability line names before "and N more"; a list holds about 3. */
private const val NAMED_RELAYS = 3

/**
 * "purplepag.es has an old copy · indexer.coracle.social, nostr.wine don't have it": every relay
 * that needs the list, named, so the line matches the relays the cards below flag.
 */
@Composable
internal fun findabilityValue(row: FindabilityRow): String {
    val parts =
        listOfNotNull(
            relaysLine(row.stale, Res.plurals.relay_checkup_old_copy_on_list, Res.plurals.relay_checkup_old_copy_on_more),
            relaysLine(row.missing, Res.plurals.relay_checkup_missing_on_list, Res.plurals.relay_checkup_missing_on_more),
        )
    return if (parts.isEmpty()) stringRes(Res.string.relay_checkup_up_to_date, row.upToDate, row.total) else parts.joinToString(" · ")
}

@Composable
private fun relaysLine(
    relays: List<NormalizedRelayUrl>,
    named: PluralStringResource,
    more: PluralStringResource,
): String? =
    when {
        relays.isEmpty() -> null
        relays.size <= NAMED_RELAYS -> pluralStringRes(named, relays.size, relays.joinToString(", ") { it.displayUrl() })
        else -> pluralStringRes(more, relays.size - 1, relays.first().displayUrl(), relays.size - 1)
    }

@Composable
internal fun FindabilityCard(
    rows: List<FindabilityRow>,
    actions: RelayCheckupActions,
) {
    val worst = rows.maxByOrNull { it.status.severity }?.status ?: CheckStatus.NOT_TESTED
    val needsFix = worst == CheckStatus.WARN || worst == CheckStatus.BAD
    CheckupCard {
        CardTitle(stringRes(Res.string.relay_checkup_findability_title)) {
            if (needsFix) {
                StatusPill(stringRes(Res.string.relay_checkup_verdict_stale), worst)
            } else if (worst == CheckStatus.GOOD) {
                StatusPill(stringRes(Res.string.relay_checkup_pill_up_to_date), worst)
            }
        }
        CardSubtitle(stringRes(Res.string.relay_checkup_findability_sub))
        Spacer(Modifier.height(8.dp))
        rows.forEach { row -> CheckLine(row.status, kindLabel(row.kind), findabilityValue(row)) }
        if (needsFix) SendLatestListsButton(actions)
    }
}

private fun RelayRoleResult.isProblem() = verdict.status == CheckStatus.WARN || verdict.status == CheckStatus.BAD

/** How a role card sorts on the phone report: the worst first, the roles with nothing to fix folded into one card. */
internal enum class RoleCardTier { BAD, WARN, FINE }

/** The role's problems the hero counts: every relay with a warning or worse there, unless the user kept it. */
private fun RoleSummary.problems(state: RelayCheckupState): List<RelayRoleResult> =
    relays.mapNotNull { url ->
        state.relays[url]
            ?.perRole
            ?.get(role)
            ?.takeIf { it.isProblem() && !state.isSnoozed(url, role) }
    }

internal fun RoleSummary.tier(state: RelayCheckupState): RoleCardTier {
    val problems = problems(state)
    // Relay counts are advice, gathered in one card (RelayCountCard); a role card is for relays with problems.
    return when {
        problems.any { it.verdict.status == CheckStatus.BAD } -> RoleCardTier.BAD

        // A fix the user just tried keeps the card in place, so they see whether it worked.
        problems.isNotEmpty() || relays.any { it in state.sent } -> RoleCardTier.WARN

        else -> RoleCardTier.FINE
    }
}

/** A relay that is simply good in [role]: these fold into one row. Kept problems stay visible, greyed. */
private fun RelayCheckupState.isQuiet(
    url: NormalizedRelayUrl,
    role: RelayRole,
): Boolean = relays[url]?.perRole?.get(role)?.verdict == RelayVerdict.GOOD

/**
 * A role with something to fix: its problem relays in full, with their fixes, and the relays that
 * work folded into one "2 more working" row.
 */
@Composable
internal fun RoleCard(
    summary: RoleSummary,
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
) {
    val role = summary.role
    val problems = summary.problems(state)
    // A relay the user just sent lists to stays in full, with how the send went.
    val (quiet, loud) = summary.relays.partition { state.isQuiet(it, role) && it !in state.sent }
    var showQuiet by remember(role) { mutableStateOf(false) }

    CheckupCard {
        val worst = problems.maxByOrNull { it.verdict.status.severity }?.verdict?.status ?: CheckStatus.GOOD
        CardTitle(stringRes(role.titleRes()), leading = { RoleIconBadge(role, worst) }) { RolePill(problems) }
        CardSubtitle(stringRes(role.subtitleRes()))
        Spacer(Modifier.height(4.dp))
        loud.forEachIndexed { index, url ->
            if (index > 0) RoleRowDivider()
            RoleRelayRow(url, role, state, actions, iconOf)
        }
        if (quiet.isNotEmpty()) {
            if (loud.isNotEmpty()) RoleRowDivider()
            ExpandToggleRow(
                label =
                    if (loud.isEmpty()) {
                        pluralStringRes(Res.plurals.relay_checkup_role_all_good, quiet.size, quiet.size)
                    } else {
                        pluralStringRes(Res.plurals.relay_checkup_more_working, quiet.size, quiet.size)
                    },
                expanded = showQuiet,
                onToggle = { showQuiet = !showQuiet },
                leading = { StackedRelayIcons(quiet.map { it to state.relays[it].iconUrl(it, iconOf) }) },
            )
            if (showQuiet) {
                quiet.forEach { url ->
                    RoleRowDivider()
                    RoleRelayRow(url, role, state, actions, iconOf)
                }
            }
        }
        RoleCardFooter(role, state, actions)
    }
}

/**
 * Under a list's relays: check just this list again, and, when the lists were checked at
 * different times, when this one was.
 */
@Composable
private fun RoleCardFooter(
    role: RelayRole,
    state: RelayCheckupState,
    actions: RelayCheckupActions,
) {
    val at = state.roleCheckedAt[role]
    val mixed =
        state.roleCheckedAt.values
            .distinct()
            .size > 1
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (mixed) checkedAgo(at).orEmpty() else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { actions.start(setOf(role)) }) {
            Text(stringRes(Res.string.relay_checkup_check_list_again), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun RoleRowDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

/** One relay of a role card: its line in that role, its pill, and the fixes when it has a problem. */
@Composable
private fun RoleRelayRow(
    url: NormalizedRelayUrl,
    role: RelayRole,
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
) {
    val result = state.relays[url]
    val roleResult = result?.perRole?.get(role)
    val snoozed = state.isSnoozed(url, role)
    val sent = state.sent[url]
    val evidence = if (result != null && roleResult != null) evidenceLine(result, roleResult) else stringRes(Res.string.relay_checkup_verdict_not_tested)
    CheckupRelayRow(
        relay = url,
        iconUrl = result.iconUrl(url, iconOf),
        line = if (snoozed) evidence + " · " + stringRes(Res.string.relay_checkup_kept) else evidence,
        lineStatus = if (snoozed) null else roleResult?.verdict?.status,
        onClick = { actions.openReport(url) },
        trailing = { VerdictPill(roleResult?.verdict ?: RelayVerdict.NOT_TESTED, snoozed = snoozed) },
        below =
            if (result != null && roleResult != null && ((roleResult.isProblem() && !snoozed) || sent != null)) {
                {
                    if (roleResult.isProblem() && !snoozed) RelayFixes(result, roleResult, actions)
                    sent?.let { SentLine(it, url) }
                }
            } else {
                null
            },
    )
}

/**
 * The report's last card: every list with nothing to fix, its name and "3 relays, all working"
 * over its relays (each opens its report), and "How others find you" while it is current.
 * Everything shows at once: a list here is good news to read, not a folder to open.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkingFineCard(
    roles: List<RoleSummary>,
    findability: List<FindabilityRow>,
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
) {
    CheckupCard {
        CardTitle(stringRes(Res.string.relay_checkup_working_fine))
        roles.forEachIndexed { index, summary ->
            if (index > 0) HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            val all = summary.relays.all { state.isQuiet(it, summary.role) }
            FineListHeader(
                badge = { RoleIconBadge(summary.role, if (all) CheckStatus.GOOD else CheckStatus.NOT_TESTED, size = 28.dp) },
                title = stringRes(summary.role.shortRes()),
                line = workingLine(summary, state),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                // Each chip's touch target already pads it to 48 dp.
                modifier = Modifier.padding(start = 38.dp),
            ) {
                summary.relays.forEach { url ->
                    FineRelayChip(url, state.relays[url].iconUrl(url, iconOf), state.isQuiet(url, summary.role)) { actions.openReport(url) }
                }
            }
        }
        if (findability.isNotEmpty()) {
            if (roles.isNotEmpty()) HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            FineListHeader(
                badge = { IconBadge(MaterialSymbols.AccountCircle, CheckStatus.GOOD, size = 28.dp) },
                title = stringRes(Res.string.relay_checkup_findability_title),
                line = stringRes(Res.string.relay_checkup_pill_up_to_date),
            )
            Column(Modifier.padding(start = 38.dp, top = 2.dp)) {
                findability.forEach { row -> CheckLine(row.status, kindLabel(row.kind), findabilityValue(row)) }
            }
        }
    }
}

/** A list's line in "Working fine": its badge, its name, and how many of its relays work. */
@Composable
private fun FineListHeader(
    badge: @Composable () -> Unit,
    title: String,
    line: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        badge()
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** One relay of a working list: its icon and name, a gray dot when its problem was kept. Opens its report. */
@Composable
private fun FineRelayChip(
    relay: NormalizedRelayUrl,
    iconUrl: String?,
    good: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
    ) {
        Row(
            modifier = Modifier.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CheckupRelayIcon(relay, iconUrl, 22.dp)
            Text(relay.displayUrl(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!good) StatusDot(CheckStatus.NOT_TESTED)
        }
    }
}

/** "3 relays, all working", or "2 of 3 relays working" when one has a problem the user kept. */
@Composable
private fun workingLine(
    summary: RoleSummary,
    state: RelayCheckupState,
): String {
    val total = summary.relays.size
    val good = summary.relays.count { state.isQuiet(it, summary.role) }
    return if (good == total) {
        pluralStringRes(Res.plurals.relay_checkup_role_all_good, total, total)
    } else {
        pluralStringRes(Res.plurals.relay_checkup_relays_working, total, good, total)
    }
}

@Composable
private fun RolePill(problems: List<RelayRoleResult>) {
    when {
        // One problem: its relay row carries the pill, so the title doesn't repeat it.
        problems.size == 1 -> {}

        problems.size > 1 -> {
            StatusPill(
                pluralStringRes(Res.plurals.relay_checkup_pill_issues, problems.size, problems.size),
                problems.maxBy { it.verdict.status.severity }.verdict.status,
            )
        }

        else -> {
            VerdictPill(RelayVerdict.GOOD)
        }
    }
}

/** The fixes for one relay's problem in one role: one primary action, and a way out. */
@Composable
internal fun RelayFixes(
    result: RelayResult,
    roleResult: RelayRoleResult,
    actions: RelayCheckupActions,
    snoozed: Boolean = false,
) {
    val relay = result.relay
    val role = roleResult.role
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    // Names the relay: in the hero, the button is far from the line that says which relay failed.
    val findReplacement = stringRes(Res.string.relay_checkup_replace_relay, relay.displayUrl())
    val keep = stringRes(Res.string.relay_checkup_keep)
    FixButtons {
        when (roleResult.verdict) {
            RelayVerdict.MISSING_DATA, RelayVerdict.STALE -> {
                when {
                    roleResult.listsToSend() -> {
                        // An indexer or a search relay without the user's latest profile or relay list: send them.
                        PrimaryFix(if (sending) stringRes(Res.string.relay_checkup_sending) else stringRes(Res.string.relay_checkup_send_latest)) {
                            // One send at a time: repeated taps would publish the same lists again.
                            if (!sending) {
                                sending = true
                                scope.launch {
                                    try {
                                        val _ = actions.sendLatestLists(relay, role)
                                    } finally {
                                        sending = false
                                    }
                                }
                            }
                        }
                        SecondaryFix(findReplacement) { actions.findReplacement(role, relay) }
                        if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
                    }

                    roleResult.holds == null -> {
                        // Nothing of the user's to copy: an empty sample (a proxy or feed relay), or a
                        // search relay that holds the profile and still cannot find the user.
                        PrimaryFix(findReplacement) { actions.findReplacement(role, relay) }
                        if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
                    }

                    else -> {
                        val missing = roleResult.holds?.missing ?: 0
                        val copy =
                            if (missing > 0) {
                                pluralStringRes(Res.plurals.relay_checkup_copy_n_missing, missing, grouped(missing))
                            } else {
                                stringRes(Res.string.relay_checkup_copy_missing)
                            }
                        PrimaryFix(copy) { actions.copyMissing(relay, role) }
                        SecondaryFix(findReplacement) { actions.findReplacement(role, relay) }
                        if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
                    }
                }
            }

            RelayVerdict.LEAKY -> {
                PrimaryFix(stringRes(Res.string.relay_checkup_replace_private)) { actions.findReplacement(role, relay) }
                if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
            }

            RelayVerdict.READ_ONLY, RelayVerdict.OFFLINE -> {
                PrimaryFix(findReplacement) { actions.findReplacement(role, relay) }
                // The two text buttons wrap together, so neither is left alone on a line.
                Row {
                    if (roleResult.verdict == RelayVerdict.OFFLINE) {
                        TertiaryFix(stringRes(Res.string.relay_checkup_check_again)) { actions.recheck(relay) }
                    }
                    if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
                }
            }

            RelayVerdict.PAID -> {
                val paymentsUrl =
                    result.common.firstNotNullOfOrNull { (it as? RelayCheck.Info)?.paymentsUrl }
                        ?: roleResult.checks.firstNotNullOfOrNull { (it as? RelayCheck.Info)?.paymentsUrl }
                if (paymentsUrl != null) {
                    PrimaryFix(stringRes(Res.string.relay_checkup_open_payment)) { actions.openUrl(paymentsUrl) }
                    SecondaryFix(findReplacement) { actions.findReplacement(role, relay) }
                } else {
                    PrimaryFix(findReplacement) { actions.findReplacement(role, relay) }
                }
                // Someone who pays for the relay keeps it: no reason to nag forever.
                if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
            }

            RelayVerdict.NEEDS_LOGIN -> {
                if (role.servesStrangers()) {
                    // Other people's apps don't log in: logging in ourselves fixes nothing here.
                    PrimaryFix(findReplacement) { actions.findReplacement(role, relay) }
                } else {
                    PrimaryFix(stringRes(Res.string.relay_checkup_log_in)) { actions.logIn(relay) }
                }
                if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
            }

            RelayVerdict.SLOW -> {
                SecondaryFix(findReplacement) { actions.findReplacement(role, relay) }
                if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
            }

            // Rechecking rarely changes these (the top bar's "Run again" is there), so two buttons
            // fit one line on a phone.
            RelayVerdict.NOT_DELIVERED, RelayVerdict.POOR_INDEX, RelayVerdict.PARTIAL_INDEX -> {
                PrimaryFix(findReplacement) { actions.findReplacement(role, relay) }
                if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
            }

            // A web-of-trust or paid inbox can be the user's choice: say what it costs, offer a way out.
            RelayVerdict.TRUSTED_ONLY, RelayVerdict.STRANGERS_PAY, RelayVerdict.NO_DELETE -> {
                SecondaryFix(findReplacement) { actions.findReplacement(role, relay) }
                if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
            }

            RelayVerdict.PUBLIC -> {
                PrimaryFix(stringRes(Res.string.relay_checkup_replace_private)) { actions.findReplacement(role, relay) }
                if (!snoozed) TertiaryFix(keep) { actions.keep(relay, role) }
            }

            RelayVerdict.GOOD, RelayVerdict.NOT_TESTED -> {}
        }
    }
}

@Composable
internal fun CenteredColumn(
    contentPadding: PaddingValues,
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}
