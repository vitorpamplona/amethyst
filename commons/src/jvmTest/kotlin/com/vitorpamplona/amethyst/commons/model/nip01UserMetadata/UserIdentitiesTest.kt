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
package com.vitorpamplona.amethyst.commons.model.nip01UserMetadata

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip39ExtIdentities.DiscordIdentity
import com.vitorpamplona.quartz.nip39ExtIdentities.ExternalIdentitiesEvent
import com.vitorpamplona.quartz.nip39ExtIdentities.GitHubIdentity
import com.vitorpamplona.quartz.nip39ExtIdentities.identityClaims
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UserIdentitiesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val keys = KeyPair()
    private val signer = NostrSignerInternal(keys)
    private val state = UserMetadataState(signer, LocalCache, scope, AccountSettings(keys))

    @AfterTest
    fun tearDown() = scope.cancel()

    private suspend fun holdGitHubAndDiscord() {
        val event = signer.sign(ExternalIdentitiesEvent.build(listOf(GitHubIdentity("alice", "gist"), DiscordIdentity("al", "1/2/3"))))
        assertTrue(LocalCache.justConsume(event, null, true))
    }

    private fun ExternalIdentitiesEvent.claimed() = identityClaims().map { it.platformIdentity() }.toSet()

    @Test
    fun aProofThatCannotBeReadKeepsTheClaimItWouldReplace() =
        runTest {
            holdGitHubAndDiscord()

            val next = state.sendNewUserIdentities(github = "gist.github.com alice", discordUsername = "", discord = "https://discord.com/channels/4/5/6")

            assertEquals(setOf("github:alice", "discord:al"), next.claimed())
        }

    @Test
    fun aBlankProofRemovesTheClaim() =
        runTest {
            holdGitHubAndDiscord()

            assertEquals(setOf("discord:al"), state.sendNewUserIdentities(github = " ").claimed())
        }

    @Test
    fun twoSavesInOneSecondAreBothKept() =
        runTest {
            holdGitHubAndDiscord()

            val first = state.sendNewUserIdentities(github = "")
            assertTrue(LocalCache.justConsume(first, null, true))
            val second = state.sendNewUserIdentities(discordUsername = "", discord = "")

            assertTrue(second.createdAt > first.createdAt)
            assertTrue(LocalCache.justConsume(second, null, true))
            assertEquals(second.id, state.getExternalIdentitiesEvent()?.id)
        }
}
