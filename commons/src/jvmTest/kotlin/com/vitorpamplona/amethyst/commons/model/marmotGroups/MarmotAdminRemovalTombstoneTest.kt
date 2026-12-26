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
package com.vitorpamplona.amethyst.commons.model.marmotGroups

import com.vitorpamplona.amethyst.commons.model.AccountMarmotActions
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * An admin's removal (kind 4891) leaves a "message deleted" row where the message stood, as an
 * author's own deletion does and as White Noise shows it ("An admin deleted this message"). The
 * admin who removed it saw the row just vanish (interop lab, White Noise Android walk).
 */
class MarmotAdminRemovalTombstoneTest {
    private val signer = NostrSignerSync(KeyPair())
    private val group = "a".repeat(64)

    private fun rumor(content: String): ChatEvent {
        val signed = signer.sign<ChatEvent>(1_000, ChatEvent.KIND, emptyArray(), content)
        return ChatEvent(signed.id, signed.pubKey, signed.createdAt, signed.tags, signed.content, "")
    }

    private fun placeholdersIn(
        groups: MarmotGroupList,
        id: String,
    ) = groups.rooms
        .get(group)!!
        .messages
        .filterIsInstance<MarmotDeletedMessageNote>()
        .filter { it.deletedId == id }

    @Test
    fun anAdminRemovalLeavesADeletedRow() {
        val groups = MarmotGroupList(signer.pubKey)
        val message = AccountMarmotActions.indexMarmotInnerEvent(EventCache(), rumor("to be removed")).note
        groups.addMessage(group, message)

        groups.applyAdminRemoval(group, message.idHex, message)

        assertFalse(message in groups.rooms.get(group)!!.messages)
        val row = placeholdersIn(groups, message.idHex).single()
        assertEquals(message.author, row.author)
        assertEquals(message.createdAt(), row.createdAt())
    }

    @Test
    fun aMessageWhoseRemovalCameFirstLandsAsADeletedRowOnce() {
        val groups = MarmotGroupList(signer.pubKey)
        val message = AccountMarmotActions.indexMarmotInnerEvent(EventCache(), rumor("removed before it landed")).note
        groups.applyAdminRemoval(group, message.idHex, null)

        groups.addMessage(group, message)
        // The restart replay adds every stored message again.
        groups.addMessage(group, message)

        assertFalse(message in groups.rooms.get(group)!!.messages)
        assertEquals(1, placeholdersIn(groups, message.idHex).size)
    }
}
