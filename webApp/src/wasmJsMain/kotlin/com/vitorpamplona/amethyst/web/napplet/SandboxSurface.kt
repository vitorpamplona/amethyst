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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web.napplet

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The app's canvas as the browser sees it. Compose draws everything on one canvas, so nothing tells an
 * element of the page whether a dialog or a bar is drawn over its place. Compose does know which of its
 * nodes a pointer would reach, so it is asked with a mouse move that no mouse made.
 */
private external interface CanvasPointer : JsAny {
    /** Moves the mouse there, as far as Compose can tell. */
    fun moveTo(
        x: Double,
        y: Double,
    )

    /** Puts it back where the user has it. */
    fun restore()

    fun wheel(
        dx: Double,
        dy: Double,
        mode: Int,
        x: Double,
        y: Double,
    )

    fun isPressed(): Boolean

    /** Gives the keyboard back to the app if an embedded frame has it. */
    fun takeKeyboard()
}

// The app has one canvas for as long as the page lives.
private val canvasPointer: CanvasPointer by lazy { watchCanvasPointer() }

private fun watchCanvasPointer(): CanvasPointer =
    js(
        """(() => {
            let canvas = null
            const find = () => {
                if (canvas && canvas.isConnected) return canvas
                for (const element of document.body.querySelectorAll('*')) {
                    canvas = element.shadowRoot && element.shadowRoot.querySelector('canvas')
                    if (canvas) return canvas
                }
                return null
            }
            let last = null
            let pressed = false
            const watch = event => {
                if (!event.isTrusted) return
                pressed = event.buttons !== 0
                last = event.pointerType === 'mouse' ? { x: event.clientX, y: event.clientY } : null
            }
            for (const name of ['pointermove', 'pointerdown', 'pointerup']) globalThis.addEventListener(name, watch, true)
            globalThis.addEventListener('pointercancel', () => { pressed = false }, true)
            const move = (x, y) => {
                const target = find()
                if (target) target.dispatchEvent(new PointerEvent('pointermove', { clientX: x, clientY: y, pointerType: 'mouse', pointerId: 1, isPrimary: true, buttons: 0, button: -1, cancelable: true }))
            }
            return {
                moveTo: move,
                restore: () => { if (last) move(last.x, last.y) },
                wheel: (dx, dy, mode, x, y) => {
                    const target = find()
                    if (target) target.dispatchEvent(new WheelEvent('wheel', { deltaX: dx, deltaY: dy, deltaMode: mode, clientX: x, clientY: y, cancelable: true }))
                },
                isPressed: () => pressed,
                // Later: this is called while Compose lays out, and its canvas answers a focus at once.
                takeKeyboard: () => {
                    setTimeout(() => {
                        const focused = document.activeElement
                        const target = find()
                        if (focused && focused.tagName === 'IFRAME' && target) target.focus({ preventScroll: true })
                    })
                }
            }
        })()""",
    )

/**
 * Keeps [frame] where the canvas has a hole for it. Over the canvas the frame has the pointer and the
 * keyboard; under it, it only shows, and whatever the app draws there covers it. So it goes over only
 * while Compose has nothing of its own at that place, and only the part of it nothing covers.
 *
 * [alwaysUp]: a screen of its own. An app inside a feed goes over the canvas when the user points at it
 * or taps it, and back under when the feed moves, so the feed scrolls and draws as if it were a note.
 */
private class SandboxPlacement(
    private val frame: SandboxFrame,
    private val alwaysUp: Boolean,
) {
    private var left = 0.0
    private var top = 0.0
    private var width = 0.0
    private var height = 0.0

    // The part its parents don't clip, in CSS pixels of the page.
    private var seenLeft = 0.0
    private var seenTop = 0.0
    private var seenRight = 0.0
    private var seenBottom = 0.0

    // What bars of the app cover of that, while the frame is over them.
    private var coveredTop = 0.0
    private var coveredBottom = 0.0

    // What floats over it without touching an edge (a card over the foot of a page), as an SVG path
    // of rectangles in the frame's pixels; empty for none.
    private var holes = ""

    // Checks since the last look for [holes]: that look takes dozens of probes, so it runs on every
    // [SCAN_EVERY]th check, and at once when the frame rises or a bar moves.
    private var sinceScan = 0

    private var zoom = 1.0
    private var up = false
    private var wanted = alwaysUp
    private var enabled = false

    private var probing = false
    private var reached = false

    val isUp: Boolean get() = up

    private val isSeen: Boolean get() = seenRight - seenLeft >= 1 && seenBottom - seenTop >= 1

    fun moveTo(
        coordinates: LayoutCoordinates,
        density: Float,
    ) {
        if (!coordinates.isAttached) return
        val start = coordinates.localToWindow(Offset.Zero)
        val end = coordinates.localToWindow(Offset(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
        val seen = coordinates.boundsInWindow()
        val newLeft = start.x.toDouble() / density
        val newTop = start.y.toDouble() / density
        val moved = newLeft != left || newTop != top
        left = newLeft
        top = newTop
        width = (end.x - start.x).toDouble() / density
        height = (end.y - start.y).toDouble() / density
        seenLeft = seen.left.toDouble() / density
        seenTop = seen.top.toDouble() / density
        seenRight = seen.right.toDouble() / density
        seenBottom = seen.bottom.toDouble() / density
        if (moved && !alwaysUp) {
            wanted = false
            lower()
        }
        place()
    }

    fun zoomTo(newZoom: Double) {
        if (newZoom == zoom) return
        zoom = newZoom
        place()
    }

    fun enable(isEnabled: Boolean) {
        enabled = isEnabled
        if (!isEnabled) lower()
    }

    private fun place() {
        if (width < 1 || height < 1) {
            frame.hide()
            return
        }
        frame.place(
            left = left,
            top = top,
            width = width,
            height = height,
            clipLeft = (seenLeft - left).coerceAtLeast(0.0),
            clipTop = (seenTop + coveredTop - top).coerceAtLeast(0.0),
            clipRight = (left + width - seenRight).coerceAtLeast(0.0),
            clipBottom = (top + height - seenBottom + coveredBottom).coerceAtLeast(0.0),
            zoom = zoom,
            holes = holes,
        )
    }

    /**
     * Looks at what is drawn over the frame now, and puts it over or under the canvas. Never from Compose's
     * own code (an effect, a layout): the canvas runs whatever Compose has waiting, inside of what it runs.
     */
    fun check() {
        if (!enabled || !wanted || canvasPointer.isPressed()) return
        if (!isSeen) {
            lower()
            return
        }
        val x = (seenLeft + seenRight) / 2
        val middle = (seenTop + seenBottom) / 2
        if (reaches(x, middle)) {
            val newTop = coveredFrom(x, seenTop + EDGE, middle)
            val newBottom = coveredFrom(x, seenBottom - EDGE, middle)
            val scan = !up || newTop != coveredTop || newBottom != coveredBottom || ++sinceScan >= SCAN_EVERY
            val newHoles =
                if (scan) {
                    sinceScan = 0
                    val inside = seenTop + newTop..seenBottom - newBottom
                    floatingOver(x, from = inside.start, middle, inside) + floatingOver(x, from = inside.endInclusive, middle, inside)
                } else {
                    holes
                }
            val changed = newTop != coveredTop || newBottom != coveredBottom || newHoles != holes || !up
            coveredTop = newTop
            coveredBottom = newBottom
            holes = newHoles
            if (changed) place()
            if (!up) {
                up = true
                frame.raise(true)
            }
        } else {
            lower()
        }
        canvasPointer.restore()
    }

    /** How much is covered from the edge at [edge] towards [middle], which isn't. */
    private fun coveredFrom(
        x: Double,
        edge: Double,
        middle: Double,
    ): Double {
        if (reaches(x, edge)) return 0.0
        var covered = edge
        var free = middle
        while (abs(free - covered) > 1) {
            val y = (free + covered) / 2
            if (reaches(x, y)) free = y else covered = y
        }
        return abs(free - edge) + EDGE
    }

    /**
     * The first thing drawn over the frame on the way from [from], where a bar ends or the edge is,
     * to [middle], which nothing covers: a card floating over the foot of a page, with a gap under it
     * the probe at the edge falls through. Looked for down the middle only, in steps of [STEP], so a
     * thing narrower than that, or off to a side, still goes under the frame. Its rectangle, as the
     * SVG path of a hole in the frame's own pixels, or empty.
     */
    private fun floatingOver(
        x: Double,
        from: Double,
        middle: Double,
        inside: ClosedFloatingPointRange<Double>,
    ): String {
        val toward = if (middle > from) 1.0 else -1.0
        var free = from
        var y = from + toward * STEP
        while ((middle - y) * toward > STEP / 2) {
            if (!reaches(x, y)) {
                val near = boundary(covered = y, free = free) { reaches(x, it) }
                val far = boundary(covered = y, free = middle) { reaches(x, it) }
                val row = (near + far) / 2
                val west = if (reaches(seenLeft + EDGE, row)) boundary(covered = x, free = seenLeft + EDGE) { reaches(it, row) } else seenLeft
                val east = if (reaches(seenRight - EDGE, row)) boundary(covered = x, free = seenRight - EDGE) { reaches(it, row) } else seenRight
                return hole(minOf(west, east), minOf(near, far), maxOf(west, east), maxOf(near, far), inside)
            }
            free = y
            y += toward * STEP
        }
        return ""
    }

    /** Where, between [covered] and [free], the cover ends, to a pixel. */
    private fun boundary(
        covered: Double,
        free: Double,
        reachesAt: (Double) -> Boolean,
    ): Double {
        var inside = covered
        var outside = free
        while (abs(outside - inside) > 1) {
            val at = (inside + outside) / 2
            if (reachesAt(at)) outside = at else inside = at
        }
        return outside
    }

    /**
     * A rectangle of the page, in to whole pixels, as a closed SVG path in the frame's pixels. Its
     * edges are the first free pixels [boundary] found, so it is rounded inwards: what floats must
     * draw its own edge (the Observer's cards sit on the paper's colour), and no ring of nothing
     * shows around it. Kept within what shows of the frame, sideways and [inside] its bars: the
     * clip's evenodd fill would show any part of a hole outside it.
     */
    private fun hole(
        l: Double,
        t: Double,
        r: Double,
        b: Double,
        inside: ClosedFloatingPointRange<Double>,
    ): String {
        val x0 = ceil(l).coerceAtLeast(seenLeft) - left
        val y0 = ceil(t).coerceAtLeast(inside.start) - top
        val x1 = floor(r).coerceAtMost(seenRight) - left
        val y1 = floor(b).coerceAtMost(inside.endInclusive) - top
        return "M$x0 ${y0}H${x1}V${y1}H${x0}Z"
    }

    private fun reaches(
        x: Double,
        y: Double,
    ): Boolean {
        reached = false
        probing = true
        canvasPointer.moveTo(x, y)
        probing = false
        return reached
    }

    private fun lower() {
        if (!up) return
        up = false
        coveredTop = 0.0
        coveredBottom = 0.0
        holes = ""
        canvasPointer.takeKeyboard()
        frame.raise(false)
        place()
    }

    /** A pointer that reached the hole: the frame isn't over it. */
    fun onPointer(
        event: PointerEvent,
        pass: PointerEventPass,
    ) {
        if (probing) {
            // An Exit is the pointer leaving the hole for something drawn over it: it didn't reach it.
            if (pass == PointerEventPass.Initial && event.type != PointerEventType.Exit) reached = true
            return
        }
        if (pass != PointerEventPass.Main || !enabled) return
        val change = event.changes.firstOrNull() ?: return
        when (event.type) {
            // The note around it isn't what was tapped.
            PointerEventType.Press -> {
                change.consume()
            }

            PointerEventType.Move, PointerEventType.Enter -> {
                if (change.type == PointerType.Mouse && !change.pressed) want()
            }

            PointerEventType.Release -> {
                if (!change.isConsumed) want()
            }
        }
    }

    private fun want() {
        if (up) return
        wanted = true
    }

    val wantsCheck: Boolean get() = wanted && enabled

    fun onWheel(
        dx: Double,
        dy: Double,
        mode: Int,
        x: Double,
        y: Double,
    ) = canvasPointer.wheel(dx, dy, mode, left + x * zoom, top + y * zoom)

    fun leave() {
        lower()
        frame.hide()
    }

    private companion object {
        /** From the edge of the frame to where it is asked for, in CSS pixels. */
        const val EDGE = 2.0

        /** How far apart, in CSS pixels, the middle of the frame is asked for what floats over it. */
        const val STEP = 24.0

        /** Every how many checks [holes] are looked for again: about every 360 ms while the frame is up. */
        const val SCAN_EVERY = 3
    }
}

private class SandboxPointerElement(
    private val placement: SandboxPlacement,
) : ModifierNodeElement<SandboxPointerNode>() {
    override fun create() = SandboxPointerNode(placement)

    override fun update(node: SandboxPointerNode) {
        node.placement = placement
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "sandboxPointer"
    }

    override fun equals(other: Any?) = other is SandboxPointerElement && other.placement === placement

    override fun hashCode() = placement.hashCode()
}

// A node of its own rather than `pointerInput`: the answer to a probe is read in the same call.
private class SandboxPointerNode(
    var placement: SandboxPlacement,
) : Modifier.Node(),
    PointerInputModifierNode {
    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) = placement.onPointer(pointerEvent, pass)

    override fun onCancelPointerInput() = Unit
}

/**
 * Where [engine]'s frame shows. [alwaysUp] for a screen of its own, which takes the pointer as soon as
 * it shows; false inside a feed. [zoom] scales the whole app, 1.0 being its own size.
 */
@Composable
internal fun SandboxSurface(
    engine: WebNappletEngine,
    alwaysUp: Boolean,
    modifier: Modifier,
    zoom: Double = 1.0,
) {
    val frame by engine.frame.collectAsState()
    val painted by engine.painted.collectAsState()
    val shown = frame
    if (shown == null) {
        Box(modifier)
        return
    }
    val density = LocalDensity.current.density
    val placement = remember(shown, alwaysUp) { SandboxPlacement(shown, alwaysUp) }
    SideEffect { placement.zoomTo(zoom) }
    DisposableEffect(placement) {
        engine.onWheel = placement::onWheel
        onDispose { placement.leave() }
    }
    LaunchedEffect(placement, painted) {
        placement.enable(painted)
        // Off Compose's dispatcher: see SandboxPlacement.check.
        withContext(Dispatchers.Default) {
            while (painted) {
                delay(if (placement.isUp || !alwaysUp) UP_CHECK_MS else UNDER_CHECK_MS)
                if (placement.wantsCheck) placement.check()
            }
        }
    }
    Box(
        modifier
            .onGloballyPositioned { placement.moveTo(it, density) }
            .then(SandboxPointerElement(placement))
            .drawBehind { if (painted) drawRect(Color.Black, blendMode = BlendMode.Clear) },
    )
}

// A dialog that opens is under the frame until the next look.
private const val UP_CHECK_MS = 120L
private const val UNDER_CHECK_MS = 300L
