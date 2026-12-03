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
package com.vitorpamplona.amethyst.commons.ui.feeds

import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.IntOffset

/**
 * The specs a feed passes to `Modifier.animateItem`, so its cards slide and fade while the user
 * reads but snap while the list scrolls:
 *
 * ```
 * val animations = rememberFeedItemAnimations(listState)
 * items(...) { Row(Modifier.animateItem(placementSpec = animations.placement, fadeOutSpec = animations.fadeOut)) }
 * ```
 *
 * Why not the defaults: during a fling cards keep changing height (their content arrives after
 * the first frame) and the feed keeps changing (new notes, notes hidden or replaced). Each change
 * starts a placement or fade-out animation, and the lazy layout plays those outside the scroll:
 * - a removed card fades out at the spot it was last drawn, painted **above** every other card,
 *   while the list keeps moving under it;
 * - a card that scrolls off screen mid-slide is kept and pinned to the viewport's edge until its
 *   slide ends, instead of leaving with the list.
 *
 * Both draw stale cards on top of the feed for a few hundred milliseconds. Snapping while
 * [ScrollableState.isScrollInProgress] (drags, flings and programmatic scrolls alike) ends them in
 * one frame. The spec is chosen when each animation starts, so nothing recomposes when a scroll
 * starts or stops, and an idle list animates exactly as `animateItem()` does by default.
 *
 * Appearance is left to the default fade-in: a card that fades in is placed by the scroll like any
 * other, so it cannot drift.
 *
 * One gap: a slide that began before the scroll and gets a new target during it continues on the
 * lazy layout's own interruption spring, which no spec passed here can replace.
 */
@Stable
class FeedItemAnimations(
    isScrolling: () -> Boolean,
) {
    val placement: FiniteAnimationSpec<IntOffset> =
        SnapWhileScrolling(
            spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold),
            isScrolling,
        )

    val fadeOut: FiniteAnimationSpec<Float> =
        SnapWhileScrolling(
            spring(stiffness = Spring.StiffnessMediumLow),
            isScrolling,
        )
}

@Composable
fun rememberFeedItemAnimations(state: ScrollableState): FeedItemAnimations = remember(state) { FeedItemAnimations { state.isScrollInProgress } }

/**
 * Picks [animated] or a snap each time an animation starts (`vectorize` runs once per animation,
 * when `Animatable.animateTo` builds it), so [isScrolling] is read outside composition.
 */
private class SnapWhileScrolling<T>(
    private val animated: FiniteAnimationSpec<T>,
    private val isScrolling: () -> Boolean,
) : FiniteAnimationSpec<T> {
    private val snap = snap<T>()

    override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<T, V>): VectorizedFiniteAnimationSpec<V> = if (isScrolling()) snap.vectorize(converter) else animated.vectorize(converter)
}
