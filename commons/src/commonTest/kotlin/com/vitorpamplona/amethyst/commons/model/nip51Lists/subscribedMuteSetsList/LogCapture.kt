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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList

import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetsLog
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import com.vitorpamplona.quartz.utils.LogSink

/**
 * Every line logged while [capture] runs, from any tag and any thread, then the previous sink and
 * level back. A test of what the log says, and of what it never says.
 */
internal class LogCapture {
    class Line(
        val level: LogLevel,
        val tag: String,
        val message: String,
        val throwable: Throwable?,
    ) {
        /** All a reader of the log sees: the tag, the message and the exception with its message. */
        override fun toString() = "$level $tag $message${throwable?.let { " $it" } ?: ""}"
    }

    private val lock = KmpLock()
    private val captured = mutableListOf<Line>()

    val lines: List<Line> get() = lock.withLock { captured.toList() }

    /** The lines of [MuteSetsLog.TAG]. */
    val muteSets: List<Line> get() = lines.filter { it.tag == MuteSetsLog.TAG }

    inline fun <T> capture(block: () -> T): T {
        val previousSink = Log.sink
        val previousLevel = Log.minLevel
        Log.minLevel = LogLevel.DEBUG
        Log.sink = LogSink { level, tag, message, throwable -> add(Line(level, tag, message, throwable)) }
        try {
            return block()
        } finally {
            Log.sink = previousSink
            Log.minLevel = previousLevel
        }
    }

    fun add(line: Line) = lock.withLock { captured.add(line) }
}
