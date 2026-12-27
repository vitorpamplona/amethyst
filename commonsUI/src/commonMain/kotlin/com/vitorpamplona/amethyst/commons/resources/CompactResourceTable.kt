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
@file:OptIn(InternalResourceApi::class)

package com.vitorpamplona.amethyst.commons.resources

import org.jetbrains.compose.resources.InternalResourceApi
import org.jetbrains.compose.resources.Qualifier
import org.jetbrains.compose.resources.ResourceItem

/**
 * The data behind one resource type's accessors (`Res.string.*`, `Res.plurals.*`), in the compact
 * form `gradle/compact-resource-accessors.gradle.kts` writes in place of Compose's generated
 * initializers. Compose emits a `lazy` block per accessor that builds every `ResourceItem` in code,
 * which cost 119 MB of the iOS binary for 11k strings; this keeps the same values as text data.
 *
 * A resource's items are the `variantSets[set]` variants (a qualifier set and a file path each),
 * in Compose's order, each with its byte offset and size in that file. Numbers are written as
 * fixed-width base-64 digits ([DIGITS]), stored plus one so Compose's `-1` (whole file) fits.
 * Each text table is split into literals of [chunkSize] characters, under the JVM's 64 KB limit on
 * one string constant.
 *
 * - [index]: per resource, then once more as an end marker: the variant set, the first item, the
 *   first character of its key in [keys].
 * - [items]: per item: offset + 1, size + 1.
 * - [keys]: every resource name, concatenated.
 */
internal class CompactResourceTable(
    private val variantQualifiers: Array<Set<Qualifier>>,
    private val variantPaths: Array<String>,
    private val variantSets: Array<IntArray>,
    private val index: Array<String>,
    private val items: Array<String>,
    private val keys: Array<String>,
    private val chunkSize: Int,
    private val setWidth: Int,
    private val itemStartWidth: Int,
    private val keyStartWidth: Int,
    private val offsetWidth: Int,
    private val sizeWidth: Int,
) {
    private val indexWidth = setWidth + itemStartWidth + keyStartWidth
    private val itemWidth = offsetWidth + sizeWidth

    private fun keyStart(resource: Int): Int = number(index, resource * indexWidth + setWidth + itemStartWidth, keyStartWidth).toInt()

    fun key(resource: Int): String {
        val start = keyStart(resource)
        val end = keyStart(resource + 1)
        val builder = StringBuilder(end - start)
        for (position in start until end) {
            builder.append(keys[position / chunkSize][position % chunkSize])
        }
        return builder.toString()
    }

    fun items(resource: Int): Set<ResourceItem> {
        val base = resource * indexWidth
        val variants = variantSets[number(index, base, setWidth).toInt()]
        var position = number(index, base + setWidth, itemStartWidth).toInt() * itemWidth
        val result = LinkedHashSet<ResourceItem>()
        for (variant in variants) {
            val offset = number(items, position, offsetWidth) - 1
            val size = number(items, position + offsetWidth, sizeWidth) - 1
            result.add(ResourceItem(variantQualifiers[variant], variantPaths[variant], offset, size))
            position += itemWidth
        }
        return result
    }

    private fun number(
        table: Array<String>,
        start: Int,
        width: Int,
    ): Long {
        var value = 0L
        for (position in start until start + width) {
            value = value * 64 + digit(table[position / chunkSize][position % chunkSize])
        }
        return value
    }

    private fun digit(char: Char): Int =
        when (char) {
            in '0'..'9' -> char - '0'
            in 'A'..'Z' -> char - 'A' + 10
            in 'a'..'z' -> char - 'a' + 36
            '-' -> 62
            '_' -> 63
            else -> throw IllegalStateException("Not a resource table digit: $char")
        }

    companion object {
        /** The base-64 digits, in value order. The generator writes with the same alphabet. */
        const val DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_"
    }
}
