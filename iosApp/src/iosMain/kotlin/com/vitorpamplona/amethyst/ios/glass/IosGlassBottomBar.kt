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
package com.vitorpamplona.amethyst.ios.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import com.vitorpamplona.amethyst.commons.icons.symbols.rememberMaterialSymbolPainter
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.NativeBarTab
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.NativeBottomBar
import com.vitorpamplona.amethyst.commons.ui.theme.onSurface65
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.Foundation.NSData
import platform.Foundation.NSProcessInfo
import platform.Foundation.create
import platform.UIKit.UIAction
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIGlassEffect
import platform.UIKit.UIImage
import platform.UIKit.UIImageRenderingMode
import platform.UIKit.UILayoutConstraintAxisHorizontal
import platform.UIKit.UIStackView
import platform.UIKit.UIStackViewDistributionFillEqually
import platform.UIKit.UIView
import platform.UIKit.UIVisualEffectView
import platform.UIKit.setAccessibilityLabel
import kotlin.math.roundToInt

/**
 * PROTOTYPE: the phone bottom bar as a floating Liquid Glass pill drawn by UIKit. The shared
 * [AppBottomBar][com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.AppBottomBar] decides
 * when it shows and which tabs it has; this draws them with the app's own icons (rasterized from
 * the same Compose painters the Compose bar uses) and sends taps back to the shared navigation.
 *
 * One pill for the whole app, drawn by [Host] at the root: each tab is a screen with a scaffold of
 * its own, and a pill per screen vanished and came back on every tab switch. The screens' bar slots
 * only report their tabs and where they are; the pill follows the newest slot (the screen being
 * shown), so the scaffold still reserves its room and slides it away on scroll. It is placed as an
 * overlay because the glass has to sample the Compose content under it, and nothing Compose draws
 * can sit above it: hence native buttons.
 */
object IosGlassBottomBar : NativeBottomBar {
    override val height = 64.dp

    private val PillHeight = 56.dp
    private val TabWidth = 60.dp
    private val IconSize = 25.dp
    private val IconSlotSize = 27.dp

    /** A slot that reported: its tabs, its taps, and where it is. */
    private class Slot(
        val owner: Any,
        val tabs: List<NativeBarTab>,
        val onClick: (Route) -> Unit,
        val bounds: Rect?,
    )

    /** The slots on screen, oldest first: a tab switch briefly has both screens' slots. */
    private var slots by mutableStateOf(listOf<Slot>())

    override fun show(
        owner: Any,
        tabs: List<NativeBarTab>,
        onClick: (Route) -> Unit,
    ) {
        val at = slots.indexOfFirst { it.owner === owner }
        slots =
            if (at < 0) {
                slots + Slot(owner, tabs, onClick, null)
            } else {
                slots.toMutableList().also { it[at] = Slot(owner, tabs, onClick, it[at].bounds) }
            }
    }

    override fun place(
        owner: Any,
        bounds: Rect,
    ) {
        val at = slots.indexOfFirst { it.owner === owner }
        if (at < 0 || slots[at].bounds == bounds) return
        slots = slots.toMutableList().also { it[at] = Slot(owner, it[at].tabs, it[at].onClick, bounds) }
    }

    override fun hide(owner: Any) {
        slots = slots.filterNot { it.owner === owner }
    }

    /** The one pill, over the whole app: put it last in the root, above the screens. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    fun Host() {
        val newest = slots.lastOrNull { it.bounds != null && it.tabs.isNotEmpty() }
        // A tab switch can drop the old screen's slot a frame before the new one reports: wait a
        // moment before hiding, so the pill doesn't blink.
        var shown by remember { mutableStateOf<Slot?>(null) }
        LaunchedEffect(newest) {
            if (newest == null) delay(HIDE_GRACE_MS)
            shown = newest
        }
        val slot = newest ?: shown ?: return
        val bounds = slot.bounds ?: return
        val tabs = slot.tabs
        val density = LocalDensity.current
        val images =
            tabs.map { tab ->
                key(tab.route) {
                    val painter = tab.imageVector?.let { rememberVectorPainter(it) } ?: rememberMaterialSymbolPainter(tab.symbol, tint = Color.Black)
                    val glyph = remember(painter, density) { painter.toTemplateImage(IconSize, density) }
                    // A favicon or an avatar: the Compose bar's own icon, captured in full color. The
                    // glyph stands in until the first capture lands.
                    tab.icon?.let { rememberCapturedIcon(it, tab.selected, IconSlotSize, density) } ?: glyph
                }
            }
        val accent = MaterialTheme.colorScheme.primary.toUIColor()
        val idle = MaterialTheme.colorScheme.onSurface65.toUIColor()
        val wash =
            MaterialTheme.colorScheme.onSurface
                .copy(alpha = 0.08f)
                .toUIColor()
        val latestClick by rememberUpdatedState(slot.onClick)
        val pill = remember { GlassPill() }

        Box(
            Modifier
                .offset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() }),
            contentAlignment = Alignment.Center,
        ) {
            UIKitView(
                factory = { pill.view },
                // As wide as its tabs want, but never wider than the slot (a floating button may share the line).
                modifier = Modifier.size(width = minOf(TabWidth * tabs.size + 12.dp, with(density) { bounds.width.toDp() } - 16.dp), height = PillHeight),
                update = { pill.show(tabs, images, accent, idle, wash) { latestClick(it) } },
                properties = UIKitInteropProperties(interactionMode = UIKitInteropInteractionMode.NonCooperative, isNativeAccessibilityEnabled = true, placedAsOverlay = true),
            )
        }
    }

    private const val HIDE_GRACE_MS = 200L

    /** `UIGlassEffect` is iOS 26 and up; asking for it on older systems crashes. */
    @OptIn(ExperimentalForeignApi::class)
    fun isSupported(): Boolean = NSProcessInfo.processInfo.operatingSystemVersion.useContents { majorVersion } >= 26
}

/** The glass capsule and its buttons, rebuilt when the tabs change and retinted when the selection does. */
private class GlassPill {
    val view = UIVisualEffectView(effect = UIGlassEffect())
    private val row = UIStackView()
    private var shown: List<Route> = emptyList()
    private var shownImages: List<UIImage> = emptyList()
    private var buttons: List<UIButton> = emptyList()
    private var dots: List<UIView> = emptyList()
    private var onClick: (Route) -> Unit = {}

    init {
        view.layer.cornerRadius = 28.0
        view.clipsToBounds = true
        row.axis = UILayoutConstraintAxisHorizontal
        row.distribution = UIStackViewDistributionFillEqually
        row.translatesAutoresizingMaskIntoConstraints = false
        view.contentView.addSubview(row)
        row.leadingAnchor.constraintEqualToAnchor(view.contentView.leadingAnchor, constant = 6.0).active = true
        row.trailingAnchor.constraintEqualToAnchor(view.contentView.trailingAnchor, constant = -6.0).active = true
        row.topAnchor.constraintEqualToAnchor(view.contentView.topAnchor, constant = 4.0).active = true
        row.bottomAnchor.constraintEqualToAnchor(view.contentView.bottomAnchor, constant = -4.0).active = true
    }

    fun show(
        tabs: List<NativeBarTab>,
        images: List<UIImage>,
        accent: UIColor,
        idle: UIColor,
        wash: UIColor,
        onClick: (Route) -> Unit,
    ) {
        this.onClick = onClick
        val routes = tabs.map { it.route }
        val rebuilt = routes != shown
        if (rebuilt) {
            rebuild(tabs, images, accent)
        } else if (images != shownImages) {
            // A capture landed (an avatar loaded): swap the image in place, no rebuild.
            images.forEachIndexed { i, image -> if (image !== shownImages.getOrNull(i)) buttons[i].setImage(image, forState = UIControlStateNormal) }
            shownImages = images
        }
        val apply = {
            tabs.forEachIndexed { i, tab ->
                buttons[i].tintColor = if (tab.selected) accent else idle
                buttons[i].backgroundColor = if (tab.selected) wash else UIColor.clearColor
                dots[i].hidden = !tab.hasNewItems
            }
        }
        // The selection moves in place, as a native tab bar's does; a fresh set of tabs just shows.
        if (rebuilt) apply() else UIView.animateWithDuration(SELECTION_ANIMATION_S, animations = apply)
    }

    private fun rebuild(
        tabs: List<NativeBarTab>,
        images: List<UIImage>,
        accent: UIColor,
    ) {
        buttons.forEach { it.removeFromSuperview() }
        val made =
            tabs.mapIndexed { i, tab ->
                val button = UIButton.buttonWithType(UIButtonTypeSystem)
                button.setImage(images[i], forState = UIControlStateNormal)
                button.setAccessibilityLabel(tab.label)
                button.layer.cornerRadius = 24.0
                val route = tab.route
                button.addAction(UIAction.actionWithHandler { _ -> onClick(route) }, forControlEvents = UIControlEventTouchUpInside)
                val dot = UIView()
                dot.backgroundColor = accent
                dot.layer.cornerRadius = 4.0
                dot.translatesAutoresizingMaskIntoConstraints = false
                button.addSubview(dot)
                dot.widthAnchor.constraintEqualToConstant(8.0).active = true
                dot.heightAnchor.constraintEqualToConstant(8.0).active = true
                dot.centerXAnchor.constraintEqualToAnchor(button.centerXAnchor, constant = 11.0).active = true
                dot.centerYAnchor.constraintEqualToAnchor(button.centerYAnchor, constant = -11.0).active = true
                row.addArrangedSubview(button)
                button to dot
            }
        buttons = made.map { it.first }
        dots = made.map { it.second }
        shown = tabs.map { it.route }
        shownImages = images
    }
}

/** Draws [this] painter into an [iconSize] square at the screen's scale, as an image UIKit tints. */
private fun Painter.toTemplateImage(
    iconSize: Dp,
    density: Density,
): UIImage {
    val px = with(density) { iconSize.roundToPx() }
    val bitmap = ImageBitmap(px, px)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap), Size(px.toFloat(), px.toFloat())) {
        with(this@toTemplateImage) { draw(size) }
    }
    return bitmap.toUIImage(density).imageWithRenderingMode(UIImageRenderingMode.UIImageRenderingModeAlwaysTemplate)
}

/**
 * [icon] as an image, kept as it draws (a full-color favicon or avatar, not tinted): it is composed
 * out of sight (laid out at no size, recorded into a layer that is never drawn) and captured again,
 * a moment after it last redrew, whenever it redraws (an avatar that loads). Null until the first capture.
 */
@Composable
private fun rememberCapturedIcon(
    icon: @Composable (selected: Boolean) -> Unit,
    selected: Boolean,
    size: Dp,
    density: Density,
): UIImage? {
    val layer = rememberGraphicsLayer()
    val redraws = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    var image by remember { mutableStateOf<UIImage?>(null) }
    val px = with(density) { size.roundToPx() }
    // Remembered, so a recomposition doesn't make a new modifier and redraw (and recapture) for nothing.
    val capture =
        remember(layer, px) {
            Modifier
                .layout { measurable, _ ->
                    val placeable = measurable.measure(Constraints.fixed(px, px))
                    layout(0, 0) { placeable.place(0, 0) }
                }.drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    redraws.tryEmit(Unit)
                }
        }
    Box(capture, contentAlignment = Alignment.Center) { icon(selected) }
    LaunchedEffect(layer) {
        redraws.collectLatest {
            delay(CAPTURE_SETTLE_MS)
            // Its own colors: a system button would otherwise tint it as a template, a flat silhouette.
            image = layer.toImageBitmap().toUIImage(density).imageWithRenderingMode(UIImageRenderingMode.UIImageRenderingModeAlwaysOriginal)
        }
    }
    return image
}

/** [this] bitmap as a UIImage at the screen's scale. */
@OptIn(ExperimentalForeignApi::class)
private fun ImageBitmap.toUIImage(density: Density): UIImage {
    val bytes =
        Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
            ?: return UIImage()
    val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
    return UIImage(data = data, scale = density.density.toDouble())
}

private const val CAPTURE_SETTLE_MS = 120L

private fun Color.toUIColor(): UIColor = UIColor.colorWithRed(red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = alpha.toDouble())

private const val SELECTION_ANIMATION_S = 0.22
