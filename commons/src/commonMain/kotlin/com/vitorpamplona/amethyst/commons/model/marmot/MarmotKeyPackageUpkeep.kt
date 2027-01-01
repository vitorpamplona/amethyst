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

import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotDevices
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent

/**
 * What this device keeps published so inviters can add it to a chat: one KeyPackage per
 * ciphersuite it runs, current, none for a suite it turned off. The decisions are here, so the
 * app (`AccountMarmotActions`) and amy (`marmot key-package publish`, `marmot group reset`) make
 * the same ones; each front end only says how an event is published ([Publisher]).
 */
object MarmotKeyPackageUpkeep {
    /** How a front end publishes what upkeep decided. */
    interface Publisher {
        /**
         * Announce [event] to the device group when there is one, publish it to [relays], and
         * call [MarmotManager.confirmKeyPackagePublished] once a relay took it (the app also
         * retries in the background).
         */
        suspend fun publishKeyPackage(
            event: KeyPackageEvent,
            relays: Set<NormalizedRelayUrl>,
        )

        /** Publishes [deletion] of a turned-off suite's slot; true when a relay took it. */
        suspend fun publishSlotDeletion(
            deletion: DeletionRequestEvent,
            relays: Set<NormalizedRelayUrl>,
        ): Boolean
    }

    /**
     * Publishes [event], a KeyPackage of this device, through the device group's gate
     * ([MarmotDevices.beforeKeyPackagePublish], `device-group.md` "Slot announcements"): a linked
     * device names a primary-slot KeyPackage in its roster entry first, and a secondary one waits
     * until its suite is advertised. Returns what [publish] answered, or null when the gate held the
     * KeyPackage back, which then never goes out unannounced: the caller tries again later or says
     * it is held. Once [accepted] says a relay took it, the device group hears its slot is fresh.
     * Every front end publishes a KeyPackage only through here, the app and amy alike.
     */
    suspend fun <T> publishThroughGate(
        devices: MarmotDevices?,
        event: KeyPackageEvent,
        publish: suspend () -> T,
        accepted: (T) -> Boolean,
    ): T? {
        if (devices != null && !devices.beforeKeyPackagePublish(event)) return null
        val answer = publish()
        if (devices != null && accepted(answer)) devices.keyPackagePublished(event)
        return answer
    }

    /**
     * A fresh KeyPackage in the primary slot, then one in the derived secondary slot of every
     * other suite this device runs, once the primary that lists them is out
     * (`foundation/key-packages.md`). Returns what was published, primary first.
     */
    suspend fun publishFresh(
        manager: MarmotManager,
        relays: Set<NormalizedRelayUrl>,
        publisher: Publisher,
    ): List<KeyPackageEvent> {
        // `device-group.md` "On the removed device": an unlinked device publishes nothing, its slot included.
        if (manager.isUnlinkedDevice()) return emptyList()
        val primary = manager.generateKeyPackageEvent(relays.toList())
        publisher.publishKeyPackage(primary, relays)
        val suites = manager.generateSuiteKeyPackageEvents(relays.toList())
        suites.forEach { publisher.publishKeyPackage(it, relays) }
        return listOf(primary) + suites
    }

    /**
     * With no active KeyPackage, [publishFresh]. With one: first retire the slot of a suite the
     * user turned off (so no inviter picks that KeyPackage while the primary is replaced without
     * it), then replace every stale KeyPackage (an older component set, or another post-quantum
     * key). Returns what was published.
     */
    suspend fun ensurePublished(
        manager: MarmotManager,
        relays: Set<NormalizedRelayUrl>,
        publisher: Publisher,
        deletionRelays: Set<NormalizedRelayUrl> = relays,
    ): List<KeyPackageEvent> {
        if (manager.isUnlinkedDevice()) return emptyList()
        if (!manager.hasActiveKeyPackages()) return publishFresh(manager, relays, publisher)
        manager.droppedCiphersuiteSlotDeletion()?.let { deletion ->
            if (publisher.publishSlotDeletion(deletion, deletionRelays)) manager.confirmDroppedCiphersuiteSlotsDeleted(deletion)
        }
        return manager.replaceStaleKeyPackages(relays.toList()).onEach { publisher.publishKeyPackage(it, relays) }
    }

    /**
     * Drop this device's copy of [nostrGroupId], a group it fell out of sync with
     * ([MarmotManager.resetOutOfSyncGroup]), then [ensurePublished], so the admin's re-invite finds
     * a KeyPackage. [afterReset] runs between the two (the app marks the chat as awaiting a
     * re-invite there).
     */
    suspend fun resetOutOfSyncGroup(
        manager: MarmotManager,
        nostrGroupId: HexKey,
        relays: suspend () -> Set<NormalizedRelayUrl>,
        publisher: Publisher,
        afterReset: suspend () -> Unit = {},
    ): List<KeyPackageEvent> {
        manager.resetOutOfSyncGroup(nostrGroupId)
        afterReset()
        return ensurePublished(manager, relays(), publisher)
    }
}
