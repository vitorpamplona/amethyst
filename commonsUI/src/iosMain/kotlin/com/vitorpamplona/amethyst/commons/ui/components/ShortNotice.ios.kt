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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.runtime.Composable
import com.vitorpamplona.quartz.utils.Log

// No system toast here: the app shows it itself (InAppShortNoticeHost).
private val shortNotice =
    ShortNotice { message ->
        Log.d("ShortNotice") { message }
        InAppShortNotices.show(message, InAppShortNotices.SHORT_MS)
    }

private val longNotice =
    ShortNotice { message ->
        Log.d("ShortNotice") { message }
        InAppShortNotices.show(message, InAppShortNotices.LONG_MS)
    }

@Composable
actual fun rememberShortNotice(): ShortNotice = shortNotice

@Composable
actual fun rememberLongNotice(): ShortNotice = longNotice
