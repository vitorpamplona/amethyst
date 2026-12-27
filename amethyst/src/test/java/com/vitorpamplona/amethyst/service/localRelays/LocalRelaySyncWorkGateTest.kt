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
package com.vitorpamplona.amethyst.service.localRelays

import com.vitorpamplona.amethyst.commons.account.AccountInfo
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The periodic local-relay sync is enqueued only while some signing account has a local relay. */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalRelaySyncWorkGateTest {
    // No account is loaded here, so every check goes through hasLocalRelayServers.
    private val alice = "npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z"
    private val bob = "npub180cvv07tjdrrgpa0j7j7tmnyl2yr6yr7l8j4s3evf6u64th6gkwsyjh6w6"

    private class Recorder {
        val calls = mutableListOf<Boolean>()
    }

    private fun gate(
        saved: MutableStateFlow<List<AccountInfo>?>,
        withLocalRelays: MutableStateFlow<Set<String>>,
        recorder: Recorder,
        scope: CoroutineScope,
    ) = LocalRelaySyncWorkGate(
        savedAccounts = saved,
        allSavedAccounts = { saved.value ?: emptyList() },
        loadedAccounts = MutableStateFlow<Map<HexKey, Account>>(emptyMap()),
        hasLocalRelayServers = { it in withLocalRelays.value },
        scope = scope,
        onLocalRelays = { recorder.calls.add(true) },
        onNoLocalRelays = { recorder.calls.add(false) },
    )

    @Test
    fun cancelsWhenNoAccountHasLocalRelays() =
        runTest {
            val recorder = Recorder()
            val saved = MutableStateFlow<List<AccountInfo>?>(listOf(AccountInfo(alice, hasPrivKey = true)))
            val job = gate(saved, MutableStateFlow(emptySet()), recorder, backgroundScope).start()
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(false), recorder.calls)
            job.cancel()
        }

    @Test
    fun schedulesWhenASavedAccountHasLocalRelaysAndCancelsWhenItLeaves() =
        runTest {
            val recorder = Recorder()
            val saved =
                MutableStateFlow<List<AccountInfo>?>(
                    listOf(AccountInfo(alice, hasPrivKey = true), AccountInfo(bob, hasPrivKey = true)),
                )
            val job = gate(saved, MutableStateFlow(setOf(bob)), recorder, backgroundScope).start()
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(true), recorder.calls)

            // Bob logs out: nobody has a local relay any more.
            saved.value = listOf(AccountInfo(alice, hasPrivKey = true))
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(true, false), recorder.calls)
            job.cancel()
        }

    @Test
    fun ignoresAccountsThatCannotSign() =
        runTest {
            val recorder = Recorder()
            val saved = MutableStateFlow<List<AccountInfo>?>(listOf(AccountInfo(bob)))
            val job = gate(saved, MutableStateFlow(setOf(bob)), recorder, backgroundScope).start()
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(false), recorder.calls)
            job.cancel()
        }
}
