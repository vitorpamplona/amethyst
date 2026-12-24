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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import com.vitorpamplona.quartz.utils.LogSink
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [Context.close] runs after the verb printed its result: a step that fails there (a full disk, a
 * read-only account dir) is logged and the other steps still run, and nothing escapes to turn the
 * verb's exit 0 into 1.
 */
class ContextCloseTest {
    @Test
    fun aFailedRunStateSaveIsLoggedAndTheRestStillCloses() {
        withSharedAmyHome { home ->
            assertEquals(0, amy("--secret-backend", "plaintext", "--account", "T", "init").exit)
            val root = File(home, ".amy")
            val dataDir = DataDir(File(root, "T").absoluteFile, DataDir.sharedEventsDir(root), "T", SecretStore.from("plaintext", null))

            val warnings = mutableListOf<String>()
            val previousSink = Log.sink
            Log.sink = LogSink { level, tag, message, throwable -> if (level == LogLevel.WARN) synchronized(warnings) { warnings += "$tag: $message ${throwable?.javaClass?.simpleName}" } }
            try {
                val ctx = Context.open(dataDir)
                runBlocking { ctx.store.query<Event>(Filter(limit = 1)) }
                // The save cannot replace a non-empty directory: it throws.
                val state = dataDir.stateFile
                if (state.exists()) assertTrue(state.delete())
                assertTrue(File(state, "blocker").mkdirs())

                ctx.close()

                assertTrue(warnings.any { "run state" in it }, "not logged: $warnings")
            } finally {
                Log.sink = previousSink
            }
            // The store closed, so the next run opens it.
            File(dataDir.stateFile, "blocker").delete()
            dataDir.stateFile.delete()
            Context.open(dataDir).use { ctx -> runBlocking { ctx.store.query<Event>(Filter(limit = 1)) } }
        }
    }
}
