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

import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite

/**
 * The MLS ciphersuites Marmot runs on every front end (`MarmotManager.supportedCiphersuites`).
 *
 * The classical `0x0001` and the post-quantum `0x0020`, as MDK runs them by default since #4310:
 * each device publishes a `0x0020` KeyPackage in its derived secondary slot beside the `0x0001`
 * one, lists both in its leaves, links its device group on `0x0020` (and shares the account's
 * post-quantum key there, kind 478), and joins `0x0020` chats. An account that ran `0x0001` alone
 * fills its `0x0020` slot on the next KeyPackage pass (`MarmotManager.replaceStaleKeyPackages`).
 * [CLASSICAL_ONLY] is the opt-out, chosen per account ([PostQuantumSuiteSwitch], [MarmotPostQuantumSuite]).
 */
object MarmotCiphersuites {
    val DEFAULT: List<Int> = listOf(MlsCiphersuite.DEFAULT.id, MlsCiphersuite.PQ.id)

    /** `0x0001` only: a device that does not run the post-quantum suite. */
    val CLASSICAL_ONLY: List<Int> = listOf(MlsCiphersuite.DEFAULT.id)

    /** The suites of an account whose post-quantum setting ([PostQuantumSuiteSwitch]) is [postQuantum]. */
    fun of(postQuantum: Boolean): List<Int> = if (postQuantum) DEFAULT else CLASSICAL_ONLY

    /** Whether [suites] include a post-quantum one. */
    fun isPostQuantum(suites: Collection<Int>): Boolean = suites.any { MlsCiphersuite.fromId(it)?.isPostQuantum == true }

    /**
     * [founding] for a new chat as the app and `amy marmot group create` start one: with this
     * account's linked devices in it when device groups are on ([deviceGroupsOn]), [devicesLinked]
     * and the chat has no disappearing messages ([retention]: a retention chat starts alone and its
     * devices join through a later gap fill), else alone.
     */
    fun foundingForNewChat(
        supported: Collection<Int>,
        deviceGroupsOn: Boolean,
        devicesLinked: Boolean,
        retention: Boolean,
    ): MlsCiphersuite = founding(supported, alone = !(deviceGroupsOn && devicesLinked && !retention))

    /**
     * The suite a new chat starts on, fixed for its lifetime. MDK founds on the strongest suite every
     * founding member runs. The app founds a chat before anyone is invited, so a chat founded
     * [alone] (no linked device in it) starts on `0x0001`: a later invitee whose app runs only
     * `0x0001`, as White Noise up to 0.23 does, could not join a `0x0020` one. A chat founded with
     * this account's linked devices starts on the most preferred of [supported] (post-quantum
     * first), and `MarmotDevices.createChat` keeps it on `0x0001` when one of them does not list it.
     *
     * This departs from MDK, which founds a solo chat on `0x0020`, on purpose: the maintainer chose
     * to keep classical-only invitees able to join (2026-12-15).
     */
    fun founding(
        supported: Collection<Int>,
        alone: Boolean,
    ): MlsCiphersuite =
        if (alone) {
            MlsCiphersuite.DEFAULT
        } else {
            MlsCiphersuite.preferenceOrder(supported).first().let { MlsCiphersuite.fromId(it) ?: MlsCiphersuite.DEFAULT }
        }
}
