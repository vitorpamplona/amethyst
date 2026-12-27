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
import androidx.compose.ui.platform.LocalWindowInfo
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
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.bottom_bar_new_items
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.NativeBarTab
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.NativeBottomBar
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.onScreenSlotIndex
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.slotVisibleFraction
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.onSurface65
import kotlinx.cinterop.BetaInteropApi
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
import platform.Foundation.NSClassFromString
import platform.Foundation.NSData
import platform.Foundation.NSProcessInfo
import platform.Foundation.create
import platform.UIKit.UIAccessibilityTraitButton
import platform.UIKit.UIAccessibilityTraitSelected
import platform.UIKit.UIAction
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIImage
import platform.UIKit.UIImageRenderingMode
import platform.UIKit.UILayoutConstraintAxisHorizontal
import platform.UIKit.UIStackView
import platform.UIKit.UIStackViewDistributionFillEqually
import platform.UIKit.UIView
import platform.UIKit.UIVisualEffect
import platform.UIKit.UIVisualEffectView
import platform.UIKit.setAccessibilityLabel
import platform.UIKit.setAccessibilityTraits
import platform.UIKit.setAccessibilityValue
import platform.darwin.NSObjectMeta
import kotlin.math.roundToInt

/**
 * The phone bottom bar as a floating Liquid Glass pill drawn by UIKit, on iOS 26 and up when the
 * user turns it on (Settings › Bottom bar › System tab bar). The shared
 * [AppBottomBar][com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.AppBottomBar] decides
 * when it shows and which tabs it has; this draws them with the app's own icons (rasterized from
 * the same Compose painters the Compose bar uses) and sends taps back to the shared navigation.
 *
 * One pill for the whole app, drawn by [Host] at the root: each tab is a screen with a scaffold of
 * its own, and a pill per screen vanished and came back on every tab switch. The screens' bar slots
 * only report their tabs and where they are; the pill follows the one on screen
 * ([onScreenSlotIndex]), so the scaffold still reserves its room and slides it away on scroll. It is placed as an
 * overlay because the glass has to sample the Compose content under it, and nothing Compose draws
 * can sit above it: hence native buttons.
 */
internal object IosGlassBottomBar : NativeBottomBar {
    override val height = 64.dp

    override val isActive: Boolean get() = slots.isNotEmpty()

    private val PillHeight = PillMetrics.HEIGHT.dp
    private val TabWidth = 60.dp
    private val PillPadding = 12.dp
    private val SlotMargin = 16.dp
    private val IconSize = 25.dp
    private val IconSlotSize = 27.dp

    /** A slot that reported: its tabs, its taps, and where it is. */
    private class Slot(
        val owner: Any,
        val tabs: List<NativeBarTab>,
        val onClick: (Route) -> Unit,
        val bounds: Rect?,
    )

    /** The slots composed, oldest first: a tab switch briefly has both screens' slots. */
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
        val window = LocalWindowInfo.current.containerSize
        val drawable = slots.filter { it.tabs.isNotEmpty() }
        val onScreen = onScreenSlotIndex(drawable.map { it.bounds }, window.width.toFloat())?.let { drawable[it] }
        // A tab switch can drop the old screen's slot a frame before the new one reports: the last
        // one stays a moment before the pill hides, so it doesn't blink. Plain memory, not state:
        // only this composition reads it.
        val last = remember { arrayOfNulls<Slot>(1) }
        if (onScreen != null) last[0] = onScreen
        var hidden by remember { mutableStateOf(false) }
        LaunchedEffect(onScreen == null) {
            hidden = false
            if (onScreen == null) {
                delay(HIDE_GRACE_MS)
                hidden = true
            }
        }
        val slot = onScreen ?: last[0]?.takeUnless { hidden } ?: return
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
        // Kept per color, so the pill only restyles when the theme does, not on every scroll frame.
        val colors = MaterialTheme.colorScheme
        val accent = remember(colors.primary) { colors.primary.toUIColor() }
        val idleColor = colors.onSurface65
        val idle = remember(idleColor) { idleColor.toUIColor() }
        val wash = remember(colors.onSurface) { colors.onSurface.copy(alpha = 0.08f).toUIColor() }
        val newItems = stringRes(Res.string.bottom_bar_new_items)
        val visible = slotVisibleFraction(bounds, window.height.toFloat())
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
                modifier = Modifier.size(width = minOf(TabWidth * tabs.size + PillPadding, with(density) { bounds.width.toDp() } - SlotMargin), height = PillHeight),
                update = {
                    pill.show(tabs, images, PillStyle(accent, idle, wash, newItems)) { latestClick(it) }
                    pill.fade(visible)
                },
                properties = UIKitInteropProperties(interactionMode = UIKitInteropInteractionMode.NonCooperative, isNativeAccessibilityEnabled = true, placedAsOverlay = true),
            )
        }
    }

    private const val HIDE_GRACE_MS = 200L

    /**
     * `UIGlassEffect` is iOS 26 and up, so [GlassPill] looks it up by name ([glassEffect]): naming
     * the class in code links it, and dyld then refuses to start the app at all below iOS 26
     * ("Symbol not found: _OBJC_CLASS_$_UIGlassEffect"), before this check can say no.
     */
    @OptIn(ExperimentalForeignApi::class)
    fun isSupported(): Boolean = NSProcessInfo.processInfo.operatingSystemVersion.useContents { majorVersion } >= 26
}

/** The pill's sizes, in points. */
private object PillMetrics {
    const val HEIGHT = 56.0
    const val ROW_INSET_X = 6.0
    const val ROW_INSET_Y = 4.0
    const val BUTTON_CORNER = 24.0
    const val DOT = 8.0
    const val DOT_OFFSET = 11.0
}

/** How the pill draws its tabs: the selected and idle tints, the selection wash, and VoiceOver's word for a dot. */
private data class PillStyle(
    val accent: UIColor,
    val idle: UIColor,
    val wash: UIColor,
    val newItemsLabel: String,
)

/**
 * The glass capsule and its buttons: rebuilt when the tabs change, retinted when the selection or
 * the theme does, and left alone otherwise. Its slot moves on every scroll frame, and redrawing
 * then (or animating) made the pill work through a whole scroll and cut its own animations short.
 */
private class GlassPill {
    val view = UIVisualEffectView(effect = glassEffect())
    private val row = UIStackView()
    private var shown: List<Route> = emptyList()
    private var shownImages: List<UIImage> = emptyList()
    private var shownSelection: List<Boolean> = emptyList()
    private var shownNews: List<Boolean> = emptyList()
    private var shownStyle: PillStyle? = null
    private var buttons: List<UIButton> = emptyList()
    private var dots: List<UIView> = emptyList()
    private var onClick: (Route) -> Unit = {}

    init {
        view.layer.cornerRadius = PillMetrics.HEIGHT / 2
        view.clipsToBounds = true
        row.axis = UILayoutConstraintAxisHorizontal
        row.distribution = UIStackViewDistributionFillEqually
        row.translatesAutoresizingMaskIntoConstraints = false
        view.contentView.addSubview(row)
        row.leadingAnchor.constraintEqualToAnchor(view.contentView.leadingAnchor, constant = PillMetrics.ROW_INSET_X).active = true
        row.trailingAnchor.constraintEqualToAnchor(view.contentView.trailingAnchor, constant = -PillMetrics.ROW_INSET_X).active = true
        row.topAnchor.constraintEqualToAnchor(view.contentView.topAnchor, constant = PillMetrics.ROW_INSET_Y).active = true
        row.bottomAnchor.constraintEqualToAnchor(view.contentView.bottomAnchor, constant = -PillMetrics.ROW_INSET_Y).active = true
    }

    fun show(
        tabs: List<NativeBarTab>,
        images: List<UIImage>,
        style: PillStyle,
        onClick: (Route) -> Unit,
    ) {
        this.onClick = onClick
        val routes = tabs.map { it.route }
        val rebuilt = routes != shown
        if (rebuilt) {
            rebuild(tabs, images)
        } else if (images != shownImages) {
            // A capture landed (an avatar loaded): swap the image in place, no rebuild.
            images.forEachIndexed { i, image -> if (image !== shownImages.getOrNull(i)) buttons[i].setImage(image, forState = UIControlStateNormal) }
            shownImages = images
        }
        val selection = tabs.map { it.selected }
        val news = tabs.map { it.hasNewItems }
        val moved = selection != shownSelection
        if (!rebuilt && !moved && news == shownNews && style == shownStyle) return
        val apply = {
            tabs.forEachIndexed { i, tab ->
                buttons[i].tintColor = if (tab.selected) style.accent else style.idle
                buttons[i].backgroundColor = if (tab.selected) style.wash else UIColor.clearColor
                buttons[i].setAccessibilityTraits(if (tab.selected) UIAccessibilityTraitButton or UIAccessibilityTraitSelected else UIAccessibilityTraitButton)
                buttons[i].setAccessibilityValue(if (tab.hasNewItems) style.newItemsLabel else null)
                dots[i].backgroundColor = style.accent
                dots[i].hidden = !tab.hasNewItems
            }
        }
        // The selection moves in place, as a native tab bar's does; anything else just shows.
        if (moved && !rebuilt) UIView.animateWithDuration(SELECTION_ANIMATION_S, animations = apply) else apply()
        shownSelection = selection
        shownNews = news
        shownStyle = style
    }

    /** Fades the pill as its slot slides out, as the scaffold fades the floating button. */
    fun fade(visible: Float) {
        val alpha = visible.toDouble()
        if (view.alpha != alpha) view.alpha = alpha
    }

    private fun rebuild(
        tabs: List<NativeBarTab>,
        images: List<UIImage>,
    ) {
        buttons.forEach { it.removeFromSuperview() }
        val made =
            tabs.mapIndexed { i, tab ->
                val button = UIButton.buttonWithType(UIButtonTypeSystem)
                button.setImage(images[i], forState = UIControlStateNormal)
                button.setAccessibilityLabel(tab.label)
                button.layer.cornerRadius = PillMetrics.BUTTON_CORNER
                val route = tab.route
                button.addAction(UIAction.actionWithHandler { _ -> onClick(route) }, forControlEvents = UIControlEventTouchUpInside)
                val dot = UIView()
                dot.layer.cornerRadius = PillMetrics.DOT / 2
                dot.translatesAutoresizingMaskIntoConstraints = false
                button.addSubview(dot)
                dot.widthAnchor.constraintEqualToConstant(PillMetrics.DOT).active = true
                dot.heightAnchor.constraintEqualToConstant(PillMetrics.DOT).active = true
                dot.centerXAnchor.constraintEqualToAnchor(button.centerXAnchor, constant = PillMetrics.DOT_OFFSET).active = true
                dot.centerYAnchor.constraintEqualToAnchor(button.centerYAnchor, constant = -PillMetrics.DOT_OFFSET).active = true
                row.addArrangedSubview(button)
                button to dot
            }
        buttons = made.map { it.first }
        dots = made.map { it.second }
        shown = tabs.map { it.route }
        shownImages = images
        // New buttons: their tint, selection and dots are all to set.
        shownSelection = emptyList()
        shownNews = emptyList()
        shownStyle = null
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
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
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

/**
 * A new `UIGlassEffect`, found by name at run time so the app still starts below iOS 26, where
 * the class does not exist (null there; [IosGlassBottomBar.isSupported] keeps the pill off).
 */
@OptIn(BetaInteropApi::class)
private fun glassEffect(): UIVisualEffect? = (NSClassFromString("UIGlassEffect") as? NSObjectMeta)?.new() as? UIVisualEffect
