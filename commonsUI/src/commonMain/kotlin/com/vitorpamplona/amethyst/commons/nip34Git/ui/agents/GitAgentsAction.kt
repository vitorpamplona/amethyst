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
package com.vitorpamplona.amethyst.commons.nip34Git.ui.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentActivity
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentPolicy
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentTrust
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_agent_menu
import com.vitorpamplona.amethyst.commons.resources.git_agent_menu_new
import com.vitorpamplona.amethyst.commons.resources.git_agent_menu_settings
import com.vitorpamplona.amethyst.commons.resources.git_agent_policy_desc
import com.vitorpamplona.amethyst.commons.resources.git_agent_policy_label
import com.vitorpamplona.amethyst.commons.resources.git_agent_policy_off
import com.vitorpamplona.amethyst.commons.resources.git_agent_policy_queue
import com.vitorpamplona.amethyst.commons.resources.git_agent_policy_review
import com.vitorpamplona.amethyst.commons.resources.git_agent_policy_save
import com.vitorpamplona.amethyst.commons.resources.git_agent_policy_title
import com.vitorpamplona.amethyst.commons.resources.git_agent_policy_triage
import com.vitorpamplona.amethyst.commons.resources.git_agent_policy_trust
import com.vitorpamplona.amethyst.commons.resources.git_agent_trust_anyone
import com.vitorpamplona.amethyst.commons.resources.git_agent_trust_follows
import com.vitorpamplona.amethyst.commons.resources.git_agent_trust_maintainers
import com.vitorpamplona.amethyst.commons.resources.git_merge_cancel
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.navigation.host.canOpen
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The repository's agents, from its top bar: a new session on it, and what agents do in it by
 * themselves ([GitAgentPolicyDialog]). Only where coding agents run; elsewhere it draws nothing.
 */
@Composable
fun GitAgentsAction(
    repository: Address,
    repositoryName: String,
    nav: INav,
) {
    val activity = LocalGitAgentActivity.current ?: return
    val route = Route.ClaudeCodeStart(repository.kind, repository.pubKeyHex, repository.dTag)
    if (!canOpen(route)) return
    val policies by activity.policies.collectAsStateWithLifecycle()
    val active = policies[repository.toValue()]?.isActive == true
    var menu by remember { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val label = stringRes(Res.string.git_agent_menu)
    Box {
        HoverTooltip(label) {
            IconButton(onClick = { menu = true }) {
                Icon(MaterialSymbols.SmartToy, contentDescription = label, tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringRes(Res.string.git_agent_menu_new)) },
                leadingIcon = { Icon(MaterialSymbols.Add, contentDescription = null) },
                onClick = {
                    menu = false
                    nav.nav(route)
                },
            )
            DropdownMenuItem(
                text = { Text(stringRes(Res.string.git_agent_menu_settings)) },
                leadingIcon = { Icon(MaterialSymbols.Tune, contentDescription = null) },
                onClick = {
                    menu = false
                    settings = true
                },
            )
        }
    }
    if (settings) GitAgentPolicyDialog(activity, repository, repositoryName) { settings = false }
}

/**
 * What agents on this computer do by themselves in [repository]: review new pull requests, triage
 * new issues, work on issues a maintainer labels, from whose items. Each is off until turned on,
 * and acts only on what comes after.
 */
@Composable
fun GitAgentPolicyDialog(
    activity: GitAgentActivity,
    repository: Address,
    repositoryName: String,
    onDismiss: () -> Unit,
) {
    val key = repository.toValue()
    val policies by activity.policies.collectAsStateWithLifecycle()
    val queue by activity.queue.collectAsStateWithLifecycle()
    val saved = policies[key]
    var review by rememberSaveable(saved) { mutableStateOf(saved?.reviewPullRequests ?: false) }
    var triage by rememberSaveable(saved) { mutableStateOf(saved?.triageIssues ?: false) }
    var workOnLabel by rememberSaveable(saved) { mutableStateOf(saved?.workOnLabel != null) }
    var label by rememberSaveable(saved) { mutableStateOf(saved?.workOnLabel ?: GitAgentPolicy.DEFAULT_LABEL) }
    var trust by rememberSaveable(saved) { mutableStateOf(saved?.trust ?: GitAgentTrust.MAINTAINERS) }
    val waiting = queue.count { it.item.repository == key }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.git_agent_policy_title, repositoryName)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringRes(Res.string.git_agent_policy_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
                CheckRow(stringRes(Res.string.git_agent_policy_review), review) { review = it }
                CheckRow(stringRes(Res.string.git_agent_policy_triage), triage) { triage = it }
                CheckRow(stringRes(Res.string.git_agent_policy_label), workOnLabel) { workOnLabel = it }
                if (workOnLabel) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '-' } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(start = 48.dp),
                    )
                }
                Text(stringRes(Res.string.git_agent_policy_trust), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                GitAgentTrust.entries.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = trust == option, onClick = { trust = option }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = trust == option, onClick = { trust = option })
                        Text(trustLabel(option))
                    }
                }
                if (waiting > 0) {
                    Text(pluralStringRes(Res.plurals.git_agent_policy_queue, waiting, waiting), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                activity.setPolicy(
                    GitAgentPolicy(
                        repository = key,
                        reviewPullRequests = review,
                        triageIssues = triage,
                        workOnLabel = label.trim().takeIf { workOnLabel && it.isNotEmpty() },
                        trust = trust,
                        enabledAt = TimeUtils.now(),
                    ),
                )
                onDismiss()
            }) { Text(stringRes(Res.string.git_agent_policy_save)) }
        },
        dismissButton = {
            Row {
                if (saved != null) {
                    TextButton(onClick = {
                        activity.removePolicy(key)
                        onDismiss()
                    }) { Text(stringRes(Res.string.git_agent_policy_off)) }
                }
                TextButton(onClick = onDismiss) { Text(stringRes(Res.string.git_merge_cancel)) }
            }
        },
    )
}

@Composable
private fun CheckRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().selectable(selected = checked, onClick = { onChange(!checked) }), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label)
    }
}

@Composable
private fun trustLabel(trust: GitAgentTrust): String =
    when (trust) {
        GitAgentTrust.MAINTAINERS -> stringRes(Res.string.git_agent_trust_maintainers)
        GitAgentTrust.FOLLOWS -> stringRes(Res.string.git_agent_trust_follows)
        GitAgentTrust.ANYONE -> stringRes(Res.string.git_agent_trust_anyone)
    }
