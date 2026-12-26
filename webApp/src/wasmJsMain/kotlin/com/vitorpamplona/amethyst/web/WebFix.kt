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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web

import com.vitorpamplona.amethyst.commons.model.location.GatedDeviceLocation
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHash
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.js

internal class WebFix(
    val latitude: Double,
    val longitude: Double,
)

/**
 * The device's position as geohashes, from the browser's Geolocation API: the shared
 * [GatedDeviceLocation], which listens only while the tab is shown and the user allows it.
 */
internal fun webDeviceLocation(
    scope: CoroutineScope,
    isForeground: StateFlow<Boolean>,
): GatedDeviceLocation<WebFix> =
    GatedDeviceLocation(
        scope = scope,
        isForeground = isForeground,
        locationSource = ::browserFixes,
        toGeoHash = { fix, chars -> GeoHash.encode(fix.latitude, fix.longitude, chars) },
    )

/** [minTimeMs] and [minDistanceM] only pick the accuracy: a page can't space out the fixes. */
@Suppress("UNUSED_PARAMETER")
private fun browserFixes(
    minTimeMs: Long,
    minDistanceM: Float,
): Flow<WebFix> =
    callbackFlow {
        val watch =
            watchPosition(
                highAccuracy = minDistanceM < COARSE_THRESHOLD_M,
                onFix = { latitude, longitude -> trySend(WebFix(latitude, longitude)) },
                onDenied = { close(IllegalStateException("The browser denied this page the location")) },
            )
        awaitClose { clearWatch(watch) }
    }

private fun watchPosition(
    highAccuracy: Boolean,
    onFix: (Double, Double) -> Unit,
    onDenied: () -> Unit,
): Int =
    js(
        """(() => {
            const geolocation = globalThis.navigator.geolocation
            if (!geolocation) { onDenied(); return -1 }
            return geolocation.watchPosition(
                position => onFix(position.coords.latitude, position.coords.longitude),
                error => { if (error.code === error.PERMISSION_DENIED) onDenied() },
                { enableHighAccuracy: highAccuracy, maximumAge: 60000 }
            )
        })()""",
    )

private fun clearWatch(watch: Int): Unit = js("{ if (watch !== -1) globalThis.navigator.geolocation.clearWatch(watch); }")

private const val COARSE_THRESHOLD_M = 500f
