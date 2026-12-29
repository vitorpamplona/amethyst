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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toPixelMap
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringPreview
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The crop a pointed-at label goes out as: its size, where it sits on the screen, the ring. */
class LabelPointerTest {
    private fun screen(
        width: Int,
        height: Int,
    ): ImageBitmap {
        val image = ImageBitmap(width, height)
        // A white screen with one black dot at (900, 900), to find where the crop came from.
        val canvas = Canvas(image)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = Color.White })
        canvas.drawRect(900f, 900f, 901f, 901f, Paint().apply { color = Color.Black })
        return image
    }

    @Test
    fun aCropIsCenteredOnTheTapAndStaysInsideTheScreen() {
        val big = screen(1400, 1600)
        val centered = crop(big, Offset(900f, 900f), ring = false)
        assertEquals(720, centered.width)
        assertEquals(400, centered.height)
        assertEquals(Color.Black, centered.toPixelMap()[360, 200])

        // Near the corner the crop slides in rather than running off the screen.
        val corner = crop(big, Offset(10f, 10f), ring = false)
        assertEquals(720, corner.width)
        assertEquals(Color.White, corner.toPixelMap()[0, 0])

        // A screen smaller than the crop is taken whole.
        assertEquals(300, crop(screen(300, 200), Offset(5f, 5f), ring = false).width)
    }

    @Test
    fun theRingMarksTheTap() {
        val big = screen(1400, 1600)
        val ringed = crop(big, Offset(900f, 900f), ring = true).toPixelMap()
        // The ring's radius is 40: on it the picture changes, at its center it doesn't.
        assertNotEquals(Color.White, ringed[360 + 40, 200])
        assertEquals(Color.Black, ringed[360, 200])
    }

    @Test
    fun aPreviewIsCroppedAroundItsLabelWithABox() {
        val png = screen(1400, 1600).toPng()
        val boxed = boxedPreview(StringPreview("CardKt.CardPreview", png, listOf(880, 890, 920, 910)))!!.decodeToImageBitmap()
        assertEquals(720, boxed.width)
        assertEquals(400, boxed.height)
        val pixels = boxed.toPixelMap()
        // The crop is centered on the label, at (900, 900).
        val left = 900 - 360
        val top = 900 - 200
        assertEquals(Color.Black, pixels[900 - left, 900 - top])
        // The box sits 6 px outside the label.
        assertNotEquals(Color.White, pixels[880 - 6 - left, 900 - top])

        // A label the catalog didn't place shows the whole preview; a picture that isn't one, none.
        assertSame(png, boxedPreview(StringPreview("x", png, null)))
        assertNull(boxedPreview(StringPreview("x", byteArrayOf(1, 2, 3), listOf(0, 0, 1, 1))))
    }

    @Test
    fun aWindowPictureIsCutToWhereTheAppSits() {
        val window = screen(1400, 1600)
        // The app below a 100 px band: the dot at (900, 900) of the window is at (900, 800) of the app.
        val app = inside(window, Rect(0f, 100f, 1400f, 1600f))
        assertEquals(1400, app.width)
        assertEquals(1500, app.height)
        assertEquals(Color.Black, app.toPixelMap()[900, 800])
        // Not laid out yet, or the whole window: the picture as it is.
        assertSame(window, inside(window, Rect.Zero))
        assertSame(window, inside(window, Rect(0f, 0f, 1400f, 1600f)))
    }
}
