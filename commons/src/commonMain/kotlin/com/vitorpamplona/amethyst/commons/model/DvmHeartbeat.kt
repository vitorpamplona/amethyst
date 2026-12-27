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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.model.nip90DVMs.DvmHeartbeatRegistry
import com.vitorpamplona.amethyst.commons.model.nip90DVMs.DvmReplyRegistry
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryRequest.DvmContentDiscoveryRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.dvmHeartbeat.DvmHeartbeatEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/** The cache slot a DVM's heartbeat lives in: the announcement's own address, kind 11998. */
fun LocalCache.dvmHeartbeatOf(appDef: AppDefinitionEvent): DvmHeartbeatEvent? = getAddressableNoteIfExists(Address(DvmHeartbeatEvent.KIND, appDef.pubKey, appDef.dTag()))?.event as? DvmHeartbeatEvent

/**
 * A DVM counts as alive only if its latest heartbeat is at most 900s old. The registry (not the
 * WeakReference-held beat note) is the freshness source: beat notes have no strong holder on the
 * Discover screen, and a GC sweep cleared them all at once, collapsing the list.
 */
fun LocalCache.hasFreshDvmHeartbeat(
    appDef: AppDefinitionEvent,
    now: Long = TimeUtils.now(),
): Boolean =
    isWithinDvmLivenessWindow(
        DvmHeartbeatRegistry.latestAt(Address(DvmHeartbeatEvent.KIND, appDef.pubKey, appDef.dTag())),
        now,
        DvmHeartbeatEvent.MAX_AGE_SECONDS,
    )

/**
 * How old a DVM's last reply may be for it to count as alive: an hour, four times the heartbeat's
 * window. A heartbeat comes on a timer, but a reply comes only when someone uses the DVM, so a
 * working DVM that is used less often than every 15 minutes was hidden. The cost: a DVM that
 * stopped answering stays listed until its last reply is an hour old.
 */
const val DVM_REPLY_MAX_AGE_SECONDS = 3600

/**
 * True when a sign of life seen at [createdAt] (null or `0` = never seen) is at most [maxAgeSeconds]
 * old: [DvmHeartbeatEvent.MAX_AGE_SECONDS] for a heartbeat, [DVM_REPLY_MAX_AGE_SECONDS] for a reply.
 */
fun isWithinDvmLivenessWindow(
    createdAt: Long?,
    now: Long,
    maxAgeSeconds: Int,
): Boolean = createdAt != null && createdAt > 0L && createdAt >= now - maxAgeSeconds

/**
 * True when the DVM's key signed a content-discovery result (kind 6300) at most
 * [DVM_REPLY_MAX_AGE_SECONDS] ago. A result
 * names the DVM only by its key, so it vouches for every content-discovery announcement of that key.
 */
private fun hasRecentDvmReply(
    appDef: AppDefinitionEvent,
    now: Long,
): Boolean = isWithinDvmLivenessWindow(DvmReplyRegistry.latestAt(appDef.pubKey), now, DVM_REPLY_MAX_AGE_SECONDS)

/**
 * The Discover gate: a DVM is alive when its heartbeat is fresh or it answered someone recently.
 * The second sign is for DVMs that send no heartbeat at all, such as Primal's feeds.
 */
fun LocalCache.isDvmAlive(
    appDef: AppDefinitionEvent,
    now: Long = TimeUtils.now(),
): Boolean = hasFreshDvmHeartbeat(appDef, now) || hasRecentDvmReply(appDef, now)

/**
 * Whether a DVM is badged "may be down", from its newest heartbeat's createdAt (`0` = never seen).
 * Only a heartbeat that was seen and went stale badges it: a DVM that never sent one (Primal's) is
 * not, since its liveness cannot be judged by beats and a recent reply would age out of the window
 * while its feed sits on screen. The request's own banners tell the truth about one that does not answer.
 * Replies do not lift the badge: a DVM whose beats stopped is badged even while a recent reply
 * keeps it listed on Discover. The cost of the rule: a beat expires about 300 s after it is made
 * (NIP-40), so relays drop it, and after a cold start a beating DVM that has gone down has no beat
 * left to fetch. It counts as never seen and is not badged; the request's timeout banner is then
 * the only sign.
 */
fun isDvmMayBeDown(
    latestBeatAt: Long,
    now: Long,
): Boolean = latestBeatAt > 0L && !isWithinDvmLivenessWindow(latestBeatAt, now, DvmHeartbeatEvent.MAX_AGE_SECONDS)

/** Whether [appDef] announces a feed anyone can ask for: content discovery ([targetKind]), and not a paid subscription app. */
fun isOpenDvm(
    appDef: AppDefinitionEvent,
    targetKind: Int = DvmContentDiscoveryRequestEvent.KIND,
): Boolean = appDef.appMetaData()?.subscription != true && appDef.includeKind(targetKind)

/**
 * Every cached content-discovery announcement, WITHOUT the freshness gate — this is the source the
 * heartbeat outbox fetcher must use. Sourcing from the gated feed list would drop a DVM the moment
 * its beat went stale, remove it from the fetch batch, and make the drop permanent (the fetcher
 * could only ever help DVMs that were already visible). Applies the gate's other eligibility
 * checks (a real content-discovery DVM, not a paid subscription app), newest first, capped.
 */
fun LocalCache.cachedDvmAnnouncements(limit: Int = 100): List<AppDefinitionEvent> =
    addressables
        .filterIntoSet(AppDefinitionEvent.KIND) { _, note ->
            (note.event as? AppDefinitionEvent)?.let { isOpenDvm(it) } == true
        }.mapNotNull { it.event as? AppDefinitionEvent }
        .sortedByDescending { it.createdAt }
        .take(limit)
