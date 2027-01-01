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
package com.vitorpamplona.amethyst.commons.ui.state

import androidx.compose.runtime.Composable
import androidx.compose.runtime.InternalComposeApi
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.State
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

/**
 * AndroidX's `collectAsStateWithLifecycle`, for a screen that composes many of them: the same
 * state, collected while the lifecycle is at least STARTED, for a fraction of the garbage.
 *
 * A note card observes about 25 flows. AndroidX starts three nested coroutines and a mutex for
 * each, and cancels them all when the card scrolls away. This starts one coroutine for each flow,
 * which took 15% off everything the UI thread allocates for a card (`CardScrollBenchmark`).
 */
@Composable
fun <T> StateFlow<T>.collectAsStateWithLifecycle(): State<T> = collectWhileStarted(value)

/** The same for a [Flow] with no value of its own: [initialValue] until it emits. */
@Composable
fun <T> Flow<T>.collectAsStateWithLifecycle(initialValue: T): State<T> = collectWhileStarted(initialValue)

@OptIn(InternalComposeApi::class)
@Composable
private fun <T> Flow<T>.collectWhileStarted(initialValue: T): State<T> {
    // Not keyed on the flow, as in AndroidX: a new flow's first value replaces the old one's last.
    val state = remember { mutableStateOf(initialValue) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The context LaunchedEffect launches in.
    val context = currentComposer.applyCoroutineContext
    remember(this, lifecycle) { StartedCollector(this, lifecycle, context, state) }
    return state
}

/** One for every collector: `cancel()` writes a message and makes an exception for each job it stops. */
private val notShown = CancellationException("Left the composition, or its lifecycle stopped")

/** Collects [flow] into [state] while it is in the composition and [lifecycle] is STARTED. */
private class StartedCollector<T>(
    private val flow: Flow<T>,
    private val lifecycle: Lifecycle,
    private val context: CoroutineContext,
    private val state: MutableState<T>,
) : RememberObserver,
    LifecycleEventObserver {
    private var job: Job? = null

    // Catches up with the current state before it returns: a started lifecycle starts it here.
    override fun onRemembered() = lifecycle.addObserver(this)

    override fun onStateChanged(
        source: LifecycleOwner,
        event: Lifecycle.Event,
    ) {
        when (event) {
            Lifecycle.Event.ON_START -> {
                stop()
                // Starts here, on the UI thread already, rather than as one more task queued on it
                // for each flow of each card.
                job = CoroutineScope(context).launch(start = CoroutineStart.UNDISPATCHED) { flow.collect { state.value = it } }
            }

            Lifecycle.Event.ON_STOP -> {
                stop()
            }

            else -> {}
        }
    }

    override fun onForgotten() {
        lifecycle.removeObserver(this)
        stop()
    }

    // Never remembered, so never started.
    override fun onAbandoned() {}

    private fun stop() {
        job?.cancel(notShown)
        job = null
    }
}
