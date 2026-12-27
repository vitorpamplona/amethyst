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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.settings

import com.vitorpamplona.amethyst.commons.util.IO
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.taggedAs
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJob
import com.vitorpamplona.amethyst.commons.relays.ui.CountFilter
import com.vitorpamplona.amethyst.commons.relays.ui.RelayCountResult
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dms
import com.vitorpamplona.amethyst.commons.resources.events_from_you
import com.vitorpamplona.amethyst.commons.resources.events_to_you
import com.vitorpamplona.amethyst.commons.resources.keypackages
import com.vitorpamplona.amethyst.commons.resources.profiles
import com.vitorpamplona.amethyst.commons.resources.relay_settings_lower2
import com.vitorpamplona.amethyst.commons.resources.searchable_events
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.count
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a relay should hold to do a job, counted on the relay (NIP-45). Empty for the jobs with nothing to count. */
private fun RelayJob.countFilters(me: HexKey): List<CountFilter> =
    when (this) {
        RelayJob.OUTBOX, RelayJob.PRIVATE_HOME -> {
            listOf(CountFilter(Res.string.events_from_you, Filter(authors = listOf(me))))
        }

        RelayJob.INBOX -> {
            listOf(CountFilter(Res.string.events_to_you, Filter(tags = mapOf("p" to listOf(me)))))
        }

        RelayJob.DM_INBOX -> {
            listOf(CountFilter(Res.string.dms, Filter(kinds = listOf(GiftWrapEvent.KIND, EphemeralGiftWrapEvent.KIND, EncryptedDmEvent.KIND), tags = mapOf("p" to listOf(me)))))
        }

        RelayJob.KEY_PACKAGE -> {
            listOf(CountFilter(Res.string.keypackages, Filter(kinds = listOf(KeyPackageEvent.KIND), authors = listOf(me))))
        }

        RelayJob.INDEXER -> {
            listOf(
                CountFilter(Res.string.profiles, Filter(kinds = listOf(MetadataEvent.KIND))),
                CountFilter(Res.string.relay_settings_lower2, Filter(kinds = listOf(AdvertisedRelayListEvent.KIND))),
            )
        }

        RelayJob.SEARCH -> {
            listOf(CountFilter(Res.string.searchable_events, Filter()))
        }

        RelayJob.LOCAL, RelayJob.FAVORITE, RelayJob.BROADCAST, RelayJob.PROXY, RelayJob.TRUSTED, RelayJob.GRASP, RelayJob.APP_CATALOG, RelayJob.BLOCKED -> {
            emptyList()
        }
    }

/** How much of the job's data each of [relays] says it holds, filled in as they answer. Each relay is asked once. */
@Composable
internal fun rememberRelayJobCounts(
    job: RelayJob,
    relays: List<NormalizedRelayUrl>,
    accountViewModel: AccountViewModel,
): Map<NormalizedRelayUrl, RelayCountResult> {
    val counts = remember(job, accountViewModel) { mutableStateMapOf<NormalizedRelayUrl, RelayCountResult>() }
    val listed by rememberUpdatedState(relays)
    LaunchedEffect(job, accountViewModel) {
        val account = accountViewModel.account
        val client = account.client.taggedAs(SubPurpose.RELAY_INFO)
        val filters = job.countFilters(account.pubKey)
        // An edit asks only the relay it added: the others keep the answer, or the silence, they gave.
        val asked = mutableSetOf<NormalizedRelayUrl>()
        snapshotFlow { listed }.collect { now ->
            now.filter(asked::add).forEach { relay ->
                launch {
                    filters.forEach { question ->
                        val answer = withContext(Dispatchers.IO) { client.count(relay, question.filter) } ?: return@forEach
                        val entry = RelayCountResult.CountEntry(question.label, answer.count, answer.approximate)
                        counts[relay] = RelayCountResult(counts[relay]?.counts.orEmpty() + entry)
                    }
                }
            }
        }
    }
    return counts
}
