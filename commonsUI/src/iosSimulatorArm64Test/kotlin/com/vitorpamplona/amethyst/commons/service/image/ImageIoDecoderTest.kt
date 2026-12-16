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
package com.vitorpamplona.amethyst.commons.service.image

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Size
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * iOS's ImageIO decoder through Coil, on a lossless 16x8 picture, red on the left half and blue on
 * the right: as AVIF (`avifenc --lossless`) and as a JPEG XL bare codestream and container (`cjxl
 * -d 0`). Skia here reads neither format, so a success means [ImageIoDecoder] took it.
 */
class ImageIoDecoderTest {
    private val loader =
        ImageLoader
            .Builder(PlatformContext.INSTANCE)
            .components { add(ImageIoDecoder.Factory()) }
            .memoryCache(null)
            .diskCache(null)
            .build()

    private fun assertRedLeftBlueRight(hex: String) =
        runBlocking {
            val result =
                loader.execute(
                    ImageRequest
                        .Builder(PlatformContext.INSTANCE)
                        .data(hex.hexToByteArray())
                        .size(Size.ORIGINAL)
                        .build(),
                )
            assertTrue(result is SuccessResult, "got $result")
            val bitmap = (result.image as PixelExactImage).bitmap
            assertEquals(16, bitmap.width)
            assertEquals(8, bitmap.height)
            assertEquals(RED, bitmap.getColor(0, 0))
            assertEquals(RED, bitmap.getColor(7, 7))
            assertEquals(BLUE, bitmap.getColor(8, 0))
            assertEquals(BLUE, bitmap.getColor(15, 7))
        }

    @Test
    fun decodesAvif() = assertRedLeftBlueRight(AVIF)

    @Test
    fun decodesTheJxlCodestream() = assertRedLeftBlueRight(JXL_CODESTREAM)

    @Test
    fun decodesTheJxlContainer() = assertRedLeftBlueRight(JXL_CONTAINER)

    private companion object {
        const val RED = 0xFFFF0000.toInt()
        const val BLUE = 0xFF0000FF.toInt()

        const val AVIF =
            "00000020667479706176696600000000617669666d6966316d6961664d413141000000eb6d657461000000000000002168646c7200000000000000007069637400" +
                "0000000000000000000000000000000e7069746d0000000000010000001e696c6f63000000004400000100010000000100000113000000310000002869696e66" +
                "0000000000010000001a696e6665020000000001000061763031436f6c6f72000000006a697072700000004b6970636f000000146973706500000000000000" +
                "1000000008000000107069786900000000030808080000000c617631438120000000000013636f6c726e636c780001000d0000800000001769706d61000000" +
                "000000000100010401028304000000396d64617412000a08380cbfb0808680103223100000b6fc328a3bf275e28f0a82637b9477843774667f4d35720b980a8a" +
                "21b7bcaf70"
        const val JXL_CODESTREAM = "ff0ac1414071210800010068004b188b1500d4888cc1e8054200f0a62403f01f25e8dff607a304"
        const val JXL_CONTAINER =
            "0000000c4a584c200d0a870a00000014667479706a786c20000000006a786c200000002f6a786c63" + JXL_CODESTREAM
    }
}
