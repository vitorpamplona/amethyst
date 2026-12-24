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
package com.vitorpamplona.amethyst.commons.ui.wallet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the device can do with a `lightning:` invoice handed to another app. */
@Immutable
data class WalletAppInfo(
    /** An installed app opens `lightning:` links. */
    val installed: Boolean,
    /** The app the hand-off opens; null when the system would ask which, or cannot name it. */
    val label: String? = null,
    /** That app's launcher icon, already sized; null when there is no single app or no icon. */
    val icon: ImageBitmap? = null,
)

/**
 * Answers "is there a wallet app on this device that would take a Lightning invoice, and
 * which?" for the screens that offer to pay in another app ([WalletAppLauncher]). Android asks
 * the package manager, iOS asks whether anything opens `lightning:`; a platform that cannot
 * tell (Desktop) answers null, and the screens read that as they did before the probe.
 *
 * BOLT12 offers are not probed: they go out as `bitcoin:?lno=`, and the system matches only
 * the `bitcoin:` scheme, so every on-chain wallet would count as able to pay one.
 */
interface WalletAppProbe {
    /** The last answer; null until the first [refresh] and on a platform that cannot tell. */
    val lightning: StateFlow<WalletAppInfo?>

    /** Asks the system again, so an app installed or removed since shows. [iconPx]: the size the icon draws at. */
    suspend fun refresh(iconPx: Int)

    object None : WalletAppProbe {
        override val lightning: StateFlow<WalletAppInfo?> = MutableStateFlow<WalletAppInfo?>(null).asStateFlow()

        override suspend fun refresh(iconPx: Int) {}
    }
}

/**
 * The wallet app a `lightning:` hand-off would open on this device, asked again each time the
 * screen resumes: the user may have gone off to install one. Null where the platform cannot tell.
 */
@Composable
fun rememberLightningWalletApp(): WalletAppInfo? {
    val probe = LocalAppPlatform.current.walletApps
    val info by probe.lightning.collectAsStateWithLifecycle()
    // The largest size a screen draws it at (the payment order's row); the chip scales it down.
    val iconPx = with(LocalDensity.current) { 28.dp.roundToPx() }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(probe, iconPx) {
        val job = scope.launch { probe.refresh(iconPx) }
        onPauseOrDispose { job.cancel() }
    }
    return info
}
