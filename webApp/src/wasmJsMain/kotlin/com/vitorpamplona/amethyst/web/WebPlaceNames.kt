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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.model.location.PlaceHit
import com.vitorpamplona.amethyst.commons.model.location.PlaceIndex
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.ExperimentalWasmJsInterop

/**
 * City names and the place search, from the site's own list of towns ([PlaceIndex]): a page has no
 * geocoder, and asking one on the web would tell it where the user is. The list, 1 MB, is fetched when
 * the first name is needed.
 */
internal object WebPlaceNames {
    private const val TAG = "WebPlaceNames"
    private const val LIST = "places.bin"
    private const val MAX_TRIES = 3
    private const val MAX_CACHED = 500

    private val loading = Mutex()
    private var index: PlaceIndex? = null

    /** A place without a name keeps its null, so nothing looks for it again. */
    private val names = LinkedHashMap<String, String?>()

    /** The name of [geohash], once the list is here. */
    fun cached(geohash: String): String? {
        if (geohash in names) return names[geohash]
        val places = index ?: return null
        val name = places.nameOf(geohash)
        names[geohash] = name
        if (names.size > MAX_CACHED) names.remove(names.keys.first())
        return name
    }

    /** The name of [geohash], or the geohash itself when it has none or the list can't be had. */
    suspend fun resolve(geohash: String): String {
        load()
        return cached(geohash) ?: geohash
    }

    suspend fun search(query: String): List<PlaceHit> = load()?.search(query, ::countryName).orEmpty()

    private suspend fun load(): PlaceIndex? =
        index ?: loading.withLock {
            index ?: fetchList()?.also {
                index = it
                Log.d(TAG) { "${it.size} places" }
            }
        }

    private suspend fun fetchList(): PlaceIndex? {
        var wait = 1_000L
        repeat(MAX_TRIES) { attempt ->
            try {
                val text =
                    suspendCancellableCoroutine { continuation ->
                        fetchUnzipped(
                            LIST,
                            onText = { if (continuation.isActive) continuation.resume(it) },
                            onFailed = { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(it)) },
                        )
                    }
                return PlaceIndex.parse(text) { delay(1) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not read the list of places", e)
                if (attempt < MAX_TRIES - 1) delay(wait)
                wait *= 2
            }
        }
        return null
    }
}

/** The place's name: at once when the list is here, else [onLoading] while it comes. */
@Composable
internal fun WebLoadCityName(
    geohashStr: String,
    onLoading: (@Composable () -> Unit)?,
    content: @Composable (String) -> Unit,
) {
    var name by remember(geohashStr) { mutableStateOf(WebPlaceNames.cached(geohashStr)) }
    val resolved = name
    if (resolved != null) {
        content(resolved)
    } else {
        onLoading?.invoke()
        LaunchedEffect(geohashStr) { name = WebPlaceNames.resolve(geohashStr) }
    }
}

/** The country's name in the browser's language. */
private fun countryName(code: String): String =
    js(
        """(() => {
            try {
                return new Intl.DisplayNames([globalThis.navigator.language, 'en'], { type: 'region' }).of(code) || code
            } catch (e) {
                return code
            }
        })()""",
    )

/** The text of a gzip file of this site, also from a server that says it is gzip, for which the browser unzips it. */
private fun fetchUnzipped(
    path: String,
    onText: (String) -> Unit,
    onFailed: (String) -> Unit,
): Unit =
    js(
        """{
            const read = async () => {
                const response = await fetch(path)
                if (!response.ok) throw new Error('HTTP ' + response.status)
                const bytes = new Uint8Array(await response.arrayBuffer())
                if (bytes[0] !== 0x1f || bytes[1] !== 0x8b) return new TextDecoder().decode(bytes)
                return new Response(new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'))).text()
            }
            read().then(onText, error => onFailed(String(error)))
        }""",
    )
