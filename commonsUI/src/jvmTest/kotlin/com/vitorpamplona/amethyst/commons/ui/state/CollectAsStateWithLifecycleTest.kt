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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sun.management.ThreadMXBean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.lang.management.ManagementFactory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import androidx.lifecycle.compose.collectAsStateWithLifecycle as androidxCollectAsStateWithLifecycle

/** Every behaviour is checked on AndroidX's function too: this one replaces it, so they must agree. */
@OptIn(ExperimentalCoroutinesApi::class)
class CollectAsStateWithLifecycleTest {
    private class Collect(
        val name: String,
        val state: @Composable (StateFlow<Int>) -> State<Int>,
        val initial: @Composable (Flow<Int>, Int) -> State<Int>,
    )

    private val androidx = Collect("androidx", { it.androidxCollectAsStateWithLifecycle() }, { flow, first -> flow.androidxCollectAsStateWithLifecycle(first) })
    private val ours = Collect("ours", { it.collectAsStateWithLifecycle() }, { flow, first -> flow.collectAsStateWithLifecycle(first) })

    private class Owner(
        state: Lifecycle.State,
    ) : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = state }
        override val lifecycle: Lifecycle get() = registry
    }

    private var time = 0L

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun resetMainDispatcher() = Dispatchers.resetMain()

    /** Enough frames for a collector to start, emit and recompose. */
    private fun ImageComposeScene.settle() = repeat(5) { render(time++ * 16_000_000L).close() }

    private fun onBoth(
        lifecycle: Lifecycle.State = Lifecycle.State.RESUMED,
        test: (Collect, Owner, scene: (@Composable () -> Unit) -> ImageComposeScene) -> Unit,
    ) = listOf(androidx, ours).forEach { collect ->
        val owner = Owner(lifecycle)
        val scenes = mutableListOf<ImageComposeScene>()
        try {
            test(collect, owner) { content ->
                ImageComposeScene(10, 10, Density(1f)) {
                    CompositionLocalProvider(LocalLifecycleOwner provides owner, content = content)
                }.also {
                    scenes += it
                    it.settle()
                }
            }
        } finally {
            scenes.forEach { it.close() }
        }
    }

    @Test
    fun followsTheFlow() =
        onBoth { collect, _, scene ->
            val flow = MutableStateFlow(1)
            var seen = 0
            val s = scene { seen = collect.state(flow).value }
            assertEquals(1, seen, collect.name)
            flow.value = 2
            s.settle()
            assertEquals(2, seen, collect.name)
        }

    @Test
    fun showsTheInitialValueUntilTheFlowEmits() =
        onBoth { collect, _, scene ->
            val flow = MutableSharedFlow<Int>(extraBufferCapacity = 1)
            var seen = 0
            val s = scene { seen = collect.initial(flow, 7).value }
            assertEquals(7, seen, collect.name)
            assertTrue(flow.tryEmit(8), collect.name)
            s.settle()
            assertEquals(8, seen, collect.name)
        }

    @Test
    fun stopsWithTheLifecycleAndCatchesUpWhenItStartsAgain() =
        onBoth { collect, owner, scene ->
            val flow = MutableStateFlow(1)
            var seen = 0
            val s = scene { seen = collect.state(flow).value }

            owner.registry.currentState = Lifecycle.State.CREATED
            s.settle()
            assertEquals(0, flow.subscriptionCount.value, collect.name)
            flow.value = 2
            s.settle()
            assertEquals(1, seen, collect.name)

            owner.registry.currentState = Lifecycle.State.STARTED
            s.settle()
            assertEquals(1, flow.subscriptionCount.value, collect.name)
            assertEquals(2, seen, collect.name)
        }

    @Test
    fun waitsForTheFirstStart() =
        onBoth(Lifecycle.State.CREATED) { collect, owner, scene ->
            val flow = MutableStateFlow(1)
            val s = scene { collect.state(flow).value }
            assertEquals(0, flow.subscriptionCount.value, collect.name)
            owner.registry.currentState = Lifecycle.State.RESUMED
            s.settle()
            assertEquals(1, flow.subscriptionCount.value, collect.name)
        }

    @Test
    fun aNewFlowReplacesTheOldOne() =
        onBoth { collect, _, scene ->
            val first = MutableStateFlow(1)
            val second = MutableStateFlow(2)
            var current by mutableStateOf(first)
            var seen = 0
            val s = scene { seen = collect.state(current).value }
            current = second
            s.settle()
            assertEquals(2, seen, collect.name)
            assertEquals(0, first.subscriptionCount.value, collect.name)
            assertEquals(1, second.subscriptionCount.value, collect.name)
        }

    @Test
    fun leavingTheCompositionStopsItForGood() =
        onBoth { collect, owner, scene ->
            val flow = MutableStateFlow(1)
            var shown by mutableStateOf(true)
            val s = scene { if (shown) collect.state(flow).value }
            assertEquals(1, flow.subscriptionCount.value, collect.name)
            assertTrue(owner.registry.observerCount >= 1, collect.name)

            shown = false
            s.settle()
            assertEquals(0, flow.subscriptionCount.value, collect.name)
            assertEquals(0, owner.registry.observerCount, collect.name)

            owner.registry.currentState = Lifecycle.State.CREATED
            owner.registry.currentState = Lifecycle.State.RESUMED
            s.settle()
            assertEquals(0, flow.subscriptionCount.value, collect.name)
        }

    /**
     * What a card pays for each flow it observes, from scrolling in to scrolling out. Not compared
     * with AndroidX here: the test's `Dispatchers.Main` makes a Throwable each time it is read, and
     * only AndroidX reads it. `CardScrollBenchmark` compares them on real cards.
     */
    @Test
    fun aCollectedFlowIsCheap() {
        val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean
        val flows = List(200) { MutableStateFlow(it) }
        val owner = Owner(Lifecycle.State.RESUMED)
        var shown by mutableStateOf(false)
        val scene =
            ImageComposeScene(10, 10, Density(1f)) {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    if (shown) flows.forEach { it.collectAsStateWithLifecycle().value }
                }
            }
        try {
            scene.settle()
            var bytes = 0L
            repeat(12) { round ->
                val before = threads.currentThreadAllocatedBytes
                shown = true
                scene.settle()
                shown = false
                scene.settle()
                // The first rounds load classes.
                if (round >= 2) bytes += threads.currentThreadAllocatedBytes - before
            }
            val perFlow = bytes / 10 / flows.size
            println("a collected flow allocates $perFlow bytes")
            assertTrue(perFlow < 8_000, "$perFlow bytes")
        } finally {
            scene.close()
        }
    }
}
