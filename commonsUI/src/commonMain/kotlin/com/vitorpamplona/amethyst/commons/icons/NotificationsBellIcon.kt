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
package com.vitorpamplona.amethyst.commons.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The app's notifications bell mark: a flared, rounded outline bell with a joined
 * clapper arc. Carried at its native 256 grid where the 16-unit wall thickness
 * renders at 1.5dp on a 24dp viewport, matching the weight-300 Material Symbols
 * beside it in navigation.
 *
 * Source: Phosphor Icons "bell" (regular, https://phosphoricons.com), MIT.
 */
private val NOTIFICATIONS_BELL_PATH =
    "M221.8,175.94C216.25,166.38,208,139.33,208,104a80,80,0,1,0,-160,0" +
        "c0,35.34,-8.26,62.38,-13.81,71.94A16,16,0,0,0,48,200H88.81" +
        "a40,40,0,0,0,78.38,0H208a16,16,0,0,0,13.8,-24.06Z" +
        "M128,216a24,24,0,0,1,-22.62,-16h45.24A24,24,0,0,1,128,216Z" +
        "M48,184c7.7,-13.24,16,-43.92,16,-80a64,64,0,1,1,128,0" +
        "c0,36.05,8.28,66.73,16,80Z"

val NotificationsBellIcon: ImageVector by lazy {
    ImageVector
        .Builder(
            name = "NotificationsBell",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 256f,
            viewportHeight = 256f,
        ).apply {
            addPath(
                pathData = addPathNodes(NOTIFICATIONS_BELL_PATH),
                fill = SolidColor(Color.Black),
            )
        }.build()
}
