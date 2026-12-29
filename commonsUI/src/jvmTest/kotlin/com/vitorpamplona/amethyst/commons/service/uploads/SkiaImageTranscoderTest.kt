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
package com.vitorpamplona.amethyst.commons.service.uploads

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SkiaImageTranscoderTest {
    @Test
    fun aWideGamutPhotoKeepsItsColours() {
        // As an iPhone takes them: Display P3, with the profile in the file.
        val surface = Surface.makeRaster(ImageInfo(8, 8, ColorType.N32, ColorAlphaType.PREMUL, ColorSpace.displayP3))
        val inSrgb = Color4f(0.8f, 0.3f, 0.2f, 1f)
        surface.canvas.drawRect(Rect.makeWH(8f, 8f), Paint().apply { setColor4f(inSrgb, ColorSpace.sRGB) })
        val photo = assertNotNull(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)).bytes

        val sent = assertNotNull(SkiaImageTranscoder.reencode(photo, "image/png", null, 95))

        val color = Bitmap.makeFromImage(Image.makeFromEncoded(sent.bytes)).getColor(4, 4)
        val expected = listOf(204, 77, 51)
        val actual = listOf(color shr 16 and 0xff, color shr 8 and 0xff, color and 0xff)
        assertTrue(expected.zip(actual).all { (a, b) -> abs(a - b) <= 2 }, "expected $expected, was $actual")
    }
}
