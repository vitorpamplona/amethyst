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
package com.vitorpamplona.amethyst.commons.ui.navigation.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SheetValue
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.dock.DockLayout
import com.vitorpamplona.amethyst.commons.model.dock.DockView
import com.vitorpamplona.amethyst.commons.model.dock.PanelId
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.components.rememberModalSheetState
import com.vitorpamplona.amethyst.commons.ui.layouts.DockStripWidth
import com.vitorpamplona.amethyst.commons.ui.layouts.DrawerWidthRange
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalTitleBarOverlay
import com.vitorpamplona.amethyst.commons.ui.layouts.MIN_CENTER_PANE_DP
import com.vitorpamplona.amethyst.commons.ui.layouts.NavigationStyle
import com.vitorpamplona.amethyst.commons.ui.layouts.NotificationPanelWidth
import com.vitorpamplona.amethyst.commons.ui.layouts.PaneFit
import com.vitorpamplona.amethyst.commons.ui.layouts.PaneSplitter
import com.vitorpamplona.amethyst.commons.ui.layouts.PermanentDrawerWidth
import com.vitorpamplona.amethyst.commons.ui.layouts.fitPanes
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.AppNavigationRail
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockAddColumnDialog
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockColumnGapWidth
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockColumns
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockController
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockDragOverlay
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockLayoutNameDialog
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockOverlayLayer
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockPanelNav
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockPanelSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockStrip
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.LocalDockController
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.panelsShownElsewhere
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.DrawerSwipeClaims
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.LocalDrawerSwipeClaims
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.LocalInlineFeedComposer
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/**
 * Exposes the shell's account-switcher sheet to nested screens (such as an in-app browser pill) so
 * they can switch accounts and land back on a chosen [Route] instead of returning to Home.
 */
@Immutable
class AccountSwitcherAccess(
    val hasMultipleAccounts: Boolean,
    val open: (afterSwitchRoute: Route?) -> Unit,
)

val LocalAccountSwitcher = staticCompositionLocalOf<AccountSwitcherAccess?> { null }

/**
 * The navigation shell around [content] at every window size: the modal drawer (phones), the rail
 * (medium windows), or the permanently docked drawer (wide, landscape, tall windows), plus the
 * docked notification feed when the window has room for it and the account-switcher sheet.
 *
 * What the drawers and the sheet show is still the front end's: [drawerContent] and
 * [permanentDrawerContent] draw the modal and the docked drawer (both get the callback that opens
 * the account switcher), [accountSwitcherContent] fills the switcher sheet. [suspendEdgeSwipe] is
 * read while composing the modal drawer; returning true turns its left-edge swipe off, for a front
 * end with its own gesture near that edge (Android's embedded-tab selection handles). With
 * [edgeSwipePopsScreens] (iOS, whose edge swipe is back) the drawer takes no swipe on a pushed
 * screen, so the swipe reaches the back handler and pops it; root screens still open it. [chrome] is
 * what the navigation layout adds around the main screen; its screen windows are declared by the caller.
 * [content] is laid out as a column, so a banner it puts before the screens sits above them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppShellLayout(
    accountViewModel: AccountViewModel,
    nav: Nav,
    drawerContent: @Composable (openAccountSwitcher: () -> Unit) -> Unit,
    permanentDrawerContent: @Composable (openAccountSwitcher: () -> Unit) -> Unit,
    accountSwitcherContent: @Composable (afterSwitchRoute: Route?, dismiss: () -> Unit) -> Unit,
    hasMultipleAccounts: Boolean = false,
    suspendEdgeSwipe: () -> Boolean = { false },
    edgeSwipePopsScreens: Boolean = false,
    /** What the navigation layout adds: a strip across the top of the main screen (the tabs). */
    chrome: LayoutChrome = LayoutChrome.None,
    content: @Composable () -> Unit,
) {
    val topStrip = chrome.topStrip
    val scope = rememberCoroutineScope()
    var openAccountSwitcherBottomSheet by rememberSaveable { mutableStateOf(false) }
    var pendingAfterSwitchRoute by remember { mutableStateOf<Route?>(null) }

    val sheetState =
        rememberModalSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.PartiallyExpanded },
        )

    // Only composes the sheet: ModalBottomSheet shows itself (LaunchedEffect(sheetState) { show() }).
    // Calling show() here as well moved the sheet's target to shown before its first frame, so the
    // scrim's fade, keyed on that target, started fully dark: on iOS the screen blinked to dark
    // before the sheet slid up.
    val openSheetWithRoute =
        remember {
            { route: Route? ->
                pendingAfterSwitchRoute = route
                openAccountSwitcherBottomSheet = true
            }
        }
    val openSheetFunction = remember(openSheetWithRoute) { { openSheetWithRoute(null) } }
    val dismissSheet =
        remember(scope, sheetState) {
            {
                scope
                    .launch { sheetState.hide() }
                    .invokeOnCompletion {
                        if (!sheetState.isVisible) {
                            openAccountSwitcherBottomSheet = false
                            pendingAfterSwitchRoute = null
                        }
                    }
                Unit
            }
        }
    val accountSwitcherAccess =
        remember(hasMultipleAccounts, openSheetWithRoute) {
            AccountSwitcherAccess(hasMultipleAccounts = hasMultipleAccounts, open = openSheetWithRoute)
        }

    // The layout tier can change while the app runs (fold/unfold, rotation, window resize)
    // and the shells below place `content` at different composition positions. Movable
    // content lets the whole navigation subtree MOVE between those positions instead of being
    // disposed and rebuilt, preserving every screen's remember/rememberSaveable state.
    val currentContent by rememberUpdatedState(content)
    // In a multi-pane window (docked drawer or rail) the content sits right of the leading pane, so
    // it takes back the top inset of window controls drawn over the app (macOS's traffic lights;
    // 0 on Android). Done inside the movable content: a consumption on the pane around it stayed
    // applied after the content moved to a single-pane window, leaving its top bar under them.
    val movableContent =
        remember {
            movableContentOf {
                val multiPane = LocalScreenLayout.current.navigationStyle != NavigationStyle.BOTTOM_BAR
                val overlay = if (multiPane) LocalTitleBarOverlay.current else 0.dp
                Column(Modifier.consumeWindowInsets(PaddingValues(top = overlay))) {
                    currentContent()
                }
            }
        }

    val docked = LocalScreenLayout.current.navigationStyle == NavigationStyle.PERMANENT_DRAWER

    // Publish docked-ness on the Nav so drawer consumers (openDrawer, edge swipes, the
    // status editor) can behave correctly without each re-deriving the layout tier.
    LaunchedEffect(nav, docked) {
        nav.isDrawerDocked = docked
        // Entering the permanent tier with the modal drawer still Open would otherwise
        // carry the stale Open value back to the modal tier and pop the drawer uninvited.
        if (docked && !nav.drawerState.isClosed) {
            nav.drawerState.snapTo(DrawerValue.Closed)
        }
    }

    val dock = LocalDockController.current
    val density = LocalDensity.current
    val windowInfo = LocalWindowInfo.current
    if (dock != null) {
        // The drag tests the pointer against the window's bounds; followed off composition, so a
        // window being resized doesn't recompose the shell for it.
        LaunchedEffect(dock, windowInfo, density) {
            dock.drag.edgePx = with(density) { DockDropEdge.toPx() }
            snapshotFlow { windowInfo.containerSize }.collect { dock.drag.window = Size(it.width.toFloat(), it.height.toFloat()) }
        }
    }

    CompositionLocalProvider(LocalAccountSwitcher provides accountSwitcherAccess) {
        Box(Modifier.fillMaxSize()) {
            if (docked) {
                PermanentDrawerShell(accountViewModel, nav, { permanentDrawerContent(openSheetFunction) }, topStrip, movableContent)
            } else {
                ModalDrawerShell(accountViewModel, nav, { drawerContent(openSheetFunction) }, suspendEdgeSwipe, edgeSwipePopsScreens, movableContent)
            }
            // Over everything while a panel is dragged: where it would land.
            if (dock != null) {
                DockDragOverlay(dock)
                DockLayoutNameDialog(dock)
                DockAddColumnDialog(dock, accountViewModel, onPinScreen = { dock.addColumn(nav.currentRoute) })
            }
        }
    }

    // Sheet content
    if (openAccountSwitcherBottomSheet) {
        ModalBottomSheet(
            onDismissRequest = dismissSheet,
            sheetState = sheetState,
        ) {
            accountSwitcherContent(pendingAfterSwitchRoute, dismissSheet)
        }
    }
}

/**
 * Every window that does not dock the drawer: the drawer slides in as a modal sheet. On the
 * rail tier an [AppNavigationRail] sits at the left edge in place of the phone bottom bar and
 * the shell becomes multi-pane — a wide portrait window rails and is still wide enough for
 * the notification panel.
 */
@Composable
private fun ModalDrawerShell(
    accountViewModel: AccountViewModel,
    nav: Nav,
    drawer: @Composable () -> Unit,
    suspendEdgeSwipe: () -> Boolean,
    edgeSwipePopsScreens: Boolean,
    content: @Composable () -> Unit,
) {
    // Derived, so a window being resized (a desktop drag, a foldable mid-unfold) recomposes this shell
    // only when the orientation actually flips, not on every size change along the way.
    val windowInfo = LocalWindowInfo.current
    val isLandscape by remember(windowInfo) {
        derivedStateOf { windowInfo.containerSize.let { it.width > it.height } }
    }
    LaunchedEffect(key1 = isLandscape) {
        // Dismiss an open drawer when the device rotates to landscape; the layout
        // underneath changes too much for the sheet to stay meaningful.
        if (isLandscape) {
            nav.drawerState.close()
        }
    }

    val isTabPagerRoute by remember(nav) {
        derivedStateOf { nav.currentRoute.let { it is Route.Home || it is Route.Message } }
    }
    val swipeClaims = remember { DrawerSwipeClaims() }
    // Outside any destination, so this reads the screen on top.
    val onPushedScreen = nav.canPop()
    val drawerGesturesEnabled =
        modalDrawerSwipeEnabled(
            drawerState = nav.drawerState,
            // A tab pager opens the drawer from its own left-edge zone; a claimed screen owns its drags;
            // where the edge swipe is back (iOS), a pushed screen leaves it to the back gesture.
            contentOwnsDrags = contentOwnsDrawerDrags(isTabPagerRoute, swipeClaims.claimed, edgeSwipePopsScreens, onPushedScreen),
            // The front end can take the left edge for a gesture of its own (on Android, a selection handle
            // dragged over an embedded surface), so a drag there doesn't open the drawer.
            suspended = suspendEdgeSwipe(),
        )

    val showRail = LocalScreenLayout.current.navigationStyle == NavigationStyle.NAV_RAIL

    ModalNavigationDrawer(
        drawerState = nav.drawerState,
        gesturesEnabled = drawerGesturesEnabled,
        drawerContent = {
            drawer()
            PlatformBackHandler(enabled = nav.drawerState.isOpen, nav::closeDrawer)
        },
        content = {
            CompositionLocalProvider(LocalDrawerSwipeClaims provides swipeClaims) {
                if (showRail) {
                    MultiPaneShell(
                        accountViewModel = accountViewModel,
                        nav = nav,
                        resizableLeading = false,
                        leading = { AppNavigationRail(nav, accountViewModel) },
                        topStrip = null,
                        content = content,
                    )
                } else {
                    content()
                }
            }
        },
    )
}

/**
 * Whether the screen, not the modal drawer, owns horizontal drags: a tab pager ([isTabPagerRoute])
 * or a screen that [claimed] them, and, where the edge swipe is the platform's back gesture
 * ([edgeSwipePopsScreens], iOS), any pushed screen ([onPushedScreen]), so that swipe pops it.
 */
internal fun contentOwnsDrawerDrags(
    isTabPagerRoute: Boolean,
    claimed: Boolean,
    edgeSwipePopsScreens: Boolean,
    onPushedScreen: Boolean,
): Boolean = isTabPagerRoute || claimed || (edgeSwipePopsScreens && onPushedScreen)

/**
 * Whether the modal drawer takes a swipe: not while the content owns its drags ([contentOwnsDrags])
 * or the front end has [suspended] it, except that an open or moving drawer always swipes shut.
 */
internal fun modalDrawerSwipeEnabled(
    drawerState: DrawerState,
    contentOwnsDrags: Boolean,
    suspended: Boolean,
): Boolean = (!contentOwnsDrags || drawerState.isOpen || drawerState.targetValue != drawerState.currentValue) && !suspended

/**
 * The wide-window arrangement both shells render: a [leading] navigation pane, the centre
 * content (under the tab strip, [topStrip], when the layout has one), and the dock on the right:
 * its columns of panels (the notification feed, the assistant, the devices, any screen the user
 * added as a column: [DockController]) and, at the window's edge, the strip of their icons.
 * Shared because a wide portrait window rails rather than docks and is still wide enough for the
 * dock — the two shells differ only in which navigation pane leads.
 *
 * The docked drawer ([resizableLeading]) and each dock column sit behind [PaneSplitter]s the user
 * drags to resize them; the widths are kept per device. The main screen keeps its room
 * ([MIN_CENTER_PANE_DP]): the dock narrows first, then the drawer, and past that the dock's
 * columns scroll sideways, as many as the user adds. Only a window too narrow for even one column
 * shows panels over the screen instead, as do the screens that want the whole width.
 */
@Composable
private fun MultiPaneShell(
    accountViewModel: AccountViewModel,
    nav: Nav,
    resizableLeading: Boolean,
    leading: @Composable () -> Unit,
    topStrip: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    val paneWidthPrefs = LocalAppServices.current.paneWidthPrefs
    val widths by paneWidthPrefs.flow.collectAsStateWithLifecycle()
    val dock = LocalDockController.current
    val roomForDock = LocalScreenLayout.current.hasRoomForNotificationPanel
    val wantsWidth = fullWidthHere(nav)

    val saved by (dock?.layoutFlow ?: EmptyDockFlow).collectAsStateWithLifecycle()
    val layout = remember(saved, dock) { dock?.ensured(saved) ?: saved }
    // The panels that step out of the dock because what they show is on screen already.
    val hiddenHere = panelsHiddenHere(nav, dock, layout)
    val available =
        remember(dock, layout, hiddenHere) {
            dock?.allIds(layout)?.filter { it !in hiddenHere }.orEmpty()
        }
    // A screen that wants the width keeps only the panels made to sit beside it ([DockPanelSpec.besideFullWidth]).
    val dockOnly =
        remember(dock, available, wantsWidth) {
            if (wantsWidth && dock != null) available.filter { dock.spec(it)?.besideFullWidth == true }.toSet() else null
        }
    val canDock = dock != null && roomForDock && dockOnly?.isNotEmpty() != false
    val overlay = dock?.overlay
    val maximized = dock?.maximized
    val view =
        remember(layout, available, canDock, dockOnly, overlay, maximized) {
            if (canDock) layout.view((dockOnly ?: available.toSet()) - setOfNotNull(overlay, maximized)) else DockView.Empty
        }
    // The strip shows wherever the dock does, and on a docked-drawer window too narrow for it (its
    // panels then open over the screen). It always carries the button that adds a column.
    val stripShown = dock != null && (roomForDock || resizableLeading)
    if (dock != null) {
        SideEffect {
            dock.drawn = true
            dock.canDock = canDock
            dock.dockOnly = dockOnly
            dock.stripShown = stripShown
        }
        // A phone-sized window has no dock: a panel asked for there would open nowhere.
        DisposableEffect(dock) {
            onDispose {
                dock.drawn = false
                dock.canDock = false
                dock.dockOnly = null
                dock.stripShown = false
                dock.shownView = DockView.Empty
            }
        }
    }

    // The container size changes on every frame of a window resize; it is read inside
    // derivedStateOf below so the shell recomposes only when the fitted pane widths change.
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    // Each column at its own width; the dock as a whole is one pane that narrows (then scrolls)
    // before the drawer gives up room, and leaves the window only when not even one column fits.
    val columnWidths =
        remember(view, dock) {
            view.columns.map { column ->
                val first = column.slots.first().active
                (column.width ?: dock?.spec(first)?.defaultWidth ?: NotificationPanelWidth.value).coerceIn(DockLayout.COLUMN_WIDTH_RANGE)
            }
        }
    val columnsWidth = columnWidths.sum() + columnWidths.size * DockColumnGapWidth.value
    val narrowestDock = (columnWidths.minOrNull() ?: 0f) + DockColumnGapWidth.value
    val panes =
        listOf(
            PaneFit(columnsWidth, columnsWidth, narrowestDock..columnsWidth.coerceAtLeast(narrowestDock), droppable = true, shown = columnWidths.isNotEmpty()),
            PaneFit(widths.drawer, PermanentDrawerWidth.value, DrawerWidthRange, droppable = false, shown = resizableLeading),
        )
    val reserved = if (stripShown) DockStripWidth.value else 0f
    val fittedState =
        remember(windowInfo, density, panes, reserved) {
            derivedStateOf(structuralEqualityPolicy()) {
                val windowWidth =
                    with(density) {
                        windowInfo.containerSize.width
                            .toDp()
                            .value
                    }
                fitPanes(windowWidth, panes, reserved = reserved)
            }
        }
    val fitted = fittedState.value
    val dockWidth = fitted[0]
    val drawerWidth = fitted[1]
    // A window too narrow for even one column shows the open panels over the screen when asked.
    val shownView = if (dockWidth > 0f) view else DockView.Empty
    val foldedByWidth = if (dockWidth > 0f) emptySet() else view.columns.flatMap { c -> c.slots.flatMap { it.tabs } }.toSet()
    if (dock != null) {
        SideEffect {
            dock.foldedByWidth = foldedByWidth
            dock.shownView = shownView
        }
    }
    val panelNav = remember(nav) { DockPanelNav(nav) }

    Row(Modifier.fillMaxSize()) {
        if (resizableLeading) {
            Box(Modifier.width(drawerWidth.dp).fillMaxHeight()) { leading() }
            PaneSplitter(onDrag = { delta -> paneWidthPrefs.setDrawer((drawerWidth + delta).coerceIn(DrawerWidthRange)) })
        } else {
            leading()
            VerticalDivider(thickness = DividerThickness)
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(if (dock != null) Modifier.unfocusDockOnPress(dock) else Modifier),
        ) {
            if (topStrip != null) {
                // Right of the drawer only, which is what sits under macOS's traffic lights.
                Box(Modifier.consumeWindowInsets(PaddingValues(top = LocalTitleBarOverlay.current))) { topStrip() }
            }
            Box(Modifier.weight(1f).fillMaxWidth().then(if (dock != null) Modifier.dockCenterZone(dock) else Modifier)) {
                // The content takes back the window-controls inset itself (see AppShellLayout). Beside
                // the docked drawer, the feeds write posts at the top of the feed instead of in a FAB.
                CompositionLocalProvider(
                    LocalInlineFeedComposer provides resizableLeading,
                    LocalScreenNamedByTab provides (topStrip != null),
                ) { content() }
                if (dock != null) DockOverlayLayer(dock, layout, accountViewModel, panelNav)
            }
        }

        // Only the leading pane sits under window controls drawn over the app (macOS's traffic
        // lights): the dock to the right takes that inset back, so its headers reach the window's
        // edge instead of growing a band under an empty title bar. The theme background is the
        // dock's only fill: its panels paint none of their own.
        if (dock != null && (!shownView.isEmpty || stripShown)) {
            Row(
                Modifier
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.background)
                    .consumeWindowInsets(PaddingValues(top = LocalTitleBarOverlay.current)),
            ) {
                // No Surface here (the Row paints the only fill): text and icons take the theme's
                // color from here, or they fall back to black on the dark theme.
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                    if (!shownView.isEmpty) DockColumns(dock, shownView, columnWidths, dockWidth, accountViewModel, panelNav)
                    if (stripShown) {
                        VerticalDivider(thickness = DividerThickness)
                        DockStrip(dock, available, shownView, accountViewModel)
                    }
                }
            }
        }
    }
}

/** How close to a dock column's edge a dragged panel must be to open a new column there. */
private val DockDropEdge = 40.dp

/** No dock (no logged-in shell provides one): an empty layout to collect. */
private val EmptyDockFlow = MutableStateFlow(DockLayout())

/** The main screen's bounds, for a panel dragged to its right edge (a first dock column). */
@Composable
private fun Modifier.dockCenterZone(dock: DockController): Modifier {
    DisposableEffect(dock) { onDispose { dock.drag.center = null } }
    return onGloballyPositioned { dock.drag.center = it.boundsInRoot() }
}

/** The panels that step out of the dock because what they show is on screen already ([panelsShownElsewhere]). */
@Composable
private fun panelsHiddenHere(
    nav: Nav,
    dock: DockController?,
    layout: DockLayout,
): Set<PanelId> {
    if (dock == null) return emptySet()
    val hidden by remember(nav, dock, layout) {
        derivedStateOf { panelsShownElsewhere(dock.panels, layout, nav.currentRoute) }
    }
    return asTheScreenSwaps(hidden)
}

/** A press in the main screen takes the focus back from the dock's columns. */
private fun Modifier.unfocusDockOnPress(dock: DockController) =
    pointerInput(dock) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press) dock.focused = null
            }
        }
    }

/**
 * Whether the current screen wants the whole width ([FullWidthRoutes]): there the dock keeps only
 * its strip, and its panels open over the screen. Only asked where the dock has room.
 *
 * The current route is read here, through [derivedStateOf], rather than in the shells, so a
 * navigation recomposes only when it enters or leaves one of those screens.
 */
@Composable
private fun fullWidthHere(nav: Nav): Boolean {
    val wants by remember(nav) { derivedStateOf { nav.currentRoute::class in FullWidthRoutes } }
    return asTheScreenSwaps(wants)
}

/**
 * [value], changed when the main screen changes rather than when the route does. The navigation
 * display swaps to the new screen from an effect, a frame after the route moved: a dock that took
 * the route at once came or went while the old screen was still up, which was laid out again at
 * the new screen's width (and hid or showed its panels) for a frame or more before the new one
 * drew. Taking the change in an effect too lands it in the frame the new screen first draws.
 */
@Composable
private fun <T> asTheScreenSwaps(value: T): T {
    var shown by remember { mutableStateOf(value) }
    LaunchedEffect(value) { shown = value }
    return shown
}

/**
 * Screens that want the whole pane (the paper and the nSite/napplet browser, coding sessions): the
 * dock folds to its strip there. A new full-width screen is one more entry here, plus
 * `capWidth = false` where it is registered. A panel that duplicates a screen names it in its own
 * [DockPanelSpec.hidesOn] instead.
 */
val FullWidthRoutes: Set<KClass<out Route>> =
    setOf(
        Route.FrontPage::class,
        Route.NostrApp::class,
        Route.Browser::class,
        // Coding sessions want the width: the list beside the chat, and long diffs.
        Route.ClaudeCode::class,
        Route.ClaudeCodeChat::class,
        Route.ClaudeCodeChanges::class,
        Route.ClaudeCodePropose::class,
        Route.ClaudeCodePullRequests::class,
        Route.Devices::class,
    )

/**
 * Wide, landscape, tall windows: the drawer is permanently docked on the left, the bottom bar
 * disappears, and — when the window is wide enough — the notification feed docks on the right.
 */
@Composable
private fun PermanentDrawerShell(
    accountViewModel: AccountViewModel,
    nav: Nav,
    drawer: @Composable () -> Unit,
    topStrip: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    MultiPaneShell(
        accountViewModel = accountViewModel,
        nav = nav,
        resizableLeading = true,
        leading = drawer,
        topStrip = topStrip,
        content = content,
    )
}
