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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nests.room.NestRoomCoordinator
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.nest_leave
import com.vitorpamplona.amethyst.commons.resources.nest_mute
import com.vitorpamplona.amethyst.commons.resources.nest_open_room
import com.vitorpamplona.amethyst.commons.resources.nest_unmute
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.ConnectionUiState
import com.vitorpamplona.amethyst.commons.viewmodels.NestUiState
import com.vitorpamplona.amethyst.commons.viewmodels.NestViewModel
import com.vitorpamplona.nestsclient.NestsRoomConfig
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import kotlinx.coroutines.CoroutineScope

/**
 * The audio room over the app while the user is in one, as Android's `NestActivity` is a window of
 * its own: the shared [NestRoomScreen] full screen in a window-filling dialog, or, minimized, a
 * small card over the bottom of the app (Android's Picture-in-Picture) that opens the room again
 * on a tap. Composed by the app root's `NavigationEffects`, so it follows the logged-in account and
 * sits inside the app's providers (user finders, theme); the room's effects (relay subscription,
 * presence, audio) stay composed while it switches between the two.
 */
@Composable
fun NestRoomLayer(
    coordinator: NestRoomCoordinator,
    accountViewModel: AccountViewModel,
    nav: INav,
    keepScreenOn: @Composable () -> Unit,
) {
    val room by coordinator.active.collectAsState()
    val minimized by coordinator.minimized.collectAsState()
    val active = room ?: return

    // The room belongs to the account that opened it: switching accounts recomposes the app for
    // the new one and disposes this, which leaves the room (Android's AccountSessionManager clears
    // NestBridge and the room's Activity loses its account the same way).
    DisposableEffect(coordinator, accountViewModel) { onDispose { coordinator.leave() } }

    val currentKeepScreenOn by rememberUpdatedState(keepScreenOn)
    val host = remember(coordinator, nav) { CoordinatedNestRoomHost(coordinator, nav) { currentKeepScreenOn() } }
    val frame: NestRoomFrame =
        remember(coordinator) {
            { isMinimized, content ->
                if (isMinimized) NestMiniPlayer(coordinator, content) else NestRoomDialog({ goBack(coordinator) }, content)
            }
        }

    key(active) {
        CompositionLocalProvider(LocalViewModelStoreOwner provides active) {
            NestRoomScreen(
                addressValue = active.addressValue,
                accountViewModel = accountViewModel,
                host = host,
                isMinimized = minimized,
                onLeave = coordinator::leave,
                onMinimize = coordinator::minimize,
                frame = frame,
            )
        }
    }
}

/** [NestRoomCoordinator]'s answers to the shared room screen. */
@Stable
private class CoordinatedNestRoomHost(
    private val coordinator: NestRoomCoordinator,
    private val appNav: INav,
    private val keepScreenOn: @Composable () -> Unit,
) : NestRoomHost {
    // The app's cleanup scope, which no logout cancels.
    override val leaveScope: CoroutineScope get() = coordinator.cleanupScope

    override val canMinimize: Boolean get() = true

    override fun createViewModel(
        room: NestsRoomConfig,
        signer: NostrSigner,
    ): NestViewModel = coordinator.createViewModel(room, signer)

    /** The app's own nav, behind the room: collapse the room first so the screen it opens shows. */
    @Composable
    override fun rememberRoomNav(): INav = remember(appNav) { MinimizingNav(appNav, coordinator::minimize) }

    override fun openProfile(pubkeyHex: String): Boolean {
        coordinator.minimize()
        appNav.nav(Route.Profile(pubkeyHex))
        return true
    }

    @Composable
    override fun KeepScreenOn() = keepScreenOn()

    @Composable
    override fun SessionEffects(
        viewModel: NestViewModel,
        ui: NestUiState,
    ) {
        DisposableEffect(coordinator, viewModel) {
            coordinator.attach(viewModel)
            onDispose { coordinator.detach(viewModel) }
        }
    }
}

/** [INav] that collapses the room before each navigation, so the screen opens in view. */
@Stable
private class MinimizingNav(
    private val delegate: INav,
    private val minimize: () -> Unit,
) : INav by delegate {
    override fun nav(route: Route) {
        minimize()
        delegate.nav(route)
    }

    override fun nav(computeRoute: suspend () -> Route?) {
        minimize()
        delegate.nav(computeRoute)
    }

    override fun newStack(route: Route) {
        minimize()
        delegate.newStack(route)
    }

    override fun navBottomBar(route: Route) {
        minimize()
        delegate.navBottomBar(route)
    }

    override fun navDrawer(route: Route) {
        minimize()
        delegate.navDrawer(route)
    }

    override fun navDrawer(computeRoute: suspend () -> Route?) {
        minimize()
        delegate.navDrawer(computeRoute)
    }
}

/** Back minimizes a connected room and leaves one that isn't, as Android's Activity does. */
private fun goBack(coordinator: NestRoomCoordinator) {
    if (coordinator.viewModel.value
            ?.uiState
            ?.value
            ?.connection is ConnectionUiState.Connected
    ) {
        coordinator.minimize()
    } else {
        coordinator.leave()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NestRoomDialog(
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    // The dialog takes every back that nothing inside it wanted, and the handlers under it never hear
    // of it, so it answers for them.
    Dialog(
        onDismissRequest = onBack,
        properties =
            DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                usePlatformInsets = false,
                scrimColor = Color.Transparent,
                animateTransition = false,
            ),
    ) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            content()
        }
    }
}

/**
 * The minimized room, Android's Picture-in-Picture window: the shared PiP layout (who is talking,
 * your own state) in a card over the bottom of the app, above the bottom bar, with mute and leave
 * as the PiP overlay's actions. A tap opens the room again. Not focusable, so the app behind it
 * keeps every touch outside the card.
 */
@Composable
private fun NestMiniPlayer(
    coordinator: NestRoomCoordinator,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val insets = WindowInsets.safeDrawing
    val bottomPx = insets.getBottom(density) + with(density) { MINI_PLAYER_BOTTOM_MARGIN.roundToPx() }
    val endPx = with(density) { MINI_PLAYER_SIDE_MARGIN.roundToPx() }
    val position = remember(bottomPx, endPx) { BottomEndPosition(bottomPx, endPx) }

    Popup(
        popupPositionProvider = position,
        properties = PopupProperties(focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Card(
            modifier = Modifier.width(MINI_PLAYER_WIDTH).height(MINI_PLAYER_HEIGHT).clickable(onClickLabel = stringRes(Res.string.nest_open_room)) { coordinator.expand() },
            shape = RoundedCornerShape(16.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        ) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                MiniPlayerActions(coordinator)
            }
        }
    }
}

@Composable
private fun MiniPlayerActions(coordinator: NestRoomCoordinator) {
    val viewModel by coordinator.viewModel.collectAsState()
    val vm = viewModel
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (vm != null) {
            val ui by vm.uiState.collectAsState()
            IconButton(onClick = { vm.setMuted(!vm.uiState.value.isMuted) }, modifier = Modifier.size(40.dp)) {
                Icon(
                    symbol = if (ui.isMuted) MaterialSymbols.AutoMirrored.VolumeOff else MaterialSymbols.AutoMirrored.VolumeUp,
                    contentDescription = stringRes(if (ui.isMuted) Res.string.nest_unmute else Res.string.nest_mute),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = coordinator::expand, modifier = Modifier.size(40.dp)) {
            Icon(symbol = MaterialSymbols.OpenInFull, contentDescription = stringRes(Res.string.nest_open_room))
        }
        IconButton(onClick = coordinator::leave, modifier = Modifier.size(40.dp)) {
            Icon(
                symbol = MaterialSymbols.CallEnd,
                contentDescription = stringRes(Res.string.nest_leave),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** Puts the popup at the window's bottom end, [bottomPx] above its bottom edge. */
private class BottomEndPosition(
    private val bottomPx: Int,
    private val endPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x =
            if (layoutDirection == LayoutDirection.Ltr) {
                windowSize.width - popupContentSize.width - endPx
            } else {
                endPx
            }
        val y = windowSize.height - popupContentSize.height - bottomPx
        return IntOffset(x.coerceAtLeast(0), y.coerceAtLeast(0))
    }
}

private val MINI_PLAYER_WIDTH = 240.dp
private val MINI_PLAYER_HEIGHT = 176.dp

// Above the bottom bar of the phone shell (80 dp), with a little air.
private val MINI_PLAYER_BOTTOM_MARGIN = 92.dp
private val MINI_PLAYER_SIDE_MARGIN = 12.dp
