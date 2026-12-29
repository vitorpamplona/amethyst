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

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.MachineSnapshot
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance
import com.vitorpamplona.amethyst.commons.hosting.ServerLogs
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.hosting.worthOffering
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.hosting_add_storage
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_geode
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_host
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_setup
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_title
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_updates
import com.vitorpamplona.amethyst.commons.resources.hosting_maintenance_error
import com.vitorpamplona.amethyst.commons.resources.hosting_maintenance_sign_in
import com.vitorpamplona.amethyst.commons.resources.hosting_maintenance_title
import com.vitorpamplona.amethyst.commons.resources.hosting_move
import com.vitorpamplona.amethyst.commons.resources.hosting_move_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_reboot_pending
import com.vitorpamplona.amethyst.commons.resources.hosting_resize
import com.vitorpamplona.amethyst.commons.resources.hosting_resize_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_resize_desc_disk_grows
import com.vitorpamplona.amethyst.commons.resources.hosting_resize_text
import com.vitorpamplona.amethyst.commons.resources.hosting_resizing
import com.vitorpamplona.amethyst.commons.resources.hosting_restart
import com.vitorpamplona.amethyst.commons.resources.hosting_restart_text
import com.vitorpamplona.amethyst.commons.resources.hosting_restarting
import com.vitorpamplona.amethyst.commons.resources.hosting_sign_in_here
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_cost
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_cost_price
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_delete
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_delete_text
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_none
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_take
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshot_taking
import com.vitorpamplona.amethyst.commons.resources.hosting_snapshots
import com.vitorpamplona.amethyst.commons.resources.hosting_storage
import com.vitorpamplona.amethyst.commons.resources.hosting_storage_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_storage_growing
import com.vitorpamplona.amethyst.commons.resources.hosting_storage_size
import com.vitorpamplona.amethyst.commons.resources.hosting_storage_text
import com.vitorpamplona.amethyst.commons.resources.hosting_storage_text_unpriced
import com.vitorpamplona.amethyst.commons.resources.refresh
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionRow
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionSection
import com.vitorpamplona.amethyst.commons.ui.note.dateAndTimeOfDay
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatFileSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import kotlin.math.roundToLong

/**
 * The running server's logs (any device of the owner's) and, on the device that holds the host's
 * token, its maintenance: restart, snapshots and size. The same calls as the assistant's server
 * tools ([PersonalServerMaintenance]). Each one is a row; logs, snapshots and sizes open in a
 * dialog, so nothing long sits on the page. The jobs live here, not in the dialogs, so closing one
 * doesn't stop a snapshot that takes minutes.
 */
@Composable
internal fun PersonalServerMaintenanceSections(
    maintenance: PersonalServerMaintenance,
    /**
     * Where the host's jobs run: one that outlives the screen (the account's), so leaving it
     * halfway through a resize doesn't stop it with the machine off.
     */
    jobScope: CoroutineScope,
    deployment: Deployment,
    providerName: String,
    signedInHere: Boolean,
    onSignInHere: () -> Unit,
    onResized: () -> Unit,
    onMove: () -> Unit,
    /** Goes up each time the disk-low banner asks for more storage: opens the storage dialog. */
    storageRequests: Int = 0,
    /** After a move to another size went through: what a bigger size fixes is fixed. */
    onResizedPlan: () -> Unit = {},
    /** Goes up each time an alert asks for a bigger size: opens the sizes. */
    sizesRequests: Int = 0,
) {
    val scope = rememberCoroutineScope()
    val host = deployment.isManaged && signedInHere

    var logs by remember { mutableStateOf<ServerLogs?>(null) }
    var logsJob by remember { mutableStateOf<Job>(Job.Idle) }
    var restartJob by remember { mutableStateOf<Job>(Job.Idle) }
    var snapshots by remember { mutableStateOf<List<MachineSnapshot>?>(null) }
    var snapshotJob by remember { mutableStateOf<Job>(Job.Idle) }
    var deleting by remember { mutableStateOf(emptySet<String>()) }
    // The host's listing still shows a deleted snapshot for a while: hide it here meanwhile.
    var deleted by remember { mutableStateOf(emptySet<String>()) }
    var sizes by remember { mutableStateOf<List<HostingPlan>?>(null) }
    var resizeJob by remember { mutableStateOf<Job>(Job.Idle) }
    var storageJob by remember { mutableStateOf<Job>(Job.Idle) }
    var storagePrices by remember { mutableStateOf<Map<Int, Long?>?>(null) }
    var confirmStorage by remember { mutableStateOf<Int?>(null) }

    var dialog by remember { mutableStateOf<MaintenanceDialog?>(null) }
    var confirmRestart by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<MachineSnapshot?>(null) }
    var confirmResize by remember { mutableStateOf<HostingPlan?>(null) }

    fun loadLogs() {
        logsJob = Job.Running
        scope.launch { logsJob = attempt { logs = maintenance.logs() } }
    }

    fun reloadSnapshots() {
        scope.launch { attempt { snapshots = maintenance.snapshots() }.let { if (it is Job.Failed) snapshotJob = it } }
    }
    LaunchedEffect(maintenance, host) { if (host) reloadSnapshots() }

    val shownSnapshots = snapshots?.filter { it.id !in deleted }
    val volumeGb = deployment.volumeGb

    fun openStorage() {
        dialog = MaintenanceDialog.STORAGE
        if (storagePrices == null && volumeGb != null) {
            scope.launch {
                storagePrices = storageSteps(volumeGb).associateWith { runCatching { maintenance.storagePrice(it) }.getOrNull() }
            }
        }
    }
    LaunchedEffect(storageRequests) { if (storageRequests > 0 && host && volumeGb != null) openStorage() }

    fun openSizes() {
        dialog = MaintenanceDialog.SIZES
        if (sizes == null && resizeJob != Job.Running) {
            resizeJob = Job.Idle
            scope.launch {
                attempt {
                    sizes =
                        maintenance
                            .sizes()
                            .distinctBy { it.id }
                            .worthOffering(keep = deployment.planId)
                            .take(MAX_SIZES)
                }.let { if (it is Job.Failed) resizeJob = it }
            }
        }
    }
    LaunchedEffect(sizesRequests) { if (sizesRequests > 0 && host) openSizes() }

    MaintenanceCard(
        managed = deployment.isManaged,
        signedInHere = signedInHere,
        providerName = providerName,
        rebootPending = logs?.rebootRequired == true,
        restartJob = restartJob,
        snapshotJob = snapshotJob,
        snapshotCount = shownSnapshots?.size,
        resizeJob = resizeJob,
        volumeGb = volumeGb,
        storageJob = storageJob,
        onStorage = ::openStorage,
        onMove = onMove,
        onLogs = {
            dialog = MaintenanceDialog.LOGS
            if (logs == null && logsJob != Job.Running) loadLogs()
        },
        onRestart = { confirmRestart = true },
        onSnapshots = { dialog = MaintenanceDialog.SNAPSHOTS },
        onResize = ::openSizes,
        onSignInHere = onSignInHere,
    )

    when (dialog) {
        MaintenanceDialog.LOGS -> {
            HostingDialog(stringRes(Res.string.hosting_logs_title), onDismiss = { dialog = null }) {
                LogsContent(logs, logsJob, onRefresh = ::loadLogs)
            }
        }

        MaintenanceDialog.SNAPSHOTS -> {
            HostingDialog(stringRes(Res.string.hosting_snapshots), onDismiss = { dialog = null }) {
                val price = maintenance.provider(deployment)?.snapshotPricePerGbMonth
                SnapshotsContent(
                    snapshots = shownSnapshots,
                    cost = if (price != null) stringRes(Res.string.hosting_snapshot_cost_price, providerName, price) else stringRes(Res.string.hosting_snapshot_cost, providerName),
                    job = snapshotJob,
                    deleting = deleting,
                    onTake = {
                        snapshotJob = Job.Running
                        scope.launch {
                            snapshotJob = attempt { outliving(jobScope) { maintenance.snapshot() } }
                            reloadSnapshots()
                        }
                    },
                    onDelete = { confirmDelete = it },
                )
            }
        }

        MaintenanceDialog.SIZES -> {
            var picked by remember(deployment.planId) { mutableStateOf(deployment.planId) }
            val keepsDisk = maintenance.provider(deployment)?.resizeKeepsDisk != false
            HostingDialog(
                stringRes(Res.string.hosting_resize),
                onDismiss = { dialog = null },
                action = {
                    val target = sizes?.firstOrNull { it.id == picked }
                    Button(onClick = { confirmResize = target }, enabled = target != null && target.id != deployment.planId && resizeJob != Job.Running) {
                        Text(stringRes(Res.string.hosting_resize))
                    }
                },
            ) {
                ResizeContent(sizes, (resizeJob as? Job.Failed)?.reason, picked, keepsDisk, enabled = resizeJob != Job.Running) { picked = it.id }
            }
        }

        MaintenanceDialog.STORAGE -> {
            var picked by remember(volumeGb) { mutableStateOf<Int?>(null) }
            HostingDialog(
                stringRes(Res.string.hosting_storage),
                onDismiss = { dialog = null },
                action = {
                    Button(onClick = { confirmStorage = picked }, enabled = picked != null && storageJob != Job.Running) {
                        Text(stringRes(Res.string.hosting_add_storage))
                    }
                },
            ) {
                StorageContent(volumeGb ?: 0, storagePrices, deployment.currency, (storageJob as? Job.Failed)?.reason, picked) { picked = it }
            }
        }

        null -> {}
    }

    if (confirmRestart) {
        Confirm(text = stringRes(Res.string.hosting_restart_text), action = stringRes(Res.string.hosting_restart), onDismiss = { confirmRestart = false }) {
            confirmRestart = false
            restartJob = Job.Running
            scope.launch { restartJob = attempt { outliving(jobScope) { maintenance.reboot() } } }
        }
    }
    confirmDelete?.let { snapshot ->
        Confirm(text = stringRes(Res.string.hosting_snapshot_delete_text), action = stringRes(Res.string.hosting_snapshot_delete), onDismiss = { confirmDelete = null }) {
            confirmDelete = null
            deleting = deleting + snapshot.id
            scope.launch {
                val result = attempt { outliving(jobScope) { maintenance.deleteSnapshot(snapshot.id) } }
                deleting = deleting - snapshot.id
                if (result is Job.Failed) snapshotJob = result else deleted = deleted + snapshot.id
                reloadSnapshots()
            }
        }
    }
    confirmStorage?.let { size ->
        val price = storagePrices?.get(size)
        Confirm(
            text =
                if (price != null) {
                    stringRes(Res.string.hosting_storage_text, providerName, size, formatPrice(price, deployment.currency))
                } else {
                    stringRes(Res.string.hosting_storage_text_unpriced, providerName, size)
                },
            action = stringRes(Res.string.hosting_add_storage),
            onDismiss = { confirmStorage = null },
        ) {
            confirmStorage = null
            dialog = null
            storageJob = Job.Running
            storagePrices = null
            scope.launch {
                storageJob = attempt { outliving(jobScope) { maintenance.growStorage(size) } }
                if (storageJob == Job.Done) onResized()
            }
        }
    }
    confirmResize?.let { plan ->
        Confirm(
            text = stringRes(Res.string.hosting_resize_text, providerName, formatPrice(plan.monthlyPriceCents, plan.currency)),
            action = stringRes(Res.string.hosting_resize),
            onDismiss = { confirmResize = null },
        ) {
            confirmResize = null
            dialog = null
            resizeJob = Job.Running
            scope.launch {
                resizeJob = attempt { outliving(jobScope) { maintenance.resize(plan.id) } }
                if (resizeJob == Job.Done) {
                    onResized()
                    onResizedPlan()
                }
            }
        }
    }
}

private enum class MaintenanceDialog { LOGS, SNAPSHOTS, SIZES, STORAGE }

/**
 * Runs [block] in [scope], which outlives the screen, and waits for it there: closing the screen
 * ends the wait, not a resize the host is halfway through. A failure comes back here instead of
 * failing [scope].
 */
internal suspend fun <T> outliving(
    scope: CoroutineScope,
    block: suspend () -> T,
): T = scope.async { runCatching { block() } }.await().getOrThrow()

/** The sizes the storage dialog offers: a little, more, a lot more than [current], within what the hosts allow. */
internal fun storageSteps(current: Int): List<Int> = listOf(10, 50, 100).map { current + it }.filter { it <= PersonalServerMaintenance.MAX_VOLUME_GB }

/** One maintenance job at a time per control: idle, running, done, or what went wrong. */
internal sealed interface Job {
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

/** The rows: logs for every server, and the host's tools on the device that holds its token. */
@Composable
internal fun MaintenanceCard(
    managed: Boolean,
    signedInHere: Boolean,
    providerName: String,
    rebootPending: Boolean,
    restartJob: Job,
    snapshotJob: Job,
    snapshotCount: Int?,
    resizeJob: Job,
    volumeGb: Int?,
    storageJob: Job,
    onStorage: () -> Unit,
    onMove: () -> Unit,
    onLogs: () -> Unit,
    onRestart: () -> Unit,
    onSnapshots: () -> Unit,
    onResize: () -> Unit,
    onSignInHere: () -> Unit,
) {
    if (rebootPending) HostingBanner(stringRes(Res.string.hosting_reboot_pending), BannerTone.WARN, MaterialSymbols.RestartAlt)
    SettingsSection(Res.string.hosting_maintenance_title) {
        HostingRow(MaterialSymbols.Terminal, stringRes(Res.string.hosting_logs_title), onClick = onLogs) { Chevron() }
        SettingsDivider()
        HostingRow(MaterialSymbols.AutoMirrored.DriveFileMove, stringRes(Res.string.hosting_move), stringRes(Res.string.hosting_move_desc), onClick = onMove) { Chevron() }
        if (!managed) return@SettingsSection
        SettingsDivider()
        if (!signedInHere) {
            HostingRow(
                MaterialSymbols.Key,
                stringRes(Res.string.hosting_sign_in_here, providerName),
                stringRes(Res.string.hosting_maintenance_sign_in, providerName),
                onClick = onSignInHere,
            ) { Chevron() }
            return@SettingsSection
        }
        JobRow(MaterialSymbols.RestartAlt, Res.string.hosting_restart, restartJob, Res.string.hosting_restarting, onRestart)
        SettingsDivider()
        JobRow(MaterialSymbols.History, Res.string.hosting_snapshots, snapshotJob, Res.string.hosting_snapshot_taking, onSnapshots, count = snapshotCount, opensWhileRunning = true)
        SettingsDivider()
        JobRow(MaterialSymbols.OpenInFull, Res.string.hosting_resize, resizeJob, Res.string.hosting_resizing, onResize)
        if (volumeGb != null) {
            SettingsDivider()
            JobRow(MaterialSymbols.Storage, Res.string.hosting_storage, storageJob, Res.string.hosting_storage_growing, onStorage, supportingIdle = stringRes(Res.string.hosting_storage_size, volumeGb))
        }
    }
}

/** A row whose job shows on it: what it is doing under the title, and a spinner, a check or a cross. */
@Composable
private fun JobRow(
    icon: MaterialSymbol,
    title: StringResource,
    job: Job,
    running: StringResource,
    onClick: () -> Unit,
    count: Int? = null,
    /** Whether the row still opens while its job runs: the snapshots' dialog shows the job. */
    opensWhileRunning: Boolean = false,
    /** What the row says under its title while no job runs. */
    supportingIdle: String? = null,
) {
    val supporting =
        when (job) {
            Job.Running -> stringRes(running)
            is Job.Failed -> stringRes(Res.string.hosting_maintenance_error, job.reason)
            else -> supportingIdle
        }
    HostingRow(icon, stringRes(title), supporting, enabled = job != Job.Running || opensWhileRunning, onClick = onClick) {
        when (job) {
            Job.Running -> {
                SmallSpinner()
            }

            Job.Done -> {
                Icon(MaterialSymbols.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }

            is Job.Failed -> {
                Icon(MaterialSymbols.Error, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
            }

            Job.Idle -> {
                if (count != null && count > 0) CountPill(count)
                Chevron()
            }
        }
    }
}

@Composable
private fun CountPill(count: Int) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.padding(end = 6.dp)) {
        Text(count.toString(), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

/** [M3ActionDialog] with a close button, and an [action] beside it when there is one. */
@Composable
internal fun HostingDialog(
    title: String,
    onDismiss: () -> Unit,
    action: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    M3ActionDialog(title = title, onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDismiss) { Text(stringRes(if (action != null) Res.string.cancel else Res.string.close)) }
            action?.invoke()
        }
    }
}

/** The server's logs, one at a time behind chips, each in a box that scrolls on its own. */
@Composable
internal fun LogsContent(
    logs: ServerLogs?,
    job: Job,
    onRefresh: () -> Unit,
) {
    val tabs =
        logs
            ?.let {
                listOfNotNull(
                    it.host?.let { lines -> Res.string.hosting_logs_host to lines },
                    Res.string.hosting_logs_geode to it.geode,
                    it.updates?.let { lines -> Res.string.hosting_logs_updates to lines },
                    it.setup?.let { lines -> Res.string.hosting_logs_setup to lines },
                )
            }.orEmpty()
    var shown by remember { mutableStateOf(0) }

    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tabs.forEachIndexed { index, (label, _) ->
                    FilterChip(selected = index == shown, onClick = { shown = index }, label = { Text(stringRes(label)) })
                }
            }
            if (job == Job.Running) {
                CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = onRefresh) { Icon(MaterialSymbols.Refresh, contentDescription = stringRes(Res.string.refresh), modifier = Modifier.size(20.dp)) }
            }
        }
        if (logs?.rebootRequired == true) HostingBanner(stringRes(Res.string.hosting_reboot_pending), BannerTone.WARN, MaterialSymbols.RestartAlt)
        if (job is Job.Failed) HostingBanner(stringRes(Res.string.hosting_maintenance_error, job.reason), BannerTone.ERROR)
        tabs.getOrNull(shown)?.let { (_, lines) -> LogView(lines, maxHeight = 360.dp) }
    }
}

@Composable
internal fun SnapshotsContent(
    snapshots: List<MachineSnapshot>?,
    cost: String,
    job: Job,
    deleting: Set<String>,
    onTake: () -> Unit,
    onDelete: (MachineSnapshot) -> Unit,
) {
    Text(cost, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
    if (job is Job.Failed) Column(Modifier.padding(horizontal = 12.dp)) { HostingBanner(stringRes(Res.string.hosting_maintenance_error, job.reason), BannerTone.ERROR) }
    M3ActionSection {
        when {
            snapshots == null -> {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) { SmallSpinner() }
            }

            snapshots.isEmpty() -> {
                Text(stringRes(Res.string.hosting_snapshot_none), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
            }

            else -> {
                snapshots.forEachIndexed { index, snapshot ->
                    if (index > 0) SettingsDivider()
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(snapshot.createdAt?.let { dateAndTimeOfDay(it) } ?: snapshot.name, style = MaterialTheme.typography.bodyMedium)
                            snapshot.sizeGb?.let {
                                Text(formatFileSize((it * GIB).roundToLong()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (snapshot.id in deleting || !snapshot.ready) {
                            CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(onClick = { onDelete(snapshot) }, enabled = job != Job.Running) {
                                Icon(MaterialSymbols.Delete, contentDescription = stringRes(Res.string.hosting_snapshot_delete), modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
    M3ActionSection {
        if (job == Job.Running) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallSpinner()
                Text(stringRes(Res.string.hosting_snapshot_taking), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            M3ActionRow(MaterialSymbols.Add, stringRes(Res.string.hosting_snapshot_take), onClick = onTake)
        }
    }
}

@Composable
internal fun ResizeContent(
    sizes: List<HostingPlan>?,
    /** Why the sizes or the last move failed. */
    error: String?,
    picked: String,
    keepsDisk: Boolean,
    enabled: Boolean,
    onPick: (HostingPlan) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringRes(if (keepsDisk) Res.string.hosting_resize_desc else Res.string.hosting_resize_desc_disk_grows),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        error?.let { HostingBanner(stringRes(Res.string.hosting_maintenance_error, it), BannerTone.ERROR) }
        if (sizes == null && error == null) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) { SmallSpinner() }
        } else if (sizes != null) {
            PlanGrid(sizes, { it.id == picked }, enabled, onPick)
        }
    }
}

/** The storage dialog: how big the data's disk is, and the sizes it can grow to, each with its price. */
@Composable
internal fun StorageContent(
    current: Int,
    prices: Map<Int, Long?>?,
    currency: String,
    error: String?,
    picked: Int?,
    onPick: (Int) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringRes(Res.string.hosting_storage_desc, current),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        error?.let { HostingBanner(stringRes(Res.string.hosting_maintenance_error, it), BannerTone.ERROR) }
        if (prices == null) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) { SmallSpinner() }
        } else {
            prices.forEach { (size, price) ->
                val selected = size == picked
                Surface(
                    onClick = { onPick(size) },
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringRes(Res.string.hosting_storage_size, size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        price?.let { Text(formatPrice(it, currency), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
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

private const val MAX_SIZES = 6
