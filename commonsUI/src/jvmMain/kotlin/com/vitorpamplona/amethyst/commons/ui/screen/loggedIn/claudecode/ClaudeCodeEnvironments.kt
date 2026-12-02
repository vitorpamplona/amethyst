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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.claudecode.containers.AgentEnvironment
import com.vitorpamplona.amethyst.commons.claudecode.containers.AgentImage
import com.vitorpamplona.amethyst.commons.claudecode.containers.NetworkLevel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_arch
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_arch_native
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_arch_x86
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_archive
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_cpus
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_domains
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_domains_hint
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_edit
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_limits
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_limits_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_memory
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_name
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_network
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_new
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_package_managers
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_package_managers_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_setup
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_setup_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_variables
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_variables_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_environment_variables_hint
import com.vitorpamplona.amethyst.commons.resources.claude_code_network_full
import com.vitorpamplona.amethyst.commons.resources.claude_code_network_full_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_network_limited
import com.vitorpamplona.amethyst.commons.resources.claude_code_network_limited_desc
import com.vitorpamplona.amethyst.commons.resources.claude_code_network_none
import com.vitorpamplona.amethyst.commons.resources.claude_code_network_none_desc
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The environments to pick a container workstream's from, as chips under Run on, with a way to
 * edit the picked one and to make a new one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EnvironmentPicker(
    environments: List<AgentEnvironment>,
    selected: String?,
    onSelect: (String) -> Unit,
    onEdit: (AgentEnvironment?) -> Unit,
) {
    LabeledField(Res.string.claude_code_environment) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            environments.forEach { env ->
                FilterChip(selected = env.id == selected, onClick = { onSelect(env.id) }, label = { Text(env.name, maxLines = 1) })
            }
            environments.firstOrNull { it.id == selected }?.let { env ->
                TextButton(onClick = { onEdit(env) }) { Text(stringRes(Res.string.claude_code_environment_edit)) }
            }
            TextButton(onClick = { onEdit(null) }) { Text(stringRes(Res.string.claude_code_environment_new)) }
        }
    }
}

/**
 * Claude Code on the web's environment dialog: name, network access, variables and setup
 * script, plus the image's architecture. [initial] null makes a new one.
 */
@Composable
internal fun EnvironmentEditorDialog(
    initial: AgentEnvironment?,
    onSave: (AgentEnvironment) -> Unit,
    onArchive: (String) -> Unit,
    onDismiss: () -> Unit,
    /** False where archiving makes no sense: from a chat running in it. */
    canArchive: Boolean = true,
) {
    val start = initial ?: AgentEnvironment(id = "", name = "")
    var name by remember { mutableStateOf(start.name) }
    var network by remember { mutableStateOf(start.network) }
    var packageManagers by remember { mutableStateOf(start.packageManagers) }
    var domains by remember { mutableStateOf(start.allowedDomains.joinToString("\n")) }
    var variables by remember { mutableStateOf(start.variables) }
    var script by remember { mutableStateOf(start.setupScript) }
    var platform by remember { mutableStateOf(start.platform) }
    var cpus by remember { mutableStateOf(start.cpus?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty()) }
    var memory by remember { mutableStateOf(start.memoryGb?.toString().orEmpty()) }
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)

    fun saved() =
        start.copy(
            name = name.trim(),
            network = network,
            packageManagers = packageManagers,
            allowedDomains = domains.lines().map { it.trim() }.filter { it.isNotEmpty() },
            variables = variables,
            setupScript = script,
            platform = platform,
            cpus = cpus.trim().toDoubleOrNull()?.takeIf { it > 0 },
            memoryGb = memory.trim().toIntOrNull()?.takeIf { it > 0 },
        )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = formDialogColor(),
        title = { Text(stringRes(if (initial == null) Res.string.claude_code_environment_new else Res.string.claude_code_environment_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(FormGap)) {
                LabeledField(Res.string.claude_code_environment_name) {
                    FormTextField(value = name, onValueChange = { name = it })
                }
                val networkHelp =
                    stringRes(
                        when (network) {
                            NetworkLevel.NONE -> Res.string.claude_code_network_none_desc
                            NetworkLevel.LIMITED -> Res.string.claude_code_network_limited_desc
                            NetworkLevel.FULL -> Res.string.claude_code_network_full_desc
                        },
                    )
                LabeledField(Res.string.claude_code_environment_network, helper = networkHelp) {
                    SegmentedChoice(
                        options = NetworkLevel.entries,
                        selected = network,
                        label = {
                            stringRes(
                                when (it) {
                                    NetworkLevel.NONE -> Res.string.claude_code_network_none
                                    NetworkLevel.LIMITED -> Res.string.claude_code_network_limited
                                    NetworkLevel.FULL -> Res.string.claude_code_network_full
                                },
                            )
                        },
                        onSelect = { network = it },
                    )
                }
                if (network == NetworkLevel.LIMITED) {
                    ToggleRow(
                        title = stringRes(Res.string.claude_code_environment_package_managers),
                        description = stringRes(Res.string.claude_code_environment_package_managers_desc),
                        checked = packageManagers,
                        onChange = { packageManagers = it },
                    )
                    LabeledField(Res.string.claude_code_environment_domains) {
                        FormTextField(
                            value = domains,
                            onValueChange = { domains = it },
                            placeholder = stringRes(Res.string.claude_code_environment_domains_hint),
                            singleLine = false,
                            minLines = 2,
                            textStyle = mono,
                        )
                    }
                }
                LabeledField(Res.string.claude_code_environment_variables, helper = stringRes(Res.string.claude_code_environment_variables_desc)) {
                    FormTextField(
                        value = variables,
                        onValueChange = { variables = it },
                        placeholder = stringRes(Res.string.claude_code_environment_variables_hint),
                        singleLine = false,
                        minLines = 2,
                        textStyle = mono,
                    )
                }
                LabeledField(Res.string.claude_code_environment_setup, helper = stringRes(Res.string.claude_code_environment_setup_desc)) {
                    FormTextField(
                        value = script,
                        onValueChange = { script = it },
                        placeholder = "apt-get update && apt-get install -y shellcheck",
                        singleLine = false,
                        minLines = 4,
                        textStyle = mono,
                    )
                }
                LabeledField(Res.string.claude_code_environment_arch) {
                    SegmentedChoice(
                        options = listOf<String?>(null, AgentImage.Arch.AMD64.platform),
                        selected = platform?.takeIf { it == AgentImage.Arch.AMD64.platform },
                        label = { stringRes(if (it == null) Res.string.claude_code_environment_arch_native else Res.string.claude_code_environment_arch_x86) },
                        onSelect = { platform = it },
                    )
                }
                LabeledField(Res.string.claude_code_environment_limits, helper = stringRes(Res.string.claude_code_environment_limits_desc)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FormTextField(value = cpus, onValueChange = { cpus = it.filter { c -> c.isDigit() || c == '.' } }, placeholder = stringRes(Res.string.claude_code_environment_cpus), modifier = Modifier.weight(1f))
                        FormTextField(value = memory, onValueChange = { memory = it.filter(Char::isDigit) }, placeholder = stringRes(Res.string.claude_code_environment_memory), modifier = Modifier.weight(1f))
                    }
                }
                if (canArchive && initial != null && initial.id != AgentEnvironment.DEFAULT_ID) {
                    TextButton(onClick = { onArchive(initial.id) }) { Text(stringRes(Res.string.claude_code_environment_archive), color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(saved()) }) { Text(stringRes(Res.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}
