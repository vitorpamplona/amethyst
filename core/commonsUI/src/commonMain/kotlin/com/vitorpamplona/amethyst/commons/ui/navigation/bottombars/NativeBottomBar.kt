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
package com.vitorpamplona.amethyst.commons.ui.navigation.bottombars

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomAppBarDefaults.windowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.favorites.FavoriteApp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.BottomBarEntry
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.navigation.host.canOpen
import com.vitorpamplona.amethyst.commons.ui.navigation.tabs.routeTitle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A phone bottom bar the platform draws itself (iOS 26's Liquid Glass pill), in place of the
 * Compose one, when the user turns it on (`UiSettings.nativeBottomBar`). [AppBottomBar] still decides when the bar shows (tab roots, keyboard closed, a
 * phone-sized window) and resolves the user's tabs, and its slot still takes the bar's room, so
 * the scaffold lays out the content and the floating button around it and slides it away on scroll.
 *
 * The platform draws ONE bar for the whole app, not one per screen: every tab is a screen with a
 * scaffold of its own, and a bar per screen vanished and came back on each tab switch, where a
 * native tab bar stays put and only moves its selection. So each slot only reports to it ([show],
 * [place], [hide]) and the platform draws the one on screen.
 */
interface NativeBottomBar {
    /** The slot's height, above the home indicator: the bar and the room around it. */
    val height: Dp

    /** Whether a screen's slot is drawing it now: the scaffold then lays the floating button beside it. */
    val isActive: Boolean

    /** [owner]'s slot shows [tabs]. */
    fun show(
        owner: Any,
        tabs: List<NativeBarTab>,
        onClick: (Route) -> Unit,
    )

    /** Where [owner]'s slot is in the window now, its scroll slide included. */
    fun place(
        owner: Any,
        bounds: Rect,
    )

    /** [owner]'s slot left the screen. */
    fun hide(owner: Any)
}

/** One tab as the Compose bar would draw it: its mark, whether it is the screen shown, and its new-items dot. */
@Immutable
class NativeBarTab(
    val route: Route,
    val label: String,
    val symbol: MaterialSymbol,
    /** Drawn instead of [symbol] when set: a mark that is not a Material Symbol (the wallet). */
    val imageVector: ImageVector?,
    val selected: Boolean,
    val hasNewItems: Boolean,
    /**
     * For a tab that is not a glyph (a pinned favorite's favicon, a pinned chat's avatar): the very
     * icon the Compose bar draws, for the platform to capture as a full-color image. Null for the
     * built-in tabs, whose [symbol] (or [imageVector]) the platform tints itself.
     */
    val icon: (@Composable (selected: Boolean) -> Unit)? = null,
)

/** [entry] as the Compose bar would draw it, or null when it can't open here. */
@Composable
private fun rememberNativeBarTab(
    entry: BottomBarEntry,
    favoritesById: Map<String, FavoriteApp>,
    selectedRoute: Route?,
    accountViewModel: AccountViewModel,
): NativeBarTab? {
    val def = (entry as? BottomBarEntry.BuiltIn)?.let { NavBarCatalog[it.item] }
    if (def != null) {
        val route = remember(def, accountViewModel) { def.resolveRoute(accountViewModel) }
        if (!canOpen(route)) return null
        val hasNewItems by (accountViewModel.hasNewItems[route] ?: NoNewItems).collectAsStateWithLifecycle()
        return NativeBarTab(
            route = route,
            label = stringRes(def.labelRes),
            symbol = def.icon,
            imageVector = def.imageVector,
            selected = route == selectedRoute,
            hasNewItems = hasNewItems,
        )
    }
    val slot = rememberBottomBarSlot(entry, favoritesById, accountViewModel) ?: return null
    return NativeBarTab(
        route = slot.route,
        label = routeTitle(slot.route, accountViewModel),
        symbol = MaterialSymbols.Language,
        imageVector = null,
        selected = slot.route == selectedRoute,
        hasNewItems = false,
        icon = slot.icon,
    )
}

/** Null draws the Compose bar; a platform that draws its own provides it. */
val LocalNativeBottomBar = staticCompositionLocalOf<NativeBottomBar?> { null }

private val NoNewItems = MutableStateFlow(false)

/**
 * The bar's slot when [native] draws it: an empty box of the bar's height that reports the user's
 * tabs, in their saved order, and where it is. Built-in tabs go as glyphs; pinned favorites and
 * chats go with the icon the Compose bar draws for them (favicon, avatar).
 */
@Composable
internal fun RenderNativeBottomMenu(
    native: NativeBottomBar,
    items: List<BottomBarEntry>,
    favorites: List<FavoriteApp>,
    selectedRoute: Route?,
    accountViewModel: AccountViewModel,
    onClick: (Route) -> Unit,
) {
    val favoritesById = remember(favorites) { favorites.associateBy { it.id } }
    // One composable per tab, with ordinary returns: a `return@key` out of `key { }` here compiled
    // to a JVM method named "<anonymous>", which the JVM refuses to load (Android, desktop).
    val tabs = items.mapNotNull { entry -> key(entry) { rememberNativeBarTab(entry, favoritesById, selectedRoute, accountViewModel) } }
    val owner = remember { Any() }
    SideEffect { native.show(owner, tabs, onClick) }
    DisposableEffect(native, owner) { onDispose { native.hide(owner) } }
    Box(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(windowInsets)
            .consumeWindowInsets(windowInsets)
            .height(native.height)
            // positionInWindow includes the scaffold's slide (a graphicsLayer translation), and a
            // change of it calls this again: the bar follows the slot as it hides and comes back.
            .onGloballyPositioned { native.place(owner, Rect(it.positionInWindow(), it.size.toSize())) },
    )
}

/**
 * Which of the slots (their [bounds] in the window, null before one is placed) the platform draws:
 * the one most on screen, the newest of those on a tie. Two screens' slots are up at once while a
 * screen slides in or out, and the one being shown is the one inside the window. Null when none is.
 */
fun onScreenSlotIndex(
    bounds: List<Rect?>,
    windowWidth: Float,
): Int? {
    var best: Int? = null
    var bestWidth = 0f
    bounds.forEachIndexed { i, r ->
        if (r == null) return@forEachIndexed
        val width = (minOf(r.right, windowWidth) - maxOf(r.left, 0f)).coerceAtLeast(0f)
        if (width > 0f && width >= bestWidth) {
            best = i
            bestWidth = width
        }
    }
    return best
}

/**
 * How much of a slot at [bounds] is still above the window's bottom, 0 to 1: the scaffold slides
 * the bar out on scroll, and a platform-drawn bar fades with it as the floating button does.
 */
fun slotVisibleFraction(
    bounds: Rect,
    windowHeight: Float,
): Float = if (bounds.height <= 0f) 0f else ((windowHeight - bounds.top) / bounds.height).coerceIn(0f, 1f)
