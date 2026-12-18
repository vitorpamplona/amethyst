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
package com.vitorpamplona.amethyst.desktop.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.MenuScope
import androidx.compose.ui.window.WindowPlacement
import com.vitorpamplona.amethyst.commons.model.dock.PanelId
import com.vitorpamplona.amethyst.commons.model.navigation.NavBackStacks
import com.vitorpamplona.amethyst.commons.model.navigation.NavRequest
import com.vitorpamplona.amethyst.commons.model.navigation.NavStackEntry
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.SingleScreenModel
import com.vitorpamplona.amethyst.commons.model.navigation.TabsModel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.desktop_menu_help
import com.vitorpamplona.amethyst.commons.resources.desktop_menu_minimize
import com.vitorpamplona.amethyst.commons.resources.desktop_menu_report_issue
import com.vitorpamplona.amethyst.commons.resources.desktop_menu_website
import com.vitorpamplona.amethyst.commons.resources.desktop_menu_window
import com.vitorpamplona.amethyst.commons.resources.desktop_menu_zoom
import com.vitorpamplona.amethyst.commons.resources.dock_add_column
import com.vitorpamplona.amethyst.commons.resources.dock_close_column
import com.vitorpamplona.amethyst.commons.resources.dock_focus_column
import com.vitorpamplona.amethyst.commons.resources.dock_forget_layout
import com.vitorpamplona.amethyst.commons.resources.dock_hide_all
import com.vitorpamplona.amethyst.commons.resources.dock_layouts
import com.vitorpamplona.amethyst.commons.resources.dock_move_column_left
import com.vitorpamplona.amethyst.commons.resources.dock_move_column_right
import com.vitorpamplona.amethyst.commons.resources.dock_panels
import com.vitorpamplona.amethyst.commons.resources.dock_pin_screen
import com.vitorpamplona.amethyst.commons.resources.dock_reset_layout
import com.vitorpamplona.amethyst.commons.resources.dock_save_layout
import com.vitorpamplona.amethyst.commons.resources.dock_show_all
import com.vitorpamplona.amethyst.commons.resources.navigation_close_tab
import com.vitorpamplona.amethyst.commons.resources.navigation_new_tab
import com.vitorpamplona.amethyst.commons.resources.navigation_next_tab
import com.vitorpamplona.amethyst.commons.resources.navigation_previous_tab
import com.vitorpamplona.amethyst.commons.resources.navigation_reopen_closed
import com.vitorpamplona.amethyst.commons.resources.navigation_window_menu_bring_all
import com.vitorpamplona.amethyst.commons.resources.navigation_window_menu_close_all
import com.vitorpamplona.amethyst.commons.resources.navigation_window_menu_reopen
import com.vitorpamplona.amethyst.commons.resources.navigation_window_menu_show_main
import com.vitorpamplona.amethyst.commons.resources.navigation_window_menu_to_tab
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockController
import com.vitorpamplona.amethyst.commons.ui.navigation.drawer.DrawerSectionsNavigateFirst
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import com.vitorpamplona.amethyst.commons.ui.navigation.tabs.routeTitle
import com.vitorpamplona.amethyst.commons.ui.settings.SettingsCategory
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.desktop.platform.Platform
import com.vitorpamplona.amethyst.desktop.platform.PlatformInfo
import com.vitorpamplona.quartz.utils.Log
import java.awt.Desktop
import java.awt.EventQueue
import java.awt.desktop.QuitResponse
import java.awt.desktop.QuitStrategy

/**
 * The window's navigator, once a logged-in shell exists: [DesktopAppRoot] sets it from inside the
 * navigation host, so the menu bar (which lives outside the shared app) can drive it.
 */
class DesktopNavigator(
    /** The app's OS windows: the main one and the screen windows. */
    val windows: DesktopWindowManager,
) {
    var nav by mutableStateOf<INav?>(null)

    /** The shell's dock, for the panel shortcuts and the Panels menu. */
    var dock by mutableStateOf<DockController?>(null)
    var userPubKeyHex by mutableStateOf<String?>(null)

    /** What the menu bar mirrors the drawer from: the shell's account and the screens it has. */
    var accountViewModel by mutableStateOf<AccountViewModel?>(null)
    var destinations by mutableStateOf<NavDestinations?>(null)

    /**
     * The Settings screen's categories, built inside the shell where its links and platform live,
     * and only when first read (the macOS menu bar; no other platform has one).
     */
    var settingsCatalog by mutableStateOf<Lazy<List<SettingsCategory>>>(lazyOf(emptyList()))

    // The last shortcut run and when it last fired, to tell a held key's auto-repeat from a press.
    internal var lastShortcut: Key? = null
    internal var lastShortcutAtMillis = 0L

    /** The open screens, once the shell runs: the tabs and screen windows the Window menu lists. */
    val stacks: NavBackStacks? get() = (nav as? Nav)?.stacks

    /** Whether a tab or screen window holds each screen, so Cmd/Ctrl+W and +T act on those, not on the dock's columns. */
    val singleScreen: Boolean get() = stacks?.isSingleScreen == true

    /** Closes the focused screen window, or else the composer open over the tabs, or else the active tab. */
    fun closeCurrentScreen() {
        val stacks = stacks ?: return
        val window = windows.focusedScreenWindow
        if (window != null && stacks.windows().any { it.id == window }) {
            stacks.close(window)
        } else if (stacks.model is TabsModel) {
            stacks.back()
        }
    }

    fun go(route: Route) {
        nav?.nav(route)
    }

    /** A top-level destination: switches to it the way the bottom bar does, instead of stacking it. */
    fun goTop(route: Route) {
        nav?.navBottomBar(route)
    }

    /** A destination picked from the drawer, opened the way its drawer row opens it. */
    fun goDrawer(route: () -> Route) {
        nav?.run {
            closeDrawer()
            navDrawer { route() }
        }
    }
}

/**
 * What the menu bar and the keyboard shortcuts do: Cmd+key on macOS, Ctrl+key elsewhere. Everything
 * but quitting needs a logged-in shell.
 */
internal enum class Command(
    val key: Key,
    val shift: Boolean = false,
    val alt: Boolean = false,
    val needsLogin: Boolean = true,
    /** For the dock's focus commands, which column (0-based). */
    val column: Int = -1,
    /** Acts on tabs and screen windows; takes its keys from the dock's columns while each screen has its own. */
    val forScreens: Boolean = false,
    /** Ctrl on every platform, as Ctrl+Tab is everywhere (Cmd+Tab switches apps on macOS). */
    val ctrlEverywhere: Boolean = false,
    /** For the tabs layout's select commands, the tab's place in the strip (0-based), or [LAST_TAB]. */
    val tab: Int? = null,
) {
    NEW_POST(Key.N),
    SETTINGS(Key.Comma),
    QUIT(Key.Q, needsLogin = false),
    HOME(Key.One),
    MESSAGES(Key.Two),
    NOTIFICATIONS(Key.Three),
    SEARCH(Key.F),
    PROFILE(Key.P, shift = true),
    BOOKMARKS(Key.B, shift = true),
    DRAFTS(Key.D, shift = true),

    // The dock's columns, while the dock shows: closing and moving act on the column of the panel
    // last pressed in, and do nothing (leaving the keys to text fields) while none is.
    ADD_COLUMN(Key.T),
    CLOSE_COLUMN(Key.W),

    // Page Up/Down as browsers move tabs: Shift+arrows select words in every text field.
    MOVE_COLUMN_LEFT(Key.PageUp, shift = true),
    MOVE_COLUMN_RIGHT(Key.PageDown, shift = true),
    SAVE_LAYOUT(Key.S, shift = true),

    // The tabs and windows layouts': they take Cmd/Ctrl+T and +W from the dock while those run.
    NEW_TAB(Key.T, forScreens = true),
    CLOSE_TAB(Key.W, forScreens = true),
    REOPEN_CLOSED(Key.T, shift = true, forScreens = true),
    NEXT_TAB(Key.Tab, forScreens = true, ctrlEverywhere = true),
    PREVIOUS_TAB(Key.Tab, shift = true, forScreens = true, ctrlEverywhere = true),

    // The tabs layout's, as a browser's: Cmd/Ctrl+1 to 8 show the tab in that place and +9 the
    // last. They take the digits from the sections (Home, Messages, Notifications) while tabs show.
    SELECT_TAB_1(Key.One, tab = 0),
    SELECT_TAB_2(Key.Two, tab = 1),
    SELECT_TAB_3(Key.Three, tab = 2),
    SELECT_TAB_4(Key.Four, tab = 3),
    SELECT_TAB_5(Key.Five, tab = 4),
    SELECT_TAB_6(Key.Six, tab = 5),
    SELECT_TAB_7(Key.Seven, tab = 6),
    SELECT_TAB_8(Key.Eight, tab = 7),
    SELECT_LAST_TAB(Key.Nine, tab = LAST_TAB),
    FOCUS_COLUMN_1(Key.One, alt = true, column = 0),
    FOCUS_COLUMN_2(Key.Two, alt = true, column = 1),
    FOCUS_COLUMN_3(Key.Three, alt = true, column = 2),
    FOCUS_COLUMN_4(Key.Four, alt = true, column = 3),
    FOCUS_COLUMN_5(Key.Five, alt = true, column = 4),
    FOCUS_COLUMN_6(Key.Six, alt = true, column = 5),
    FOCUS_COLUMN_7(Key.Seven, alt = true, column = 6),
    FOCUS_COLUMN_8(Key.Eight, alt = true, column = 7),
    FOCUS_COLUMN_9(Key.Nine, alt = true, column = 8),

    // The dock's panels, as an IDE's tool windows: Shift with a digit, which the sections (no Shift)
    // and the column focus keys (Alt) leave free.
    TOGGLE_NOTIFICATIONS_PANEL(Key.One, shift = true),
    TOGGLE_ASSISTANT_PANEL(Key.Two, shift = true),
    TOGGLE_DEVICES_PANEL(Key.Three, shift = true),
    HIDE_ALL_PANELS(Key.Backslash, shift = true),
    ;

    val shortcut: KeyShortcut
        get() = if (isMac && !ctrlEverywhere) KeyShortcut(key, meta = true, shift = shift, alt = alt) else KeyShortcut(key, ctrl = true, shift = shift, alt = alt)

    /** The dock's column commands, which only apply while the dock shows. */
    val forDock: Boolean get() = column >= 0 || this in DOCK_COLUMN_COMMANDS
}

/** [Command.tab] for the last tab, however many there are. */
internal const val LAST_TAB = Int.MAX_VALUE

/**
 * The command [key] with these modifiers runs now. A layout's own commands come first while it
 * shows: the tab ones while there are tabs ([tabs]), the screen ones while each screen has its own
 * tab or window ([singleScreen]); the rest otherwise.
 */
internal fun commandFor(
    key: Key,
    shift: Boolean,
    alt: Boolean,
    tabs: Boolean,
    singleScreen: Boolean,
): Command? {
    val matching = Command.entries.filter { it.key == key && it.shift == shift && it.alt == alt }
    return matching.firstOrNull { (it.tab != null && tabs) || (it.forScreens && singleScreen) }
        ?: matching.firstOrNull { it.tab == null && !it.forScreens }
}

/** The place in a strip of [size] tabs that [tab] selects, or null when there is no tab there. */
internal fun tabIndex(
    tab: Int,
    size: Int,
): Int? =
    when {
        size == 0 -> null
        tab == LAST_TAB -> size - 1
        tab < size -> tab
        else -> null
    }

private val PANEL_COMMANDS =
    listOf(
        PanelId.NOTIFICATIONS to Command.TOGGLE_NOTIFICATIONS_PANEL,
        PanelId.ASSISTANT to Command.TOGGLE_ASSISTANT_PANEL,
        PanelId.DEVICES to Command.TOGGLE_DEVICES_PANEL,
    )

private val DOCK_COLUMN_COMMANDS = setOf(Command.ADD_COLUMN, Command.CLOSE_COLUMN, Command.MOVE_COLUMN_LEFT, Command.MOVE_COLUMN_RIGHT, Command.SAVE_LAYOUT)

/** Whether [command] has something to act on now: the dock showing, and a column focused where it needs one. */
private fun DesktopNavigator.dockCan(command: Command): Boolean {
    val dock = dock ?: return false
    if (!dock.drawn) return false
    return when {
        command.column >= 0 -> command.column < dock.shownView.columns.size
        command == Command.CLOSE_COLUMN || command == Command.MOVE_COLUMN_LEFT || command == Command.MOVE_COLUMN_RIGHT -> dock.focused != null
        else -> true
    }
}

/** The tab [tab] selects in the strip ([tabIndex]), or null outside the tabs layout or past its last tab. */
private fun DesktopNavigator.tabAt(tab: Int): NavStackEntry? {
    val strip = (stacks?.model as? TabsModel)?.strip() ?: return null
    return tabIndex(tab, strip.size)?.let(strip::get)
}

/** Shows the tab [tab] selects. From a screen window it shows in the main window, which comes up. */
private fun DesktopNavigator.selectTab(tab: Int) {
    val entry = tabAt(tab) ?: return
    (stacks?.model as? TabsModel)?.activate(entry.id)
    if (windows.focusedScreenWindow != null) windows.showMainWindow()
}

/** [command]'s shortcut, unless another command holds its keys in this layout (the tabs take the sections' digits). */
internal fun DesktopNavigator.shortcutNow(command: Command): KeyShortcut? = command.shortcut.takeIf { commandFor(command.key, command.shift, command.alt, tabs = stacks?.model is TabsModel, singleScreen = singleScreen) == command }

// The real host, not the theming preview: the system menu bar and the Cmd key only exist on a Mac.
private val isMac = PlatformInfo.host == Platform.MACOS

private fun DesktopNavigator.run(
    command: Command,
    onQuit: () -> Unit,
) {
    when (command) {
        Command.NEW_POST -> go(Route.NewShortNote())

        Command.SETTINGS -> go(Route.AllSettings)

        Command.QUIT -> onQuit()

        Command.HOME -> goTop(Route.Home)

        Command.MESSAGES -> goTop(Route.Message)

        Command.NOTIFICATIONS -> goTop(Route.Notification())

        Command.SEARCH -> goTop(Route.Search())

        Command.PROFILE -> userPubKeyHex?.let { go(Route.Profile(it)) }

        Command.BOOKMARKS -> go(Route.Bookmarks)

        Command.DRAFTS -> go(Route.Drafts)

        Command.ADD_COLUMN -> dock?.pickingColumn = true

        Command.CLOSE_COLUMN -> dock?.closeFocusedColumn()

        Command.MOVE_COLUMN_LEFT -> dock?.moveFocusedColumn(-1)

        Command.MOVE_COLUMN_RIGHT -> dock?.moveFocusedColumn(1)

        Command.SAVE_LAYOUT -> dock?.namingLayout = true

        Command.FOCUS_COLUMN_1, Command.FOCUS_COLUMN_2, Command.FOCUS_COLUMN_3,
        Command.FOCUS_COLUMN_4, Command.FOCUS_COLUMN_5, Command.FOCUS_COLUMN_6,
        Command.FOCUS_COLUMN_7, Command.FOCUS_COLUMN_8, Command.FOCUS_COLUMN_9,
        -> dock?.focusColumn(command.column)

        Command.NEW_TAB -> stacks?.open(NavRequest(Route.Search(), forceNew = true))

        Command.CLOSE_TAB -> closeCurrentScreen()

        Command.REOPEN_CLOSED -> (stacks?.model as? SingleScreenModel)?.reopenClosed()

        Command.NEXT_TAB -> (stacks?.model as? TabsModel)?.cycle(1)

        Command.PREVIOUS_TAB -> (stacks?.model as? TabsModel)?.cycle(-1)

        Command.SELECT_TAB_1, Command.SELECT_TAB_2, Command.SELECT_TAB_3,
        Command.SELECT_TAB_4, Command.SELECT_TAB_5, Command.SELECT_TAB_6,
        Command.SELECT_TAB_7, Command.SELECT_TAB_8, Command.SELECT_LAST_TAB,
        -> command.tab?.let(::selectTab)

        Command.TOGGLE_NOTIFICATIONS_PANEL -> dock?.toggle(PanelId.NOTIFICATIONS)

        Command.TOGGLE_ASSISTANT_PANEL -> dock?.toggle(PanelId.ASSISTANT)

        Command.TOGGLE_DEVICES_PANEL -> dock?.toggle(PanelId.DEVICES)

        Command.HIDE_ALL_PANELS -> dock?.toggleHideAll()
    }
}

/**
 * The window's keyboard shortcuts where there is no menu bar to carry them (Linux, Windows): pass it
 * to the window's `onPreviewKeyEvent`. On macOS the menu bar handles them and this does nothing.
 */
fun DesktopNavigator.handleShortcut(
    event: KeyEvent,
    onQuit: () -> Unit,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val primary = if (isMac) event.isMetaPressed && !event.isCtrlPressed else event.isCtrlPressed && !event.isMetaPressed
    if (!primary) return false
    // Cmd/Ctrl+T and +W belong to the tabs and windows while each screen has its own, to the dock's columns otherwise.
    val command = commandFor(event.key, event.isShiftPressed, event.isAltPressed, tabs = stacks?.model is TabsModel, singleScreen = singleScreen) ?: return false
    // On macOS the menu bar runs the rest; the tabs' digits have no menu item, so they come here.
    if (isMac && command.tab == null) return false
    if (command.needsLogin && nav == null) return false
    // A digit past the last tab: nothing to show, and the key stays with whatever has focus.
    if (command.tab != null && tabAt(command.tab) == null) return false
    // Ctrl+Tab cycles the window's tabs while there are two to cycle; with one, or in a layout
    // without tabs, it moves between the screen's own tabs (KeyboardNavigationHost).
    if (command == Command.NEXT_TAB || command == Command.PREVIOUS_TAB) {
        val tabs = stacks?.model as? TabsModel
        if (tabs == null || tabs.strip().size < 2) return false
    }
    // With nothing for it to act on, the key stays with whatever has focus (Ctrl+W in a text field, say).
    if (command.forDock && !dockCan(command)) return false
    // Holding the chord repeats its key-down every few tens of ms: one press, one command (one
    // New Post, not a stack of them). Timed rather than tracked to the key-up, which a focus
    // change can swallow.
    val now = System.currentTimeMillis()
    val repeat = event.key == lastShortcut && now - lastShortcutAtMillis < AUTO_REPEAT_WINDOW_MS
    lastShortcut = event.key
    lastShortcutAtMillis = now
    if (!repeat) run(command, onQuit)
    return true
}

/**
 * The macOS menu bar, at the top of the screen. Linux and Windows get none: Swing would draw it
 * inside the window, in a look neither OS uses (GNOME apps have no menu bar), and everything in it
 * is in the drawer; their shortcuts go through [handleShortcut].
 *
 * Once logged in, each drawer section is a menu ([drawerMenus]), with the settings categories as
 * submenus of System. Settings… and Quit are the app menu's own (see [installAppMenuHandlers]).
 */
@Composable
fun FrameWindowScope.DesktopMenuBar(
    navigator: DesktopNavigator,
    onQuit: () -> Unit,
    /** The main window installs the app menu's handlers; a screen window's menu bar leaves them be. */
    installAppMenu: Boolean = true,
) {
    if (!isMac) return

    if (installAppMenu) {
        DisposableEffect(navigator) {
            installAppMenuHandlers(navigator, onQuit)
            onDispose { removeAppMenuHandlers() }
        }
    }

    val accountViewModel = navigator.accountViewModel
    val drawer =
        if (accountViewModel != null) {
            val hidden by remember(accountViewModel) { accountViewModel.hiddenDrawerItemsFlow() }.collectAsState()
            val destinations = navigator.destinations
            val settings = navigator.settingsCatalog
            remember(accountViewModel, hidden, destinations, settings, navigator) {
                drawerMenus(
                    sections = DrawerSectionsNavigateFirst,
                    hidden = hidden,
                    settings = settings.value,
                    canOpen = { route -> destinations?.has(route) ?: true },
                    resolveRoute = { def -> def.resolveRoute(accountViewModel) },
                    actions = navigator.menuActions(onQuit),
                )
            }
        } else {
            emptyList()
        }

    val singleScreen = navigator.singleScreen

    // While each screen has its own tab or window, Cmd+T and Cmd+W are theirs, not the dock's.
    @Composable
    fun MenuScope.CommandItem(
        label: String,
        command: Command,
    ) = Item(
        label,
        enabled = navigator.nav != null && (!command.forDock || navigator.dockCan(command)),
        shortcut = navigator.shortcutNow(command),
    ) { navigator.run(command, onQuit) }

    MenuBar {
        drawer.forEach { menu -> Menu(stringRes(menu.label)) { MenuEntries(menu.entries, navigator::shortcutNow) } }
        navigator.dock?.let { dock ->
            Menu(stringRes(Res.string.dock_panels)) {
                PANEL_COMMANDS.forEach { (id, command) ->
                    val spec = dock.spec(id) ?: return@forEach
                    CommandItem(stringRes(spec.title), command)
                }
                (navigator.nav as? Nav)?.let { nav ->
                    Item(stringRes(Res.string.dock_pin_screen)) { dock.addColumn(nav.currentRoute) }
                }
                Separator()
                CommandItem(stringRes(Res.string.dock_add_column), Command.ADD_COLUMN)
                CommandItem(stringRes(Res.string.dock_close_column), Command.CLOSE_COLUMN)
                CommandItem(stringRes(Res.string.dock_move_column_left), Command.MOVE_COLUMN_LEFT)
                CommandItem(stringRes(Res.string.dock_move_column_right), Command.MOVE_COLUMN_RIGHT)
                Command.entries.filter { it.column >= 0 }.forEach { command ->
                    CommandItem(stringRes(Res.string.dock_focus_column, command.column + 1), command)
                }
                Separator()
                CommandItem(stringRes(if (dock.allHidden) Res.string.dock_show_all else Res.string.dock_hide_all), Command.HIDE_ALL_PANELS)
                val saved by dock.savedLayouts.collectAsState()
                Menu(stringRes(Res.string.dock_layouts)) {
                    saved.keys.sorted().forEach { name -> Item(name) { dock.restoreLayout(name) } }
                    if (saved.isNotEmpty()) Separator()
                    CommandItem(stringRes(Res.string.dock_save_layout), Command.SAVE_LAYOUT)
                    saved.keys.sorted().forEach { name -> Item(stringRes(Res.string.dock_forget_layout, name)) { dock.forgetLayout(name) } }
                }
                Item(stringRes(Res.string.dock_reset_layout)) { dock.reset() }
            }
        }
        Menu(stringRes(Res.string.desktop_menu_window)) {
            Item(stringRes(Res.string.desktop_menu_minimize), shortcut = KeyShortcut(Key.M, meta = true)) { window.isMinimized = true }
            Item(stringRes(Res.string.desktop_menu_zoom)) {
                window.placement = if (window.placement == WindowPlacement.Maximized) WindowPlacement.Floating else WindowPlacement.Maximized
            }
            if (singleScreen) ScreenWindowItems(navigator, onQuit)
        }
        Menu(stringRes(Res.string.desktop_menu_help)) {
            Item(stringRes(Res.string.desktop_menu_website)) { DesktopBrowser.open(PROJECT_URL) }
            Item(stringRes(Res.string.desktop_menu_report_issue)) { DesktopBrowser.open("$PROJECT_URL/issues") }
        }
    }
}

/** Renders a menu's [entries], submenus included, each command with its shortcut as [shortcutOf] gives it now. */
@Composable
private fun MenuScope.MenuEntries(
    entries: List<MenuEntry>,
    shortcutOf: (Command) -> KeyShortcut?,
) {
    entries.forEach { entry ->
        when (entry) {
            is MenuEntry.Action -> Item(stringRes(entry.label), shortcut = entry.command?.let(shortcutOf), onClick = entry.onClick)
            is MenuEntry.Submenu -> Menu(stringRes(entry.label)) { MenuEntries(entry.entries, shortcutOf) }
            MenuEntry.Separator -> Separator()
        }
    }
}

private fun DesktopNavigator.menuActions(onQuit: () -> Unit) =
    object : DrawerMenuActions {
        override fun openItem(route: () -> Route) = goDrawer(route)

        override fun run(command: Command) = this@menuActions.run(command, onQuit)

        override fun open(route: Route) = go(route)
    }

/**
 * The app menu (the one under the app's name) is AppKit's, not Swing's: its Settings… item stays
 * greyed out until a handler is set, and its Quit (Cmd+Q, and the dock's Quit) ends the JVM with
 * `System.exit` unless told otherwise. A quit handler sends it to [onQuit], which quits the way
 * the updater does; closing the windows is only the fallback where no handler can be set.
 */
private fun installAppMenuHandlers(
    navigator: DesktopNavigator,
    onQuit: () -> Unit,
) {
    try {
        if (!Desktop.isDesktopSupported()) return
        val desktop = Desktop.getDesktop()
        if (desktop.isSupported(Desktop.Action.APP_PREFERENCES)) {
            desktop.setPreferencesHandler { navigator.run(Command.SETTINGS, onQuit) }
        }
        if (desktop.isSupported(Desktop.Action.APP_QUIT_STRATEGY)) {
            desktop.setQuitStrategy(QuitStrategy.CLOSE_ALL_WINDOWS)
        }
        // Cmd+Q and the Dock's Quit mean quit. Left to the strategy above they would reach the
        // window as a plain close, which keeps the app in the tray while a NIP-46 signer runs. The
        // response is held (MacQuitResponse): macOS waits, a logout included, while the app quits
        // its own way and the process ending answers it, or until the app declines (Keep printing).
        if (desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)) {
            desktop.setQuitHandler { _, response ->
                MacQuitResponse.hold(response)
                EventQueue.invokeLater(onQuit)
            }
        }
    } catch (e: Exception) {
        Log.w("DesktopMenuBar", "Could not set up the app menu", e)
    }
}

/**
 * The macOS quit request the app is answering. AppKit waits for an answer, and a later Cmd+Q or a
 * logout stalls behind one left pending, so the app cancels it whenever it decides not to quit
 * (the still-printing question answered with Keep printing, or dismissed). Quitting needs no
 * answer: the process ending is one.
 */
object MacQuitResponse {
    private var pending: QuitResponse? = null

    @Synchronized
    fun hold(response: QuitResponse) {
        pending?.cancelQuit()
        pending = response
    }

    /** The app is not quitting after all: tells macOS so, if it asked. */
    @Synchronized
    fun declined() {
        pending?.cancelQuit()
        pending = null
    }
}

private fun removeAppMenuHandlers() {
    try {
        if (!Desktop.isDesktopSupported()) return
        val desktop = Desktop.getDesktop()
        if (desktop.isSupported(Desktop.Action.APP_PREFERENCES)) desktop.setPreferencesHandler(null)
        if (desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)) desktop.setQuitHandler(null)
    } catch (e: Exception) {
        Log.w("DesktopMenuBar", "Could not reset the app menu", e)
    }
}

private const val AUTO_REPEAT_WINDOW_MS = 700L

private const val PROJECT_URL = "https://github.com/vitorpamplona/amethyst"

/**
 * The Window menu's part for the tabs and windows layouts: the tab and window commands, the main
 * window, and every open screen window, a click raising it.
 */
@Composable
private fun MenuScope.ScreenWindowItems(
    navigator: DesktopNavigator,
    onQuit: () -> Unit,
) {
    val screens = navigator.stacks?.model as? SingleScreenModel ?: return
    val accountViewModel = navigator.accountViewModel ?: return
    val tabsModel = screens as? TabsModel
    val tabs = tabsModel != null
    Separator()
    Item(stringRes(Res.string.navigation_new_tab), shortcut = Command.NEW_TAB.shortcut) { navigator.run(Command.NEW_TAB, onQuit) }
    Item(stringRes(Res.string.navigation_close_tab), shortcut = Command.CLOSE_TAB.shortcut) { navigator.run(Command.CLOSE_TAB, onQuit) }
    Item(
        stringRes(if (tabs) Res.string.navigation_reopen_closed else Res.string.navigation_window_menu_reopen),
        enabled = screens.canReopen,
        shortcut = Command.REOPEN_CLOSED.shortcut,
    ) { navigator.run(Command.REOPEN_CLOSED, onQuit) }
    if (tabsModel != null) {
        // With one tab there is nothing to cycle, and Ctrl+Tab goes to the screen's own tabs.
        val cycles = tabsModel.strip().size >= 2
        Item(stringRes(Res.string.navigation_next_tab), enabled = cycles, shortcut = Command.NEXT_TAB.shortcut.takeIf { cycles }) { navigator.run(Command.NEXT_TAB, onQuit) }
        Item(stringRes(Res.string.navigation_previous_tab), enabled = cycles, shortcut = Command.PREVIOUS_TAB.shortcut.takeIf { cycles }) { navigator.run(Command.PREVIOUS_TAB, onQuit) }
    }
    val focused = navigator.windows.focusedScreenWindow
    if (focused != null && tabsModel != null && tabsModel.windows().any { it.id == focused }) {
        Item(stringRes(Res.string.navigation_window_menu_to_tab)) { tabsModel.setDetached(focused, false) }
    }
    Separator()
    Item(stringRes(Res.string.navigation_window_menu_show_main)) { navigator.windows.showMainWindow() }
    Item(stringRes(Res.string.navigation_window_menu_bring_all)) { navigator.windows.bringAllToFront() }
    val windows = screens.windows()
    if (windows.isNotEmpty()) {
        Item(stringRes(Res.string.navigation_window_menu_close_all)) { windows.forEach { screens.close(it.id) } }
        Separator()
        windows.forEach { entry ->
            Item(routeTitle(entry.route, accountViewModel)) { screens.activate(entry.id) }
        }
    }
}
