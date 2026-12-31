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
package com.vitorpamplona.amethyst.commons.model.marmot

import com.vitorpamplona.marmot.WelcomeDelivery
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.features.groupReInit.ReInitAdminUpgrade
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Moving a classical (`0x0001`) chat to the post-quantum suite (`0x0020`) with Marmot's group
 * ReInit (`features/group-reinit.md`, MDK 0.24): what the app's timer and `amy marmot group
 * upgrade` both run. marmot-kmp holds the protocol ([MarmotManager.reInit]); this adds the one
 * thing the app owns, putting each successor Welcome on the recipient's relays, through
 * [publishWelcome].
 */
object MarmotGroupUpgrades {
    private const val TAG = "MarmotGroupUpgrades"

    /** Where an upgrade of one group stands, for `amy` and the group screens. */
    data class Status(
        val nostrGroupId: HexKey,
        /** Why this device cannot start one now, or null when it can (or one is open). */
        val blocker: String?,
        /** scheduled, collecting, committed, or null when this device runs none in this group. */
        val phase: String?,
        val targetCiphersuite: Int?,
        val offers: Int,
        /** Leaves an open upgrade still waits on for an offer. */
        val missingLeaves: List<Int>,
        val reInitialized: Boolean,
        val successor: HexKey?,
        val predecessor: HexKey?,
        val pendingWelcomes: Int,
    )

    suspend fun status(
        manager: MarmotManager,
        nostrGroupId: HexKey,
    ): Status {
        val reInit = manager.reInit
        val upgrade = reInit.upgradeIn(nostrGroupId)
        return Status(
            nostrGroupId = nostrGroupId,
            blocker = if (upgrade == null && reInit.successorOf(nostrGroupId) == null) reInit.upgradeBlocker(nostrGroupId) else null,
            phase =
                upgrade?.let {
                    when (it.phase) {
                        ReInitAdminUpgrade.PHASE_SCHEDULED -> "scheduled"
                        ReInitAdminUpgrade.PHASE_COLLECTING -> "collecting"
                        else -> "committed"
                    }
                },
            targetCiphersuite = upgrade?.targetCiphersuite,
            offers = upgrade?.offers?.size ?: 0,
            missingLeaves = if (upgrade?.phase == ReInitAdminUpgrade.PHASE_COLLECTING) reInit.missingOffers(nostrGroupId) else emptyList(),
            reInitialized = manager.isReInitialized(nostrGroupId),
            successor = reInit.successorOf(nostrGroupId),
            predecessor = reInit.predecessorOf(nostrGroupId),
            pendingWelcomes = reInit.pendingWelcomes().size,
        )
    }

    /**
     * One step of [nostrGroupId]'s upgrade, as its admin: asks every member for an offer, commits
     * the ReInit once all are in, or creates the successor and delivers its Welcomes once that
     * settled. Throws with the reason when this device cannot start one. Returns the successor once
     * there is one.
     *
     * A step the user asked for skips MDK's auto-upgrade delays: one the timer scheduled is asked
     * for at once, and the commit goes out as soon as every offer is in. After the commit the group
     * runs a convergence pass (MDK's Recovering) before Phase 2; a one-shot client (`amy`) has no
     * settler running, so the step carries the pass to its end here.
     */
    suspend fun step(
        manager: MarmotManager,
        nostrGroupId: HexKey,
        publishWelcome: suspend (WelcomeDelivery) -> Boolean,
        now: Long = TimeUtils.now(),
    ): HexKey? {
        val reInit = manager.reInit
        reInit.successorOf(nostrGroupId)?.let {
            deliverWelcomes(manager, publishWelcome)
            return it
        }
        reInit.sendOwed(now)
        val upgrade = reInit.upgradeIn(nostrGroupId)
        when {
            upgrade == null || upgrade.phase == ReInitAdminUpgrade.PHASE_SCHEDULED -> {
                reInit.requestUpgrade(nostrGroupId, MlsCiphersuite.PQ.id, now)
            }

            upgrade.phase == ReInitAdminUpgrade.PHASE_COLLECTING -> {
                if (reInit.missingOffers(nostrGroupId, now).isEmpty()) reInit.commitUpgrade(nostrGroupId, now)
            }

            else -> {
                manager.driveConvergenceToSettlement()
                reInit.completeUpgrade(nostrGroupId, now)
            }
        }
        deliverWelcomes(manager, publishWelcome)
        return reInit.successorOf(nostrGroupId)
    }

    /**
     * The app's timer: every upgrade this device runs moves on, the auto-upgrade tiers start new
     * ones ([com.vitorpamplona.marmot.features.groupReInit.ReInitAutoUpgradeTiers], both on, as
     * MDK), and every successor Welcome not yet on a relay goes out. Returns the groups it acted on.
     */
    suspend fun advance(
        manager: MarmotManager,
        publishWelcome: suspend (WelcomeDelivery) -> Boolean,
        now: Long = TimeUtils.now(),
    ): List<HexKey> {
        val acted = manager.reInit.advance(now)
        deliverWelcomes(manager, publishWelcome)
        return acted
    }

    /**
     * Puts every successor Welcome that no relay took yet on its recipient's relays, and forgets
     * each one a relay took. One that fails stays for the next pass. Returns how many went out.
     */
    suspend fun deliverWelcomes(
        manager: MarmotManager,
        publishWelcome: suspend (WelcomeDelivery) -> Boolean,
    ): Int {
        var sent = 0
        for (delivery in manager.reInit.pendingWelcomes()) {
            val ok =
                try {
                    publishWelcome(delivery)
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    Log.w(TAG, "a successor Welcome to ${delivery.recipientPubKey.take(8)}… failed", e)
                    false
                }
            if (ok) {
                manager.reInit.welcomeDelivered(delivery.giftWrapEvent.id)
                sent++
            } else {
                Log.w(TAG) { "no relay took the successor Welcome to ${delivery.recipientPubKey.take(8)}…; the next pass tries again" }
            }
        }
        return sent
    }
}
