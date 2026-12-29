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
@file:OptIn(ExperimentalWasmInterop::class, ExperimentalWasmJsInterop::class, UnsafeWasmMemoryApi::class)

package com.vitorpamplona.amethyst.commons.ui.platform

import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.wasm.ExperimentalWasmInterop
import kotlin.wasm.unsafe.Pointer
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.WebAssembly
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator

// Bytes between Kotlin and JavaScript. Neither side sees the other's arrays, so they go through the
// module's linear memory, a chunk at a time: a call into JavaScript per byte would be far slower.

/** A JavaScript `Uint8Array`. */
internal external interface JsBytes : JsAny {
    val length: Int
}

private const val CHUNK_SIZE = 64 * 1024

/** A copy of this array for JavaScript. */
internal fun ByteArray.toJsBytes(): JsBytes {
    val source = this
    val result = newJsBytes(source.size)
    if (source.isEmpty()) return result
    withScopedMemoryAllocator { allocator ->
        val buffer = allocator.allocate(minOf(CHUNK_SIZE, source.size))
        var offset = 0
        while (offset < source.size) {
            val count = minOf(CHUNK_SIZE, source.size - offset)
            for (i in 0 until count) (buffer + i).storeByte(source[offset + i])
            copyFromMemory(wasmMemory, buffer.jsAddress(), count, result, offset)
            offset += count
        }
    }
    return result
}

/** A copy of these bytes for Kotlin. */
internal fun JsBytes.toByteArray(): ByteArray {
    val source = this
    val result = ByteArray(source.length)
    if (result.isEmpty()) return result
    withScopedMemoryAllocator { allocator ->
        val buffer = allocator.allocate(minOf(CHUNK_SIZE, result.size))
        var offset = 0
        while (offset < result.size) {
            val count = minOf(CHUNK_SIZE, result.size - offset)
            copyToMemory(wasmMemory, buffer.jsAddress(), count, source, offset)
            for (i in 0 until count) result[offset + i] = (buffer + i).loadByte()
            offset += count
        }
    }
    return result
}

/** The address as JavaScript counts it: an Int would turn negative past 2 GB. */
private fun Pointer.jsAddress(): Double = address.toDouble()

private fun newJsBytes(size: Int): JsBytes = js("new Uint8Array(size)")

private fun copyFromMemory(
    memory: WebAssembly.Memory,
    address: Double,
    count: Int,
    target: JsBytes,
    offset: Int,
): Unit = js("{ target.set(new Uint8Array(memory.buffer, address, count), offset); }")

private fun copyToMemory(
    memory: WebAssembly.Memory,
    address: Double,
    count: Int,
    source: JsBytes,
    offset: Int,
): Unit = js("{ new Uint8Array(memory.buffer, address, count).set(source.subarray(offset, offset + count)); }")
