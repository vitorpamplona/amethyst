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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.grasp

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.nip34Git.DEFAULT_GRASP_RELAYS
import com.vitorpamplona.amethyst.commons.nip34Git.create.myGraspServers
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.BasicRelaySetupInfoModel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.relaySetupInfoBuilder
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/** Edits the account's GRASP servers (kind 10317), the servers the Git screens ask for repositories. */
@Stable
class GraspRelayListViewModel : BasicRelaySetupInfoModel() {
    override fun getRelayList(): List<NormalizedRelayUrl> =
        account.graspRelayList.flowNoDefaults.value
            .toList()

    override suspend fun saveRelayList(urlList: List<NormalizedRelayUrl>) {
        account.saveGraspRelayList(urlList)
    }

    /**
     * Save from the Git screen's setup card. That card shows while no kind 10317 is known, which on
     * a fresh login includes the seconds before the relays answer, so the user may already have one
     * (ngit writes it too). Asks the outbox relays first: if a list turns up it lands in the cache,
     * the card goes away, and nothing is published over it.
     */
    fun createUnlessAlreadyPublished() {
        if (!hasModified) return
        val toSave = relays.value.map { it.relay }
        accountViewModel.launchSigner {
            if (!account.graspRelayList.hasListFlow.value && account.myGraspServers() != null) return@launchSigner
            saveRelayList(toSave)
            clear()
        }
    }

    /** Replaces the list on screen with ngit's defaults, the servers asked while there is no list. */
    fun resetToDefaults() {
        deleteAll()
        DEFAULT_GRASP_RELAYS.forEach { addRelay(relaySetupInfoBuilder(it)) }
        loadRelayDocuments()
    }
}
