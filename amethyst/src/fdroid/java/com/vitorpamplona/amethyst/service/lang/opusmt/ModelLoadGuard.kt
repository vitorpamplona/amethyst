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
package com.vitorpamplona.amethyst.service.lang.opusmt

import com.vitorpamplona.amethyst.service.lang.TranslationModelUnavailableException
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers models that failed to load or verify, so a broken model is deleted once and then left
 * alone for [cooldownMs] instead of being downloaded or loaded again for every note on screen.
 * [delete] removes the model's files; it is skipped for a [LinkageError], where the files are fine
 * and it is the runtime that can't load on this device.
 */
class ModelLoadGuard(
    private val delete: (String) -> Unit,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val failedAt = ConcurrentHashMap<String, Long>()

    fun isSuspended(name: String): Boolean {
        val at = failedAt[name] ?: return false
        if (clock() - at < cooldownMs) return true
        failedAt.remove(name, at)
        return false
    }

    /** [name] failed; [deleteFiles] says whether its files are bad too. */
    fun markFailed(
        name: String,
        deleteFiles: Boolean = true,
    ) {
        failedAt[name] = clock()
        if (deleteFiles) delete(name)
    }

    /**
     * Opens model [name] with [open]. While it is suspended this throws
     * [TranslationModelUnavailableException] without trying; when [open] throws, the model is
     * marked failed (and its files deleted) and the error goes to the caller.
     */
    fun <T> load(
        name: String,
        open: () -> T,
    ): T {
        if (isSuspended(name)) throw TranslationModelUnavailableException()
        try {
            return open()
        } catch (e: LinkageError) {
            markFailed(name, deleteFiles = false)
            throw e
        } catch (e: Exception) {
            markFailed(name)
            throw e
        }
    }

    fun clear() = failedAt.clear()

    companion object {
        const val DEFAULT_COOLDOWN_MS = 30 * 60 * 1000L
    }
}

/**
 * Collects the native resources an initializer opens and, if it throws, closes every one of them
 * (newest first) before the error goes on, so a half-built object never leaks what it created.
 */
class OpenedResources {
    private val opened = ArrayList<AutoCloseable>()

    fun <T : AutoCloseable> add(resource: T): T = resource.also { opened.add(it) }

    fun closeAll(cause: Throwable) {
        for (resource in opened.asReversed()) {
            try {
                resource.close()
            } catch (t: Throwable) {
                cause.addSuppressed(t)
            }
        }
        opened.clear()
    }

    companion object {
        inline fun <T> build(block: (OpenedResources) -> T): T {
            val resources = OpenedResources()
            try {
                return block(resources)
            } catch (t: Throwable) {
                resources.closeAll(t)
                throw t
            }
        }
    }
}
