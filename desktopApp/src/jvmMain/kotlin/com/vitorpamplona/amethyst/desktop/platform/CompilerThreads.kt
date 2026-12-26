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
package com.vitorpamplona.amethyst.desktop.platform

import com.sun.jna.LastErrorException
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.vitorpamplona.quartz.utils.Log
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Keeps the JVM's compiler from taking the processor away from what it compiles for.
 *
 * The first minutes of a start are when most code gets compiled, and scrolling into new posts is where it
 * hurts: on four cores the optimizing compiler (C2) alone kept two of them busy. Its first thread
 * stays as it is, so the code always gets faster, however busy the app is. The others only get the
 * time nobody else wants, which is all they need on a computer with cores to spare.
 *
 * Linux only: there threads have a scheduling class each. The packages start with
 * `-XX:-UseDynamicNumberOfCompilerThreads`, so all of these threads exist when this runs.
 * Measured in `desktopApp/plans/2026-11-20-desktop-scroll-benchmark.md`, "Compiling in the time that is left".
 */
object CompilerThreads {
    private const val TAG = "CompilerThreads"

    /** The kernel keeps 15 characters of a thread's name: "C2 CompilerThread1" loses its end. */
    private const val C2_THREAD = "C2 CompilerThre"

    /** `SCHED_IDLE` in Linux's `sched.h`. */
    private const val SCHED_IDLE = 5

    fun yieldToTheApp() {
        if (!PlatformInfo.host.isLinux) return
        // Off for A/B runs against a start without it.
        if (System.getProperty("amethyst.yieldingCompiler") == "false") return
        // Loading JNA takes a moment that the start should not wait for.
        thread(isDaemon = true, name = "compiler-threads") {
            try {
                val extra = extraThreads(File("/proc/self/task"))
                if (extra.isEmpty()) return@thread
                val libC = Native.load("c", LibC::class.java)
                val param = Memory(Int.SIZE_BYTES.toLong()).apply { setInt(0, 0) }
                extra.forEach { libC.sched_setscheduler(it, SCHED_IDLE, param) }
                Log.d(TAG) { "${extra.size} compiler threads only use idle time" }
            } catch (e: Throwable) {
                // Only slower while the code warms up.
                Log.w(TAG, "Could not lower the priority of the compiler threads", e)
            }
        }
    }

    /** The ids of the C2 threads in [tasks], a `/proc/<pid>/task` folder, without the one that started first. */
    internal fun extraThreads(tasks: File): List<Int> =
        tasks
            .listFiles()
            .orEmpty()
            .filter { nameOf(it) == C2_THREAD }
            .mapNotNull { it.name.toIntOrNull() }
            .sorted()
            .drop(1)

    private fun nameOf(task: File): String? =
        try {
            File(task, "comm").readText().trimEnd('\n')
        } catch (_: IOException) {
            null // The thread ended meanwhile.
        }

    @Suppress("FunctionName")
    private interface LibC : Library {
        @Throws(LastErrorException::class)
        fun sched_setscheduler(
            pid: Int,
            policy: Int,
            param: Pointer,
        ): Int
    }
}
