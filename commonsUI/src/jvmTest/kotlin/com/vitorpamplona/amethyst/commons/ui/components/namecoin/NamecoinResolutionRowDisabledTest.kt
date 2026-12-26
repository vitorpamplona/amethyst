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
package com.vitorpamplona.amethyst.commons.ui.components.namecoin

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.NamecoinSettings
import com.vitorpamplona.amethyst.commons.model.preferences.NamecoinSettingsStore
import com.vitorpamplona.amethyst.commons.service.AppServices
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinResolveOutcome
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NamecoinResolutionRowDisabledTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun disabledNamecoinDoesNotResolveOrDisplayALookup() {
        val settings = MutableStateFlow(NamecoinSettings(enabled = false))
        val settingsStore = mockk<NamecoinSettingsStore> { every { this@mockk.settings } returns settings }
        val resolver = mockk<NamecoinNameResolver>()
        coEvery { resolver.resolveDetailed(any()) } returns NamecoinResolveOutcome.NameNotFound("d/alice")
        val services =
            mockk<AppServices> {
                every { namecoinSettings } returns settingsStore
                every { namecoinResolver } returns resolver
            }

        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalAppServices provides services) {
                NamecoinResolutionRow(
                    searchInput = "alice.bit",
                    accountViewModel = mockk<AccountViewModel>(relaxed = true),
                    onUserResolved = {},
                )
            }
        }
        compose.mainClock.advanceTimeBy(1_000)

        coVerify(exactly = 0) { resolver.resolveDetailed(any()) }
    }

    @Test
    fun disablingNamecoinCancelsAnInflightLookup() {
        val settings = MutableStateFlow(NamecoinSettings(enabled = true))
        val settingsStore = mockk<NamecoinSettingsStore> { every { this@mockk.settings } returns settings }
        val resolver = mockk<NamecoinNameResolver>()
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        coEvery { resolver.resolveDetailed(any()) } coAnswers {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        val services =
            mockk<AppServices> {
                every { namecoinSettings } returns settingsStore
                every { namecoinResolver } returns resolver
            }

        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalAppServices provides services) {
                NamecoinResolutionRow(
                    searchInput = "alice.bit",
                    accountViewModel = mockk<AccountViewModel>(relaxed = true),
                    onUserResolved = {},
                )
            }
        }
        compose.mainClock.advanceTimeBy(300)
        compose.waitUntil { started.isCompleted }

        compose.runOnIdle { settings.value = settings.value.copy(enabled = false) }
        compose.mainClock.advanceTimeBy(16)

        compose.waitUntil { cancelled.isCompleted }
        assertTrue(cancelled.isCompleted)
        coVerify(exactly = 1) { resolver.resolveDetailed(any()) }
    }

    companion object {
        // The compose rule closes its scene after per-test cleanup has run.
        @JvmStatic
        @BeforeClass
        fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

        @JvmStatic
        @AfterClass
        fun resetMainDispatcher() = Dispatchers.resetMain()
    }
}
