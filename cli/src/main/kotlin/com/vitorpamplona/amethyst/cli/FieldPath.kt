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
package com.vitorpamplona.amethyst.cli

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * `--field`'s dotted path into a result: `event.id`, or `events.id` for that of every element of a
 * list (`events.0.id` for one). A key that itself holds a dot, such as a relay url, matches whole.
 */
internal object FieldPath {
    /** The values at [path], or null when it leads nowhere or to a null. An empty list has it, with no values. */
    fun find(
        root: JsonElement,
        path: String,
    ): List<JsonElement>? =
        when {
            root is JsonNull -> {
                null
            }

            path.isEmpty() -> {
                listOf(root)
            }

            root is JsonObject -> {
                val key = root.keys.filter { path == it || path.startsWith("$it.") }.maxByOrNull { it.length }
                key?.let { find(root.getValue(it), path.substring(it.length).removePrefix(".")) }
            }

            root is JsonArray -> {
                val index = path.substringBefore('.').toIntOrNull()
                when {
                    index != null -> root.getOrNull(index)?.let { find(it, path.substringAfter('.', "")) }
                    root.isEmpty() -> emptyList()
                    else -> root.mapNotNull { find(it, path) }.ifEmpty { null }?.flatten()
                }
            }

            else -> {
                null
            }
        }

    /** What a caller could have asked for instead: the top-level keys, those with a value. */
    fun names(root: JsonElement): List<String> =
        when (root) {
            is JsonObject -> root.filterValues { it !is JsonNull }.keys.toList()
            is JsonArray -> root.flatMap(::names).distinct()
            else -> emptyList()
        }
}
