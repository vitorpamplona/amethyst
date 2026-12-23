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
package com.vitorpamplona.amethyst.commons.nip34Git.agents

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.concurrent.Volatile

/**
 * The reviews agents drafted, by item, for this app process: the desktop's coding agents write
 * here ([put]) and so does a review on the user's AI key on any platform. The git screens read
 * [reviews] to offer the draft as the user's review. A platform that keeps them across restarts
 * sets [persist] and calls [load] once at start.
 */
object GitAgentReviews {
    private val state = MutableStateFlow<Map<HexKey, GitAgentReview>>(emptyMap())

    val reviews: StateFlow<Map<HexKey, GitAgentReview>> = state.asStateFlow()

    /** Saves the reviews after each change; null keeps them in memory only. */
    @Volatile
    var persist: ((Collection<GitAgentReview>) -> Unit)? = null

    fun load(saved: Collection<GitAgentReview>) {
        state.value = saved.associateBy { it.itemId }
    }

    fun get(itemId: HexKey): GitAgentReview? = state.value[itemId]

    /** Keeps [review] as the item's draft, in place of an older one. */
    fun put(review: GitAgentReview) {
        state.update { it + (review.itemId to review) }
        persist?.invoke(state.value.values)
    }

    fun discard(itemId: HexKey) {
        if (itemId !in state.value) return
        state.update { it - itemId }
        persist?.invoke(state.value.values)
    }
}
