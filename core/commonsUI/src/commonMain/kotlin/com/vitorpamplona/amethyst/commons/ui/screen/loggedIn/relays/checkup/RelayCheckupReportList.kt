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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupFailure
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleCountAdvice
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleSummary
import com.vitorpamplona.amethyst.commons.relays.checkup.SendListsResult
import com.vitorpamplona.amethyst.commons.relays.checkup.onlyListsOutdated
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_advanced
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_failure_title
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_gather_all
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_gather_all_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_intro_body
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_intro_note
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_intro_title
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_keep
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_lists_to_check
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_nothing_to_send
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_open_relay_settings
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_relays_working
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
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.coroutines.launch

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
        if (state.relays.isNotEmpty()) reportSections(state, actions, iconOf)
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
        TonalFix(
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

/**
 * The fixes for one relay's problem in one role, in the relay's own report: the one the report's
 * list offers, then "Keep anyway". A note (trusted only, slow) has nothing to fix.
 */
@Composable
internal fun RelayFixes(
    result: RelayResult,
    roleResult: RelayRoleResult,
    actions: RelayCheckupActions,
    snoozed: Boolean = false,
) {
    val verdict = roleResult.verdict
    if (verdict.note || verdict.status == CheckStatus.GOOD || verdict == RelayVerdict.NOT_TESTED) return
    val relay = result.relay
    val role = roleResult.role
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    FixButtons {
        if (roleResult.onlyListsOutdated()) {
            // An indexer without the user's latest profile or relay list: send them.
            TonalFix(if (sending) stringRes(Res.string.relay_checkup_sending) else stringRes(Res.string.relay_checkup_send_latest)) {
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
        } else {
            OneFixButton(result, roleResult, actions)
        }
        // The report's own "Check again" sits at its foot; one per list would say it again.
        if (!snoozed) TertiaryFix(stringRes(Res.string.relay_checkup_keep)) { actions.keep(relay, role) }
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
