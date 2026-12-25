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
package com.vitorpamplona.amethyst.commons.ui.navigation.navs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The screens that own every drag starting on them, so the modal drawer's swipe stays off while
 * one is shown: a web surface filling its screen (The Observer's paper), whose page scrolls itself
 * and can't tell Compose to keep a scroll that drifts sideways. With the drawer open, it still
 * swipes shut. The shell that renders the modal drawer provides one ([LocalDrawerSwipeClaims]).
 */
@Stable
class DrawerSwipeClaims {
    private var count by mutableIntStateOf(0)

    /** Whether a shown screen owns its drags. Snapshot state. */
    val claimed: Boolean get() = count > 0

    internal fun add() {
        count++
    }

    internal fun remove() {
        count--
    }
}

/** The modal drawer shell's [DrawerSwipeClaims]; null where no modal drawer renders (a screen's own window). */
val LocalDrawerSwipeClaims = staticCompositionLocalOf<DrawerSwipeClaims?> { null }

/** Keeps the modal drawer's swipe off while this is composed: for content that owns every drag on it. */
@Composable
fun ClaimDrawerSwipe() {
    val claims = LocalDrawerSwipeClaims.current ?: return
    DisposableEffect(claims) {
        claims.add()
        onDispose { claims.remove() }
    }
}
