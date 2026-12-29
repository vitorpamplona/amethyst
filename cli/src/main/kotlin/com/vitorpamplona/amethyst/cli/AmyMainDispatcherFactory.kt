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
@file:OptIn(InternalCoroutinesApi::class)

package com.vitorpamplona.amethyst.cli

import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.internal.MainDispatcherFactory
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext

/**
 * amy's `Dispatchers.Main`: one daemon thread. The apps' view models launch on Main (a
 * `BaseAccountViewModel` does as it is built, for `amy mcp --app`), and a JVM without a UI has none;
 * Swing's would start AWT, which amy keeps off. Found by kotlinx.coroutines through
 * `META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory`.
 */
class AmyMainDispatcherFactory : MainDispatcherFactory {
    override val loadPriority = 0

    override fun createDispatcher(allFactories: List<MainDispatcherFactory>): MainCoroutineDispatcher = AmyMainDispatcher.QUEUED
}

private class AmyMainDispatcher(
    private val runsInPlace: Boolean,
) : MainCoroutineDispatcher() {
    override val immediate: MainCoroutineDispatcher get() = if (runsInPlace) this else IMMEDIATE

    override fun isDispatchNeeded(context: CoroutineContext) = !runsInPlace || Thread.currentThread() !== thread

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) = executor.execute(block)

    override fun toString() = if (runsInPlace) "Dispatchers.Main.immediate[amy]" else "Dispatchers.Main[amy]"

    companion object {
        @Volatile
        private var thread: Thread? = null

        private val executor =
            Executors.newSingleThreadExecutor { task ->
                Thread(task, "amy-main").apply {
                    isDaemon = true
                    thread = this
                }
            }

        val QUEUED = AmyMainDispatcher(runsInPlace = false)
        val IMMEDIATE = AmyMainDispatcher(runsInPlace = true)
    }
}
