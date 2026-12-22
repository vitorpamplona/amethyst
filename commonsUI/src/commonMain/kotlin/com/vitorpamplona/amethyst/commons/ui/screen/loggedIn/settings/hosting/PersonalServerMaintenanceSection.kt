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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.hosting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.MachineSnapshot
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance
import com.vitorpamplona.amethyst.commons.hosting.ServerLogs
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.hosting_done
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_geode
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_host
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_none
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_setup
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_show
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_title
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_updates
import com.vitorpamplona.amethyst.commons.resources.hosting_maintenance_error
import com.vitorpamplona.amethyst.commons.resources.hosting_maintenance_sign_in
import com.vitorpamplona.amethyst.commons.resources.hosting_maintenance_title
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_price
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_specs
import com.vitorpamplona.amethyst.commons.resources.hosting_reboot_pending
import com.vitorpamplona.amethyst.commons.resources.hosting_resize
import com.vitorpamplona.amethyst.commons.resources.hosting_resize_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_resize_desc_disk_grows
import com.vitorpamplona.amethyst.commons.resources.hosting_resize_move
import com.vitorpamplona.amethyst.commons.resources.hosting_resize_text
import com.vitorpamplona.amethyst.commons.resources.hosting_resizing
import com.vitorpamplona.amethyst.commons.resources.hosting_restart
import com.vitorpamplona.amethyst.commons.resources.hosting_restart_text
import com.vitorpamplona.amethyst.commons.resources.hosting_restarting
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_cost
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_cost_price
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_delete
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_delete_text
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_none
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_take
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_taking
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshots
import com.vitorpamplona.amethyst.commons.ui.note.dateAndTimeOfDay
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatFileSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import kotlin.math.roundToLong

/**
 * The running server's logs (any device of the owner's) and, on the device that holds the host's
 * token, its maintenance: restart, snapshots and size. The same calls as the assistant's server
 * tools ([PersonalServerMaintenance]).
 */
@Composable
internal fun PersonalServerMaintenanceSections(
    maintenance: PersonalServerMaintenance,
    deployment: Deployment,
    providerName: String,
    signedInHere: Boolean,
    onResized: () -> Unit,
) {
    Logs(maintenance)
    if (!deployment.isManaged) return
    if (!signedInHere) {
        Text(stringRes(Res.string.hosting_maintenance_sign_in, providerName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    SettingsSection(Res.string.hosting_maintenance_title) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Restart(maintenance)
            Snapshots(maintenance, deployment, providerName)
            Resize(maintenance, deployment, providerName, onResized)
        }
    }
}

/** One maintenance job at a time per control: idle, running, done, or what went wrong. */
private sealed interface Job {
    data object Idle : Job

    data object Running : Job

    data object Done : Job

    data class Failed(
        val reason: String,
    ) : Job
}

private suspend fun attempt(block: suspend () -> Unit): Job =
    try {
        block()
        Job.Done
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Job.Failed(e.message ?: e::class.simpleName.orEmpty())
    }

@Composable
private fun JobLine(
    job: Job,
    running: StringResource,
) {
    when (job) {
        Job.Idle -> {}

        Job.Running -> {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Text(stringRes(running), style = MaterialTheme.typography.bodyMedium)
            }
        }

        Job.Done -> {
            Text(stringRes(Res.string.hosting_done), style = MaterialTheme.typography.bodyMedium)
        }

        is Job.Failed -> {
            Text(stringRes(Res.string.hosting_maintenance_error, job.reason), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun Logs(maintenance: PersonalServerMaintenance) {
    val scope = rememberCoroutineScope()
    var logs by remember { mutableStateOf<ServerLogs?>(null) }
    var job by remember { mutableStateOf<Job>(Job.Idle) }

    SettingsSection(Res.string.hosting_logs_title) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val shown = logs
            if (shown?.rebootRequired == true) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(MaterialSymbols.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text(stringRes(Res.string.hosting_reboot_pending), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (shown != null) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LogBlock(Res.string.hosting_logs_host, shown.host)
                        LogBlock(Res.string.hosting_logs_geode, shown.geode.takeLast(SHOWN_LINES))
                        LogBlock(Res.string.hosting_logs_updates, shown.updates)
                        LogBlock(Res.string.hosting_logs_setup, shown.setup)
                    }
                }
            }
            if (job is Job.Failed) JobLine(job, Res.string.hosting_logs_show)
            OutlinedButton(
                onClick = {
                    job = Job.Running
                    scope.launch {
                        job = attempt { logs = maintenance.logs() }
                    }
                },
                enabled = job != Job.Running,
            ) {
                if (shown != null) Icon(MaterialSymbols.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringRes(Res.string.hosting_logs_show), modifier = Modifier.padding(start = if (shown != null) 8.dp else 0.dp))
            }
        }
    }
}

@Composable
internal fun LogBlock(
    title: StringResource,
    lines: List<String>?,
) {
    if (lines == null) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringRes(title), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (lines.isEmpty()) stringRes(Res.string.hosting_logs_none) else lines.joinToString("\n"),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun Restart(maintenance: PersonalServerMaintenance) {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job>(Job.Idle) }
    var confirm by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { confirm = true }, enabled = job != Job.Running) { Text(stringRes(Res.string.hosting_restart)) }
        JobLine(job, Res.string.hosting_restarting)
    }
    if (confirm) {
        Confirm(text = stringRes(Res.string.hosting_restart_text), action = stringRes(Res.string.hosting_restart), onDismiss = { confirm = false }) {
            confirm = false
            job = Job.Running
            scope.launch { job = attempt { maintenance.reboot() } }
        }
    }
}

@Composable
private fun Snapshots(
    maintenance: PersonalServerMaintenance,
    deployment: Deployment,
    providerName: String,
) {
    val scope = rememberCoroutineScope()
    var snapshots by remember { mutableStateOf<List<MachineSnapshot>?>(null) }
    var job by remember { mutableStateOf<Job>(Job.Idle) }
    var deleting by remember { mutableStateOf<MachineSnapshot?>(null) }

    fun reload() {
        scope.launch { attempt { snapshots = maintenance.snapshots() }.let { if (it is Job.Failed) job = it } }
    }
    LaunchedEffect(maintenance) { reload() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringRes(Res.string.hosting_snapshots), style = MaterialTheme.typography.titleSmall)
        val price = maintenance.provider(deployment)?.snapshotPricePerGbMonth
        Text(
            if (price != null) stringRes(Res.string.hosting_snapshot_cost_price, providerName, price) else stringRes(Res.string.hosting_snapshot_cost, providerName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val list = snapshots
        if (list != null && list.isEmpty()) Text(stringRes(Res.string.hosting_snapshot_none), style = MaterialTheme.typography.bodyMedium)
        list?.forEach { snapshot ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(snapshot.createdAt?.let { dateAndTimeOfDay(it) } ?: snapshot.name, style = MaterialTheme.typography.bodyMedium)
                    snapshot.sizeGb?.let { Text(formatFileSize((it * GIB).roundToLong()), style = MaterialTheme.typography.bodySmall) }
                }
                TextButton(onClick = { deleting = snapshot }, enabled = snapshot.ready && job != Job.Running) {
                    Text(stringRes(Res.string.hosting_snapshot_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
        OutlinedButton(
            onClick = {
                job = Job.Running
                scope.launch {
                    job = attempt { maintenance.snapshot() }
                    reload()
                }
            },
            enabled = job != Job.Running,
        ) { Text(stringRes(Res.string.hosting_snapshot_take)) }
        JobLine(job, Res.string.hosting_snapshot_taking)
    }
    deleting?.let { snapshot ->
        Confirm(text = stringRes(Res.string.hosting_snapshot_delete_text), action = stringRes(Res.string.hosting_snapshot_delete), onDismiss = { deleting = null }) {
            deleting = null
            scope.launch {
                attempt { maintenance.deleteSnapshot(snapshot.id) }.let { if (it is Job.Failed) job = it }
                reload()
            }
        }
    }
}

@Composable
private fun Resize(
    maintenance: PersonalServerMaintenance,
    deployment: Deployment,
    providerName: String,
    onResized: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var sizes by remember { mutableStateOf<List<HostingPlan>?>(null) }
    var picked by remember(deployment.planId) { mutableStateOf(deployment.planId) }
    var job by remember { mutableStateOf<Job>(Job.Idle) }
    var confirm by remember { mutableStateOf<HostingPlan?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringRes(Res.string.hosting_resize), style = MaterialTheme.typography.titleSmall)
        val keepsDisk = maintenance.provider(deployment)?.resizeKeepsDisk != false
        Text(stringRes(if (keepsDisk) Res.string.hosting_resize_desc else Res.string.hosting_resize_desc_disk_grows), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val list = sizes
        if (list == null) {
            OutlinedButton(
                onClick = {
                    job = Job.Running
                    scope.launch {
                        job = attempt { sizes = maintenance.sizes().distinctBy { it.id }.take(MAX_SIZES) }.let { if (it is Job.Done) Job.Idle else it }
                    }
                },
                enabled = job != Job.Running,
            ) { Text(stringRes(Res.string.hosting_resize)) }
        } else {
            list.forEach { plan ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = plan.id == picked, onClick = { picked = plan.id }, enabled = job != Job.Running)
                    Column {
                        Text(stringRes(Res.string.hosting_plan_price, formatPrice(plan.monthlyPriceCents, plan.currency)), style = MaterialTheme.typography.bodyMedium)
                        Text(stringRes(Res.string.hosting_plan_specs, formatFileSize(plan.memoryMb * MIB), formatFileSize(plan.diskGb * GIB_BYTES)), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            val target = list.firstOrNull { it.id == picked }
            Button(onClick = { confirm = target }, enabled = target != null && target.id != deployment.planId && job != Job.Running) {
                Text(stringRes(Res.string.hosting_resize_move))
            }
        }
        JobLine(job, Res.string.hosting_resizing)
    }
    confirm?.let { plan ->
        Confirm(
            text = stringRes(Res.string.hosting_resize_text, providerName, formatPrice(plan.monthlyPriceCents, plan.currency)),
            action = stringRes(Res.string.hosting_resize_move),
            onDismiss = { confirm = null },
        ) {
            confirm = null
            job = Job.Running
            scope.launch {
                job = attempt { maintenance.resize(plan.id) }
                if (job == Job.Done) onResized()
            }
        }
    }
}

@Composable
private fun Confirm(
    text: String,
    action: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

private const val SHOWN_LINES = 50
private const val MAX_SIZES = 6
private const val MIB = 1024L * 1024
private const val GIB = 1024.0 * 1024 * 1024
private const val GIB_BYTES = 1024L * MIB
