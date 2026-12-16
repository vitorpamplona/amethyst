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

import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite

/**
 * What turning an account's post-quantum suite on or off ([PostQuantumSuiteSwitch]) does, the same
 * for the app and `amy`.
 *
 * The setting governs what this device advertises, founds and links on, never the groups it is
 * already in: a chat's ciphersuite is fixed for its lifetime, and the engine runs `0x0020` whatever
 * the setting, so every `0x0020` chat keeps working after it goes off, and every `0x0001` chat after
 * it goes on.
 * - On: the device publishes a `0x0020` KeyPackage in its derived secondary slot and lists the suite
 *   in its primary one (`MarmotManager.replaceStaleKeyPackages`), joins `0x0020` chats, founds its
 *   device group and chats with linked devices on `0x0020`, and links only post-quantum devices into
 *   a new device group (marmot-spec #565). A `0x0001` device group it is already in stays classical.
 * - Off: it deletes that secondary slot (NIP-09, `MarmotManager.droppedCiphersuiteSlotDeletion`),
 *   republishes its primary without the suite ("Stopping publication", `foundation/key-packages.md`),
 *   founds on `0x0001`, and links only classical devices. It cannot go off while this device is in a
 *   `0x0020` device group ([Refusal.POST_QUANTUM_DEVICE_GROUP]): that group admits only post-quantum
 *   links and this device's leaf there runs the suite, so the user leaves it first.
 *
 * Nothing switches on its own: a link or an invite the suites forbid ends with a reason that names
 * the setting (`DeviceLinkEndReason`), and the user decides.
 */
object MarmotPostQuantumSuite {
    /** Why the setting cannot change now. */
    enum class Refusal {
        /** Off is refused: this device is in a device group that runs the post-quantum suite. */
        POST_QUANTUM_DEVICE_GROUP,
    }

    /** Whether [manager] runs the post-quantum suite now. */
    fun isOn(manager: MarmotManager): Boolean = MarmotCiphersuites.isPostQuantum(manager.supportedCiphersuites)

    /** The ciphersuite of the device group [manager]'s device trusts, or null outside one. */
    suspend fun deviceGroupCiphersuite(manager: MarmotManager): MlsCiphersuite? {
        val groups = manager.deviceGroups ?: return null
        val id = groups.trust().trustedNostrGroupId ?: return null
        return manager.groupManager
            .getGroup(id)
            ?.cipherSuite
            ?.id
            ?.let { MlsCiphersuite.fromId(it) }
    }

    /** Null when [manager]'s device may set the suite to [postQuantum]; else why not. */
    suspend fun refusal(
        manager: MarmotManager,
        postQuantum: Boolean,
    ): Refusal? {
        if (postQuantum) return null
        return if (deviceGroupCiphersuite(manager)?.isPostQuantum == true) Refusal.POST_QUANTUM_DEVICE_GROUP else null
    }

    /**
     * Runs [manager] on [postQuantum]'s suites from now on. The caller then publishes what follows:
     * the dropped slot's deletion and the replaced KeyPackages.
     */
    fun apply(
        manager: MarmotManager,
        postQuantum: Boolean,
    ) {
        manager.supportedCiphersuites = MarmotCiphersuites.of(postQuantum)
    }
}
