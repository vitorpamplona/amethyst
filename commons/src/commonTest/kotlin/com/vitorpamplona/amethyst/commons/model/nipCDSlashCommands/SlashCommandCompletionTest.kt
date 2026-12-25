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
package com.vitorpamplona.amethyst.commons.model.nipCDSlashCommands

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgTag
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgType
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ScopeTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SlashCommandCompletionTest {
    private val bot = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val other = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))
    private val me = "a".repeat(64)

    private suspend fun NostrSignerInternal.command(
        name: String,
        vararg scopes: ScopeTag,
    ): SlashCommandEvent = sign(SlashCommandEvent.build(name, name, "", scopes = scopes.toList(), dTag = "cmd/$name"))

    @Test
    fun onlyATriggerStillBeingTypedIsCompleted() {
        assertEquals("", SlashCommandCompletion.prefixOf("/"))
        assertEquals("ba", SlashCommandCompletion.prefixOf("/ba"))
        assertNull(SlashCommandCompletion.prefixOf(""))
        assertNull(SlashCommandCompletion.prefixOf(" /ba"))
        assertNull(SlashCommandCompletion.prefixOf("gm /ba"))
        assertNull(SlashCommandCompletion.prefixOf("/ban "))
        assertNull(SlashCommandCompletion.prefixOf("/etc/hosts"))
        assertNull(SlashCommandCompletion.prefixOf("//"))
    }

    @Test
    fun suggestsTheCommandsInScopeThatStartWithTheText() =
        runTest {
            val ban = bot.command("ban", ScopeTag.OfKind(9))
            val balance = bot.command("balance")
            val kick = bot.command("kick")
            val installed = listOf(ban, balance, kick)

            assertEquals(listOf(ban, balance), SlashCommandCompletion.suggestions("/ba", installed, me, SlashCommandTarget(9)))
            assertEquals(listOf(balance), SlashCommandCompletion.suggestions("/ba", installed, me, SlashCommandTarget(1)))
            assertEquals(emptyList(), SlashCommandCompletion.suggestions("ba", installed, me, SlashCommandTarget(9)))
        }

    @Test
    fun theAuthorIsNamedOnlyWhenTheTriggerIsShared() =
        runTest {
            val mine = bot.command("ban")
            val theirs = other.command("ban")

            assertEquals("/ban ", SlashCommandCompletion.triggerFor(mine, listOf(mine)))
            assertEquals("/ban@nostr:${bot.pubKey.hexToByteArray().toNpub()} ", SlashCommandCompletion.triggerFor(mine, listOf(mine, theirs)))
        }

    @Test
    fun usageMarksTheOptionalArguments() =
        runTest {
            val ban =
                bot.sign(
                    SlashCommandEvent.build(
                        command = "ban",
                        title = "Ban",
                        description = "",
                        args = listOf(ArgTag("target", ArgType.PUBKEY, required = true), ArgTag("reason", ArgType.TEXT, required = false)),
                    ),
                )
            assertEquals("/ban <target> [reason]", ban.usage())
        }
}
