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
package com.vitorpamplona.amethyst.commons.model.payments

import kotlin.concurrent.Volatile

/**
 * Whether this front end offers the wallets whose funds the app itself holds, for the payment
 * paths that run outside a composition and so cannot read the UI's `AppPlatform.offersInAppWallets`
 * (the zap rails resolve their default source here). A build with the wallets turned off (an
 * iOS build for an individual App Store account, guideline 3.1.5(i)) offers no cashu wallet:
 * with its screens gone, the user could neither see the balance nor pick the wallet, so no
 * payment may come from it either, however the default was chosen.
 *
 * Front ends set it once at startup, before the first account loads. The default offers them.
 */
object InAppWallets {
    @Volatile
    var offered: Boolean = true
}
