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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.hashtag.HashtagTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.noteBased.NoteFeedFlow
import com.vitorpamplona.quartz.drss.feedList.DrssFeedListEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.geohashList.GeohashListEvent
import com.vitorpamplona.quartz.nip51Lists.interestList.InterestListEvent
import com.vitorpamplona.quartz.nip51Lists.interestSet.InterestSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.follow.CommunityListEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

/** The Home top bar's choices that a list event stands for, for [HomeFeedLoader.load] over a selection. */
object HomeFeedSelections {
    /**
     * The posts [list] selects for [account]: a follow set's or starter pack's people, an interest
     * set's hashtags, a community, …, read as [NoteFeedFlow] reads them. Null for a kind the top
     * bar has no feed for. An author with no usable relay list is looked for on [fallbackRelays].
     */
    suspend fun ofList(
        list: Event,
        account: Account,
        fallbackRelays: Set<NormalizedRelayUrl>,
    ): IFeedTopNavFilter? {
        val outbox = account.outboxRelays.flow.value
        val proxy = account.proxyRelayList.flow.value
        if (list is InterestSetEvent) {
            val mine = if (list.pubKey == account.signer.pubKey) list.privateHashtags(account.signer).orEmpty() else emptyList()
            return HashtagTopNavFilter((list.publicHashtags() + mine).toSet(), proxy.ifEmpty { outbox })
        }
        if (!hasFeed(list)) return null
        // The suspending versions, which decrypt a private list: a bare call picks the ones that only read the cache.
        val lists = NoteFeedFlow(MutableStateFlow(null), account.signer, account.outboxRelays.flow, account.blockedRelayList.flow, account.proxyRelayList.flow, account.feedDecryptionCaches, fallbackRelays)
        return flow<IFeedTopNavFilter> { with(lists) { if (proxy.isEmpty()) this@flow.processByOutbox(list, outbox) else this@flow.processByProxy(list, proxy) } }.first()
    }

    private fun hasFeed(list: Event) = list is FollowSetEvent || list is MuteListEvent || list is StarterPackEvent || list is DrssFeedListEvent || list is CommunityListEvent || list is InterestListEvent || list is GeohashListEvent || list is CommunityDefinitionEvent
}
