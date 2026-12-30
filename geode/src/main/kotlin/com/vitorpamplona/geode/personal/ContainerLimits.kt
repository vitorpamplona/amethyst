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
package com.vitorpamplona.geode.personal

import java.io.File

/**
 * What the container geode runs in may use, from its control group at [root]: cgroup v2's files, or
 * v1's. A server on its own machine has no limits here; one on a shared cluster (a managed app) is
 * killed at its limit however much memory the host still has.
 */
class ContainerLimits(
    private val root: File = File("/sys/fs/cgroup"),
) {
    class Memory(
        val limit: Long,
        val available: Long,
    )

    /**
     * The memory limit and what is left of it, or null without one. The files' page cache counts as
     * available, as it does in `MemAvailable`: the kernel drops it before it kills anything.
     * v1 says "no limit" with a number near [Long.MAX_VALUE], so callers compare with the host's.
     */
    fun memory(): Memory? {
        val limit = number("memory.max") ?: number("memory/memory.limit_in_bytes") ?: return null
        val used = number("memory.current") ?: number("memory/memory.usage_in_bytes") ?: return null
        val cache =
            stat(File(root, "memory.stat"), "inactive_file", "active_file")
                ?: stat(File(root, "memory/memory.stat"), "total_inactive_file", "total_active_file")
                ?: 0
        return Memory(limit, (limit - used + cache).coerceIn(0, limit))
    }

    /** Whether the container gets less processor time than the host has. */
    fun hasCpuLimit(): Boolean {
        val v2 = text("cpu.max")?.substringBefore(' ')
        if (v2 != null) return v2.toLongOrNull() != null
        return (number("cpu/cpu.cfs_quota_us") ?: -1) > 0
    }

    private fun text(path: String): String? = runCatching { File(root, path).readText().trim() }.getOrNull()

    /** Null for a missing file, and for v2's `max`. */
    private fun number(path: String): Long? = text(path)?.toLongOrNull()

    private fun stat(
        file: File,
        vararg names: String,
    ): Long? =
        runCatching {
            file.readLines().sumOf { line ->
                if (line.substringBefore(' ') in names) line.substringAfter(' ').trim().toLong() else 0L
            }
        }.getOrNull()
}
