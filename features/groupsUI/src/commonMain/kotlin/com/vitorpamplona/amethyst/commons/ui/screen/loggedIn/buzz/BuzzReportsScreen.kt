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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.actions.fetchBuzzReports
import com.vitorpamplona.amethyst.commons.buzz.BuzzReportsViewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReport
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReportAction
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dismiss
import com.vitorpamplona.amethyst.commons.resources.reports
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.features.groups.resources.buzz_report_delete
import com.vitorpamplona.amethyst.features.groups.resources.buzz_report_escalate
import com.vitorpamplona.amethyst.features.groups.resources.buzz_report_refused
import com.vitorpamplona.amethyst.features.groups.resources.buzz_report_reported_by
import com.vitorpamplona.amethyst.features.groups.resources.buzz_report_status_dismissed
import com.vitorpamplona.amethyst.features.groups.resources.buzz_report_status_open
import com.vitorpamplona.amethyst.features.groups.resources.buzz_report_status_resolved
import com.vitorpamplona.amethyst.features.groups.resources.buzz_reports_empty_all
import com.vitorpamplona.amethyst.features.groups.resources.buzz_reports_empty_open
import com.vitorpamplona.amethyst.features.groups.resources.buzz_reports_error
import com.vitorpamplona.amethyst.features.groups.resources.buzz_reports_show_resolved
import com.vitorpamplona.amethyst.features.groups.resources.Res as GroupsRes

/** How many reports one read of the queue asks for. */
private const val REPORTS_PAGE = 100

/**
 * A Buzz workspace's moderation queue, for its owners and admins: each NIP-56 report the relay
 * filed, who sent it, what it points at and why, with the moderator's three answers. "Delete
 * message" removes the reported message (9005) and closes the report (9044 `delete`); "Dismiss"
 * closes it as unfounded; "Escalate" closes it for a higher authority. The relay refuses the read to
 * anyone else, and that refusal is what the screen shows them. Backed by [BuzzReportsViewModel].
 */
@Composable
fun BuzzReportsScreen(
    relayUrl: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val pubkey = accountViewModel.account.userProfile().pubkeyHex
    val viewModel: BuzzReportsViewModel = rememberViewModel(key = "BuzzReports-$relayUrl-$pubkey") { BuzzReportsViewModel() }
    viewModel.bind(accountViewModel.account, relayUrl) { relay, status ->
        accountViewModel.httpClientBuilder.fetchBuzzReports(relay, status, REPORTS_PAGE, accountViewModel.account::createHTTPAuthorization)
    }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val openOnly by viewModel.openOnly.collectAsStateWithLifecycle()
    val working by viewModel.working.collectAsStateWithLifecycle()
    val refusal by viewModel.lastRefusal.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopBarWithBackButton(stringRes(Res.string.reports), nav) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = !openOnly,
                    onClick = { viewModel.setOpenOnly(!openOnly) },
                    label = { Text(stringRes(GroupsRes.string.buzz_reports_show_resolved)) },
                )
            }
            refusal?.let {
                Text(
                    text = stringRes(GroupsRes.string.buzz_report_refused, it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            when (val current = state) {
                is BuzzReportsViewModel.State.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        CircularProgressIndicator(Modifier.padding(24.dp).size(24.dp))
                    }
                }

                is BuzzReportsViewModel.State.Error -> {
                    Message(stringRes(GroupsRes.string.buzz_reports_error, current.message), isError = true)
                }

                is BuzzReportsViewModel.State.Ready -> {
                    if (current.reports.isEmpty()) {
                        Message(stringRes(if (openOnly) GroupsRes.string.buzz_reports_empty_open else GroupsRes.string.buzz_reports_empty_all), isError = false)
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(current.reports, key = { it.id }) { report ->
                                ReportCard(report, report.id in working, accountViewModel) { action -> viewModel.resolve(report, action) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Message(
    text: String,
    isError: Boolean,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

@Composable
private fun ReportCard(
    report: BuzzReport,
    isWorking: Boolean,
    accountViewModel: AccountViewModel,
    onResolve: (BuzzReportAction) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(symbol = MaterialSymbols.Flag, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                // Buzz's NIP-56 report type (spam, nudity, illegal, …), as the reporter chose it.
                Text(
                    text = report.reportType ?: report.targetKind,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text =
                        stringRes(
                            when (report.status) {
                                BuzzReport.STATUS_RESOLVED -> GroupsRes.string.buzz_report_status_resolved
                                BuzzReport.STATUS_DISMISSED -> GroupsRes.string.buzz_report_status_dismissed
                                else -> GroupsRes.string.buzz_report_status_open
                            },
                        ),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (report.isOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                report.createdAt?.let {
                    Text(timeAgo(it, prefix = ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                text = stringRes(GroupsRes.string.buzz_report_reported_by, observeUserNameByHex(report.reporter, accountViewModel)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TargetLine(report, accountViewModel)
            report.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (report.isOpen) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (report.targetKind == BuzzReport.TARGET_EVENT && report.channelId != null) {
                        OutlinedButton(enabled = !isWorking, onClick = { onResolve(BuzzReportAction.DELETE) }) {
                            Text(stringRes(GroupsRes.string.buzz_report_delete))
                        }
                    }
                    OutlinedButton(enabled = !isWorking, onClick = { onResolve(BuzzReportAction.DISMISS) }) {
                        Text(stringRes(Res.string.dismiss))
                    }
                    OutlinedButton(enabled = !isWorking, onClick = { onResolve(BuzzReportAction.ESCALATE) }) {
                        Text(stringRes(GroupsRes.string.buzz_report_escalate))
                    }
                    if (isWorking) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
        }
    }
}

/** What was reported: the message's text when it is cached, a person's name, or the raw target. */
@Composable
private fun TargetLine(
    report: BuzzReport,
    accountViewModel: AccountViewModel,
) {
    val text =
        when (report.targetKind) {
            BuzzReport.TARGET_PUBKEY -> {
                observeUserNameByHex(report.target, accountViewModel)
            }

            BuzzReport.TARGET_EVENT -> {
                LocalCache
                    .getNoteIfExists(report.target)
                    ?.event
                    ?.content
                    ?.ifBlank { null } ?: report.target.take(16)
            }

            else -> {
                report.target
            }
        }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
}
