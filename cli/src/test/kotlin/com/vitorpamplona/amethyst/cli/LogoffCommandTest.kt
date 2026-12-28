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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.fs.FsEventStore
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/** `amy logoff` removes the account's events from the SQLite store and from an older file store. */
class LogoffCommandTest {
    private val stranger = NostrSignerSync(KeyPair())

    @Test
    fun purgesTheAccountFromBothStoresAndKeepsOthers() =
        withSharedAmyHome { home ->
            assertEquals(0, amy("--account", "gone", "--secret-backend", "plaintext", "init").exit)
            val pubkey = JsonNode.parse(amy("--account", "gone", "--json", "whoami").stdout)["hex"].asText()
            val toAccount: Event = stranger.sign(1L, 1, arrayOf(arrayOf("p", pubkey)), "to the account")
            val other: Event = stranger.sign(2L, 1, emptyArray(), "unrelated")
            onStores(home) { store -> listOf(toAccount, other).forEach { store.insert(it) } }

            val dryRun = amy("--account", "gone", "--json", "logoff")
            assertEquals(2, dryRun.exit)
            assertEquals(2, JsonNode.parse(dryRun.stdout)["events_to_purge"].asInt())

            val done = amy("--account", "gone", "--json", "logoff", "--yes")
            assertEquals(0, done.exit)
            assertEquals(2, JsonNode.parse(done.stdout)["events_purged"].asInt())
            onStores(home) { store -> assertEquals(listOf(other.id), store.query<Event>(Filter(kinds = listOf(1))).map { it.id }) }
        }

    private fun onStores(
        home: File,
        body: suspend (IEventStore) -> Unit,
    ) = runBlocking {
        val root = File(home, ".amy")
        val shared = DataDir.sharedEventsDbFile(root).apply { parentFile.mkdirs() }
        listOf(EventStore(dbName = shared.absolutePath, relay = null), FsEventStore(root = Path(DataDir.sharedEventsDir(root).absolutePath)))
            .forEach { store ->
                try {
                    body(store)
                } finally {
                    store.close()
                }
            }
    }
}
