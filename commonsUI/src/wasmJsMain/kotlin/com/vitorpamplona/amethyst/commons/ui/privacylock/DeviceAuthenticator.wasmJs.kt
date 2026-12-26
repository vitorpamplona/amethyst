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
package com.vitorpamplona.amethyst.commons.ui.privacylock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.biometric_authentication_failed
import com.vitorpamplona.amethyst.commons.resources.privacy_lock_password_none
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * Never approves: a page can't ask for the device's owner or tell whether the device has a screen
 * lock. What this guards opens instead behind the privacy lock's app password, which the message
 * points to.
 */
@Composable
actual fun rememberDeviceAuthenticator(): DeviceAuthenticator {
    val failed = stringRes(Res.string.biometric_authentication_failed)
    val setPassword = stringRes(Res.string.privacy_lock_password_none)
    return remember(failed, setPassword) { DeviceAuthenticator { _, _, onError -> onError(failed, setPassword) } }
}
