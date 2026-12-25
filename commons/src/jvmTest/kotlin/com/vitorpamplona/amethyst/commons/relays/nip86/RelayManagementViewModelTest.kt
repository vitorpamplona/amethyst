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
package com.vitorpamplona.amethyst.commons.relays.nip86

import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.awaitValue
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Method
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Response
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class RelayManagementViewModelTest {
    private val harness = MuteSetScreenHarness()
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://managed-relay.example")!!

    @AfterTest
    fun tearDown() = harness.close()

    /** A relay that answers each method with [answers], and `true` to any other. */
    private fun managing(vararg answers: Pair<String, String>) =
        harness.track(
            RelayManagementViewModel(relay, harness.account()) { _, request ->
                JsonMapper.fromJson<Nip86Response>("""{"result":${answers.toMap()[request.method] ?: "true"}}""")
            },
        )

    @Test
    fun anAnswerThatCannotBeReadIsAnErrorNotACrash() =
        runTest {
            val viewModel = managing(Nip86Method.LIST_BLOCKED_IPS to """[["not", "an", "object"]]""")

            viewModel.loadBlockedIps()

            assertNotNull(viewModel.error.awaitValue { it != null })
        }

    @Test
    fun aNewCodeShowsEvenIfTheRelayCannotListThem() =
        runTest {
            val viewModel = managing(Nip86Method.SUPPORTED_METHODS to """["createclaim","deleteclaim"]""")
            viewModel.loadSupportedMethods()
            viewModel.supportedMethods.awaitValue { it.isNotEmpty() }

            viewModel.createClaim("invite")
            assertEquals(listOf("invite"), viewModel.claims.awaitValue { it.isNotEmpty() })

            viewModel.deleteClaim("invite")
            viewModel.claims.awaitValue { it.isEmpty() }
        }
}
