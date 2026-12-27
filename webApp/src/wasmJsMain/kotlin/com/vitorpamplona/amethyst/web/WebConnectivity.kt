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

import com.vitorpamplona.amethyst.commons.service.connectivity.ConnectivityStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn

/**
 * The network as the browser tells a page about it: online or not, and, in Chromium, whether it is
 * mobile data or the user asked to save data. A browser never says which network this is, so coming
 * back online counts as a new one, and so does another kind of connection.
 */
class WebConnectivity(
    scope: CoroutineScope,
) {
    private var networkId = 0L
    private var type = connectionType()

    private fun read(): ConnectivityStatus = if (isOnline()) ConnectivityStatus.Active(networkId, isMeteredConnection()) else ConnectivityStatus.Off

    private fun noteType() {
        val now = connectionType()
        if (now != type) networkId++
        type = now
    }

    val status: StateFlow<ConnectivityStatus> =
        merge(onlineEvents().map { networkId++ }, offlineEvents(), networkInformationChanges().map { noteType() })
            .map { read() }
            .stateIn(scope, SharingStarted.Eagerly, read())

    val isMobileOrFalse: StateFlow<Boolean> =
        status
            .map { (it as? ConnectivityStatus.Active)?.isMobile ?: false }
            .stateIn(scope, SharingStarted.Eagerly, isMeteredConnection())

    /** No network counts as metered, as on the other platforms. */
    fun isMeteredOrMobileNow(): Boolean = (status.value as? ConnectivityStatus.Active)?.isMobile ?: true
}
