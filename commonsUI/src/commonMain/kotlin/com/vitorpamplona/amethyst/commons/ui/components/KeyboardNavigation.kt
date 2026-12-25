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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

/**
 * Keyboard navigation for the screens below a [KeyboardNavigationHost], as a browser does it:
 *
 * - Up / Down arrows scroll the list in view by a line, Page Up / Page Down by a screen, and
 *   Home / End (with or without Ctrl) jump to its top and bottom.
 * - J / K bring the next / previous post to the top of the feed, as feed readers do. A post
 *   longer than the screen goes a page at a time, so none of it is skipped; a column or a chat,
 *   which has no posts to step between, goes by a line.
 * - Ctrl+Tab / Ctrl+Shift+Tab, and Ctrl+Page Down / Ctrl+Page Up, move to the screen's next and
 *   previous tab.
 *
 * A list takes part by carrying [keyboardScrollable], a tab pager [keyboardTabs]. With several
 * on screen (the dock's columns, a list inside a list), the keys go to the innermost one under
 * the mouse, or to the largest one in view when the mouse is elsewhere (or there is none, on a
 * phone with a keyboard). Off-screen pages of a pager and screens under the one in view take no
 * keys: they have no area in view.
 *
 * The host is a focus target that takes the focus on start and again on a press while nothing in
 * it has the focus, so the keys reach it with no field focused. A focused text field keeps its
 * own keys (its cursor moves); whatever it leaves unhandled bubbles up to the host. J and K are
 * letters, which a text field types without consuming their key presses on every platform, so they
 * step only while no text field takes input; Esc in a field gives the keys back to the feed.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun KeyboardNavigationHost(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val navigator = remember { KeyboardNavigator(FocusRequester()) }
    val focusRequester = navigator.focusRequester

    LaunchedEffect(navigator) { focusRequester.requestFocus() }

    // Every text field below starts its input session through here: while one is open, letters
    // are being typed. Interceptors chain, so a host inside this one (a desktop screen window's)
    // passes its fields' sessions on to this one too: only the host nearest the field counts it.
    val textInput =
        remember(navigator) {
            PlatformTextInputInterceptor { request, nextHandler ->
                if (currentCoroutineContext()[CountedTextInput] != null) {
                    nextHandler.startInputMethod(request)
                }
                navigator.textInputSessions++
                try {
                    withContext(COUNTED_TEXT_INPUT) { nextHandler.startInputMethod(request) }
                } finally {
                    navigator.textInputSessions--
                }
            }
        }

    CompositionLocalProvider(LocalKeyboardNavigator provides navigator) {
        InterceptPlatformTextInput(textInput) {
            Box(
                modifier =
                    modifier
                        .onGloballyPositioned { navigator.hostCoordinates = it }
                        .pointerInput(navigator) {
                            awaitPointerEventScope {
                                while (true) {
                                    // The initial pass sees every event before the screens do, and consumes none.
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val changes = event.changes
                                    if (changes.isNotEmpty()) navigator.pointer = changes[0].position
                                    if (event.type == PointerEventType.Press && !navigator.hasFocus) {
                                        focusRequester.requestFocus()
                                    }
                                }
                            }
                        }.onKeyEvent(navigator::onKeyEvent)
                        .focusRequester(focusRequester)
                        .onFocusChanged { navigator.hasFocus = it.hasFocus }
                        .focusTarget(),
                propagateMinConstraints = true,
            ) {
                content()
            }
        }
    }
}

/**
 * Lets the arrows, Page Up/Down and Home/End scroll this list (see [KeyboardNavigationHost]).
 * [onScroll] runs on every key that scrolls it: Home and End jump in one step, which
 * `state.isScrollInProgress` is never seen reporting. Pass a remembered lambda.
 */
fun Modifier.keyboardScrollable(
    state: LazyListState,
    onScroll: (() -> Unit)? = null,
): Modifier = this then KeyboardScrollElement(LazyListScrollAdapter(state, onScroll))

/** Lets the arrows, Page Up/Down and Home/End scroll this grid (see [KeyboardNavigationHost]). */
fun Modifier.keyboardScrollable(state: LazyGridState): Modifier = this then KeyboardScrollElement(LazyGridScrollAdapter(state))

/**
 * Lets the arrows, Page Up/Down and Home/End scroll this column. Place it before the
 * `verticalScroll(state, reverseScrolling)` it goes with, and pass the same [reverseScrolling].
 */
fun Modifier.keyboardScrollable(
    state: ScrollState,
    reverseScrolling: Boolean = false,
): Modifier = this then KeyboardScrollElement(ScrollStateAdapter(state, reverseScrolling))

/**
 * [verticalScroll] that the arrows, Page Up/Down and Home/End scroll too: use it in place of
 * `verticalScroll` for a column a reader may want to page through.
 */
fun Modifier.keyboardVerticalScroll(
    state: ScrollState,
    enabled: Boolean = true,
    flingBehavior: FlingBehavior? = null,
    reverseScrolling: Boolean = false,
): Modifier =
    (if (enabled) keyboardScrollable(state, reverseScrolling) else this)
        .verticalScroll(state, enabled, flingBehavior, reverseScrolling)

/** Lets Ctrl+Tab and Ctrl+Page Up/Down move between this pager's tabs (see [KeyboardNavigationHost]). */
fun Modifier.keyboardTabs(state: PagerState): Modifier = this then KeyboardTabsElement(PagerTabsAdapter(state))

/**
 * Lets Ctrl+Tab and Ctrl+Page Up/Down move between tabs that are an index rather than a pager's
 * pages: [selected] of [count], changed through [onSelect]. Put it on the screen's content, under
 * the tab row, so the keys follow the screen the mouse is on.
 */
fun Modifier.keyboardTabs(
    selected: Int,
    count: Int,
    onSelect: (Int) -> Unit,
): Modifier = this then KeyboardTabsElement(IndexTabsAdapter(selected, count, onSelect))

/** Marks a text input session that a [KeyboardNavigationHost] already counts. */
private class CountedTextInput : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<CountedTextInput>
}

private val COUNTED_TEXT_INPUT = CountedTextInput()

internal val LocalKeyboardNavigator = staticCompositionLocalOf<KeyboardNavigator?> { null }

/** How far an arrow press scrolls, and a J / K press in a column or a chat, which have no posts to step between. */
private val LINE_STEP = 64.dp

/** How far from the top an item may start and still count as the one at the top (rounding). */
private const val ITEM_SLOP_PX = 2f

/** What a Page Up/Down leaves in view of the screen it scrolls away from, to keep the reader's place. */
private val PAGE_OVERLAP = 48.dp

private const val SCROLL_ANIMATION_MS = 160

internal class KeyboardNavigator(
    val focusRequester: FocusRequester,
) {
    var hostCoordinates: LayoutCoordinates? = null
    var hasFocus = false

    /** How many text fields have an input session open; while any does, letters are typing. */
    var textInputSessions = 0

    /** The last pointer position, in the host's coordinates; [Offset.Unspecified] before the first. */
    var pointer: Offset = Offset.Unspecified

    val scrollTargets = mutableListOf<KeyboardScrollNode>()
    val tabTargets = mutableListOf<KeyboardTabsNode>()

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        if (event.isAltPressed || event.isMetaPressed) return false
        val ctrl = event.isCtrlPressed
        val shift = event.isShiftPressed

        if (ctrl) {
            return when (event.key) {
                Key.Tab -> cycleTabs(if (shift) -1 else 1)
                Key.PageDown -> !shift && cycleTabs(1)
                Key.PageUp -> !shift && cycleTabs(-1)
                Key.MoveHome -> !shift && scroll(down = false) { it.toTop() }
                Key.MoveEnd -> !shift && scroll(down = true) { it.toBottom() }
                else -> false
            }
        }
        if (shift) return false

        if (event.key == Key.Escape) return leaveTextField()

        return when (event.key) {
            Key.DirectionDown -> scroll(down = true) { it.scrollLine(down = true) }

            Key.DirectionUp -> scroll(down = false) { it.scrollLine(down = false) }

            // As feed readers do: J and K step to the next and the previous post.
            Key.J -> textInputSessions == 0 && scroll(down = true) { it.step(down = true) }

            Key.K -> textInputSessions == 0 && scroll(down = false) { it.step(down = false) }

            Key.PageDown -> scroll(down = true) { it.scrollDown(it.pageSize()) }

            Key.PageUp -> scroll(down = false) { it.scrollDown(-it.pageSize()) }

            Key.MoveHome -> scroll(down = false) { it.toTop() }

            Key.MoveEnd -> scroll(down = true) { it.toBottom() }

            else -> false
        }
    }

    /** Esc in a text field that left it unhandled: the focus goes back to the host, and with it J and K. */
    private fun leaveTextField(): Boolean {
        if (textInputSessions == 0) return false
        focusRequester.requestFocus()
        return true
    }

    /**
     * Runs [action] on the list the keys are for, moving its content [down] or up the screen. Under
     * the pointer that is the innermost list that can still move that way: one at its end hands
     * the keys to the list around it, as a browser does. With the pointer on no list, or only on
     * lists that fit their content (a navigation rail, a short column), it is the largest list in
     * view that scrolls.
     */
    private inline fun scroll(
        down: Boolean,
        action: (KeyboardScrollNode) -> Unit,
    ): Boolean {
        val scrollable = inView(scrollTargets) { it.coordinates() }.filter { it.first.canScroll() }
        if (scrollable.isEmpty()) return false
        val pointer = pointer
        val underPointer = if (pointer.isSpecified) scrollable.filter { it.second.contains(pointer) } else emptyList()
        val target =
            if (underPointer.isNotEmpty()) {
                underPointer.sortedBy { it.second.area }.firstOrNull { it.first.canMove(down) }?.first
            } else {
                scrollable.maxBy { it.second.area }.first.takeIf { it.canMove(down) }
            } ?: return false
        action(target)
        return true
    }

    /** The innermost tabs under the pointer, or else the largest tabs in view. */
    private fun cycleTabs(direction: Int): Boolean {
        val inView = inView(tabTargets) { it.coordinates() }
        if (inView.isEmpty()) return false
        val pointer = pointer
        val target = (if (pointer.isSpecified) inView.filter { it.second.contains(pointer) }.minByOrNull { it.second.area } else null) ?: inView.maxBy { it.second.area }
        return target.first.cycle(direction)
    }

    /**
     * The targets with an area in view and that area, in the host's coordinates. A pager's other
     * pages and a screen scrolled or slid out of the window have none.
     */
    private inline fun <T> inView(
        targets: List<T>,
        coordinatesOf: (T) -> LayoutCoordinates?,
    ): List<Pair<T, Rect>> {
        val host = hostCoordinates?.takeIf { it.isAttached } ?: return emptyList()
        val hostRoot = host.findRootCoordinates()
        val hostRect = Rect(0f, 0f, host.size.width.toFloat(), host.size.height.toFloat())
        return targets.mapNotNull { target ->
            visibleBounds(host, hostRoot, hostRect, coordinatesOf(target))?.takeIf { it.area > 0f }?.let { target to it }
        }
    }

    private val Rect.area get() = if (isEmpty) 0f else width * height

    private fun visibleBounds(
        host: LayoutCoordinates,
        hostRoot: LayoutCoordinates,
        hostRect: Rect,
        coordinates: LayoutCoordinates?,
    ): Rect? {
        if (coordinates == null || !coordinates.isAttached) return null
        // A dialog's or a popup's list is in a hierarchy of its own, which takes its keys there.
        if (coordinates.findRootCoordinates() !== hostRoot) return null
        // Clipped to the host too: a list scrolled off the window is not in view.
        return host.localBoundingBoxOf(coordinates, clipBounds = true).intersect(hostRect)
    }
}

/** How [KeyboardScrollNode] reads and moves one kind of scrolling container. */
internal interface ScrollAdapter {
    val state: ScrollableState

    /** True when a positive scroll moves the content up the screen, as in a chat's reversed list. */
    val reversed: Boolean

    /** The height of the content in view, without the padding the bars cover; [viewportHeight] as a fallback. */
    fun visibleHeight(viewportHeight: Int): Int = viewportHeight

    /**
     * The items in view, in list order, with where each starts below the top of the content (the
     * bars' padding is above 0, so an item under the top bar starts below 0). Null where the arrows
     * step by a line instead: a column has no items, and a chat's reversed list reads bottom up.
     */
    fun itemStarts(): List<ItemStart>? = null

    /** Brings the item at [index] to the top of the content; only called where [itemStarts] gives items. */
    suspend fun animateToItem(index: Int) {}

    suspend fun toStart()

    suspend fun toEnd()

    /** A key is about to scroll it. */
    fun onKeyScroll() {}
}

internal class ItemStart(
    val index: Int,
    val offset: Int,
)

private class LazyListScrollAdapter(
    override val state: LazyListState,
    private val onScroll: (() -> Unit)?,
) : ScrollAdapter {
    override fun onKeyScroll() {
        onScroll?.invoke()
    }

    override val reversed get() = state.layoutInfo.reverseLayout

    override fun visibleHeight(viewportHeight: Int): Int {
        val info = state.layoutInfo
        return (info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding).takeIf { it > 0 } ?: viewportHeight
    }

    override fun itemStarts(): List<ItemStart>? {
        val info = state.layoutInfo
        if (info.reverseLayout) return null
        return info.visibleItemsInfo.map { ItemStart(it.index, it.offset) }
    }

    override suspend fun animateToItem(index: Int) = state.animateScrollToItem(index)

    override suspend fun toStart() = state.scrollToItem(0)

    override suspend fun toEnd() {
        val count = state.layoutInfo.totalItemsCount
        if (count > 0) state.scrollToItem(count - 1)
        // The last item may be taller than the screen: to its end too.
        state.scrollBy(Float.MAX_VALUE / 2)
    }

    override fun equals(other: Any?) = other is LazyListScrollAdapter && other.state === state && other.onScroll === onScroll

    override fun hashCode() = state.hashCode()
}

private class LazyGridScrollAdapter(
    override val state: LazyGridState,
) : ScrollAdapter {
    override val reversed get() = state.layoutInfo.reverseLayout

    override fun visibleHeight(viewportHeight: Int): Int {
        val info = state.layoutInfo
        return (info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding).takeIf { it > 0 } ?: viewportHeight
    }

    // A row's cells start at the same height, so stepping to the next start steps a row.
    override fun itemStarts(): List<ItemStart>? {
        val info = state.layoutInfo
        if (info.reverseLayout) return null
        return info.visibleItemsInfo.map { ItemStart(it.index, it.offset.y) }
    }

    override suspend fun animateToItem(index: Int) = state.animateScrollToItem(index)

    override suspend fun toStart() = state.scrollToItem(0)

    override suspend fun toEnd() {
        val count = state.layoutInfo.totalItemsCount
        if (count > 0) state.scrollToItem(count - 1)
        state.scrollBy(Float.MAX_VALUE / 2)
    }

    override fun equals(other: Any?) = other is LazyGridScrollAdapter && other.state === state

    override fun hashCode() = state.hashCode()
}

private class ScrollStateAdapter(
    override val state: ScrollState,
    override val reversed: Boolean,
) : ScrollAdapter {
    override suspend fun toStart() {
        state.animateScrollTo(0)
    }

    override suspend fun toEnd() {
        state.animateScrollTo(state.maxValue)
    }

    override fun equals(other: Any?) = other is ScrollStateAdapter && other.state === state && other.reversed == reversed

    override fun hashCode() = state.hashCode() * 31 + reversed.hashCode()
}

private class KeyboardScrollElement(
    val adapter: ScrollAdapter,
) : ModifierNodeElement<KeyboardScrollNode>() {
    override fun create() = KeyboardScrollNode(adapter)

    override fun update(node: KeyboardScrollNode) {
        node.adapter = adapter
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "keyboardScrollable"
    }

    override fun equals(other: Any?) = other is KeyboardScrollElement && other.adapter == adapter

    override fun hashCode() = adapter.hashCode()
}

/**
 * Where a node is, read when a key asks for it rather than kept up to date on every layout: a list
 * in a feed item or a pager page moves on every frame of a scroll or a swipe, and a position
 * callback would run for each of them on every frame.
 */
private fun Modifier.Node.layoutCoordinatesOrNull(): LayoutCoordinates? {
    if (!isAttached) return null
    return try {
        requireLayoutCoordinates()
    } catch (_: IllegalStateException) {
        // Mid-detach: no coordinates yet or any more.
        null
    }
}

internal class KeyboardScrollNode(
    var adapter: ScrollAdapter,
) : Modifier.Node(),
    CompositionLocalConsumerModifierNode {
    private var navigator: KeyboardNavigator? = null

    fun coordinates(): LayoutCoordinates? = layoutCoordinatesOrNull()

    private fun density() = currentValueOf(LocalDensity)

    // A press while the last one still animates adds to what is left of it, so holding the key
    // scrolls steadily instead of restarting the animation from zero on every repeat.
    private var remaining = 0f
    private var generation = 0
    private var job: Job? = null

    override fun onAttach() {
        navigator = currentValueOf(LocalKeyboardNavigator)?.also { it.scrollTargets.add(this) }
    }

    override fun onDetach() {
        navigator?.scrollTargets?.remove(this)
        navigator = null
        job = null
        remaining = 0f
    }

    fun pageSize(): Float {
        val viewport = coordinates()?.size?.height ?: 0
        val visible = adapter.visibleHeight(viewport)
        val overlap = with(density()) { PAGE_OVERLAP.toPx() }
        return (visible - overlap).coerceAtLeast(visible / 2f)
    }

    /** Whether it has anything to scroll at all: a column that fits its content has not. */
    fun canScroll(): Boolean = isAttached && (adapter.state.canScrollForward || adapter.state.canScrollBackward)

    /** Whether the content can still move [down] the list (up the screen), or back up it. */
    fun canMove(down: Boolean): Boolean {
        if (!isAttached) return false
        val forward = down != adapter.reversed
        return if (forward) adapter.state.canScrollForward else adapter.state.canScrollBackward
    }

    /** Scrolls the content up the screen by [screenDelta] pixels (down the list); negative goes back. */
    fun scrollDown(screenDelta: Float) {
        if (!isAttached) return
        val delta = if (adapter.reversed) -screenDelta else screenDelta
        val state = adapter.state
        if (delta > 0 && !state.canScrollForward) return
        if (delta < 0 && !state.canScrollBackward) return

        adapter.onKeyScroll()
        val myGeneration = ++generation
        val total = remaining + delta
        remaining = total
        job?.cancel()
        job =
            coroutineScope.launch {
                try {
                    state.scroll {
                        var done = 0f
                        var blocked = false
                        animate(0f, total, animationSpec = tween(SCROLL_ANIMATION_MS, easing = FastOutSlowInEasing)) { value, _ ->
                            if (blocked) return@animate
                            val step = value - done
                            val consumed = scrollBy(step)
                            done = value
                            if (myGeneration == generation) remaining = total - done
                            // The end of the list: nothing more to scroll, and nothing to carry over.
                            // A list's rounding leaves a fraction of a step unconsumed mid-way too, so
                            // only a list that can go no further stops the animation.
                            val atEnd = if (step > 0) !state.canScrollForward else !state.canScrollBackward
                            if (abs(consumed - step) > 0.5f && atEnd) {
                                blocked = true
                                if (myGeneration == generation) remaining = 0f
                            }
                        }
                    }
                } finally {
                    if (myGeneration == generation) remaining = 0f
                }
            }
    }

    /** An arrow press: a line down the list, or back up it. */
    fun scrollLine(down: Boolean) {
        if (!isAttached) return
        val line = with(density()) { LINE_STEP.toPx() }
        scrollDown(if (down) line else -line)
    }

    /**
     * A J or K press: brings the next post (or the previous one) to the top of the feed. A post
     * longer than the screen is read a page at a time instead, so no part of it is skipped; a
     * column or a chat steps by a line.
     */
    fun step(down: Boolean) {
        if (!isAttached) return
        val items = adapter.itemStarts()
        if (items == null) {
            scrollLine(down)
            return
        }
        val page = pageSize()
        // Where each item will start once what is left of the last press has scrolled: pressed
        // again mid-way, the step goes on from the post it is going to.
        if (down) {
            val next = items.firstOrNull { it.offset - remaining > ITEM_SLOP_PX }
            val delta = next?.let { it.offset - remaining }
            scrollDown(if (delta == null || delta > page) page else delta)
        } else {
            val previous = items.lastOrNull { it.offset - remaining < -ITEM_SLOP_PX }
            if (previous != null) {
                scrollDown(maxOf(previous.offset - remaining, -page))
            } else {
                // The post above is not laid out: it is wholly above the screen.
                val first = items.firstOrNull() ?: return
                if (first.index > 0) jumpTo(first.index - 1)
            }
        }
    }

    private fun jumpTo(index: Int) {
        adapter.onKeyScroll()
        ++generation
        remaining = 0f
        job?.cancel()
        job = coroutineScope.launch { adapter.animateToItem(index) }
    }

    fun toTop() = jump(toEnd = adapter.reversed)

    fun toBottom() = jump(toEnd = !adapter.reversed)

    private fun jump(toEnd: Boolean) {
        if (!isAttached) return
        adapter.onKeyScroll()
        ++generation
        remaining = 0f
        job?.cancel()
        job = coroutineScope.launch { if (toEnd) adapter.toEnd() else adapter.toStart() }
    }
}

/** How [KeyboardTabsNode] reads and changes one kind of tabs. */
internal interface TabsAdapter {
    val count: Int

    /** The tab in view, or the one it is moving to while it animates. */
    val current: Int

    fun select(
        scope: CoroutineScope,
        index: Int,
    )
}

private class PagerTabsAdapter(
    val state: PagerState,
) : TabsAdapter {
    override val count get() = state.pageCount

    // Pressed again mid-animation: on from the tab it is going to, not the one it is leaving.
    override val current get() = if (state.isScrollInProgress) state.targetPage else state.currentPage

    override fun select(
        scope: CoroutineScope,
        index: Int,
    ) {
        scope.launch { state.animateScrollToPage(index) }
    }

    override fun equals(other: Any?) = other is PagerTabsAdapter && other.state === state

    override fun hashCode() = state.hashCode()
}

private class IndexTabsAdapter(
    override val current: Int,
    override val count: Int,
    val onSelect: (Int) -> Unit,
) : TabsAdapter {
    override fun select(
        scope: CoroutineScope,
        index: Int,
    ) = onSelect(index)

    override fun equals(other: Any?) = other is IndexTabsAdapter && other.current == current && other.count == count && other.onSelect === onSelect

    override fun hashCode() = (current * 31 + count) * 31 + onSelect.hashCode()
}

private class KeyboardTabsElement(
    val adapter: TabsAdapter,
) : ModifierNodeElement<KeyboardTabsNode>() {
    override fun create() = KeyboardTabsNode(adapter)

    override fun update(node: KeyboardTabsNode) {
        node.adapter = adapter
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "keyboardTabs"
    }

    override fun equals(other: Any?) = other is KeyboardTabsElement && other.adapter == adapter

    override fun hashCode() = adapter.hashCode()
}

internal class KeyboardTabsNode(
    var adapter: TabsAdapter,
) : Modifier.Node(),
    CompositionLocalConsumerModifierNode {
    private var navigator: KeyboardNavigator? = null

    fun coordinates(): LayoutCoordinates? = layoutCoordinatesOrNull()

    override fun onAttach() {
        navigator = currentValueOf(LocalKeyboardNavigator)?.also { it.tabTargets.add(this) }
    }

    override fun onDetach() {
        navigator?.tabTargets?.remove(this)
        navigator = null
    }

    /** Moves to the next (1) or previous (-1) tab, wrapping around as browsers' tabs do. */
    fun cycle(direction: Int): Boolean {
        val count = adapter.count
        if (!isAttached || count < 2) return false
        adapter.select(coroutineScope, (adapter.current.coerceIn(0, count - 1) + direction).mod(count))
        return true
    }
}
