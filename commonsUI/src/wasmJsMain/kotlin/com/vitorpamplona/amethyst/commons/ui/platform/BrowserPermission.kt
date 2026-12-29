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

package com.vitorpamplona.amethyst.commons.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.ui.components.PlatformPermission
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

/**
 * A permission the browser asks for by itself when the page first uses the feature. It answers
 * "granted already?" asynchronously, so [isGranted] is false until it has.
 */
@Stable
internal class BrowserPermission(
    private val name: String,
    private val ask: (onResult: (Boolean) -> Unit) -> Unit,
) : PlatformPermission {
    override var isGranted: Boolean by mutableStateOf(false)
        private set

    private var watcher: JsAny? = null

    override fun launchRequest() = request {}

    fun request(onResult: (granted: Boolean) -> Unit) =
        ask { granted ->
            isGranted = granted
            onResult(granted)
        }

    fun watch() {
        watcher = watchPermission(name) { isGranted = it }
    }

    fun release() {
        watcher?.let { stopWatching(it) }
        watcher = null
    }
}

@Composable
internal fun rememberBrowserMicrophonePermission(): BrowserPermission = rememberBrowserPermission { BrowserPermission("microphone", ::askForMicrophone) }

@Composable
internal fun rememberBrowserLocationPermission(): BrowserPermission = rememberBrowserPermission { BrowserPermission("geolocation", ::askForLocation) }

@Composable
private fun rememberBrowserPermission(create: () -> BrowserPermission): BrowserPermission {
    val permission = remember { create() }
    DisposableEffect(permission) {
        permission.watch()
        onDispose { permission.release() }
    }
    return permission
}

// A later grant isn't told: the screen would act on a request the user refused long ago (start
// recording). The next tap asks again, and the browser then answers by itself.
// A browser that can't be asked about [name] (older Firefox and the microphone) never calls back.
private fun watchPermission(
    name: String,
    onChange: (Boolean) -> Unit,
): JsAny =
    js(
        """(() => {
            const watcher = { stopped: false, status: null }
            const permissions = globalThis.navigator.permissions
            if (permissions) {
                permissions.query({ name: name }).then(status => {
                    if (watcher.stopped) return
                    watcher.status = status
                    status.onchange = () => { if (status.state !== 'granted') onChange(false) }
                    if (status.state === 'granted') onChange(true)
                }, () => {})
            }
            return watcher
        })()""",
    )

private fun stopWatching(watcher: JsAny): Unit =
    js(
        """{
            watcher.stopped = true
            if (watcher.status) watcher.status.onchange = null
        }""",
    )

// The prompt comes with a recording, which is stopped at once: only the answer matters here.
private fun askForMicrophone(onResult: (Boolean) -> Unit): Unit =
    js(
        """{
            const devices = globalThis.navigator.mediaDevices
            if (devices && devices.getUserMedia) {
                devices.getUserMedia({ audio: true }).then(
                    stream => { stream.getTracks().forEach(track => track.stop()); onResult(true) },
                    () => onResult(false)
                )
            } else {
                onResult(false)
            }
        }""",
    )

// Error 1 is a refusal; the others mean the user agreed but no position came.
private fun askForLocation(onResult: (Boolean) -> Unit): Unit =
    js(
        """{
            const geolocation = globalThis.navigator.geolocation
            if (geolocation) {
                geolocation.getCurrentPosition(
                    () => onResult(true),
                    error => onResult(error.code !== 1),
                    { enableHighAccuracy: false, timeout: 10000, maximumAge: 600000 }
                )
            } else {
                onResult(false)
            }
        }""",
    )
