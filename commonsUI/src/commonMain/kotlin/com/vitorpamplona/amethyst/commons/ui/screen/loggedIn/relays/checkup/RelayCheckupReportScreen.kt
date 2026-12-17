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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.Evidence
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.ReplaceableState
import com.vitorpamplona.amethyst.commons.relays.checkup.SendListsResult
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.relays.health.RelayHealthStore
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_all_current
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_accepts_others
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_accepts_stranger_dm
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_accepts_stranger_reply
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_accepts_your_posts
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_again
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_connects
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_deletes
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_delivers_dms
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_delivers_mentions
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_finds_you
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_follows_lists
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_follows_posts
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_free
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_gives_back
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_has_lists
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_hides
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_hides_logged_in
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_older_history
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_oldest
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_only_yours
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_paid
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_public_read
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_relay_info
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_relay_info_missing
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_sample
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_supports_search
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_this_relay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_connection
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_count_of
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_count_of_estimate
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_evidence
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_info
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kept_note
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_missing_lists
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_old_copy
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_outdated
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_sample
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_measured_by_app
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_no
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_optional_current
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_optional_missing
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_optional_stale
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_others_authors
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_refused_after_login
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_refused_anonymous
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_refused_stranger
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_refused_without_login
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_relay_rules
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_not_found
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_served_anonymous
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_served_stranger
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_used_for
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_accepted
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_accepted_in
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_after_login
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_yes
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_ms
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.FeesCard
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.LimitationsCard
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.RelayLatencyCard
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl

/*
 * Screen C: everything the Checkup learned about one relay, across every role it holds. Also the
 * side pane of the wide Checkup (A2).
 */

@Composable
fun RelayCheckupReportScreen(
    url: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val relay = remember(url) { RelayUrlNormalizer.normalizeOrNull(url) ?: NormalizedRelayUrl(url) }
    val checkup = accountViewModel.relayCheckup
    val state by checkup.state.collectAsStateWithLifecycle()
    val actions = rememberRelayCheckupActions(checkup, nav)
    val healthStore = accountViewModel.host.relayHealth

    RelayCheckupReportScaffold(
        relay = relay,
        result = state.relays[relay],
        isSnoozed = { state.isSnoozed(relay, it) },
        sent = state.sent[relay],
        actions = actions,
        nav = nav,
        iconOf = {
            LocalCache.appHost.nip11Cache
                .getFromCache(it)
                .icon
        },
        latency = { RelayLatencySection(it, healthStore) },
    )
}

@Composable
internal fun RelayCheckupReportScaffold(
    relay: NormalizedRelayUrl,
    result: RelayResult?,
    actions: RelayCheckupActions,
    nav: INav,
    iconOf: RelayIconUrl,
    latency: @Composable (NormalizedRelayUrl) -> Unit = {},
    isSnoozed: (RelayRole) -> Boolean = { false },
    sent: SendListsResult? = null,
) {
    Scaffold(
        topBar = {
            TopBarWithBackButton(caption = relay.displayUrl(), nav = nav) {
                TextButton(onClick = { actions.openInfo(relay) }) {
                    Text(stringRes(Res.string.relay_checkup_info))
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentPadding = CheckupScreenPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            relayReportItems(relay, result, actions, iconOf, latency, showHero = true, isSnoozed = isSnoozed, sent = sent)
        }
    }
}

/** The report's sections, as items of the caller's list: the screen's own, or the wide Checkup's side pane. */
internal fun LazyListScope.relayReportItems(
    relay: NormalizedRelayUrl,
    result: RelayResult?,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    latency: @Composable (NormalizedRelayUrl) -> Unit,
    showHero: Boolean,
    isSnoozed: (RelayRole) -> Boolean = { false },
    sent: SendListsResult? = null,
) {
    if (result == null) {
        item(key = "report-not-found") {
            CheckupCard {
                Text(stringRes(Res.string.relay_checkup_report_not_found), style = MaterialTheme.typography.bodyMedium)
                FixButtons { PrimaryFix(stringRes(Res.string.relay_checkup_check_this_relay)) { actions.recheck(relay) } }
            }
        }
        item(key = "report-latency") { latency(relay) }
        return
    }

    if (showHero) item(key = "report-hero") { ReportHero(result, iconOf) }

    if (result.common.isNotEmpty()) {
        item(key = "report-connection") {
            CheckupCard {
                CardTitle(stringRes(Res.string.relay_checkup_connection))
                Spacer(Modifier.height(6.dp))
                result.common.forEach { RenderCheck(it, role = null) }
            }
        }
    }

    RelayRole.CHECKUP_ORDER.forEach { role ->
        val roleResult = result.perRole[role] ?: return@forEach
        item(key = "report-role-" + role.name) { RoleReportCard(result, roleResult, actions, isSnoozed(role), sent) }
    }

    item(key = "report-latency") { latency(relay) }

    val info = result.common.firstNotNullOfOrNull { (it as? RelayCheck.Info)?.info }
    val limitation = info?.limitation
    val fees = info?.fees
    if (limitation != null || fees != null) {
        item(key = "report-rules-label") { SectionLabel(stringRes(Res.string.relay_checkup_relay_rules)) }
        limitation?.let { item(key = "report-limitations") { LimitationsCard(it) } }
        fees?.let { item(key = "report-fees") { FeesCard(it, info.payments_url) } }
    }

    if (result.evidence.isNotEmpty()) {
        item(key = "report-evidence") { EvidenceCard(result.evidence) }
    }

    item(key = "report-check-again") {
        FilledTonalButton(onClick = { actions.recheck(relay) }, modifier = Modifier.fillMaxWidth()) {
            Icon(MaterialSymbols.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringRes(Res.string.relay_checkup_check_again))
        }
    }
}

/**
 * The relay's report opens with its name, what is wrong in the user's words ("Missing some of
 * your events") and exactly what ("Missing 412 posts · keeps only since Jun 1"), so the report
 * reads on its own, in the wide layout's side pane too.
 */
@Composable
internal fun ReportHero(
    result: RelayResult,
    iconOf: RelayIconUrl,
) {
    val worst = result.worstRoleResult()
    val verdict = result.worst
    val status = if (verdict.status == CheckStatus.NOT_TESTED) CheckStatus.RUNNING else verdict.pillStatus()
    val usedFor = rolesLine(result.roles)
    Surface(shape = CheckupCardShape, color = status.color().copy(alpha = 0.10f), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CheckupRelayIcon(result.relay, result.iconUrl(result.relay, iconOf), size = 44.dp)
            Column(Modifier.weight(1f)) {
                Text(result.relay.displayUrl(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringRes(reportHeadlineRes(verdict, worst?.role)), style = MaterialTheme.typography.bodyLarge)
                if (worst != null && verdict != RelayVerdict.GOOD && verdict != RelayVerdict.NOT_TESTED) {
                    val line = evidenceLine(result, worst)
                    if (line.isNotBlank()) {
                        Text(line, style = MaterialTheme.typography.bodyMedium, color = if (status == CheckStatus.WARN || status == CheckStatus.BAD) status.color() else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (usedFor.isNotEmpty()) {
                    Text(stringRes(Res.string.relay_checkup_used_for, usedFor), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
                }
            }
        }
    }
}

@Composable
internal fun RoleReportCard(
    result: RelayResult,
    roleResult: RelayRoleResult,
    actions: RelayCheckupActions,
    snoozed: Boolean = false,
    sent: SendListsResult? = null,
) {
    val role = roleResult.role
    CheckupCard {
        CardTitle(stringRes(role.titleRes())) { VerdictPill(roleResult.verdict, snoozed = snoozed) }
        if (snoozed) CardSubtitle(stringRes(Res.string.relay_checkup_kept_note))
        Spacer(Modifier.height(6.dp))
        CompositionLocalProvider(LocalNoteVerdict provides roleResult.verdict.note) {
            roleResult.checks.forEach { RenderCheck(it, role) }
        }
        explanationRes(role, roleResult.verdict)?.let { CardSubtitle(stringRes(it), Modifier.padding(top = 8.dp)) }
        RelayFixes(result, roleResult, actions, snoozed)
        sent?.let { SentLine(it, result.relay) }
    }
}

/** One [RelayCheck] as one or two report lines. [role] is null for the role-free connection checks. */
@Composable
internal fun RenderCheck(
    check: RelayCheck,
    role: RelayRole?,
) {
    when (check) {
        is RelayCheck.Connects -> {
            val ms = check.connectMs ?: check.readMs?.toInt()
            val value =
                if (check.reach == RelayReach.CONNECTED && ms != null) {
                    stringRes(Res.string.relay_monitor_ms, ms)
                } else {
                    stringRes(check.reach.labelRes())
                }
            CheckLine(check.status, stringRes(Res.string.relay_checkup_check_connects), value)
        }

        is RelayCheck.Info -> {
            if (check.info == null) {
                CheckLine(
                    check.status,
                    stringRes(Res.string.relay_checkup_check_relay_info),
                    stringRes(Res.string.relay_checkup_check_relay_info_missing),
                    supporting = check.error,
                )
            } else {
                CheckLine(
                    if (check.paid) CheckStatus.WARN else CheckStatus.GOOD,
                    stringRes(if (check.paid) Res.string.relay_checkup_check_paid else Res.string.relay_checkup_check_free),
                    null,
                )
                // Whether it asks for a login (NIP-42) is not checked: the app logs in when asked.
            }
        }

        is RelayCheck.Write -> {
            val label =
                when {
                    !check.asStranger -> Res.string.relay_checkup_check_accepts_your_posts
                    role == RelayRole.INBOX -> Res.string.relay_checkup_check_accepts_stranger_reply
                    role == RelayRole.DM_INBOX -> Res.string.relay_checkup_check_accepts_stranger_dm
                    else -> Res.string.relay_checkup_check_accepts_others
                }
            val value =
                when {
                    check.outcome != WriteOutcome.ACCEPTED -> stringRes(check.outcome.labelRes())
                    check.afterLogin -> stringRes(Res.string.relay_checkup_write_after_login)
                    else -> check.elapsedMs?.let { stringRes(Res.string.relay_checkup_write_accepted_in, it.toInt()) } ?: stringRes(Res.string.relay_checkup_write_accepted)
                }
            val supporting = check.message?.takeIf { check.outcome != WriteOutcome.ACCEPTED && it.isNotBlank() }
            CheckLine(check.status, stringRes(label), value, supporting)
        }

        is RelayCheck.Replaceables -> {
            val stale = check.kinds.filterValues { it == ReplaceableState.STALE }.keys
            val missing = check.kinds.filterValues { it == ReplaceableState.MISSING }.keys
            val value =
                buildList {
                    if (stale.isNotEmpty()) add(stringRes(Res.string.relay_checkup_line_old_copy, stale.map { kindLabel(it) }.joinToString(", ")))
                    if (missing.isNotEmpty()) add(stringRes(Res.string.relay_checkup_line_missing_lists, missing.map { kindLabel(it) }.joinToString(", ")))
                }.ifEmpty { listOf(stringRes(Res.string.relay_checkup_all_current)) }
                    .joinToString(" · ")
            // A list with only bonus kinds (search) has no required line.
            if (check.kinds.isNotEmpty()) CheckLine(check.status, stringRes(Res.string.relay_checkup_check_has_lists), value)
            // A bonus, never a warning: green when the relay also keeps it, grey otherwise.
            check.optional.forEach { (kind, state) ->
                val extra =
                    when (state) {
                        ReplaceableState.CURRENT -> Res.string.relay_checkup_optional_current
                        ReplaceableState.STALE -> Res.string.relay_checkup_optional_stale
                        ReplaceableState.MISSING -> Res.string.relay_checkup_optional_missing
                    }
                CheckLine(if (state == ReplaceableState.CURRENT) CheckStatus.GOOD else CheckStatus.NOT_TESTED, kindLabel(kind), stringRes(extra))
            }
        }

        is RelayCheck.Holds -> {
            val noun = (role ?: RelayRole.LOCAL).dataNoun()
            val value =
                stringRes(
                    if (check.exact) Res.string.relay_checkup_count_of else Res.string.relay_checkup_count_of_estimate,
                    grouped(check.found),
                    grouped(check.expected),
                )
            CheckLine(check.status, stringRes(if (check.olderHistory) Res.string.relay_checkup_check_older_history else noun.has), value)
            check.oldestFound?.let {
                CheckLine(CheckStatus.NOT_TESTED, stringRes(Res.string.relay_checkup_check_oldest), formatDay(it))
            }
        }

        is RelayCheck.Anonymous -> {
            if (check.shouldRefuse) {
                val value =
                    if (check.served == 0) {
                        stringRes(Res.string.relay_checkup_refused_anonymous)
                    } else {
                        pluralStringRes(Res.plurals.relay_checkup_served_anonymous, check.served, check.served)
                    }
                CheckLine(check.status, stringRes(Res.string.relay_checkup_check_hides), value)
            } else {
                val value =
                    if (check.status == CheckStatus.GOOD) {
                        stringRes(Res.string.relay_checkup_yes)
                    } else if (check.loggedIn) {
                        stringRes(Res.string.relay_checkup_refused_after_login)
                    } else {
                        stringRes(Res.string.relay_checkup_refused_without_login)
                    }
                CheckLine(check.status, stringRes(Res.string.relay_checkup_check_public_read), value, check.refusedMessage)
            }
        }

        is RelayCheck.Search -> {
            CheckLine(
                if (check.supportsNip50) CheckStatus.GOOD else CheckStatus.BAD,
                stringRes(Res.string.relay_checkup_check_supports_search),
                stringRes(if (check.supportsNip50) Res.string.relay_checkup_yes else Res.string.relay_checkup_no),
            )
            if (check.supportsNip50) {
                CheckLine(
                    check.status,
                    stringRes(Res.string.relay_checkup_check_finds_you),
                    stringRes(if (check.foundUser) Res.string.relay_checkup_yes else Res.string.relay_checkup_no),
                )
            }
        }

        is RelayCheck.Sample -> {
            if (check.fromFollows) {
                CheckLine(
                    check.status,
                    stringRes(Res.string.relay_checkup_check_follows_posts),
                    pluralStringRes(Res.plurals.relay_checkup_line_sample, check.events, check.events),
                    supporting = if (check.events > 0) sampleLine(check) else null,
                )
            } else {
                CheckLine(
                    check.status,
                    stringRes(Res.string.relay_checkup_check_sample),
                    pluralStringRes(Res.plurals.relay_checkup_line_sample, check.events, check.events),
                )
            }
        }

        is RelayCheck.Delivered -> {
            val label =
                when {
                    check.live -> Res.string.relay_checkup_check_delivers_mentions
                    role == RelayRole.DM_INBOX -> Res.string.relay_checkup_check_delivers_dms
                    else -> Res.string.relay_checkup_check_gives_back
                }
            CheckLine(check.status, stringRes(label), stringRes(if (check.delivered) Res.string.relay_checkup_yes else Res.string.relay_checkup_no))
        }

        is RelayCheck.LoggedInStranger -> {
            val value =
                if (check.served == 0) {
                    stringRes(Res.string.relay_checkup_refused_stranger)
                } else {
                    pluralStringRes(Res.plurals.relay_checkup_served_stranger, check.served, check.served)
                }
            CheckLine(check.status, stringRes(Res.string.relay_checkup_check_hides_logged_in), value, check.refusedMessage)
        }

        is RelayCheck.Deletion -> {
            CheckLine(check.status, stringRes(Res.string.relay_checkup_check_deletes), stringRes(if (check.deleted) Res.string.relay_checkup_yes else Res.string.relay_checkup_no))
        }

        is RelayCheck.OthersVisible -> {
            val value =
                if (check.authors == 0) {
                    stringRes(Res.string.relay_checkup_yes)
                } else {
                    pluralStringRes(Res.plurals.relay_checkup_others_authors, check.authors, check.authors)
                }
            CheckLine(check.status, stringRes(Res.string.relay_checkup_check_only_yours), value)
        }

        is RelayCheck.FollowsLists -> {
            val value = stringRes(Res.string.relay_checkup_count_of, grouped(check.current), grouped(check.sampled))
            val outdated = if (check.stale > 0) pluralStringRes(Res.plurals.relay_checkup_line_outdated, check.stale, check.stale) else null
            CheckLine(check.status, stringRes(Res.string.relay_checkup_check_follows_lists), value, outdated)
        }
    }
}

/** The raw REQ / EVENT / OK behind the checks, collapsed until asked for. */
@Composable
internal fun EvidenceCard(evidence: List<Evidence>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    CheckupCard {
        CardTitle(
            stringRes(Res.string.relay_checkup_evidence),
            Modifier.clickable { expanded = !expanded },
        ) {
            Icon(
                if (expanded) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.grayText,
            )
        }
        if (expanded) {
            evidence.forEach { e ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "→ " + e.sent + "\n← " + e.received,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.grayText,
                )
            }
        }
    }
}

/** The app's own response times for [relay], measured while it was in use, when the platform keeps them. */
@Composable
internal fun RelayLatencySection(
    relay: NormalizedRelayUrl,
    store: RelayHealthStore?,
) {
    if (store == null) return
    val snapshots by store.latencySnapshots.collectAsState()
    val slowRelays by store.slowRelays.collectAsState()
    val latency = snapshots[relay]?.takeIf { it.samples.isNotEmpty() } ?: return
    Column {
        SectionLabel(stringRes(Res.string.relay_checkup_measured_by_app))
        Spacer(Modifier.height(4.dp))
        RelayLatencyCard(latency, slowRelays[relay])
    }
}
