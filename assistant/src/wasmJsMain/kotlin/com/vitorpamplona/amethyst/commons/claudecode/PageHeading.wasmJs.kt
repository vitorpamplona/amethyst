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

package com.vitorpamplona.amethyst.commons.claudecode

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.js

actual fun pageHeadingsOf(html: String): List<PageHeading> =
    Json.parseToJsonElement(headingsAsJson(html)).jsonArray.map { heading ->
        val (tag, text, lede) = heading as JsonArray
        PageHeading(tag.jsonPrimitive.content, text.jsonPrimitive.content, lede.jsonPrimitive.contentOrNull)
    }

/** `[[tag, text, lede or null], …]`. The browser's own parser: such a document runs no script and loads nothing. */
private fun headingsAsJson(html: String): String =
    js(
        """(() => {
            const text = element => element.textContent.replace(/\s+/g, ' ').trim()
            const headings = new DOMParser().parseFromString(html, 'text/html').querySelectorAll('h1, h2, h3')
            return JSON.stringify(Array.from(headings, heading => {
                let next = heading.nextElementSibling
                while (next && next.tagName !== 'P') next = next.nextElementSibling
                return [heading.tagName.toLowerCase(), text(heading), next ? text(next) : null]
            }))
        })()""",
    )
