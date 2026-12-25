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

import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.vitorpamplona.amethyst.commons.service.connectivity.hasLocalNetworkProtection

@OptIn(ExperimentalPermissionsApi::class)
@Composable
actual fun rememberLocalNetworkPermission(): LocalNetworkPermission {
    // A constant for the life of the process, so the composition never changes shape.
    if (!hasLocalNetworkProtection) return GrantedLocalNetworkPermission

    val context = LocalContext.current
    val pendingRefusal = remember { arrayOfNulls<() -> Unit>(1) }
    val state =
        rememberPermissionState(Manifest.permission.ACCESS_LOCAL_NETWORK) { granted ->
            if (!granted) pendingRefusal[0]?.invoke()
            pendingRefusal[0] = null
        }
    return remember(state, context) {
        object : LocalNetworkPermission {
            override val isGranted: Boolean get() = state.status.isGranted

            override fun request(onRefused: () -> Unit) {
                pendingRefusal[0] = onRefused
                state.launchPermissionRequest()
            }

            override fun openSettings() = context.openAppSettings()
        }
    }
}
