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

import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** Every relay of a personal server keeps its events in [StaticConfig.PersonalSection.data_dir] across a restart. */
class PersonalServerRestartTest {
    @Test
    fun allThreeRelaysKeepTheirEvents() =
        runBlocking {
            val owner = NostrSignerSync()
            val dir = Files.createTempDirectory("personal-restart").toFile()
            val config = StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path))

            fun open() = PersonalServer(config, "ws://127.0.0.1:7490/".normalizeRelayUrl(), verify = true, parallelVerify = false, fullTextSearch = true, Nip11RelayInformation(), NegentropySettings.Default)
            try {
                open().use { server ->
                    server.inbox.store.insert(owner.sign(TextNoteEvent.build("public")))
                    server.dm.store.insert(GiftWrapEvent.create(owner.sign(TextNoteEvent.build("dm")), owner.pubKey))
                    server.private.store.insert(owner.sign(TextNoteEvent.build("private")))
                }
                open().use { server ->
                    assertEquals(1, server.inbox.store.count(Filter()), "inbox")
                    assertEquals(1, server.dm.store.count(Filter()), "dm")
                    assertEquals(1, server.private.store.count(Filter()), "private")
                }
                assertEquals(setOf("dm.sqlite", "inbox.sqlite", "pending.sqlite", "private.sqlite"), dir.list()!!.filter { it.endsWith(".sqlite") }.toSet())
            } finally {
                dir.deleteRecursively()
            }
        }
}
