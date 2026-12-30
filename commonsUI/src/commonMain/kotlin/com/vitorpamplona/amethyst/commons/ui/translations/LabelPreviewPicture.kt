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
package com.vitorpamplona.amethyst.commons.ui.translations

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringPreview
import com.vitorpamplona.quartz.utils.Log
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * [preview]'s picture around its label with a box drawn on the label, as a PNG: what a translator
 * sees of where a string shows. Null when the picture doesn't decode; the whole preview, unboxed,
 * when the catalog didn't place the label.
 */
fun boxedPreview(preview: StringPreview): ByteArray? {
    val picture =
        try {
            preview.png.decodeToImageBitmap()
        } catch (e: Exception) {
            Log.w("LabelPreviewPicture", "Could not decode the preview ${preview.preview}", e)
            return null
        }
    val box = preview.box?.takeIf { it.size == 4 } ?: return preview.png
    val (left, top, right, bottom) = box
    val cropped = crop(picture, Offset((left + right) / 2f, (top + bottom) / 2f), ring = false)
    // Where the crop took its corner, as crop() picks it.
    val cropLeft = ((left + right) / 2 - cropped.width / 2).coerceIn(0, picture.width - cropped.width)
    val cropTop = ((top + bottom) / 2 - cropped.height / 2).coerceIn(0, picture.height - cropped.height)
    val paint =
        Paint().apply {
            color = RING
            style = PaintingStyle.Stroke
            strokeWidth = RING_WIDTH
        }
    Canvas(cropped).drawRect(
        (left - cropLeft - BOX_MARGIN).toFloat(),
        (top - cropTop - BOX_MARGIN).toFloat(),
        (right - cropLeft + BOX_MARGIN).toFloat(),
        (bottom - cropTop + BOX_MARGIN).toFloat(),
        paint,
    )
    return cropped.toPng()
}

private const val BOX_MARGIN = 6
