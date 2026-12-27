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
package com.vitorpamplona.amethyst.web

import com.vitorpamplona.amethyst.commons.model.preferences.SecretEncryption
import com.vitorpamplona.amethyst.commons.routstr.DataStoreRoutstrPurchaseStore
import com.vitorpamplona.amethyst.commons.routstr.RoutstrService

/**
 * Routstr, the sats-paid AI nodes, as on Android: each account's purchases stay on this device until
 * the key is in its kind 12000, and are followed again on launch. A pending purchase may hold a key or
 * unclaimed change, so here it is encrypted with the browser's own key. There is no Tor, so no onion.
 */
fun webRoutstr(modules: WebAppModules): RoutstrService =
    RoutstrService(
        http = modules.roleBasedHttpClientBuilder,
        store = DataStoreRoutstrPurchaseStore(modules.appStores, SecretEncryption()),
        torEnabled = { false },
        scope = modules.applicationIOScope,
    )
