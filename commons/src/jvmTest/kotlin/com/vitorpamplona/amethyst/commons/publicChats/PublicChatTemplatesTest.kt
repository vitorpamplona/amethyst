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
package com.vitorpamplona.amethyst.commons.publicChats

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.publicChats.actions.PublicChatTemplates
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip28PublicChat.base.ChannelDataNorm
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The NIP-28 channel events the app's channel form and `amy chat` both build. */
class PublicChatTemplatesTest {
    private val creator = NostrSignerInternal(KeyPair())
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://a.example")!!
    private val info = ChannelDataNorm("Cats", "about", "https://pic.example/a.png", listOf(relay))

    @Test
    fun mergedKeepsWhatIsLeftOutAndClearsWhatIsEmpty() {
        val renamed = PublicChatTemplates.merged(info, name = "Dogs")
        assertEquals("Dogs", renamed.name)
        assertEquals("about", renamed.about)
        assertEquals("https://pic.example/a.png", renamed.picture)
        assertEquals(listOf(relay), renamed.relays)

        val cleared = PublicChatTemplates.merged(info, about = "", relays = emptyList())
        assertEquals("Cats", cleared.name)
        assertEquals("", cleared.about)
        assertEquals(emptyList(), cleared.relays)
    }

    @Test
    fun anEditNamesTheChannelAndIsNewerThanTheLastOne() =
        runTest {
            val cache = EventCache()
            val create: ChannelCreateEvent = creator.sign(PublicChatTemplates.create(info))
            cache.justConsume(create, relay, true)
            val channel = cache.getOrCreatePublicChatChannel(create.id)
            assertTrue(PublicChatTemplates.canEdit(channel, creator.pubKey))
            assertFalse(PublicChatTemplates.canEdit(channel, "f".repeat(64)))

            // An edit dated ahead of this device's clock: the next one must still win over it.
            val ahead = TimeUtils.now() + 100
            val first: ChannelMetadataEvent = creator.sign(PublicChatTemplates.edit(channel, PublicChatTemplates.merged(channel.info, name = "Dogs")).copyAt(ahead))
            cache.justConsume(first, relay, true)
            assertEquals("Dogs", channel.info.name)

            val template = PublicChatTemplates.edit(channel, PublicChatTemplates.merged(channel.info, name = "Birds"))
            assertTrue(template.createdAt > ahead)
            assertEquals(create.id, template.tags.first { it[0] == "e" }[1])
            assertTrue(template.content.contains("Birds") && template.content.contains("about"), template.content)
        }

    private fun <T : Event> EventTemplate<T>.copyAt(at: Long) = EventTemplate<T>(at, kind, tags, content)
}
