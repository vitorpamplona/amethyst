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

import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationItem
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationKinds
import com.vitorpamplona.amethyst.commons.service.zaps.ZapReceiptCheck
import com.vitorpamplona.quartz.experimental.nipsOnNostr.NipTextEvent
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip28PublicChat.message.ChannelMessageEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.reply.GitReplyEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusClosedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusDraftEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusOpenEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiArticleEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointResolver
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nip64Chess.challenge.accept.LiveChessGameAcceptEvent
import com.vitorpamplona.quartz.nip64Chess.move.LiveChessMoveEvent
import com.vitorpamplona.quartz.nip68Picture.PictureEvent
import com.vitorpamplona.quartz.nip71Video.AddressableNormalVideoEvent
import com.vitorpamplona.quartz.nip71Video.AddressableShortVideoEvent
import com.vitorpamplona.quartz.nip71Video.VideoNormalEvent
import com.vitorpamplona.quartz.nip71Video.VideoShortEvent
import com.vitorpamplona.quartz.nip84Highlights.HighlightEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nipA0VoiceMessages.VoiceEvent
import com.vitorpamplona.quartz.nipA0VoiceMessages.VoiceReplyEvent
import com.vitorpamplona.quartz.nipA4PublicMessages.PublicMessageEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One page of public notifications for an account over a [OneShotRelayAccess]: the
 * Desktop inbox's subscription filter ([NotificationKinds.subscriptionFilter]), its "is
 * this really for me" rule ([NotificationKinds.tagsAnEventForUser]) and the shared
 * [NotificationItem.classify]. DMs are out: they need the signer to read.
 */
object NotificationsLoader {
    /** Every type [NotificationItem.classify] produces for public kinds: what is read unless asked otherwise. */
    val TYPES = setOf("mention", "reply", "reaction", "repost", "zap")

    /**
     * The rest of what the app's Notifications tab shows when it tags the user, by type: the kinds
     * [NotificationItem.classify] makes nothing of.
     */
    @Suppress("DEPRECATION")
    val ACTIVITY_KINDS: Map<String, List<Int>> =
        mapOf(
            "highlight" to listOf(HighlightEvent.KIND),
            "badge" to listOf(BadgeAwardEvent.KIND),
            "article" to listOf(LongFormContentEvent.KIND, WikiArticleEvent.KIND, NipTextEvent.KIND),
            "picture" to listOf(PictureEvent.KIND),
            "video" to listOf(VideoNormalEvent.KIND, VideoShortEvent.KIND, AddressableNormalVideoEvent.KIND, AddressableShortVideoEvent.KIND),
            "voice" to listOf(VoiceEvent.KIND, VoiceReplyEvent.KIND),
            "message" to listOf(PublicMessageEvent.KIND),
            "poll" to listOf(PollEvent.KIND, ZapPollEvent.KIND),
            "live" to listOf(LiveActivitiesEvent.KIND, LiveActivitiesChatMessageEvent.KIND),
            "calendar" to listOf(CalendarTimeSlotEvent.KIND, CalendarDateSlotEvent.KIND, CalendarRSVPEvent.KIND),
            "chess" to listOf(LiveChessGameAcceptEvent.KIND, LiveChessMoveEvent.KIND),
            "git" to
                listOf(
                    GitIssueEvent.KIND,
                    GitPatchEvent.KIND,
                    GitPullRequestEvent.KIND,
                    GitPullRequestUpdateEvent.KIND,
                    GitReplyEvent.KIND,
                    GitStatusOpenEvent.KIND,
                    GitStatusAppliedEvent.KIND,
                    GitStatusClosedEvent.KIND,
                    GitStatusDraftEvent.KIND,
                    GitReviewEvent.KIND,
                ),
        )

    /** Every type [load] takes. */
    val ALL_TYPES: Set<String> = TYPES + ACTIVITY_KINDS.keys

    private val ACTIVITY_TYPES: Map<Int, String> = ACTIVITY_KINDS.flatMap { (type, kinds) -> kinds.map { it to type } }.toMap()

    private fun itemOf(event: Event): NotificationItem? = NotificationItem.classify(event) ?: ACTIVITY_TYPES[event.kind]?.let { NotificationItem.Activity(event, event.createdAt, it) }

    /**
     * The newest [limit] notifications for [me] of [types], from the store plus
     * [relays] (normally [me]'s inbox, where others reach them, and outbox). Reactions and reposts count only when
     * their target is [me]'s own note; targets missing from the store are fetched by id
     * from [outboxRelays], where [me]'s notes live. What [hides] says is left out: the mute and
     * block lists, as the app's Notifications tab applies them.
     */
    suspend fun load(
        access: OneShotRelayAccess,
        me: HexKey,
        relays: Set<NormalizedRelayUrl>,
        outboxRelays: Set<NormalizedRelayUrl>,
        limit: Int,
        since: Long? = null,
        until: Long? = null,
        types: Set<String> = TYPES,
        timeoutMs: Long = 8_000,
        receiptCheck: (suspend (ZapReceiptEvent) -> ZapReceiptCheck.Verdict)? = null,
        hides: suspend (NotificationItem) -> Boolean = { false },
    ): List<NotificationItem> {
        val kinds = kindsFor(types)
        if (kinds.isEmpty()) return emptyList()
        // Over-fetch: classification drops what only p-tags us in passing.
        val base = NotificationKinds.subscriptionFilter(me, limit = (limit * 2).coerceAtMost(500), since = since)
        val filter = base.copy(kinds = kinds, until = until)

        // Relays still serve what a relay that missed the kind:5 kept; the store's deletions win.
        val fetched = access.fetch(relays, filter, timeoutMs).map { it.second }
        val events = access.withoutStoredDeletions((access.query(filter) + fetched).distinctBy { it.id })
        val authoredByMe = targetsAuthoredBy(access, me, events, outboxRelays, timeoutMs)
        val items =
            events
                .asSequence()
                .filter { NotificationKinds.tagsAnEventForUser(it, me) { id -> id in authoredByMe } }
                .mapNotNull(::itemOf)
                .filter { it.type in types }
                .sortedByDescending { it.timestamp }
                .toList()
                .filterNot { hides(it) }
        if (receiptCheck == null) return items.take(limit)

        // NIP-57 Appendix F, as LocalCache judges every receipt: a forged one is dropped, one
        // nothing can vouch for is kept but marked unverified.
        val checked = ArrayList<NotificationItem>(limit)
        for (item in items) {
            if (checked.size >= limit) break
            val receipt = (item as? NotificationItem.Zap)?.event as? ZapReceiptEvent
            if (receipt == null) {
                checked.add(item)
                continue
            }
            when (receiptCheck(receipt)) {
                is ZapReceiptCheck.Verdict.Forged -> {}

                is ZapReceiptCheck.Verdict.Valid -> {
                    checked.add(item.copy(verified = true))
                }

                is ZapReceiptCheck.Verdict.Unverifiable -> {
                    checked.add(item.copy(verified = false))
                }
            }
        }
        return checked
    }

    /**
     * The receipt check [load] takes: the recipient (the receipt's `p`) and their Lightning
     * address from the store's kind:0, judged by [ZapReceiptCheck.verify] over [resolver].
     */
    fun receiptCheck(
        access: OneShotRelayAccess,
        resolver: LnurlEndpointResolver,
        timeoutMs: Long = 8_000,
    ): suspend (ZapReceiptEvent) -> ZapReceiptCheck.Verdict {
        val lnurls = HashMap<HexKey, String?>()
        // Receipts are judged several at once: one profile is still looked up once.
        val lookup = Mutex()

        suspend fun storedLnurl(pubKey: HexKey): String? =
            (access.query(Filter(authors = listOf(pubKey), kinds = listOf(MetadataEvent.KIND), limit = 1)).firstOrNull() as? MetadataEvent)
                ?.contactMetaData()
                ?.lnAddress()

        return { receipt ->
            val recipient = receipt.zappedAuthor().firstOrNull()
            val lnurl =
                recipient?.let { pubKey ->
                    lookup.withLock {
                        if (pubKey !in lnurls) {
                            // A profile missing from the store is looked up once, like the app's cache would hold it.
                            lnurls[pubKey] = storedLnurl(pubKey) ?: run {
                                val filter = Filter(authors = listOf(pubKey), kinds = listOf(MetadataEvent.KIND), limit = 1)
                                access.fetch(access.indexRelays() + access.bootstrapRelays(), filter, timeoutMs)
                                storedLnurl(pubKey)
                            }
                        }
                        lnurls[pubKey]
                    }
                }
            ZapReceiptCheck.verify(receipt, lnurl, resolver)
        }
    }

    /**
     * The public subscription kinds that can classify as one of [types], so a narrowed request
     * spends its limit on those kinds instead of on what will be dropped.
     */
    fun kindsFor(types: Set<String>): List<Int> =
        NotificationKinds.PUBLIC_SUBSCRIPTION_KINDS.filter { kind -> TYPES_BY_KIND[kind].orEmpty().any { it in types } } +
            types.flatMap { ACTIVITY_KINDS[it].orEmpty() }

    /** What [NotificationItem.classify] can make of each public kind. */
    private val TYPES_BY_KIND: Map<Int, Set<String>> =
        mapOf(
            TextNoteEvent.KIND to setOf("reply", "mention"),
            CommentEvent.KIND to setOf("reply"),
            ChannelMessageEvent.KIND to setOf("mention"),
            ReactionEvent.KIND to setOf("reaction"),
            RepostEvent.KIND to setOf("repost"),
            GenericRepostEvent.KIND to setOf("repost"),
            ZapReceiptEvent.KIND to setOf("zap"),
            NutzapEvent.KIND to setOf("zap"),
            OnchainZapEvent.KIND to setOf("zap"),
            Bolt12ZapEvent.KIND to setOf("zap"),
        )

    /**
     * The ids, among the targets of the reactions and reposts in [events], that [me]
     * authored. A reaction to someone else's note that merely p-tags us is not a
     * notification. Targets missing from the store are fetched in one request.
     */
    private suspend fun targetsAuthoredBy(
        access: OneShotRelayAccess,
        me: HexKey,
        events: List<Event>,
        outboxRelays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Set<HexKey> {
        val targets = events.mapNotNullTo(mutableSetOf()) { NotificationKinds.interactionTargetId(it) }
        if (targets.isEmpty()) return emptySet()

        val known = targets.chunked(MAX_FILTER_VALUES).flatMap { access.query(Filter(ids = it)) }.associateByTo(mutableMapOf()) { it.id }
        val missing = targets - known.keys
        if (missing.isNotEmpty() && outboxRelays.isNotEmpty()) {
            val filters = missing.chunked(MAX_FILTER_VALUES).map { Filter(ids = it, authors = listOf(me)) }
            access.fetch(outboxRelays.associateWith { filters }, timeoutMs).forEach { (_, event) -> known[event.id] = event }
        }
        return known.values.filter { it.pubKey == me }.mapTo(mutableSetOf()) { it.id }
    }
}
