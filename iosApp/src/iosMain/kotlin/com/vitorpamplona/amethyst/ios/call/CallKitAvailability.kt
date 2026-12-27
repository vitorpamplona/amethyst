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
package com.vitorpamplona.amethyst.ios.call

import platform.StoreKit.SKPaymentQueue

/**
 * Whether this install may use CallKit, the system call UI.
 *
 * Apple removes apps that use CallKit from the China App Store (China's MIIT rules), so the app
 * stays on sale there with CallKit switched off: when the App Store storefront of the signed-in
 * Apple ID is China (StoreKit's country code `CHN`), no `CXProvider` is ever made and calls run on
 * the app's own call screen only (see `IosCallCoordinator`). iosApp/store/README.md, "Availability".
 *
 * The storefront is read when a call starts or rings, so it follows the Apple ID in use. With no
 * storefront at all (no App Store account, some simulators) CallKit stays on.
 */
internal object CallKitAvailability {
    /** The ISO 3166-1 alpha-3 code StoreKit gives the China storefront. */
    const val CHINA_STOREFRONT = "CHN"

    /** False on the China storefront: then the app must not create a `CXProvider`. */
    fun isCallKitAllowed(): Boolean = storefrontCountryCode() != CHINA_STOREFRONT

    /** The App Store storefront's country (`SKStorefront.countryCode`, iOS 13+), or null when there is none. */
    @Suppress("DEPRECATION")
    fun storefrontCountryCode(): String? = SKPaymentQueue.defaultQueue().storefront?.countryCode
}
