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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The release of [recipe] a machine gets: its tag pinned to the digest the registry says that tag
 * names now, so a set-up machine runs one exact build even if the tag moves later. A recipe with a
 * digest already is taken as it is. When the registry has no image for the tag (a debug build, a
 * version not pushed yet) it is the recipe's fallback; when the registry can't be asked, the tag
 * alone, which the machine then pulls itself.
 */
class RecipeRelease(
    /** The recipe as the app ships it, before any lookup. */
    val recipe: ServerRecipe,
    private val registry: ImageRegistry,
    /** How long a looked-up digest stands before the registry is asked again. */
    private val freshMs: Long = 10 * 60_000L,
) {
    private val mutex = Mutex()
    private var lookedUpAt = 0L
    private val _current = MutableStateFlow(recipe)

    /** The last [resolve]d recipe; [recipe] until the first one. */
    val current: StateFlow<ServerRecipe> = _current.asStateFlow()

    /** The recipe with the digest its tag names now, looked up at most once per [freshMs]. */
    suspend fun resolve(): ServerRecipe =
        mutex.withLock {
            if (recipe.imageDigest != null) return@withLock recipe
            val known = _current.value
            if (known.imageDigest != null && TimeUtils.nowMillis() - lookedUpAt < freshMs) return@withLock known
            val found = registry.lookup("${recipe.imageRepository}:${recipe.imageTag}")
            val resolved =
                when {
                    found.digest != null -> {
                        recipe.copy(imageDigest = found.digest)
                    }

                    found.exists == false && recipe.fallbackTag != null -> {
                        val digest = recipe.fallbackDigest ?: registry.lookup("${recipe.imageRepository}:${recipe.fallbackTag}").digest
                        recipe.copy(imageTag = recipe.fallbackTag, imageDigest = digest)
                    }

                    // No answer: a digest found before still stands; the next call asks again.
                    else -> {
                        if (known.imageDigest != null) known else recipe
                    }
                }
            if (found.exists != null && resolved.imageDigest != null) lookedUpAt = TimeUtils.nowMillis()
            _current.value = resolved
            resolved
        }
}
