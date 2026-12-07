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
package com.vitorpamplona.amethyst.commons.devices.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.devices.AppRunState
import com.vitorpamplona.amethyst.commons.devices.DeviceDriver
import com.vitorpamplona.amethyst.commons.devices.DeviceInfo
import com.vitorpamplona.amethyst.commons.devices.DeviceKind
import com.vitorpamplona.amethyst.commons.devices.DevicePanelViewModel
import com.vitorpamplona.amethyst.commons.devices.DevicePlatform
import com.vitorpamplona.amethyst.commons.devices.DeviceStatus
import com.vitorpamplona.amethyst.commons.devices.Devices
import com.vitorpamplona.amethyst.commons.devices.DevicesState
import com.vitorpamplona.amethyst.commons.devices.StartableDevice
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.dock.DropTarget
import com.vitorpamplona.amethyst.commons.model.dock.PanelId
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.copy
import com.vitorpamplona.amethyst.commons.resources.device_agent_not_allowed
import com.vitorpamplona.amethyst.commons.resources.device_allow_agent
import com.vitorpamplona.amethyst.commons.resources.device_allow_agent_desc
import com.vitorpamplona.amethyst.commons.resources.device_anr
import com.vitorpamplona.amethyst.commons.resources.device_back
import com.vitorpamplona.amethyst.commons.resources.device_booting
import com.vitorpamplona.amethyst.commons.resources.device_building
import com.vitorpamplona.amethyst.commons.resources.device_cold_boot
import com.vitorpamplona.amethyst.commons.resources.device_copy_hint
import com.vitorpamplona.amethyst.commons.resources.device_crashed
import com.vitorpamplona.amethyst.commons.resources.device_crashed_native
import com.vitorpamplona.amethyst.commons.resources.device_desktop
import com.vitorpamplona.amethyst.commons.resources.device_emulator
import com.vitorpamplona.amethyst.commons.resources.device_folder_gone
import com.vitorpamplona.amethyst.commons.resources.device_home
import com.vitorpamplona.amethyst.commons.resources.device_installing
import com.vitorpamplona.amethyst.commons.resources.device_ios_back
import com.vitorpamplona.amethyst.commons.resources.device_ios_copy_hint
import com.vitorpamplona.amethyst.commons.resources.device_ios_device_log
import com.vitorpamplona.amethyst.commons.resources.device_ios_live
import com.vitorpamplona.amethyst.commons.resources.device_ios_no_idb
import com.vitorpamplona.amethyst.commons.resources.device_ios_no_simulators
import com.vitorpamplona.amethyst.commons.resources.device_ios_polled
import com.vitorpamplona.amethyst.commons.resources.device_ios_side_button
import com.vitorpamplona.amethyst.commons.resources.device_ios_simulator
import com.vitorpamplona.amethyst.commons.resources.device_ios_status_polled
import com.vitorpamplona.amethyst.commons.resources.device_ios_stop
import com.vitorpamplona.amethyst.commons.resources.device_live
import com.vitorpamplona.amethyst.commons.resources.device_logcat
import com.vitorpamplona.amethyst.commons.resources.device_logcat_app_only
import com.vitorpamplona.amethyst.commons.resources.device_logcat_empty
import com.vitorpamplona.amethyst.commons.resources.device_looking
import com.vitorpamplona.amethyst.commons.resources.device_no_adb
import com.vitorpamplona.amethyst.commons.resources.device_no_avds
import com.vitorpamplona.amethyst.commons.resources.device_no_emulator
import com.vitorpamplona.amethyst.commons.resources.device_no_permission
import com.vitorpamplona.amethyst.commons.resources.device_none
import com.vitorpamplona.amethyst.commons.resources.device_none_hint
import com.vitorpamplona.amethyst.commons.resources.device_offline
import com.vitorpamplona.amethyst.commons.resources.device_open_another_view
import com.vitorpamplona.amethyst.commons.resources.device_open_full
import com.vitorpamplona.amethyst.commons.resources.device_open_log
import com.vitorpamplona.amethyst.commons.resources.device_other_copy
import com.vitorpamplona.amethyst.commons.resources.device_own_copy
import com.vitorpamplona.amethyst.commons.resources.device_panel_toggle
import com.vitorpamplona.amethyst.commons.resources.device_phone
import com.vitorpamplona.amethyst.commons.resources.device_phone_hint
import com.vitorpamplona.amethyst.commons.resources.device_pick
import com.vitorpamplona.amethyst.commons.resources.device_polled
import com.vitorpamplona.amethyst.commons.resources.device_power
import com.vitorpamplona.amethyst.commons.resources.device_recents
import com.vitorpamplona.amethyst.commons.resources.device_reset
import com.vitorpamplona.amethyst.commons.resources.device_rotate
import com.vitorpamplona.amethyst.commons.resources.device_run
import com.vitorpamplona.amethyst.commons.resources.device_run_done
import com.vitorpamplona.amethyst.commons.resources.device_run_failed
import com.vitorpamplona.amethyst.commons.resources.device_run_variant
import com.vitorpamplona.amethyst.commons.resources.device_screenshot_to_chat
import com.vitorpamplona.amethyst.commons.resources.device_start
import com.vitorpamplona.amethyst.commons.resources.device_start_copy
import com.vitorpamplona.amethyst.commons.resources.device_start_failed
import com.vitorpamplona.amethyst.commons.resources.device_starting
import com.vitorpamplona.amethyst.commons.resources.device_status_live
import com.vitorpamplona.amethyst.commons.resources.device_status_polled
import com.vitorpamplona.amethyst.commons.resources.device_stop
import com.vitorpamplona.amethyst.commons.resources.device_unauthorized
import com.vitorpamplona.amethyst.commons.resources.device_virtual_devices
import com.vitorpamplona.amethyst.commons.resources.device_volume_down
import com.vitorpamplona.amethyst.commons.resources.device_volume_up
import com.vitorpamplona.amethyst.commons.resources.devices_none_installed
import com.vitorpamplona.amethyst.commons.resources.dismiss
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuItemModifier
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.ClaimPanelHeader
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockController
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.LocalDockController
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.devicecore.crash.DeviceCrash
import com.vitorpamplona.devicecore.input.DeviceKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID

/** How wide the device panel's dock column starts. */
val DevicePanelWidth = 380.dp

private val CardShape = RoundedCornerShape(16.dp)

private const val CONNECT_RETRY_MS = 3_000L
private const val CONNECT_RETRIES = 10

/**
 * An Android device beside a coding chat, the way Android Studio's Running Devices window sits
 * beside the editor: pick or start a device, see and use its screen, press its keys, run the
 * chat's app on it and read its log. The chat's agent drives the same device with its device tools,
 * and its touches show here.
 *
 * [chatKey] keeps the device picked per chat; [folder] is where the Run button finds the app.
 * [onAttachScreenshot] puts a screenshot into the chat's next message.
 */
@Composable
fun DevicePanel(
    chatKey: String?,
    folder: File?,
    agentName: String,
    modifier: Modifier = Modifier,
    /** Whose device it is: the chat's workstream, else the chat. Null on the Devices screen. */
    owner: String? = chatKey,
    ownerLabel: String? = null,
    onAttachScreenshot: ((File) -> Unit)? = null,
    onOpenFull: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    /** An extra view of the same devices (another dock panel), with a device pick of its own. */
    view: String? = null,
) {
    val viewModel =
        rememberViewModel(key = "DevicePanel-$chatKey-$owner-${folder?.path}-$view") {
            DevicePanelViewModel(Devices.shared, Devices.runners, chatKey, folder, owner, ownerLabel, view)
        }
    // The ViewModel outlives the panel (it is the chat screen's): it polls adb only while shown.
    DisposableEffect(viewModel) {
        val hide = viewModel.shown()
        onDispose { hide() }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val device = selected
    val online = device?.status == DeviceStatus.ONLINE
    val connection by produceState<DeviceDriver?>(null, device?.serial, online) {
        if (device == null || !online) {
            value = null
            return@produceState
        }
        // An emulator whose control port should answer but isn't yet (still coming up, or Android
        // Studio's not yet taking this app's key) is asked again for a while, so the live stream
        // takes over from adb screenshots once it can.
        var tries = 0
        do {
            value =
                try {
                    viewModel.connection(device.serial)
                } catch (_: IOException) {
                    null
                }
            if (value?.liveScreen == true || !(device.startedHere || device.liveStream)) break
            delay(CONNECT_RETRY_MS)
        } while (++tries < CONNECT_RETRIES)
    }

    // The device log opens from the menu, under the phone; closed, it takes no room.
    var logOpen by remember { mutableStateOf(false) }
    val hasLog = online && !device.isDesktop
    BoxWithConstraints(modifier.fillMaxHeight()) {
        // The log takes at most this much of the panel, so the phone stays usable beside it in a short slot.
        val logHeight = (maxHeight * LOG_SHARE).coerceIn(LOG_MIN, LOG_MAX)
        Column(Modifier.fillMaxSize()) {
            Header(
                state = state,
                selected = device,
                live = connection?.liveScreen == true,
                viewModel = viewModel,
                owner = owner,
                onOpenFull = onOpenFull,
                onClose = onClose,
                onScreenshot =
                    onAttachScreenshot?.let { attach ->
                        { scope.launch { viewModel.screenshotFile()?.let(attach) } }
                    },
                log = if (hasLog) logOpen else null,
                onLog = { logOpen = !logOpen },
            )
            CrashBanner(viewModel)
            // Every state of a device draws in the same frame, so nothing jumps when it comes up.
            val stage = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)
            when {
                !state.loaded -> {
                    EmptyState(MaterialSymbols.PhoneAndroid, stringRes(Res.string.device_looking), progress = true)
                }

                // No Android SDK says so only where there are no simulators either: a Mac with Xcode alone still has devices.
                !state.anyPlatform -> {
                    EmptyState(MaterialSymbols.PhoneAndroid, stringRes(Res.string.devices_none_installed))
                }

                !state.android.adbFound && !state.ios.xcodeFound -> {
                    EmptyState(
                        MaterialSymbols.PhoneAndroid,
                        stringRes(
                            Res.string.device_no_adb,
                            state.android.sdkDir
                                ?.path
                                .orEmpty(),
                        ),
                    )
                }

                device == null -> {
                    NoDevice(
                        state,
                        startsCopies = viewModel.startsCopies,
                        modifier = Modifier.weight(1f),
                        onStart = { viewModel.start(it.id) },
                    )
                }

                !online -> {
                    DeviceFrame(PHONE_RATIO, focused = false, modifier = stage) {
                        when (device.status) {
                            DeviceStatus.STARTING -> FrameMessage(stringRes(Res.string.device_starting, device.name), progress = true)
                            DeviceStatus.BOOTING -> FrameMessage(stringRes(Res.string.device_booting, device.name), progress = true)
                            DeviceStatus.UNAUTHORIZED -> FrameMessage(stringRes(Res.string.device_unauthorized, device.name), progress = false)
                            DeviceStatus.NO_PERMISSION -> FrameMessage(stringRes(Res.string.device_no_permission, device.name), progress = false)
                            else -> FrameMessage(stringRes(Res.string.device_offline, device.name), progress = false)
                        }
                    }
                }

                else -> {
                    if (device.kind == DeviceKind.PHYSICAL) AgentLeave(device) { viewModel.allowAgent(device.serial, it) }
                    val c = connection
                    when {
                        c != null -> LiveDeviceScreen(connection = c, activity = viewModel.activity, agentName = agentName, modifier = stage)

                        // Without idb's companion a simulator has no screen to show here: say how to get it.
                        device.isIos && !state.ios.idbFound -> DeviceFrame(PHONE_RATIO, focused = false, modifier = stage) { FrameMessage(stringRes(Res.string.device_ios_no_idb), progress = false) }

                        else -> DeviceFrame(PHONE_RATIO, focused = false, modifier = stage) { FrameMessage("", progress = true) }
                    }
                }
            }
            // A key that didn't reach the device; an AVD started from the picker while another device
            // shows (the device list shows its failure beside each AVD when nothing runs).
            val notes =
                listOfNotNull(error) +
                    if (device != null) {
                        state.startFailures.map { (id, why) -> stringRes(Res.string.device_start_failed, state.startable(id)?.name ?: id, why) }
                    } else {
                        emptyList()
                    }
            notes.forEach { StatusCard(MaterialSymbols.Error, it, tint = MaterialTheme.colorScheme.error) }
            RunStatus(viewModel)
            // A desktop screen has no device log: its app's output is in its own run log.
            if (hasLog) Logcat(viewModel, ios = device.isIos, open = logOpen, height = logHeight, onClose = { logOpen = false })
        }
    }
}

@Composable
private fun Header(
    state: DevicesState,
    selected: DeviceInfo?,
    live: Boolean,
    viewModel: DevicePanelViewModel,
    owner: String?,
    onOpenFull: (() -> Unit)?,
    onClose: (() -> Unit)?,
    onScreenshot: (() -> Unit)?,
    /** Whether the device log is open; null where the device has none. */
    log: Boolean?,
    onLog: () -> Unit,
) {
    val dock = LocalDockController.current
    val targets by viewModel.targets.collectAsStateWithLifecycle()
    val run by viewModel.runState.collectAsStateWithLifecycle()
    val ios = selected?.isIos == true
    // What Run runs on the device shown: its platform's apps (Gradle's variants, Xcode's schemes), as (title, action).
    val runs: List<Pair<String, () -> Unit>> =
        targets
            .filter { it.platform == selected?.platform }
            .flatMap { t -> t.variants.map { variant -> stringRes(Res.string.device_run_variant, t.label, variant) to { viewModel.run(t, variant) } } }
    val keys = selected?.status == DeviceStatus.ONLINE
    val hasMenu = selected != null || runs.size > 1 || onOpenFull != null || dock != null
    val picker: @Composable (Boolean) -> Unit = { compact -> DevicePicker(state, selected, live, viewModel, owner, compact) }
    // The header's buttons: a picture for the chat, and Run.
    val buttons: @Composable () -> Unit = {
        onScreenshot?.takeIf { keys }?.let { HeaderButton(MaterialSymbols.CameraAlt, stringRes(Res.string.device_screenshot_to_chat), onClick = it) }
        RunButton(selected, runs, run.isRunning)
    }
    val rows: @Composable ColumnScope.(() -> Unit) -> Unit = { dismiss ->
        // Every variant (or scheme) of every app here.
        if (runs.isNotEmpty()) {
            RoundedMenuSection {
                runs.forEach { (title, action) ->
                    MenuItem(
                        title = title,
                        leading = { Icon(MaterialSymbols.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) },
                        enabled = selected?.isOnline == true && !run.isRunning,
                    ) {
                        dismiss()
                        action()
                    }
                }
            }
        }
        onOpenFull?.let { open ->
            RoundedMenuSection {
                MenuItem(stringRes(Res.string.device_open_full), leading = { MenuIcon(MaterialSymbols.AutoMirrored.OpenInNew) }) {
                    dismiss()
                    open()
                }
            }
        }
        // Another view of these devices below this one, with a pick of its own: Android and iOS side by
        // side. Dragged onto this one's header, it becomes a tab.
        dock?.let { controller ->
            RoundedMenuSection {
                MenuItem(stringRes(Res.string.device_open_another_view), leading = { MenuIcon(MaterialSymbols.Add) }) {
                    dismiss()
                    openAnotherDeviceView(controller, viewModel.chatKey)
                }
            }
        }
        // The device log, under the phone: checked while it shows.
        log?.let { open ->
            RoundedMenuSection {
                MenuItem(
                    stringRes(if (ios) Res.string.device_ios_device_log else Res.string.device_logcat),
                    leading = { MenuIcon(MaterialSymbols.Terminal) },
                    selected = open,
                ) {
                    dismiss()
                    onLog()
                }
            }
        }
        // The phone's keys, for what a drag on the screen can't do (volume, power, rotation) or where
        // gestures don't reach. Back is also Esc, or a drag in from the bezel's side.
        if (keys) {
            RoundedMenuSection { DeviceKeysRow(selected, viewModel) }
        }
        if (selected?.isVirtual == true) {
            if (selected.canReset || selected.canColdBoot) {
                RoundedMenuSection {
                    // Its platform says which of these it can do (an emulator started here
                    // loads its snapshot; a simulator's copy is made again).
                    if (selected.canReset) {
                        MenuItem(stringRes(Res.string.device_reset), leading = { MenuIcon(MaterialSymbols.RestartAlt) }) {
                            dismiss()
                            viewModel.reset()
                        }
                    }
                    if (selected.canColdBoot) {
                        MenuItem(stringRes(Res.string.device_cold_boot), leading = { MenuIcon(MaterialSymbols.Refresh) }) {
                            dismiss()
                            viewModel.coldBoot()
                        }
                    }
                }
            }
            RoundedMenuSection {
                MenuItem(
                    stringRes(if (ios) Res.string.device_ios_stop else Res.string.device_stop),
                    leading = { MenuIcon(MaterialSymbols.PowerSettingsNew, MaterialTheme.colorScheme.error) },
                    color = MaterialTheme.colorScheme.error,
                ) {
                    dismiss()
                    viewModel.stop(selected.serial)
                }
            }
        }
    }
    // In a dock panel, its header is this one: the picker in place of the panel's name, Run beside the
    // dock's buttons, and these rows on top of the dock's menu.
    val claimed =
        ClaimPanelHeader(
            title = { picker(true) },
            actions = { buttons() },
            menu = if (hasMenu) rows else null,
        )
    if (claimed) return
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { picker(false) }
        buttons()
        if (hasMenu) {
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                    Icon(MaterialSymbols.MoreVert, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                RoundedDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) { rows { menu = false } }
            }
        }
        onClose?.let {
            IconButton(onClick = it, modifier = Modifier.size(36.dp)) {
                Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.close), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** The device, and how it is: a button that opens the picker. [compact] fits it in the dock's header. */
@Composable
private fun DevicePicker(
    state: DevicesState,
    selected: DeviceInfo?,
    live: Boolean,
    viewModel: DevicePanelViewModel,
    owner: String?,
    compact: Boolean,
) {
    var picking by remember { mutableStateOf(false) }
    val ios = selected?.isIos == true
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable { picking = true }
                .padding(horizontal = if (compact) 4.dp else 6.dp, vertical = if (compact) 2.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // In the dock's header, a plain icon as other panels' headers have: the room goes to the name.
            if (compact) {
                Icon(deviceIcon(selected), contentDescription = null, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(20.dp))
            } else {
                TonalIcon(deviceIcon(selected), size = 36.dp)
            }
            Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        selected?.name ?: stringRes(Res.string.device_panel_toggle),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(MaterialSymbols.KeyboardArrowDown, contentDescription = stringRes(Res.string.device_pick), tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(18.dp))
                }
                // How the screen gets here, in full, on hover.
                HoverTooltip(
                    stringRes(
                        if (live && ios) {
                            Res.string.device_ios_live
                        } else if (live) {
                            Res.string.device_live
                        } else if (ios) {
                            Res.string.device_ios_polled
                        } else {
                            Res.string.device_polled
                        },
                    ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(statusColor(selected?.status), size = 7.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            statusLine(selected, live, owner),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.grayText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        RoundedDropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
            if (state.devices.isNotEmpty()) {
                RoundedMenuSection {
                    state.devices.forEach { d ->
                        MenuItem(
                            title = d.name,
                            subtitle = deviceDetails(d, owner),
                            leading = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    StatusDot(statusColor(d.status))
                                    Spacer(Modifier.width(8.dp))
                                    Icon(deviceIcon(d), contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(16.dp))
                                }
                            },
                            selected = d.serial == selected?.serial,
                        ) {
                            picking = false
                            viewModel.select(d.serial)
                        }
                    }
                }
            }
            // Every platform's virtual devices: a chat starts its own copy of one it has none of; the
            // Devices screen, one not running at all.
            val startable = startableHere(state, viewModel.startsCopies, owner)
            if (startable.isNotEmpty()) {
                MenuLabel(stringRes(Res.string.device_virtual_devices))
                RoundedMenuSection {
                    startable.forEach { v ->
                        MenuItem(
                            title = v.name,
                            subtitle = v.detail,
                            leading = { Icon(platformIcon(v.platform), contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(18.dp)) },
                            action = stringRes(if (viewModel.startsCopies) Res.string.device_start_copy else Res.string.device_start),
                        ) {
                            picking = false
                            viewModel.start(v.id)
                        }
                    }
                }
            }
        }
    }
}

/** One of the device's buttons in the header. */
@Composable
private fun HeaderButton(
    symbol: MaterialSymbol,
    label: String,
    onClick: () -> Unit,
) {
    HoverTooltip(label) {
        IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
            Icon(
                symbol,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

/** Run: the chat's app for the device shown (Gradle's, or Xcode's on a simulator), built and opened there. */
@Composable
private fun RunButton(
    selected: DeviceInfo?,
    runs: List<Pair<String, () -> Unit>>,
    running: Boolean,
) {
    if (selected?.isOnline == true && runs.isNotEmpty()) {
        val (title, action) = runs.first()
        HoverTooltip(title) {
            FilledIconButton(
                onClick = action,
                enabled = !running,
                modifier = Modifier.padding(start = 2.dp).size(32.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
            ) {
                if (running) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(MaterialSymbols.PlayArrow, contentDescription = stringRes(Res.string.device_run), modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** Under the device's name: live or polled, emulator or phone, whose copy. */
@Composable
private fun statusLine(
    device: DeviceInfo?,
    live: Boolean,
    owner: String?,
): String {
    if (device == null) return stringRes(Res.string.device_pick)
    val how =
        when (device.status) {
            // A desktop screen says what it is (its details); the adb wording is Android's.
            DeviceStatus.ONLINE -> {
                when {
                    device.isDesktop -> null
                    live -> stringRes(Res.string.device_status_live)
                    device.isIos -> stringRes(Res.string.device_ios_status_polled)
                    else -> stringRes(Res.string.device_status_polled)
                }
            }

            else -> {
                null
            }
        }
    return listOfNotNull(how, deviceDetails(device, owner)).joinToString(" · ")
}

@Composable
private fun deviceDetails(
    d: DeviceInfo,
    owner: String?,
): String =
    listOfNotNull(
        when (d.kind) {
            DeviceKind.EMULATOR -> stringRes(Res.string.device_emulator)
            DeviceKind.SIMULATOR -> d.osVersion ?: stringRes(Res.string.device_ios_simulator)
            DeviceKind.PHYSICAL -> stringRes(Res.string.device_phone)
            DeviceKind.DISPLAY, DeviceKind.OFFSCREEN -> d.osVersion ?: stringRes(Res.string.device_desktop)
        },
        when {
            d.owner == null -> null
            d.owner == owner -> stringRes(Res.string.device_own_copy)
            else -> stringRes(Res.string.device_other_copy, d.ownerLabel ?: d.owner)
        },
    ).joinToString(" · ")

/** An iPhone for a simulator, a USB plug for a phone, an Android phone for an emulator. */
private fun deviceIcon(device: DeviceInfo?) =
    when (device?.kind) {
        DeviceKind.SIMULATOR -> MaterialSymbols.PhoneIphone
        DeviceKind.PHYSICAL -> MaterialSymbols.Usb
        DeviceKind.DISPLAY, DeviceKind.OFFSCREEN -> MaterialSymbols.DesktopWindows
        else -> MaterialSymbols.PhoneAndroid
    }

@Composable
private fun MenuLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.grayText, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
}

@Composable
private fun MenuIcon(
    symbol: MaterialSymbol,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Icon(symbol, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
}

/** One row of the panel's menus, in the app's rounded menu style. */
@Composable
private fun MenuItem(
    title: String,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    action: String? = null,
    color: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        RoundedMenuItemModifier
            .widthIn(min = 240.dp, max = 340.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.let {
            Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) { it() }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) color else MaterialTheme.colorScheme.grayText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        action?.let {
            Spacer(Modifier.width(12.dp))
            Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(MaterialSymbols.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        }
    }
}

/** An icon in a circle, a sentence under it, centered: what the panel shows before there's a device. */
@Composable
private fun ColumnScope.EmptyState(
    symbol: MaterialSymbol,
    text: String,
    progress: Boolean = false,
) {
    Column(
        Modifier.weight(1f).fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        if (progress) CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp) else TonalIcon(symbol, size = 72.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.grayText, textAlign = TextAlign.Center)
    }
}

/** No device picked or online: the virtual devices to start, of every platform, and how to bring a phone. */
@Composable
private fun NoDevice(
    state: DevicesState,
    startsCopies: Boolean,
    modifier: Modifier = Modifier,
    onStart: (StartableDevice) -> Unit,
) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TonalIcon(MaterialSymbols.PhoneAndroid, size = 72.dp)
        Text(stringRes(Res.string.device_none), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        val startable = state.startable
        val androidOnes = startable.any { it.platform == DevicePlatform.ANDROID }
        val iosOnes = startable.any { it.platform == DevicePlatform.IOS }
        Text(
            stringRes(
                when {
                    startable.isEmpty() && state.ios.xcodeFound && !state.android.adbFound -> Res.string.device_ios_no_simulators

                    startable.isEmpty() && state.android.adbFound && !state.android.emulatorFound -> Res.string.device_no_emulator

                    startable.isEmpty() -> Res.string.device_no_avds

                    // How a copy starts differs: an emulator's from its saved state, a simulator's from what it holds.
                    startsCopies && androidOnes -> Res.string.device_copy_hint

                    startsCopies && iosOnes -> Res.string.device_ios_copy_hint

                    else -> Res.string.device_none_hint
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        if (startable.isNotEmpty()) {
            Surface(shape = CardShape, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(top = 6.dp)) {
                Column {
                    startable.forEachIndexed { i, v ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(Modifier.padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            TonalIcon(platformIcon(v.platform), size = 36.dp, container = MaterialTheme.colorScheme.surfaceContainerHighest, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(v.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(v.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                state.startFailures[v.id]?.let {
                                    Text(stringRes(Res.string.device_start_failed, v.name, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 2.dp))
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(onClick = { onStart(v) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                                Text(stringRes(if (startsCopies) Res.string.device_start_copy else Res.string.device_start), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
        if (iosOnes && !state.ios.idbFound) {
            Text(stringRes(Res.string.device_ios_no_idb), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 360.dp))
        }
        if (state.android.adbFound) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(MaterialSymbols.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringRes(Res.string.device_phone_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
            }
        }
        listOfNotNull(state.android.error, state.ios.error).forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
    }
}

/**
 * The virtual devices a start from here makes sense for: a chat's own copy of one it has none of;
 * on the Devices screen, one that isn't running at all.
 */
private fun startableHere(
    state: DevicesState,
    startsCopies: Boolean,
    owner: String?,
): List<StartableDevice> =
    if (startsCopies) {
        state.startable.filter { v -> state.devices.none { it.source == v.id && it.owner == owner } }
    } else {
        state.startable.filter { v -> state.devices.none { it.source == v.id } }
    }

/** An iPhone for iOS, an Android phone for Android. */
private fun platformIcon(platform: DevicePlatform) =
    when (platform) {
        DevicePlatform.IOS -> MaterialSymbols.PhoneIphone
        DevicePlatform.DESKTOP -> MaterialSymbols.DesktopWindows
        DevicePlatform.ANDROID -> MaterialSymbols.PhoneAndroid
    }

/** A phone: whether agents may use it, the user's call. */
@Composable
private fun AgentLeave(
    device: DeviceInfo,
    onChange: (Boolean) -> Unit,
) {
    Surface(shape = CardShape, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            TonalIcon(
                MaterialSymbols.SmartToy,
                size = 36.dp,
                container = if (device.agentAllowed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                tint = if (device.agentAllowed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringRes(Res.string.device_allow_agent), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringRes(if (device.agentAllowed) Res.string.device_allow_agent_desc else Res.string.device_agent_not_allowed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = device.agentAllowed, onCheckedChange = onChange)
        }
    }
}

/**
 * The phone's buttons as a strip in the device's menu: back, then (not on a desktop screen) home,
 * recents, rotation, volume and power. Esc on the screen is back too.
 */
@Composable
private fun DeviceKeysRow(
    device: DeviceInfo,
    viewModel: DevicePanelViewModel,
) {
    // As wide as the menu's other rows, its keys spread across it.
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolbarButton(MaterialSymbols.AutoMirrored.ArrowBack, stringRes(if (device.isIos) Res.string.device_ios_back else Res.string.device_back), size = 34.dp) { viewModel.press(DeviceKey.BACK) }
        if (!device.isDesktop) DeviceKeys(device.isIos, 34.dp, viewModel::press, viewModel::rotate)
    }
}

/** A phone's own keys: home, recents, rotation, volume and power. */
@Composable
private fun DeviceKeys(
    ios: Boolean,
    button: Dp,
    onKey: (DeviceKey) -> Unit,
    onRotate: () -> Unit,
) {
    ToolbarButton(MaterialSymbols.RadioButtonUnchecked, stringRes(Res.string.device_home), size = button) { onKey(DeviceKey.HOME) }
    ToolbarButton(MaterialSymbols.CropSquare, stringRes(Res.string.device_recents), size = button) { onKey(DeviceKey.RECENTS) }
    ToolbarButton(MaterialSymbols.ScreenRotation, stringRes(Res.string.device_rotate), size = button, onClick = onRotate)
    ToolbarButton(MaterialSymbols.AutoMirrored.VolumeDown, stringRes(Res.string.device_volume_down), size = button) { onKey(DeviceKey.VOLUME_DOWN) }
    ToolbarButton(MaterialSymbols.AutoMirrored.VolumeUp, stringRes(Res.string.device_volume_up), size = button) { onKey(DeviceKey.VOLUME_UP) }
    ToolbarButton(MaterialSymbols.PowerSettingsNew, stringRes(if (ios) Res.string.device_ios_side_button else Res.string.device_power), size = button) { onKey(DeviceKey.POWER) }
}

/** A one-line note in a soft card: a run's progress or outcome, a failure. */
@Composable
private fun StatusCard(
    symbol: MaterialSymbol?,
    text: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    progress: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    Surface(shape = CardShape, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            if (progress) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            } else if (symbol != null) {
                Icon(symbol, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            action?.invoke()
        }
    }
}

@Composable
private fun RunStatus(viewModel: DevicePanelViewModel) {
    val run by viewModel.runState.collectAsStateWithLifecycle()
    val folderGone by viewModel.folderGone.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    // Run has nothing to build: say why, rather than a missing gradlew's path.
    if (folderGone) StatusCard(MaterialSymbols.Info, stringRes(Res.string.device_folder_gone))
    when (val r = run) {
        is AppRunState.Building -> {
            StatusCard(null, stringRes(Res.string.device_building, r.label, r.variant), progress = true)
        }

        is AppRunState.Installing -> {
            StatusCard(null, stringRes(Res.string.device_installing, r.packageName), progress = true)
        }

        is AppRunState.Done -> {
            StatusCard(MaterialSymbols.CheckCircle, stringRes(Res.string.device_run_done, r.packageName), tint = MaterialTheme.colorScheme.allGoodColor)
        }

        is AppRunState.Failed -> {
            StatusCard(
                MaterialSymbols.Error,
                stringRes(Res.string.device_run_failed, r.message),
                tint = MaterialTheme.colorScheme.error,
                action =
                    r.log?.let { log ->
                        { TextButton(onClick = { uriHandler.openUri(log.toURI().toString()) }) { Text(stringRes(Res.string.device_open_log)) } }
                    },
            )
        }

        AppRunState.Idle -> {}
    }
}

/** The app crashed or stopped responding on the device shown: what, and the top of the trace. */
@Composable
private fun CrashBanner(viewModel: DevicePanelViewModel) {
    val seen by viewModel.crash.collectAsStateWithLifecycle()
    AnimatedVisibility(seen != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val crash = seen?.crash ?: return@AnimatedVisibility

        // LocalClipboard needs a coroutine and a platform ClipEntry: not a drop-in.
        @Suppress("DEPRECATION")
        val clipboard = LocalClipboardManager.current
        val app = crash.packageName ?: "pid ${crash.pid}"
        Surface(
            shape = CardShape,
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 2.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(MaterialSymbols.Error, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            stringRes(
                                when (crash.kind) {
                                    DeviceCrash.Kind.JAVA, DeviceCrash.Kind.IOS -> Res.string.device_crashed
                                    DeviceCrash.Kind.NATIVE -> Res.string.device_crashed_native
                                    DeviceCrash.Kind.ANR -> Res.string.device_anr
                                },
                                app,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(crash.headline, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                if (crash.details.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.07f),
                        modifier = Modifier.fillMaxWidth().padding(start = 30.dp, end = 8.dp, top = 8.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                crash.details.take(CRASH_LINES).joinToString("\n"),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                maxLines = CRASH_LINES,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                Row(Modifier.align(Alignment.End)) {
                    // The banner's own color, not the app's accent: purple on red fights.
                    val onBanner = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)
                    TextButton(colors = onBanner, onClick = { clipboard.setText(AnnotatedString(crash.summary(maxLines = Int.MAX_VALUE))) }) {
                        Icon(MaterialSymbols.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringRes(Res.string.copy))
                    }
                    TextButton(colors = onBanner, onClick = viewModel::dismissCrash) { Text(stringRes(Res.string.dismiss)) }
                }
            }
        }
    }
}

private const val CRASH_LINES = 5

/**
 * The device's log, under the phone while [open] (the menu's Device log row opens it): the app's own
 * lines, or everything at warning and up. Its name, the app-only filter and a close button over the lines. Closed, it takes no room and stops asking the
 * device for lines.
 */
@Composable
private fun Logcat(
    viewModel: DevicePanelViewModel,
    ios: Boolean,
    open: Boolean,
    /** How tall its lines may get. */
    height: Dp,
    onClose: () -> Unit,
) {
    var appOnly by remember { mutableStateOf(true) }
    LaunchedEffect(open, appOnly) { viewModel.showLogcat(open, appOnly) }
    // Folded away with the panel, or the device going offline: logcat stops asking adb.
    DisposableEffect(viewModel) { onDispose { viewModel.showLogcat(false) } }
    AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val lines by viewModel.logcat.collectAsStateWithLifecycle()
        val loading by viewModel.logcatLoading.collectAsStateWithLifecycle()
        val list = rememberLazyListState()
        LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.size - 1) }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(MaterialSymbols.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringRes(if (ios) Res.string.device_ios_device_log else Res.string.device_logcat), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    FilterChip(
                        selected = appOnly,
                        onClick = { appOnly = !appOnly },
                        label = { Text(stringRes(Res.string.device_logcat_app_only), style = MaterialTheme.typography.labelSmall) },
                    )
                    IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                        Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.close), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
                Box(Modifier.fillMaxWidth().heightIn(min = LOG_MIN.coerceAtMost(height), max = height)) {
                    if (loading && lines.isEmpty()) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 80.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    } else if (lines.isEmpty()) {
                        Text(stringRes(Res.string.device_logcat_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText, modifier = Modifier.padding(12.dp))
                    } else {
                        SelectionContainer {
                            LazyColumn(state = list, modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 6.dp)) {
                                items(lines) { line -> LogLine(line) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val LOG_SHARE = 0.35f
private val LOG_MIN = 64.dp
private val LOG_MAX = 220.dp

private val LOG_FIELDS = Regex("\\s+")
private val COMPACT_DATE = Regex("^\\d{4}-\\d\\d-\\d\\d ")

/** `log show --style compact`'s type column (Df, I, Db, E, F, A) as a logcat level. */
private val COMPACT_LEVELS = mapOf("E" to "E", "F" to "F", "Fa" to "F", "I" to "I", "Db" to "D", "Df" to "I", "A" to "I")

/**
 * One log line, the time dimmed, the level as a colored letter, then tag and message: logcat's
 * threadtime (`11-26 10:02:03.123  4821  4830 E Tag: message`), or an iOS simulator's compact
 * unified log (`2026-11-26 10:02:03.123 E  Notes[4821:1a2b] message`), with its level read the same way.
 */
@Composable
private fun LogLine(line: String) {
    // Split once per line, not on every recomposition of the list.
    val parts =
        remember(line) {
            if (COMPACT_DATE.containsMatchIn(line)) {
                val p = line.split(LOG_FIELDS, limit = 4)
                // As threadtime lays it out: date, time, two unused fields, level, the rest.
                listOf(p.getOrElse(0) { "" }, p.getOrElse(1) { "" }, "", "", COMPACT_LEVELS[p.getOrNull(2)] ?: "I", p.getOrElse(3) { "" })
            } else {
                line.split(LOG_FIELDS, limit = 6)
            }
        }
    val level = parts.getOrNull(4)?.takeIf { it.length == 1 }
    val color =
        when (level) {
            "E", "F" -> MaterialTheme.colorScheme.error
            "W" -> MaterialTheme.colorScheme.tertiary
            "D", "V" -> MaterialTheme.colorScheme.grayText
            else -> MaterialTheme.colorScheme.onSurface
        }
    Row(Modifier.padding(vertical = 1.dp)) {
        if (level != null) {
            Text(parts[1].substringBefore('.'), fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.grayText)
            Spacer(Modifier.width(6.dp))
            Text(level, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp, color = color)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            if (level != null) parts.getOrNull(5).orEmpty() else line,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            color = if (level == "E" || level == "F" || level == "W") color else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Opens another view of [chatKey]'s devices as a dock panel of its own, below the Devices panel,
 * with a device pick of its own. The dock's own moves make it a tab or put it anywhere else.
 */
private fun openAnotherDeviceView(
    dock: DockController,
    chatKey: String?,
) {
    val anchor = dock.layout().locate(PanelId.DEVICES)
    val id = dock.pinScreen(Route.Devices(chatKey, view = UUID.randomUUID().toString()))
    anchor?.let { dock.move(id, DropTarget.Split(it.column, it.slot, below = true)) }
}
