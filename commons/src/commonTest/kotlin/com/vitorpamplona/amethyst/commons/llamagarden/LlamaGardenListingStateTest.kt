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
package com.vitorpamplona.amethyst.commons.llamagarden

import com.vitorpamplona.quartz.llamagarden.torrent.ModelTorrentEvent
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class LlamaGardenListingStateTest {
    private val sig = "0".repeat(128)
    private val curator = LlamaGardenDefaults.CURATORS.first()
    private val stranger = "1".repeat(64)

    private fun listing(author: String) = ModelTorrentEvent("a".repeat(64), author, 1, arrayOf(arrayOf("d", "b".repeat(40))), "", sig)

    private fun label(
        author: String,
        verdict: String,
        at: Long,
    ) = LabelEvent("c".repeat(64), author, at, arrayOf(arrayOf("L", "llama.garden"), arrayOf("l", verdict, "llama.garden"), arrayOf("e", "a".repeat(64))), "", sig)

    @Test
    fun onlyACuratorDecidesAndTheirLatestWordStands() {
        assertEquals(LlamaGardenListingState.CURATED, LlamaGardenListingState.of(listing(curator), emptyList()))
        assertEquals(LlamaGardenListingState.PENDING, LlamaGardenListingState.of(listing(stranger), listOf(label(stranger, "approve", 5))))
        assertEquals(LlamaGardenListingState.APPROVED, LlamaGardenListingState.of(listing(stranger), listOf(label(curator, "reject", 1), label(curator, "approve", 2))))
        assertEquals(LlamaGardenListingState.REJECTED, LlamaGardenListingState.of(listing(stranger), listOf(label(curator, "approve", 1), label(curator, "reject", 2))))
    }
}
