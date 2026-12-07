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
package com.vitorpamplona.amethyst.ios.browser

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusDenied
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLAuthorizationStatusRestricted
import platform.CoreLocation.kCLLocationAccuracyHundredMeters
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.timeIntervalSince1970
import platform.darwin.NSObject

/**
 * Where a web page in the in-app browser asked to be (`navigator.geolocation`), from Core Location, once
 * the shared site settings let it ask. One per page, on the main thread. iOS asks the user for the
 * location the first time (while in use, approximate unless they choose precise), and the updates stop
 * while nothing waits for one or the page is out of sight.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosBrowserGeolocation {
    sealed interface Fix {
        class Position(
            val latitude: Double,
            val longitude: Double,
            val accuracyM: Double,
            val timestampMs: Long,
        ) : Fix

        /** The W3C codes: 1 permission denied, 2 position unavailable, 3 timeout. */
        class Error(
            val code: Int,
            val message: String,
        ) : Fix
    }

    private class Request(
        val watch: Boolean,
        val deliver: (Fix) -> Unit,
    )

    private val requests = LinkedHashMap<String, Request>()
    private var manager: CLLocationManager? = null
    private var last: Fix.Position? = null
    private var active = true

    private val delegate =
        object : NSObject(), CLLocationManagerDelegateProtocol {
            override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
                if (requests.isNotEmpty()) run()
            }

            override fun locationManager(
                manager: CLLocationManager,
                didUpdateLocations: List<*>,
            ) {
                val location = didUpdateLocations.lastOrNull() as? CLLocation ?: return
                val fix =
                    location.coordinate.useContents {
                        Fix.Position(latitude, longitude, location.horizontalAccuracy, (location.timestamp.timeIntervalSince1970 * 1000).toLong())
                    }
                last = fix
                deliver(fix, toWatches = true)
            }

            override fun locationManager(
                manager: CLLocationManager,
                didFailWithError: NSError,
            ) {
                when (didFailWithError.code) {
                    // kCLErrorLocationUnknown: no fix yet, and Core Location keeps trying.
                    LOCATION_UNKNOWN -> Unit

                    DENIED -> fail(Fix.Error(PERMISSION_DENIED, "User denied Geolocation"))

                    else -> deliver(Fix.Error(POSITION_UNAVAILABLE, "Position unavailable"), toWatches = false)
                }
            }
        }

    /**
     * Answers request [id] through [deliver]: once, or on every update while [watch] until [stop]. A one-off
     * that accepts a fix up to [maxAgeMs] old gets the last one at once when it is that fresh.
     */
    fun request(
        id: String,
        watch: Boolean,
        maxAgeMs: Long,
        deliver: (Fix) -> Unit,
    ) {
        val cached = last
        if (!watch && cached != null && maxAgeMs > 0 && nowMs() - cached.timestampMs <= maxAgeMs) {
            deliver(cached)
            return
        }
        if (requests.size >= MAX_REQUESTS && id !in requests) {
            deliver(Fix.Error(POSITION_UNAVAILABLE, "Too many location requests"))
            return
        }
        requests[id] = Request(watch, deliver)
        // A watch gets the last fix at once, then the updates, as browsers do.
        if (watch && cached != null) deliver(cached)
        run()
    }

    fun stop(id: String) {
        requests.remove(id)
        if (requests.isEmpty()) manager?.stopUpdatingLocation()
    }

    /** The page went out of sight (false) or came back (true): no updates while nobody sees it. */
    fun setActive(active: Boolean) {
        if (this.active == active) return
        this.active = active
        if (active) {
            if (requests.isNotEmpty()) run()
        } else {
            manager?.stopUpdatingLocation()
        }
    }

    /** A new document, or the page closed: every request ends unanswered. */
    fun stopAll() {
        requests.clear()
        manager?.stopUpdatingLocation()
    }

    private fun run() {
        if (!active) return
        val manager =
            manager ?: CLLocationManager().also {
                it.delegate = delegate
                it.desiredAccuracy = kCLLocationAccuracyHundredMeters
                manager = it
            }
        when (manager.authorizationStatus) {
            kCLAuthorizationStatusNotDetermined -> manager.requestWhenInUseAuthorization()
            kCLAuthorizationStatusDenied, kCLAuthorizationStatusRestricted -> fail(Fix.Error(PERMISSION_DENIED, "User denied Geolocation"))
            else -> manager.startUpdatingLocation()
        }
    }

    private fun deliver(
        fix: Fix,
        toWatches: Boolean,
    ) {
        val waiting = requests.entries.filter { toWatches || !it.value.watch }
        waiting.forEach { (id, request) -> if (!request.watch) requests.remove(id) }
        waiting.forEach { it.value.deliver(fix) }
        if (requests.isEmpty()) manager?.stopUpdatingLocation()
    }

    private fun fail(error: Fix.Error) {
        val waiting = requests.values.toList()
        requests.clear()
        manager?.stopUpdatingLocation()
        waiting.forEach { it.deliver(error) }
    }

    private fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

    companion object {
        const val PERMISSION_DENIED = 1
        const val POSITION_UNAVAILABLE = 2

        private const val LOCATION_UNKNOWN = 0L
        private const val DENIED = 1L
        private const val MAX_REQUESTS = 16
    }
}
