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
import androidx.compose.runtime.Stable

/**
 * The permission to reach hosts on the device's own network. Android 17 added it
 * (`ACCESS_LOCAL_NETWORK`) and drops those connections without it; older Androids, desktop and
 * iOS report it granted.
 */
@Stable
interface LocalNetworkPermission {
    /** Observable from composition; read again when the app comes back from the settings. */
    val isGranted: Boolean

    /**
     * Asks the user. [onRefused] runs on the main thread when the answer is no, which includes
     * the system answering for them without a dialog after earlier refusals.
     */
    fun request(onRefused: () -> Unit)

    /** Opens the app's page in the system settings, the way back after a refusal. */
    fun openSettings()
}

@Composable
expect fun rememberLocalNetworkPermission(): LocalNetworkPermission

/** For a platform, or an OS version, that has no such permission to ask for. */
object GrantedLocalNetworkPermission : LocalNetworkPermission {
    override val isGranted: Boolean = true

    override fun request(onRefused: () -> Unit) = Unit

    override fun openSettings() = Unit
}
