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
package com.vitorpamplona.amethyst.commons.robohash

import androidx.collection.LruCache
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.vitorpamplona.amethyst.commons.ui.theme.isLight
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The robot of [robot] (a pubkey), as a painter that costs nothing until it is drawn.
 *
 * `rememberVectorPainter` builds an object for each of a robot's twenty or so paths as soon as it is
 * composed. Most avatars have a picture and only pass the robot to it as a placeholder, so for them
 * that is garbage for every card that scrolls in.
 */
@Composable
fun rememberRobohashPainter(robot: String): Painter {
    val isLight = MaterialTheme.colorScheme.isLight
    val density = LocalDensity.current
    return remember(robot, isLight, density) { RobohashPainter(robot, isLight, density) }
}

internal class RobohashPainter(
    private val robot: String,
    private val isLight: Boolean,
    density: Density,
) : Painter() {
    override val intrinsicSize: Size = with(density) { Size(DefaultSize.toPx(), DefaultSize.toPx()) }

    private var alpha = 1f
    private var colorFilter: ColorFilter? = null

    /** What was drawn last, so a redraw keeps it even when [RobohashBitmaps] dropped it. */
    private var drawn: ImageBitmap? = null
    private var drawnSize = Size.Unspecified

    override fun applyAlpha(alpha: Float): Boolean {
        this.alpha = alpha
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        this.colorFilter = colorFilter
        return true
    }

    override fun DrawScope.onDraw() {
        if (size.isEmpty()) return
        val bitmap =
            drawn?.takeIf { drawnSize == size } ?: RobohashBitmaps.get(robot, isLight, size).also {
                drawn = it
                drawnSize = size
            }
        drawImage(bitmap, alpha = alpha, colorFilter = colorFilter)
    }
}

/** Drawn robots, shared by every avatar of the same person at the same size. */
internal object RobohashBitmaps {
    private data class Key(
        val robot: String,
        val isLight: Boolean,
        val size: Size,
    )

    private const val MAX_KB = 4 * 1024

    /** A robot bigger than this is a profile header or a full-screen picture: one on screen, not shared. */
    private const val MAX_SHARED_PX = 256

    private val cache =
        object : LruCache<Key, ImageBitmap>(MAX_KB) {
            override fun sizeOf(
                key: Key,
                value: ImageBitmap,
            ): Int = value.width * value.height * 4 / 1024 + 1
        }

    fun get(
        robot: String,
        isLight: Boolean,
        size: Size,
    ): ImageBitmap {
        val vector = { CachedRobohash.get(robot, isLight) }
        if (size.maxDimension > MAX_SHARED_PX) return draw(vector(), size)
        val key = Key(robot, isLight, size)
        return cache[key] ?: draw(vector(), size).also { cache.put(key, it) }
    }

    fun clear() = cache.evictAll()

    private fun draw(
        vector: ImageVector,
        size: Size,
    ): ImageBitmap {
        val width = pixels(size.width)
        val height = pixels(size.height)
        val bitmap = ImageBitmap(width, height)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) {
            scale(size.width / vector.viewportWidth, size.height / vector.viewportHeight, pivot = Offset.Zero) {
                // A robot is a flat list of paths: RobohashAssembler makes no groups and trims none.
                for (node in vector.root) {
                    if (node is VectorPath) drawVectorPath(node)
                }
            }
        }
        bitmap.prepareToDraw()
        return bitmap
    }

    private fun DrawScope.drawVectorPath(node: VectorPath) {
        val path = node.pathData.toPath()
        path.fillType = node.pathFillType
        node.fill?.let { drawPath(path, it, node.fillAlpha) }
        node.stroke?.let {
            drawPath(path, it, node.strokeAlpha, Stroke(node.strokeLineWidth, node.strokeLineMiter, node.strokeLineCap, node.strokeLineJoin))
        }
    }

    /** Whole pixels that hold [length], without a column more for a rounding error. */
    private fun pixels(length: Float): Int {
        val rounded = length.roundToInt()
        return if (abs(length - rounded) < 0.01f) rounded.coerceAtLeast(1) else ceil(length).toInt()
    }
}
