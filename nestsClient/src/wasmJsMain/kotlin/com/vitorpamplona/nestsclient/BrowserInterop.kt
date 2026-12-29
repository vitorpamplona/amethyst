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
@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalWasmInterop::class, UnsafeWasmMemoryApi::class)

package com.vitorpamplona.nestsclient

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.js
import kotlin.wasm.ExperimentalWasmInterop
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.WebAssembly
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator

/** A promise the browser rejected, with its reason. */
internal class BrowserException(
    message: String,
) : RuntimeException(message)

/** A JavaScript promise whose value is a [T], or nothing. */
internal external interface JsPromise<T : JsAny?> : JsAny

/** The promise's value (null for `undefined`); [BrowserException] when it is rejected. */
internal suspend fun <T : JsAny?> JsPromise<T>.await(): T? {
    val promise = this
    return suspendCancellableCoroutine { continuation ->
        settle(
            promise = promise,
            onValue = { if (continuation.isActive) continuation.resume(it) },
            onError = { if (continuation.isActive) continuation.resumeWithException(BrowserException(it)) },
        )
    }
}

private fun <T : JsAny?> settle(
    promise: JsPromise<T>,
    onValue: (T?) -> Unit,
    onError: (String) -> Unit,
): Unit =
    js(
        """{
            promise.then(
                value => onValue(value === undefined ? null : value),
                error => onError(error && error.name ? error.name + ': ' + error.message : String(error)))
        }""",
    )

/** A JavaScript `Uint8Array`. */
internal external interface JsBytes : JsAny {
    val length: Int
}

/** A JavaScript `Int16Array`: PCM samples. */
internal external interface JsSamples : JsAny {
    val length: Int
}

// Neither side sees the other's arrays, so they go through the module's linear memory in one copy:
// what a room moves is small (a stream's chunk, an Opus packet, 20 ms of samples).

/** A copy of these bytes for JavaScript. */
internal fun ByteArray.toJsBytes(): JsBytes {
    val source = this
    if (source.isEmpty()) return noBytes()
    return withScopedMemoryAllocator { allocator ->
        val buffer = allocator.allocate(source.size)
        for (i in source.indices) (buffer + i).storeByte(source[i])
        bytesFromMemory(wasmMemory, buffer.address.toDouble(), source.size)
    }
}

/** A copy of these bytes for Kotlin. */
internal fun JsBytes.toByteArray(): ByteArray {
    val source = this
    val result = ByteArray(source.length)
    if (result.isEmpty()) return result
    withScopedMemoryAllocator { allocator ->
        val buffer = allocator.allocate(result.size)
        bytesToMemory(wasmMemory, buffer.address.toDouble(), source)
        for (i in result.indices) result[i] = (buffer + i).loadByte()
    }
    return result
}

/** A copy of these samples for JavaScript. */
internal fun ShortArray.toJsSamples(): JsSamples {
    val source = this
    if (source.isEmpty()) return noSamples()
    return withScopedMemoryAllocator { allocator ->
        val buffer = allocator.allocate(source.size * 2)
        for (i in source.indices) (buffer + i * 2).storeShort(source[i])
        samplesFromMemory(wasmMemory, buffer.address.toDouble(), source.size)
    }
}

/** A copy of these samples for Kotlin. */
internal fun JsSamples.toShortArray(): ShortArray {
    val source = this
    val result = ShortArray(source.length)
    if (result.isEmpty()) return result
    withScopedMemoryAllocator { allocator ->
        val buffer = allocator.allocate(result.size * 2)
        samplesToMemory(wasmMemory, buffer.address.toDouble(), source)
        for (i in result.indices) result[i] = (buffer + i * 2).loadShort()
    }
    return result
}

private fun noBytes(): JsBytes = js("new Uint8Array(0)")

private fun noSamples(): JsSamples = js("new Int16Array(0)")

// The address is a Double: an Int would turn negative past 2 GB. `slice` copies out of the memory.
private fun bytesFromMemory(
    memory: WebAssembly.Memory,
    address: Double,
    size: Int,
): JsBytes = js("new Uint8Array(memory.buffer, address, size).slice()")

private fun bytesToMemory(
    memory: WebAssembly.Memory,
    address: Double,
    source: JsBytes,
): Unit = js("{ new Uint8Array(memory.buffer, address, source.length).set(source); }")

private fun samplesFromMemory(
    memory: WebAssembly.Memory,
    address: Double,
    size: Int,
): JsSamples = js("new Int16Array(memory.buffer, address, size).slice()")

private fun samplesToMemory(
    memory: WebAssembly.Memory,
    address: Double,
    source: JsSamples,
): Unit = js("{ new Int16Array(memory.buffer, address, source.length).set(source); }")
