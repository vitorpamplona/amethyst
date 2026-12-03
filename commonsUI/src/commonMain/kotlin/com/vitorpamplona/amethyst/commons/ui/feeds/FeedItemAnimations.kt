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
 * - a card that is still sliding is drawn where it was, over its neighbours, while the list moves;
 *   one that scrolls off screen mid-slide is kept and pinned to the viewport's edge until its slide
 *   ends, instead of leaving with the list;
 * - a removed card fades out at the spot it was last drawn (beneath the list), and shows through
 *   wherever the cards around it have not slid into place yet.
 *
 * Both leave stale cards over the feed for a few hundred milliseconds. Snapping while
 * [ScrollableState.isScrollInProgress] (drags, flings and programmatic scrolls alike) ends them in
 * one frame: an animation that starts during a scroll is a snap, and one already running when a
 * scroll starts jumps to its end on the next frame. Nothing recomposes when a scroll starts or
 * stops, and an idle list animates exactly as `animateItem()` does by default.
 *
 * Appearance is left to the default fade-in: a card that fades in is placed by the scroll like any
 * other, so it cannot drift.
 *
 * One gap: a slide that gets a new target while it is still running (the layout changed again, or
 * the card left the screen mid-slide) continues on the lazy layout's own interruption spring, which
 * no spec passed here can replace. Jumping running slides to their end when the scroll starts
 * keeps that rare: only a slide that started in the last frame or two before the scroll can be
 * caught by it.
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
 * A snap when an animation starts during a scroll, else [animated] until a scroll starts.
 * `vectorize` runs once per animation, when `Animatable.animateTo` builds it, so each animation gets
 * its own [SettleOnScroll]. [isScrolling] is read outside composition: at the start, then once a
 * frame while the animation runs.
 */
private class SnapWhileScrolling<T>(
    private val animated: FiniteAnimationSpec<T>,
    private val isScrolling: () -> Boolean,
) : FiniteAnimationSpec<T> {
    private val snap = snap<T>()

    override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<T, V>): VectorizedFiniteAnimationSpec<V> =
        if (isScrolling()) {
            snap.vectorize(converter)
        } else {
            SettleOnScroll(animated.vectorize(converter), isScrolling)
        }
}

/**
 * Plays [animated] until a scroll starts, then holds its target for the rest of the animation, so a
 * slide or fade-out that began while the list was idle does not keep playing over a moving list.
 * Once settled it stays settled, even if the scroll stops before the animation's time runs out.
 *
 * The animation's duration is fixed when it starts, so a settled animation still runs to the end of
 * it, holding the target: invisible for a fade-out, in place for a slide.
 */
private class SettleOnScroll<V : AnimationVector>(
    private val animated: VectorizedFiniteAnimationSpec<V>,
    private val isScrolling: () -> Boolean,
) : VectorizedFiniteAnimationSpec<V> {
    private var settled = false

    // The spring's end velocity: estimating its duration is not free, and a settled animation is
    // asked for its velocity every frame until its time runs out.
    private var endVelocity: V? = null

    private fun settled(): Boolean {
        if (!settled && isScrolling()) settled = true
        return settled
    }

    override fun getValueFromNanos(
        playTimeNanos: Long,
        initialValue: V,
        targetValue: V,
        initialVelocity: V,
    ): V = if (settled()) targetValue else animated.getValueFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)

    override fun getVelocityFromNanos(
        playTimeNanos: Long,
        initialValue: V,
        targetValue: V,
        initialVelocity: V,
    ): V =
        if (settled()) {
            endVelocity ?: animated.getEndVelocity(initialValue, targetValue, initialVelocity).also { endVelocity = it }
        } else {
            animated.getVelocityFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)
        }

    override fun getDurationNanos(
        initialValue: V,
        targetValue: V,
        initialVelocity: V,
    ): Long = animated.getDurationNanos(initialValue, targetValue, initialVelocity)
}
