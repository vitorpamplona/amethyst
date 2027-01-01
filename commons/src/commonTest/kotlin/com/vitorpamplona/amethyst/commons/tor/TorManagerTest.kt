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
package com.vitorpamplona.amethyst.commons.tor

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Unit tests for [TorManager]'s self-heal logic. Drives the manager with in-memory
 * [TorBackend] + [TorPreferencesPort] fakes and a virtual clock so the 45s watchdog
 * delay and 5-min cooldown can be exercised in milliseconds.
 *
 * Companion integration test in `amethyst/src/androidTest/.../tor/TorBootstrapInstrumentedTest.kt`
 * covers the real-Arti bootstrap path on-device (currently @Ignore'd; see file for enable steps).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TorManagerTest {
    private val relay = NormalizedRelayUrl("wss://relay.example/")

    // ------------------------------------------------------------------
    // construction + persisted state
    // ------------------------------------------------------------------

    @Test
    fun `init loads persisted bypass approval`() =
        runTest(UnconfinedTestDispatcher()) {
            val recent = 1_000_000_000_000L
            val prefs = FakeTorPreferences(initialApprovalMs = recent)
            val manager = buildManager(prefs = prefs, clock = { recent + 1_000L })

            advanceUntilIdle()

            assertTrue(manager.rememberedApprovalActive())
        }

    @Test
    fun `init does not flag approval when none persisted`() =
        runTest(UnconfinedTestDispatcher()) {
            val manager = buildManager()
            advanceUntilIdle()

            assertFalse(manager.rememberedApprovalActive())
        }

    @Test
    fun `rememberedApprovalActive is false once outside the 1h window`() =
        runTest(UnconfinedTestDispatcher()) {
            val now = 1_000_000_000_000L
            val tooOld = now - TorManager.APPROVAL_REMEMBER_MS - 1L
            val prefs = FakeTorPreferences(initialApprovalMs = tooOld)
            val manager = buildManager(prefs = prefs, clock = { now })

            advanceUntilIdle()

            assertFalse(manager.rememberedApprovalActive())
        }

    // ------------------------------------------------------------------
    // torType change clears the bypass loop
    // ------------------------------------------------------------------

    @Test
    fun `torType change clears in-memory bypass and persisted approval`() =
        runTest(UnconfinedTestDispatcher()) {
            val prefs = FakeTorPreferences(initialApprovalMs = 999L)
            val manager = buildManager(prefs = prefs)
            advanceUntilIdle()

            manager.sessionBypass.value = true

            prefs.setTorType(TorType.OFF)
            advanceUntilIdle()

            assertFalse(manager.sessionBypass.value)
            assertEquals(0L, prefs.lastBypassApprovalMs)
        }

    @Test
    fun `approveBypassForOneHour sets sessionBypass and persists timestamp`() =
        runTest(UnconfinedTestDispatcher()) {
            val now = 1_000_000_000_000L
            val prefs = FakeTorPreferences()
            val manager = buildManager(prefs = prefs, clock = { now })
            advanceUntilIdle()

            manager.approveBypassForOneHour()
            advanceUntilIdle()

            assertTrue(manager.sessionBypass.value)
            assertEquals(now, prefs.lastBypassApprovalMs)
            assertTrue(manager.rememberedApprovalActive())
        }

    // ------------------------------------------------------------------
    // onNetworkChange — drops client + clears bypass + primes cooldown
    // ------------------------------------------------------------------

    @Test
    fun `onNetworkChange clears bypass and persisted approval and resets backend`() =
        runTest(UnconfinedTestDispatcher()) {
            val prefs = FakeTorPreferences(initialApprovalMs = 12345L)
            val backend = FakeTorBackend()
            val manager = buildManager(prefs = prefs, backend = backend)
            advanceUntilIdle()
            manager.sessionBypass.value = true

            manager.onNetworkChange()
            advanceUntilIdle()

            assertFalse(manager.sessionBypass.value)
            assertEquals(0L, prefs.lastBypassApprovalMs)
            assertTrue(backend.resetCount >= 1, "onNetworkChange should reset backend at least once")
        }

    @Test
    fun `onNetworkChange primes cooldown so the watchdog does not double-reset`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            // Constant clock — the only way self-heal would fire is if onNetworkChange
            // failed to prime lastSelfHealAtMs.
            val manager = buildManager(backend = backend, clock = { 1_000_000_000_000L })
            advanceUntilIdle()
            val resetCountBefore = backend.resetCount

            manager.onNetworkChange()
            advanceUntilIdle()

            // Status is back at Connecting after the network-change reset cycle.
            // Advance past the 45s watchdog; cooldown must suppress a second reset.
            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()

            // Exactly one extra reset from onNetworkChange itself, none from the watchdog.
            assertEquals(resetCountBefore + 1, backend.resetCount)
            assertEquals(0, backend.resetWithCleanStateCount)
        }

    // ------------------------------------------------------------------
    // onReturnToForeground — the SOCKS listener after an iOS suspension
    // ------------------------------------------------------------------

    @Test
    fun `onReturnToForeground counts a rebound listener and resets nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            backend.listenerRecovery = ListenerRecovery.RESTARTED

            manager.onReturnToForeground()
            advanceUntilIdle()

            assertEquals(1, backend.recoverCount)
            assertEquals(1, manager.listenerRestarts.value, "clients built for the dead listener are rebuilt")
            assertEquals(0, backend.resetCount)
            assertEquals(0, backend.resetWithCleanStateCount)
        }

    @Test
    fun `onReturnToForeground leaves a healthy listener alone`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            backend.listenerRecovery = ListenerRecovery.HEALTHY

            manager.onReturnToForeground()
            advanceUntilIdle()

            assertEquals(1, backend.recoverCount)
            assertEquals(0, manager.listenerRestarts.value)
            assertEquals(0, backend.resetCount)
        }

    @Test
    fun `onReturnToForeground resets warm when the listener cannot be recovered`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend, clock = { 1_000_000_000_000L })
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            val startsBefore = backend.startCount
            backend.listenerRecovery = ListenerRecovery.FAILED

            manager.onReturnToForeground()
            advanceUntilIdle()

            assertEquals(1, backend.resetCount, "a warm reset, keeping the guards and the cache")
            assertEquals(0, backend.resetWithCleanStateCount)
            assertTrue(backend.startCount > startsBefore, "the reset re-enters INTERNAL and starts Tor again")

            // The reset primed the self-heal cooldown: the watchdog does not reset again on top.
            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()
            assertEquals(1, backend.resetCount)
        }

    @Test
    fun `onReturnToForeground does nothing while bypassed or off or external`() =
        runTest(UnconfinedTestDispatcher()) {
            val prefs = FakeTorPreferences()
            val backend = FakeTorBackend()
            val manager = buildManager(prefs = prefs, backend = backend)
            advanceUntilIdle()
            backend.listenerRecovery = ListenerRecovery.FAILED

            manager.sessionBypass.value = true
            manager.onReturnToForeground()
            advanceUntilIdle()
            manager.sessionBypass.value = false

            prefs.setTorType(TorType.OFF)
            advanceUntilIdle()
            manager.onReturnToForeground()
            advanceUntilIdle()

            prefs.setTorType(TorType.EXTERNAL)
            advanceUntilIdle()
            manager.onReturnToForeground()
            advanceUntilIdle()

            assertEquals(0, backend.recoverCount)
            assertEquals(0, backend.resetCount)
        }

    // ------------------------------------------------------------------
    // onTorCircuitsDead — Active-but-failing self-heal
    // ------------------------------------------------------------------

    @Test
    fun `onTorCircuitsDead resets warm when the backend cannot rotate`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend, clock = { 1_000_000_000_000L })
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            val resetCountBefore = backend.resetCount

            manager.onTorCircuitsDead()
            advanceUntilIdle()

            // Exit failures are exit-side: warm reset (keep guards + cache) to rotate exits,
            // never a state wipe (which only forces a 60s cold bootstrap).
            assertEquals(resetCountBefore + 1, backend.resetCount, "Active-but-failing recovery rotates exits warm")
            assertEquals(0, backend.resetWithCleanStateCount, "must not wipe state for an exit-side failure")
            // resetEpoch bump re-enters INTERNAL → start() runs again.
            assertTrue(backend.startCount >= 2, "re-init should call start() again")
        }

    @Test
    fun `onTorCircuitsDead is a no-op while not Active`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend, clock = { 1_000_000_000_000L })
            advanceUntilIdle()
            // Started but never reached a working Tor.
            assertFalse(manager.status.value.isFullyBootstrapped)
            val resetCountBefore = backend.resetCount

            manager.onTorCircuitsDead()
            advanceUntilIdle()

            assertEquals(resetCountBefore, backend.resetCount, "no rotation while not Active")
            assertEquals(0, backend.resetWithCleanStateCount)
        }

    @Test
    fun `onTorCircuitsDead is a no-op while bypassing`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend, clock = { 1_000_000_000_000L })
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            manager.sessionBypass.value = true
            advanceUntilIdle()
            val resetCountBefore = backend.resetCount

            manager.onTorCircuitsDead()
            advanceUntilIdle()

            assertEquals(resetCountBefore, backend.resetCount, "no rotation while bypassing")
            assertEquals(0, backend.resetWithCleanStateCount)
        }

    @Test
    fun `onTorCircuitsDead shares the self-heal cooldown`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            var clockNow = 1_000_000_000_000L
            val manager = buildManager(backend = backend, clock = { clockNow })
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            val resetCountBefore = backend.resetCount

            manager.onTorCircuitsDead()
            advanceUntilIdle()
            assertEquals(resetCountBefore + 1, backend.resetCount)

            // Backend is Active again (re-init bootstrapped). A second call inside the cooldown
            // window must be suppressed.
            backend.setActive(17392)
            advanceUntilIdle()
            manager.onTorCircuitsDead()
            advanceUntilIdle()
            assertEquals(resetCountBefore + 1, backend.resetCount, "cooldown should suppress the second self-heal")

            // Past the cooldown it can fire again.
            clockNow += TorManager.SELF_HEAL_COOLDOWN_MS + 1_000L
            backend.setActive(17392)
            advanceUntilIdle()
            manager.onTorCircuitsDead()
            advanceUntilIdle()
            assertEquals(resetCountBefore + 2, backend.resetCount, "after cooldown elapses, self-heal fires again")
            assertEquals(0, backend.resetWithCleanStateCount, "exit-side rotations never wipe state")
        }

    @Test
    fun `onTorCircuitsDead rotates circuits on the same client when the backend can`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend().apply { canRotate = true }
            val manager = buildManager(backend = backend, clock = { 1_000_000_000_000L })
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            val resetCountBefore = backend.resetCount
            val startCountBefore = backend.startCount

            manager.onTorCircuitsDead()
            advanceUntilIdle()

            assertEquals(1, backend.rotateCount, "fresh exits first")
            assertEquals(1, manager.circuitRotations.value, "the platform is told to re-dial")
            assertEquals(resetCountBefore, backend.resetCount, "a rotation keeps the client")
            assertEquals(startCountBefore, backend.startCount, "nothing re-bootstraps")
            assertTrue(manager.status.value.isFullyBootstrapped, "Tor never leaves Active")
        }

    @Test
    fun `onTorCircuitsDead escalates to a reset when circuits die again soon after a rotation`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend().apply { canRotate = true }
            var clockNow = 1_000_000_000_000L
            val manager = buildManager(backend = backend, clock = { clockNow })
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            val resetCountBefore = backend.resetCount

            manager.onTorCircuitsDead()
            advanceUntilIdle()
            assertEquals(1, backend.rotateCount)

            // Too soon: the fresh circuits get their fair try first.
            clockNow += TorManager.ROTATION_RECHECK_MS / 2
            manager.onTorCircuitsDead()
            advanceUntilIdle()
            assertEquals(resetCountBefore, backend.resetCount)
            assertEquals(1, backend.rotateCount)

            // Still dead after the recheck window: new exits were not the answer, drop the client.
            clockNow += TorManager.ROTATION_RECHECK_MS
            manager.onTorCircuitsDead()
            advanceUntilIdle()
            assertEquals(resetCountBefore + 1, backend.resetCount, "escalates to the warm reset")
            assertEquals(1, backend.rotateCount, "does not rotate a second time")
            assertEquals(0, backend.resetWithCleanStateCount)

            // A later, unrelated outage starts over with a rotation.
            clockNow += TorManager.SELF_HEAL_COOLDOWN_MS + 1_000L
            backend.setActive(17392)
            advanceUntilIdle()
            manager.onTorCircuitsDead()
            advanceUntilIdle()
            assertEquals(2, backend.rotateCount)
        }

    @Test
    fun `onTorCircuitsDead rotates again once the escalation window has passed`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend().apply { canRotate = true }
            var clockNow = 1_000_000_000_000L
            val manager = buildManager(backend = backend, clock = { clockNow })
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            val resetCountBefore = backend.resetCount

            manager.onTorCircuitsDead()
            advanceUntilIdle()
            clockNow += TorManager.ROTATION_ESCALATE_MS + 1_000L
            manager.onTorCircuitsDead()
            advanceUntilIdle()

            assertEquals(2, backend.rotateCount, "a rotation that helped for a while earns another")
            assertEquals(resetCountBefore, backend.resetCount)
        }

    // ------------------------------------------------------------------
    // rotateCircuitsManually — user-requested future-stream isolation
    // ------------------------------------------------------------------

    @Test
    fun `manual rotation succeeds once and enforces its own cooldown`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend().apply { canRotate = true }
            var clockNow = 1_000_000_000_000L
            val manager = buildManager(backend = backend, clock = { clockNow })
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()

            assertEquals(ManualTorRotationResult.Success, manager.rotateCircuitsManually())
            val second = manager.rotateCircuitsManually()

            assertTrue(second is ManualTorRotationResult.Cooldown)
            assertTrue(second.retryAfterMs in 1..TorManager.MANUAL_ROTATION_COOLDOWN_MS)
            assertEquals(1, backend.rotateCount)
            assertEquals(1, manager.circuitRotations.value)
            assertEquals(0, backend.resetCount)

            clockNow += TorManager.MANUAL_ROTATION_COOLDOWN_MS
            assertEquals(ManualTorRotationResult.Success, manager.rotateCircuitsManually())
            assertEquals(2, backend.rotateCount)
            assertEquals(2, manager.circuitRotations.value)
        }

    @Test
    fun `concurrent manual clicks produce only one rotation`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend =
                FakeTorBackend().apply {
                    canRotate = true
                    rotateDelayMs = 1_000L
                }
            val manager = buildManager(backend = backend)
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()

            val requests =
                listOf(
                    async { manager.rotateCircuitsManually() },
                    async { manager.rotateCircuitsManually() },
                )
            advanceUntilIdle()
            val results = requests.map { it.await() }

            assertEquals(1, results.count { it == ManualTorRotationResult.Success })
            assertEquals(1, results.count { it is ManualTorRotationResult.Cooldown })
            assertEquals(1, backend.rotateCount)
            assertEquals(1, manager.circuitRotations.value)
        }

    @Test
    fun `manual rotation rejects off external bypassed and not-ready states`() =
        runTest(UnconfinedTestDispatcher()) {
            val prefs = FakeTorPreferences(initialTorType = TorType.OFF)
            val backend = FakeTorBackend().apply { canRotate = true }
            val manager = buildManager(prefs = prefs, backend = backend)
            advanceUntilIdle()

            assertEquals(ManualTorRotationResult.TorOff, manager.rotateCircuitsManually())

            prefs.setTorType(TorType.EXTERNAL)
            advanceUntilIdle()
            assertEquals(ManualTorRotationResult.ExternalTor, manager.rotateCircuitsManually())

            prefs.setTorType(TorType.INTERNAL)
            advanceUntilIdle()
            assertEquals(ManualTorRotationResult.NotReady, manager.rotateCircuitsManually())

            backend.setActive(17392)
            advanceUntilIdle()
            manager.sessionBypass.value = true
            advanceUntilIdle()
            assertEquals(ManualTorRotationResult.Bypassed, manager.rotateCircuitsManually())

            assertEquals(0, backend.rotateCount)
            assertEquals(0, manager.circuitRotations.value)
        }

    @Test
    fun `failed manual rotation keeps Tor state and emits nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend().apply { canRotate = false }
            val manager = buildManager(backend = backend)
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            val resetCount = backend.resetCount

            assertEquals(ManualTorRotationResult.Failed, manager.rotateCircuitsManually())
            assertEquals(0, manager.circuitRotations.value)
            assertEquals(resetCount, backend.resetCount)
            assertTrue(manager.status.value.isFullyBootstrapped)
        }

    @Test
    fun `manual rotation converts a native exception to a typed failure`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend =
                FakeTorBackend().apply {
                    canRotate = true
                    rotateError = IllegalStateException("native rotation failed")
                }
            val manager = buildManager(backend = backend)
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            val resetCount = backend.resetCount

            assertEquals(ManualTorRotationResult.Failed, manager.rotateCircuitsManually())
            assertEquals(0, manager.circuitRotations.value)
            assertEquals(resetCount, backend.resetCount)
            assertTrue(manager.status.value.isFullyBootstrapped)
        }

    @Test
    fun `manual rotation does not arm automatic reset escalation`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend().apply { canRotate = true }
            val manager = buildManager(backend = backend)
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            val resetCount = backend.resetCount

            assertEquals(ManualTorRotationResult.Success, manager.rotateCircuitsManually())
            manager.onTorCircuitsDead()
            advanceUntilIdle()

            assertEquals(2, backend.rotateCount, "recovery still tries its own rotation before resetting")
            assertEquals(2, manager.circuitRotations.value)
            assertEquals(resetCount, backend.resetCount)
        }

    // ------------------------------------------------------------------
    // dormancy
    // ------------------------------------------------------------------

    @Test
    fun `Tor sleeps after a quiet spell with no demand and wakes when demand returns`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            val demand = MutableStateFlow(true)
            manager.useTorDemand(demand)
            advanceUntilIdle()
            backend.setActive(17392)
            runCurrent()

            demand.value = false
            runCurrent()
            advanceTimeBy(TorManager.DORMANT_AFTER_MS - 1_000L)
            runCurrent()
            assertFalse(true in backend.dormantCalls, "a short gap between relay sessions does not sleep Tor")

            advanceTimeBy(2_000L)
            runCurrent()
            assertEquals(true, backend.dormantCalls.last(), "asleep once nothing has needed Tor for a while")

            demand.value = true
            runCurrent()
            assertEquals(false, backend.dormantCalls.last(), "awake the moment a Tor relay or keep-alive needs it")
        }

    @Test
    fun `an idle Tor is put back to sleep after a connection woke it`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            val demand = MutableStateFlow(true)
            manager.useTorDemand(demand)
            advanceUntilIdle()
            backend.setActive(17392)
            runCurrent()

            demand.value = false
            runCurrent()
            advanceTimeBy(TorManager.DORMANT_AFTER_MS + 1_000L)
            runCurrent()
            assertEquals(1, backend.dormantCalls.count { it })

            // A one-off fetch in between woke Arti on its own; demand never moved, so only a
            // repeat of the request puts it back to sleep.
            advanceTimeBy(TorManager.DORMANT_AFTER_MS * 2)
            runCurrent()
            assertEquals(3, backend.dormantCalls.count { it })

            demand.value = true
            runCurrent()
            assertEquals(false, backend.dormantCalls.last())
            val calls = backend.dormantCalls.size
            advanceTimeBy(TorManager.DORMANT_AFTER_MS * 3)
            runCurrent()
            assertEquals(calls, backend.dormantCalls.size, "no re-sleep while Tor is in use")
        }

    @Test
    fun `Tor never sleeps while it is still bootstrapping`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            // No relay is connected yet during the download: the pool holds Tor relays back.
            manager.useTorDemand(MutableStateFlow(false))
            advanceUntilIdle()
            backend.setBootstrapping()
            runCurrent()

            advanceTimeBy(TorManager.DORMANT_AFTER_MS * 3)
            runCurrent()

            assertFalse(true in backend.dormantCalls, "the download must keep going")
        }

    @Test
    fun `Tor never sleeps without a demand signal`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            buildManager(backend = backend)
            advanceUntilIdle()
            backend.setActive(17392)
            runCurrent()

            advanceTimeBy(TorManager.DORMANT_AFTER_MS * 3)
            runCurrent()

            assertFalse(true in backend.dormantCalls)
        }

    // ------------------------------------------------------------------
    // stuck-Connecting watchdog
    // ------------------------------------------------------------------

    @Test
    fun `watchdog uses gentle reset before first Active`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            // No client at all: this is the fast 45s no-client cadence, not a running download.
            backend.startFailsToConnect = true
            // Big constant clock so (now - lastSelfHealAtMs=0) is well past cooldown.
            val manager = buildManager(backend = backend, clock = { 1_000_000_000_000L })
            advanceUntilIdle()

            // Big constant clock so (now - lastSelfHealAtMs=0) is well past cooldown.
            assertFalse(manager.status.value.isFullyBootstrapped)
            assertEquals(0, backend.resetCount)

            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()

            assertEquals(1, backend.resetCount, "gentle reset only — no state wipe before first Active")
            assertEquals(0, backend.resetWithCleanStateCount)
        }

    @Test
    fun `watchdog wipes state on first stuck-Connecting when guards prove prior bootstrap`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend().apply { bootstrappedBefore = true }
            // No client at all: this is the fast 45s no-client cadence, not a running download.
            backend.startFailsToConnect = true
            // Never reaches Active in this session, but on-disk state proves a prior bootstrap.
            val manager = buildManager(backend = backend, clock = { 1_000_000_000_000L })
            advanceUntilIdle()

            // Never reaches Active in this session, but on-disk state proves a prior bootstrap.
            assertFalse(manager.status.value.isFullyBootstrapped)

            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()

            assertEquals(0, backend.resetCount, "seeded from disk: must wipe stale/poisoned state, not gentle-reset")
            assertEquals(1, backend.resetWithCleanStateCount)
        }

    @Test
    fun `watchdog uses full reset after first Active`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend, clock = { 1_000_000_000_000L })
            advanceUntilIdle()

            // Drive backend to Active so hasEverBootstrapped flips.
            backend.setActive(9050)
            advanceUntilIdle()
            assertTrue(manager.status.value is TorServiceStatus.Active)

            // Back to Connecting — watchdog timer (re-)starts.
            backend.setConnecting()
            advanceUntilIdle()

            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()

            assertEquals(0, backend.resetCount)
            assertEquals(1, backend.resetWithCleanStateCount, "after Active, watchdog wipes state too")
        }

    @Test
    fun `watchdog cancels its delay when status leaves Connecting`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend, clock = { 1_000_000_000_000L })
            advanceUntilIdle()

            // Halfway through the watchdog delay, the bootstrap succeeds.
            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS / 2)
            backend.setActive(9050)
            advanceUntilIdle()

            // Past the original deadline — must NOT fire.
            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS)
            runCurrent()

            assertEquals(0, backend.resetCount)
            assertEquals(0, backend.resetWithCleanStateCount)
        }

    @Test
    fun `watchdog cooldown blocks a second fire within the window`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            // No client at all: this is the fast 45s no-client cadence, not a running download.
            backend.startFailsToConnect = true
            var clockNow = 1_000_000_000_000L
            val manager = buildManager(backend = backend, clock = { clockNow })
            advanceUntilIdle()

            // First fire.
            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()
            assertEquals(1, backend.resetCount)

            // Status returns to Connecting via the reset → re-start cycle. Advance another
            // 45s of virtual time — clock has barely moved, so cooldown must block.
            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()
            assertEquals(1, backend.resetCount, "cooldown should suppress the second fire")
        }

    @Test
    fun `watchdog can fire again once the cooldown elapses`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            // No client at all: this is the fast 45s no-client cadence, not a running download.
            backend.startFailsToConnect = true
            var clockNow = 1_000_000_000_000L
            val manager = buildManager(backend = backend, clock = { clockNow })
            advanceUntilIdle()

            // First fire.
            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()
            assertEquals(1, backend.resetCount)

            // Move wall-clock past the cooldown window.
            clockNow += TorManager.SELF_HEAL_COOLDOWN_MS + 1_000L
            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()

            assertEquals(2, backend.resetCount, "after cooldown elapses, watchdog fires again")
        }

    // ------------------------------------------------------------------
    // top-level status routing
    // ------------------------------------------------------------------

    @Test
    fun `status emits Off when torType is OFF`() =
        runTest(UnconfinedTestDispatcher()) {
            val prefs = FakeTorPreferences(initialTorType = TorType.OFF)
            val backend = FakeTorBackend()
            val manager = buildManager(prefs = prefs, backend = backend)
            advanceUntilIdle()

            assertEquals(TorServiceStatus.Off, manager.status.value)
            assertEquals(0, backend.startCount)
        }

    @Test
    fun `status emits Active on the port for EXTERNAL with valid port`() =
        runTest(UnconfinedTestDispatcher()) {
            val prefs = FakeTorPreferences(initialTorType = TorType.EXTERNAL, initialPort = 9150)
            val manager = buildManager(prefs = prefs)
            advanceUntilIdle()

            val status = manager.status.value
            assertTrue(status is TorServiceStatus.Active)
            assertEquals(9150, status.port)
        }

    @Test
    fun `status emits Off for EXTERNAL when port is invalid`() =
        runTest(UnconfinedTestDispatcher()) {
            val prefs = FakeTorPreferences(initialTorType = TorType.EXTERNAL, initialPort = 0)
            val manager = buildManager(prefs = prefs)
            advanceUntilIdle()

            assertEquals(TorServiceStatus.Off, manager.status.value)
        }

    @Test
    fun `status follows backend status under INTERNAL`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            advanceUntilIdle()

            assertEquals(TorServiceStatus.Bootstrapping(17392), manager.status.value)

            backend.setActive(17392)
            advanceUntilIdle()
            assertEquals(TorServiceStatus.Active(17392), manager.status.value)
        }

    @Test
    fun `activePortOrNull mirrors the Active port`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            // activePortOrNull is WhileSubscribed — give it a subscriber for the test.
            val portJob = backgroundScope.launch { manager.activePortOrNull.collect {} }
            advanceUntilIdle()

            backend.setActive(17392)
            advanceUntilIdle()

            assertEquals(17392, manager.activePortOrNull.value)
            portJob.cancel()
        }

    @Test
    fun `sessionBypass forces Off even with torType INTERNAL`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()
            assertNotEquals(TorServiceStatus.Off, manager.status.value)

            manager.sessionBypass.value = true
            advanceUntilIdle()

            assertEquals(TorServiceStatus.Off, manager.status.value)
            assertTrue(backend.stopCount >= 1)
        }

    // ------------------------------------------------------------------
    // fresh install: the bootstrap-timeout retry loop
    // ------------------------------------------------------------------

    /**
     * The regression that stranded brand-new installs on "Connecting" indefinitely.
     *
     * On a native bootstrap timeout `TorService.start()` deliberately leaves status at Connecting
     * and delegates the retry to this watchdog. The watchdog used to fire once per Connecting
     * *span* — and a timeout produces no status change, so no new span ever began. Two attempts
     * were made and then the app stopped trying, permanently: no retry, no recovery short of a
     * network-identity change or a process restart.
     */
    @Test
    fun `keeps retrying when the bootstrap keeps timing out`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            // No client at all: this is the fast 45s no-client cadence, not a running download.
            backend.startFailsToConnect = true
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            advanceTimeBy(10L * 60_000L)
            runCurrent()

            assertTrue(
                backend.startCount >= 4,
                "expected repeated bootstrap retries over 10 stuck minutes, got ${backend.startCount}",
            )
            sub.cancel()
        }

    /**
     * A bootstrap that is still running is not stuck. The native call can hold its lifecycle lock
     * for its full timeout, so a reset issued while it runs queues behind it and lands the instant
     * the attempt finishes — tearing down a client that may have just succeeded. On a fresh install
     * with a cold consensus cache that window is the common case, not a corner case.
     */
    @Test
    fun `watchdog leaves an in-flight bootstrap alone`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.holdBootstrapInFlight = true
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            // Well past SELF_HEAL_AFTER_MS, but the attempt is still running.
            advanceTimeBy(3L * TorManager.SELF_HEAL_AFTER_MS)
            runCurrent()

            assertEquals(0, backend.resetCount)
            assertEquals(0, backend.resetWithCleanStateCount)
            assertEquals(1, backend.startCount)

            // The attempt returns without reaching Active — now it is genuinely stuck.
            backend.finishBootstrapAttempt()
            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()

            assertTrue(backend.resetCount >= 1, "watchdog should fire once the attempt returned")
            sub.cancel()
        }

    /** A fresh install has no working state to protect, so it must not wait out the 5-min cooldown. */
    @Test
    fun `first-bootstrap retries use the short cooldown`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            // No client at all: this is the fast 45s no-client cadence, not a running download.
            backend.startFailsToConnect = true
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            // Two watchdog windows: with the 5-min cooldown only one reset could land.
            advanceTimeBy(3L * TorManager.SELF_HEAL_AFTER_MS)
            runCurrent()

            assertTrue(
                backend.resetCount >= 2,
                "expected more than one retry inside 3 watchdog windows, got ${backend.resetCount}",
            )
            sub.cancel()
        }

    /** Once Tor has worked, resets stay rate-limited — a broken network must not cause a reset loop. */
    @Test
    fun `after a successful bootstrap the long cooldown still applies`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            backend.setActive(17392)
            advanceUntilIdle()
            backend.setConnecting()
            advanceUntilIdle()

            val before = backend.resetWithCleanStateCount
            advanceTimeBy(3L * TorManager.SELF_HEAL_AFTER_MS)
            runCurrent()

            assertEquals(
                1,
                backend.resetWithCleanStateCount - before,
                "post-bootstrap self-heal must stay on the long cooldown",
            )
            sub.cancel()
        }

    /**
     * `start()` blocks for a whole native bootstrap attempt. Awaiting it before subscribing to the
     * backend's status meant nothing observed Connecting until that attempt was already over, so
     * every timer keyed on the Connecting span — the stuck watchdog, the connection-failure
     * dialog — started one full attempt late.
     */
    @Test
    fun `status is observable while the first bootstrap is still running`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.startNeverReturns = true
            val manager = buildManager(backend = backend)
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            assertFalse(manager.status.value.isFullyBootstrapped)
            assertNotEquals(TorServiceStatus.Off, manager.status.value)
            sub.cancel()
        }

    /**
     * The bypass prompt asks the user to give up on Tor. Asking that while the first bootstrap
     * attempt is still downloading a cold consensus offers to abandon something that is working.
     */
    @Test
    fun `connection-failure prompt waits for the bootstrap attempt to return`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.holdBootstrapInFlight = true
            val manager = buildManager(backend = backend)
            val sub = launch { manager.status.collect { } }
            val fail = mutableListOf<Boolean>()
            val subFail = launch { manager.connectionFailure.collect { fail.add(it) } }
            advanceUntilIdle()

            advanceTimeBy(TorManager.BOOTSTRAP_TIMEOUT_MS * 2)
            runCurrent()
            assertFalse(fail.contains(true), "must not prompt while the attempt is still running")

            // The first attempt returning without connecting triggers the automatic restart.
            val resetsBefore = backend.resetCount + backend.resetWithCleanStateCount
            backend.finishBootstrapAttempt()
            advanceTimeBy(1_000L)
            runCurrent()
            assertFalse(fail.contains(true), "the first failure restarts Tor instead of prompting")
            assertEquals(resetsBefore + 1, backend.resetCount + backend.resetWithCleanStateCount)

            // The restarted attempt is held in flight too, so it must also be waited on.
            advanceTimeBy(TorManager.BOOTSTRAP_TIMEOUT_MS * 2)
            runCurrent()
            assertFalse(fail.contains(true), "must not prompt while the restarted attempt is still running")

            backend.finishBootstrapAttempt()
            advanceTimeBy(1_000L)
            runCurrent()
            assertTrue(fail.contains(true), "must prompt once the restarted attempt returned without connecting")

            sub.cancel()
            subFail.cancel()
        }

    // ------------------------------------------------------------------
    // Bootstrapping: routable, not yet ready
    // ------------------------------------------------------------------

    /**
     * The regression this state exists to prevent. On-demand bootstrap leaves Connecting in ~130ms
     * and spends the whole 12-34s directory download in Bootstrapping, so a watchdog keyed on
     * Connecting would never fire again — a download that never completes would sit there forever
     * with nothing watching it.
     */
    @Test
    fun `watchdog still fires while stuck Bootstrapping`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            assertTrue(
                manager.status.value is TorServiceStatus.Bootstrapping,
                "start() should leave us routable but not bootstrapped",
            )

            advanceTimeBy(TorManager.BOOTSTRAP_STALL_MS + 2L * TorManager.SELF_HEAL_AFTER_MS)
            runCurrent()

            assertTrue(backend.resetCount >= 1, "watchdog must arm on Bootstrapping, not just Connecting")
            sub.cancel()
        }

    /** The bypass prompt must also survive the state it now spends its time in. */
    @Test
    fun `connection-failure prompt fires from a stuck Bootstrapping span`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            // Virtual clock, not the default constant one: the timer now measures elapsed
            // wall-clock across the watchdog's retries, so a frozen clock makes it un-expirable.
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            val fail = mutableListOf<Boolean>()
            val subFail = launch { manager.connectionFailure.collect { fail.add(it) } }
            advanceUntilIdle()

            advanceTimeBy(2 * TorManager.BOOTSTRAP_TIMEOUT_MS + 1_000L)
            runCurrent()

            assertTrue(
                fail.contains(true),
                "the prompt must survive the self-heal watchdog restarting the status span at 45s",
            )
            sub.cancel()
            subFail.cancel()
        }

    /**
     * The whole point of the split: a dial issued during the download must be routed through the
     * proxy, not dropped to the Orbot default port where nothing listens.
     */
    @Test
    fun `port is routable while still bootstrapping`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            val sub = launch { manager.status.collect { } }
            val port = launch { manager.activePortOrNull.collect { } }
            advanceUntilIdle()

            backend.setBootstrapping(17392)
            advanceUntilIdle()

            assertEquals(17392, manager.activePortOrNull.value)
            assertTrue(manager.isSocksReady())
            sub.cancel()
            port.cancel()
        }

    /** ...but a Tor-routed relay dialed then only times out, and the Relay Checkup would call it dead. */
    @Test
    fun `relays routed through Tor are held until it is ready or bypassed`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            backend.setBootstrapping(17392)
            advanceUntilIdle()
            assertTrue(manager.isSocksReady())
            assertFalse(manager.canDialRelay(relay) { true })
            assertTrue(manager.canDialRelay(relay) { false })

            backend.setActive(17392)
            advanceUntilIdle()
            assertTrue(manager.canDialRelay(relay) { true })

            backend.setBootstrapping(17392)
            manager.sessionBypass.value = true
            advanceUntilIdle()
            assertTrue(manager.canDialRelay(relay) { true })
            sub.cancel()
        }

    /** An onion name dialed directly goes out in a DNS query, and a stranger's `127.0.0.1` is our own machine. */
    @Test
    fun `going on without Tor never dials an onion or another person's local relay directly`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()
            val torOnly = listOf("ws://abcdefabcdefabcdefabcdefabcdefabcdefabcdefabcdefabcdefab.onion/", "ws://127.0.0.1:7777/", "ws://192.168.1.10:4848/").map(::NormalizedRelayUrl)

            manager.sessionBypass.value = true
            advanceUntilIdle()
            torOnly.forEach { assertFalse(manager.canDialRelay(it) { true }, it.url) }
            assertTrue(manager.canDialRelay(relay) { true })
            // The user's own local relay is not routed through Tor in the first place.
            assertTrue(manager.canDialRelay(torOnly[1]) { false })

            manager.sessionBypass.value = false
            backend.setActive(17392)
            advanceUntilIdle()
            torOnly.forEach { assertTrue(manager.canDialRelay(it) { true }, it.url) }
            sub.cancel()
        }

    /** ...and it must not be reported to the user, or to the exit-rotation path, as working Tor. */
    @Test
    fun `bootstrapping does not count as fully bootstrapped`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            backend.setBootstrapping(17392)
            advanceUntilIdle()
            assertFalse(manager.status.value.isFullyBootstrapped)

            // onTorCircuitsDead is about dead exits behind a working Tor; a download in progress is
            // not that, and resetting here would restart the very download we are waiting on.
            manager.onTorCircuitsDead()
            advanceUntilIdle()
            assertEquals(0, backend.resetCount)

            backend.setActive(17392)
            advanceUntilIdle()
            assertTrue(manager.status.value.isFullyBootstrapped)
            sub.cancel()
        }

    // ------------------------------------------------------------------
    // audit regressions
    // ------------------------------------------------------------------

    /**
     * The worst bug the audit found, now guarded by progress rather than a timer.
     *
     * A cold directory download legitimately takes 12.6-34.4s (measured), and a reset discards the
     * partial consensus — so a watchdog firing on the 45s no-client cadence could stop the download
     * ever completing. A download that is still advancing must be left alone no matter how long it
     * takes.
     */
    @Test
    fun `a download that keeps making progress is never reset`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.bootstrappedBefore = true
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            assertTrue(manager.status.value is TorServiceStatus.Bootstrapping)

            // Ten minutes of slow-but-real progress — far past any fixed patience window.
            repeat(20) { step ->
                advanceTimeBy(30_000L)
                backend.advanceBootstrapProgress(step * 50)
                runCurrent()
            }

            assertEquals(0, backend.resetCount, "a progressing download must never be reset")
            assertEquals(0, backend.resetWithCleanStateCount, "and never wiped")
            sub.cancel()
        }

    /** A download that stops moving is reset promptly — and still never has its cache wiped. */
    @Test
    fun `a download that stops progressing is reset but never wiped`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.bootstrappedBefore = true
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            backend.advanceBootstrapProgress(120)
            runCurrent()

            // Nothing moves from here on.
            advanceTimeBy(TorManager.BOOTSTRAP_STALL_MS + TorManager.SELF_HEAL_AFTER_MS)
            runCurrent()

            assertTrue(backend.resetCount >= 1, "a stalled download must be escaped")
            assertEquals(
                0,
                backend.resetWithCleanStateCount,
                "but the consensus cache is what it is trying to fetch — never wipe it",
            )
            sub.cancel()
        }

    /**
     * A fresh install with corrupt on-disk state can never produce a client, and `guards.json`
     * (the only thing [ArtiGuardState] inspects) may look fine. Without an escalation the gentle
     * branch drop-and-retries forever and never clears what is actually blocking it.
     */
    @Test
    fun `a fresh install that never gets a client eventually wipes state`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            // Never bootstrapped here, and start() cannot even bind a proxy.
            backend.startFailsToConnect = true
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()

            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS * 12)
            runCurrent()

            assertTrue(
                backend.resetWithCleanStateCount >= 1,
                "gentle resets alone never clear corrupt state; expected an escalation",
            )
            sub.cancel()
        }

    /**
     * Each self-heal drives Bootstrapping -> Off -> Bootstrapping. If the prompt drops on the
     * transient Off and re-raises immediately after, the user gets a modal blinking at them on
     * every watchdog tick instead of a stable choice.
     */
    @Test
    fun `the bypass prompt stays up across a self-heal reset`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            val seen = mutableListOf<Boolean>()
            val subFail = launch { manager.connectionFailure.collect { seen.add(it) } }
            advanceUntilIdle()

            advanceTimeBy(2 * TorManager.BOOTSTRAP_TIMEOUT_MS + 1_000L)
            runCurrent()
            assertTrue(manager.connectionFailure.value, "prompt should be up")

            // Drive several watchdog cycles; the prompt must not drop back to false.
            val raisedAt = seen.size
            advanceTimeBy(TorManager.BOOTSTRAP_STALL_MS * 3)
            runCurrent()

            assertFalse(
                seen.drop(raisedAt).contains(false),
                "prompt blinked off during a self-heal cycle",
            )
            sub.cancel()
            subFail.cancel()
        }

    // ------------------------------------------------------------------
    // automatic restart before the prompt
    // ------------------------------------------------------------------

    @Test
    fun `first timeout restarts Tor instead of prompting`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.startFailsToConnect = true
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            val seen = mutableListOf<Boolean>()
            val subFail = launch { manager.connectionFailure.collect { seen.add(it) } }
            advanceUntilIdle()

            advanceTimeBy(TorManager.BOOTSTRAP_TIMEOUT_MS - 1_000L)
            runCurrent()
            val startsBefore = backend.startCount
            val wipesBefore = backend.resetWithCleanStateCount

            advanceTimeBy(2_000L)
            runCurrent()
            assertFalse(seen.contains(true), "the first timeout must not prompt")
            assertEquals(wipesBefore + 1, backend.resetWithCleanStateCount, "no client came up, so the restart wipes state")
            assertTrue(backend.startCount > startsBefore, "the restart re-inits Tor")

            // The restarted attempt gets a full timeout of its own...
            advanceTimeBy(TorManager.BOOTSTRAP_TIMEOUT_MS - 2_000L)
            runCurrent()
            assertFalse(seen.contains(true), "prompted before the restarted attempt timed out")

            // ...and only when it also fails is the user asked.
            advanceTimeBy(2_000L)
            runCurrent()
            assertTrue(manager.connectionFailure.value, "the restarted attempt failed too, so the user must be asked")

            sub.cancel()
            subFail.cancel()
        }

    @Test
    fun `a successful bootstrap re-arms the automatic restart`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.startFailsToConnect = true
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            val subFail = launch { manager.connectionFailure.collect { } }
            advanceUntilIdle()

            // Outage one: auto-restart, then Tor comes up.
            advanceTimeBy(TorManager.BOOTSTRAP_TIMEOUT_MS + 1_000L)
            runCurrent()
            assertFalse(manager.connectionFailure.value)
            backend.setActive(17392)
            runCurrent()

            // Outage two starts fresh: it also gets its automatic restart before any prompt.
            backend.setConnecting()
            runCurrent()
            val resetsBefore = backend.resetCount + backend.resetWithCleanStateCount
            advanceTimeBy(TorManager.BOOTSTRAP_TIMEOUT_MS + 1_000L)
            runCurrent()
            assertFalse(manager.connectionFailure.value, "a new outage must be restarted before prompting")
            assertTrue(backend.resetCount + backend.resetWithCleanStateCount > resetsBefore)

            sub.cancel()
            subFail.cancel()
        }

    // ------------------------------------------------------------------
    // restartTor — the dialog's "Restart Tor" button
    // ------------------------------------------------------------------

    @Test
    fun `restartTor closes the prompt and re-inits Tor`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            val sub = launch { manager.status.collect { } }
            val subFail = launch { manager.connectionFailure.collect { } }
            advanceUntilIdle()

            advanceTimeBy(2 * TorManager.BOOTSTRAP_TIMEOUT_MS + 1_000L)
            runCurrent()
            assertTrue(manager.connectionFailure.value, "prompt should be up")
            val startsBefore = backend.startCount
            val resetsBefore = backend.resetCount + backend.resetWithCleanStateCount

            manager.restartTor()
            runCurrent()

            assertFalse(manager.connectionFailure.value, "restart should close the prompt")
            assertEquals(resetsBefore + 1, backend.resetCount + backend.resetWithCleanStateCount)
            assertTrue(backend.startCount > startsBefore, "re-init should call start() again")

            // The new attempt earns a full timeout of its own before the prompt can return.
            advanceTimeBy(TorManager.BOOTSTRAP_TIMEOUT_MS - 1_000L)
            runCurrent()
            assertFalse(manager.connectionFailure.value, "prompt came back before the new attempt timed out")

            sub.cancel()
            subFail.cancel()
        }

    @Test
    fun `restartTor keeps the cache for a stalled download`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend)
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()
            backend.setBootstrapping()
            runCurrent()
            val resetsBefore = backend.resetCount

            manager.restartTor()
            runCurrent()

            assertEquals(resetsBefore + 1, backend.resetCount)
            assertEquals(0, backend.resetWithCleanStateCount, "must not wipe a partial consensus")
            sub.cancel()
        }

    @Test
    fun `restartTor wipes state when no client comes up`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.startFailsToConnect = true
            val manager = buildManager(backend = backend)
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()
            runCurrent()

            manager.restartTor()
            runCurrent()

            assertEquals(1, backend.resetWithCleanStateCount)
            sub.cancel()
        }

    // ------------------------------------------------------------------
    // background lifecycle: WhileSubscribed, foreground recovery, stall bugs
    // ------------------------------------------------------------------

    @Test
    fun `does not start Tor until status is collected even on network change`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend, subscribe = false)
            advanceUntilIdle()

            assertEquals(0, backend.startCount, "Tor must not start with no status collectors")
            assertEquals(TorServiceStatus.Off, manager.status.value)

            manager.onNetworkChange()
            advanceUntilIdle()

            assertEquals(0, backend.startCount, "background network change must not start Tor when uncollected")
            assertEquals(TorServiceStatus.Off, manager.status.value)
        }

    @Test
    fun `stops Active Tor cleanly once all status collectors leave`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend, subscribe = false)
            val sub = launch { manager.status.collect { } }
            val portSub = launch { manager.activePortOrNull.collect { } }
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()

            assertEquals(1, backend.startCount)
            assertEquals(17392, manager.activePortOrNull.value)
            assertEquals(17392, manager.socksPortOrNull())

            portSub.cancel()
            sub.cancel()
            // activePortOrNull holds status open for its 2s WhileSubscribed window, then status
            // holds Tor open for its 30s WhileSubscribed window (32s total).
            advanceTimeBy(33_000L)
            runCurrent()

            assertTrue(backend.stopCount >= 1, "Active Tor must stop (keeping client warm) after WhileSubscribed timeout")
            assertEquals(0, backend.resetCount, "already-Active client must not be destroyed on normal stop")
            assertEquals(TorServiceStatus.Off, backend.status.value)
            assertEquals(TorServiceStatus.Off, manager.status.value, "replay cache must reset to Off")
            assertEquals(null, manager.activePortOrNull.value, "port cache must reset to null")
        }

    @Test
    fun `resets half-bootstrapped Tor when all status collectors leave mid-bootstrap`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val manager = buildManager(backend = backend, subscribe = false)
            val sub = launch { manager.status.collect { } }
            advanceUntilIdle()
            assertTrue(manager.status.value is TorServiceStatus.Bootstrapping)

            sub.cancel()
            advanceTimeBy(31_000L)
            runCurrent()

            assertEquals(1, backend.resetCount, "unbootstrapped session must drop its client so next start spawns a fresh bootstrap")
            assertEquals(0, backend.resetWithCleanStateCount, "consensus cache must be preserved")
            assertEquals(TorServiceStatus.Off, manager.status.value)
        }

    @Test
    fun `editing externalSocksPort while INTERNAL does not bounce a healthy proxy`() =
        runTest(UnconfinedTestDispatcher()) {
            val prefs = FakeTorPreferences(initialTorType = TorType.INTERNAL, initialPort = 9050)
            val backend = FakeTorBackend()
            val manager = buildManager(prefs = prefs, backend = backend)
            advanceUntilIdle()
            backend.setActive(17392)
            advanceUntilIdle()

            prefs.setExternalSocksPort(9150)
            advanceUntilIdle()

            assertEquals(1, backend.startCount, "external port edit must not restart INTERNAL Tor")
            assertEquals(0, backend.stopCount, "external port edit must not stop INTERNAL Tor")
            assertEquals(TorServiceStatus.Active(17392), manager.status.value)
        }

    @Test
    fun `connectionFailure resets replay cache after WhileSubscribed expires`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime }, subscribe = false)
            val sub = launch { manager.status.collect { } }
            val subFail = launch { manager.connectionFailure.collect { } }
            advanceUntilIdle()

            advanceTimeBy(2 * TorManager.BOOTSTRAP_TIMEOUT_MS + 1_000L)
            runCurrent()
            assertTrue(manager.connectionFailure.value)

            subFail.cancel()
            sub.cancel()
            advanceTimeBy(33_000L)
            runCurrent()

            assertFalse(manager.connectionFailure.value, "stale failure prompt must not replay on next foreground")
        }

    @Test
    fun `onReturnToForeground warm-resets a stalled bootstrap after post-thaw grace window`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            var clockNow = 1_000_000_000_000L
            val manager = buildManager(backend = backend, clock = { clockNow })
            advanceUntilIdle()
            assertTrue(manager.status.value is TorServiceStatus.Bootstrapping)

            // Even if Arti paused 20s between progress ticks, a brief 2s switch (e.g. external
            // signer or screen rotation) could not have frozen the process and must not reset it.
            clockNow += 20_000L
            manager.onReturnToForeground(awayMs = 2_000L)
            advanceTimeBy(TorManager.FOREGROUND_RECHECK_DELAY_MS + 1_000L)
            runCurrent()
            assertEquals(0, backend.resetCount, "a brief switch must not reset an active download")

            // Long background / process freeze with no post-thaw progress: warm-reset after grace window.
            val startsBefore = backend.startCount
            manager.onReturnToForeground(awayMs = 20_000L)
            advanceTimeBy(TorManager.FOREGROUND_RECHECK_DELAY_MS + 100L)
            runCurrent()

            assertEquals(1, backend.resetCount, "stalled bootstrap after background freeze must warm-reset on return")
            assertEquals(0, backend.resetWithCleanStateCount)
            assertTrue(backend.startCount > startsBefore, "warm-reset must restart Tor")
        }

    @Test
    fun `onReturnToForeground does not reset when post-thaw progress arrives during grace window`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            var clockNow = 1_000_000_000_000L
            val manager = buildManager(backend = backend, clock = { clockNow })
            advanceUntilIdle()

            clockNow += 20_000L
            manager.onReturnToForeground(awayMs = 20_000L)
            // Arti advances right after thawing, before the recheck grace window finishes.
            advanceTimeBy(TorManager.FOREGROUND_RECHECK_DELAY_MS / 2)
            backend.advanceBootstrapProgress(250)
            runCurrent()
            advanceTimeBy(TorManager.FOREGROUND_RECHECK_DELAY_MS)
            runCurrent()

            assertEquals(0, backend.resetCount, "fresh post-thaw progress means download is alive")
        }

    @Test
    fun `onReturnToForeground does not reset while bootstrapInFlight is true`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.holdBootstrapInFlight = true
            var clockNow = 1_000_000_000_000L
            val manager = buildManager(backend = backend, clock = { clockNow })
            advanceUntilIdle()

            clockNow += 20_000L
            manager.onReturnToForeground(awayMs = 20_000L)
            advanceTimeBy(TorManager.FOREGROUND_RECHECK_DELAY_MS + 1_000L)
            runCurrent()

            assertEquals(0, backend.resetCount, "must not reset while native init is still in flight")
        }

    @Test
    fun `self-heal still restarts Tor when reset suspends after emitting Off`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.startFailsToConnect = true
            backend.yieldAfterResetOff = true
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            advanceUntilIdle()
            val startsBefore = backend.startCount

            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()

            assertTrue(backend.resetCount >= 1, "watchdog should have reset")
            assertTrue(
                backend.startCount > startsBefore,
                "reset emitting Off must not cancel self-heal before resetEpoch bumps",
            )
        }

    @Test
    fun `bootstrapProgress decreasing does not postpone stall self-heal`() =
        runTest(UnconfinedTestDispatcher()) {
            val backend = FakeTorBackend()
            backend.bootstrappedBefore = true
            val epoch = 1_700_000_000_000L
            val manager = buildManager(backend = backend, clock = { epoch + testScheduler.currentTime })
            advanceUntilIdle()

            backend.advanceBootstrapProgress(300)
            runCurrent()

            // Oscillating below the high-water mark is not forward progress.
            advanceTimeBy(30_000L)
            backend.advanceBootstrapProgress(200)
            runCurrent()
            advanceTimeBy(30_000L)
            backend.advanceBootstrapProgress(300)
            runCurrent()
            advanceTimeBy(TorManager.SELF_HEAL_AFTER_MS + 1_000L)
            runCurrent()

            assertTrue(backend.resetCount >= 1, "oscillating progress must not suppress stall self-heal")
        }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private fun TestScope.buildManager(
        prefs: FakeTorPreferences = FakeTorPreferences(),
        backend: FakeTorBackend = FakeTorBackend(),
        clock: () -> Long = { 1_000_000_000_000L },
        subscribe: Boolean = true,
    ): TorManager =
        TorManager(
            torPrefs = prefs,
            service = backend,
            scope = backgroundScope,
            // Unconfined so `MutableStateFlow.value = …` propagates through `flowOn`
            // synchronously — otherwise advanceUntilIdle never settles the cross-dispatcher
            // channel and `manager.status.value` is observed as the stateIn initial (Off).
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            nowMs = clock,
        ).also { manager ->
            if (subscribe) {
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    manager.status.collect { }
                }
            }
        }
}

/** In-memory [TorBackend] driven by tests. */
private class FakeTorBackend : TorBackend {
    private val _status = MutableStateFlow<TorServiceStatus>(TorServiceStatus.Off)
    override val status: StateFlow<TorServiceStatus> = _status.asStateFlow()

    private val _bootstrapInFlight = MutableStateFlow(false)
    override val bootstrapInFlight: StateFlow<Boolean> = _bootstrapInFlight.asStateFlow()

    private val _bootstrapProgress = MutableStateFlow(-1)
    override val bootstrapProgress: StateFlow<Int> = _bootstrapProgress.asStateFlow()

    /** Models the directory download advancing. Only distinct values count as progress. */
    fun advanceBootstrapProgress(permille: Int) {
        _bootstrapProgress.value = permille
    }

    /**
     * When true, [start] models a native bootstrap that is still running: status goes Connecting
     * and [bootstrapInFlight] stays true until [finishBootstrapAttempt] is called.
     */
    var holdBootstrapInFlight = false

    /** Models the native bootstrap attempt returning without reaching Active (Arti's own timeout). */
    fun finishBootstrapAttempt() {
        _bootstrapInFlight.value = false
    }

    var startCount = 0
        private set
    var stopCount = 0
        private set
    var resetCount = 0
        private set
    var resetWithCleanStateCount = 0
        private set

    /** Simulates a persisted confirmed guard on disk (prior successful bootstrap). */
    var bootstrappedBefore = false

    /** Lets a test fire Arti's "every guard was rejected" signal (see [TorBackend.guardsDownSignal]). */
    val guardsDown = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override val guardsDownSignal: Flow<Unit> = guardsDown

    override suspend fun hasBootstrappedBefore(): Boolean = bootstrappedBefore

    /**
     * Set to model the real backend, whose `start()` does not return until the blocking native
     * bootstrap attempt has finished. The status is published as soon as the attempt begins, the
     * same as [TorService] does.
     */
    var startNeverReturns = false

    /** When true, start() models a client that cannot be created at all: status stays Connecting. */
    var startFailsToConnect = false

    /**
     * Mirrors [TorService]: the native client is created in ~130ms and the proxy binds, so a real
     * start lands in [TorServiceStatus.Bootstrapping] — routable, directory still downloading — not
     * in Connecting. Tests that want the pre-proxy state call [setConnecting].
     */
    override suspend fun start() {
        startCount++
        if (startFailsToConnect) {
            _status.value = TorServiceStatus.Connecting
            return
        }
        _status.value = TorServiceStatus.Bootstrapping(17392)
        if (holdBootstrapInFlight) _bootstrapInFlight.value = true
        if (startNeverReturns) awaitCancellation()
    }

    override suspend fun stop() {
        stopCount++
        _status.value = TorServiceStatus.Off
    }

    /** Models a real multithreaded reset where `Off` propagates before `reset()` returns. */
    var yieldAfterResetOff = false

    override suspend fun reset() {
        resetCount++
        _bootstrapInFlight.value = false
        _status.value = TorServiceStatus.Off
        if (yieldAfterResetOff) delay(1)
    }

    /** What [recoverListener] answers. */
    var listenerRecovery = ListenerRecovery.NOT_CHECKED

    var recoverCount = 0
        private set

    override suspend fun recoverListener(): ListenerRecovery {
        recoverCount++
        return listenerRecovery
    }

    override suspend fun resetWithCleanState() {
        resetWithCleanStateCount++
        _bootstrapInFlight.value = false
        _status.value = TorServiceStatus.Off
    }

    fun setActive(port: Int) {
        _bootstrapInFlight.value = false
        _status.value = TorServiceStatus.Active(port)
    }

    /** Whether [rotateCircuits] succeeds; false models a backend (or library) that cannot rotate. */
    var canRotate = false

    /** Holds the native rotation open so concurrent manual callers can be exercised. */
    var rotateDelayMs = 0L

    /** Models an exception escaping the native binding rather than its usual integer result. */
    var rotateError: Throwable? = null

    var rotateCount = 0
        private set

    override suspend fun rotateCircuits(): Boolean {
        if (!canRotate) return false
        rotateError?.let { throw it }
        if (rotateDelayMs > 0L) delay(rotateDelayMs)
        rotateCount++
        return true
    }

    /** Every [setDormant] call, in order. */
    val dormantCalls = mutableListOf<Boolean>()

    override suspend fun setDormant(dormant: Boolean) {
        dormantCalls += dormant
    }

    fun setConnecting() {
        _status.value = TorServiceStatus.Connecting
    }

    fun setBootstrapping(port: Int = 17392) {
        _status.value = TorServiceStatus.Bootstrapping(port)
    }
}

/** In-memory [TorPreferencesPort] driven by tests. */
private class FakeTorPreferences(
    initialTorType: TorType = TorType.INTERNAL,
    initialPort: Int = 9050,
    initialApprovalMs: Long = 0L,
) : TorPreferencesPort {
    private val _torType = MutableStateFlow(initialTorType)
    private val _externalSocksPort = MutableStateFlow(initialPort)

    override val torType: StateFlow<TorType> = _torType.asStateFlow()
    override val externalSocksPort: StateFlow<Int> = _externalSocksPort.asStateFlow()

    var lastBypassApprovalMs: Long = initialApprovalMs

    override suspend fun loadLastBypassApprovalMs(): Long = lastBypassApprovalMs

    override suspend fun saveLastBypassApprovalMs(value: Long) {
        lastBypassApprovalMs = value
    }

    fun setTorType(value: TorType) {
        _torType.value = value
    }

    fun setExternalSocksPort(value: Int) {
        _externalSocksPort.value = value
    }
}
