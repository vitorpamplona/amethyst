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
package com.vitorpamplona.amethyst.commons.model.cache

import androidx.collection.LruCache
import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.toNIP19OrFallback
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.njumpLink
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.dTag.DTag
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.flow.MutableStateFlow

data class Spammer(
    val pubkeyHex: HexKey,
    /** One of the copies: they all have this content and these tags. */
    val sample: Event,
    /** The copies by id, each with its created_at. */
    var duplicatedEventIds: Map<HexKey, Long>,
    var duplicatedEventAddresses: Map<Address, Long>,
    /** The copies kept out of the cache, to load them if the author is cleared: the latest [MAX_HELD_POSTS]. */
    var held: List<HeldPost> = emptyList(),
) {
    fun shouldHide() = duplicatedEventIds.size >= 5 || duplicatedEventAddresses.size >= 5

    companion object {
        const val MAX_HELD_POSTS = 100
    }
}

/** A post the filter kept out of the cache, and the relay it came from. */
class HeldPost(
    val event: Event,
    val relay: NormalizedRelayUrl?,
)

/** A post one author repeated: [sample] is one copy and [postedAt] is when each was created, newest first. */
@Immutable
data class RepeatedPost(
    val sample: Event,
    val postedAt: List<Long>,
)

class AntiSpamFilter(
    /**
     * Where duplicate reports go. Read on each hit rather than captured, because the cache that
     * owns this filter is built long before the app shell installs its [LocalCacheHost].
     */
    private val host: () -> LocalCacheHost = { LocalCacheHost },
) {
    /**
     * What makes two posts copies. The author is part of it: a text someone else posted first must
     * not count against, or hide, the people it was copied from.
     */
    data class PostKey(
        val author: HexKey,
        val hash: Int,
    )

    /** The first event seen with each content, kept light: the event itself is the cache's. */
    class Seen<K>(
        val key: K,
        val createdAt: Long,
    )

    val recentEventIds = LruCache<PostKey, Seen<HexKey>>(2000)
    val recentAddressables = LruCache<PostKey, Seen<Address>>(2000)
    val spamMessages = LruCache<PostKey, Spammer>(1000)

    var active: Boolean = true

    /** Authors whose copies still count, for accounts that didn't clear them, but are no longer dropped. */
    private val released = mutableSetOf<HexKey>()

    /**
     * Considers tags so that same replies to different people don't count. The `d` tag is left out:
     * it names the address, which differs in every copy of an addressable.
     */
    fun postKey(event: Event): PostKey {
        val tags =
            if (event is AddressableEvent) {
                event.tags.filter { it.firstOrNull() != DTag.TAG_NAME }.toTypedArray()
            } else {
                event.tags
            }
        return PostKey(event.pubKey, 31 * event.content.hashCode() + tags.contentDeepHashCode())
    }

    fun isSpam(
        event: Event,
        relay: NormalizedRelayUrl?,
    ): Boolean {
        if (!active) return false

        // Old posts neither count as copies nor get dropped as one: loading years of someone's
        // history would otherwise add up the few times they reused a text into spam.
        if (event.createdAt < TimeUtils.now() - MAX_AGE_SECONDS) return false

        // if short message, ok
        // The idea here is to avoid considering repeated "GM" messages spam.
        if (event.content.length < 60) return false

        // if the message is actually short but because it cites a user/event, the nostr: string is
        // really long, make it ok.
        // The idea here is to avoid considering repeated "@Bot, command" messages spam, while still
        // blocking repeated "lnbc..." invoices or fishing urls
        if (event.content.length < 180 && event.content.startsWith("nostr:") && Nip19Parser.hasAny(event.content)) return false

        // double list strategy:
        // if duplicated, it goes into spam. 1000 spam messages are saved into the spam list.

        val hash = postKey(event)

        // ignores multiple versions of the same addressable.
        if (event is AddressableEvent) {
            val address = event.address()

            // normal event
            // existingAddress may be null if the first duplicate was evicted from the LRU cache
            // while the spammer record still matches this hash.
            val existingAddress = recentAddressables[hash]?.key
            val knownSpammer = spamMessages[hash]
            if (
                (existingAddress != null && existingAddress != address) ||
                (knownSpammer != null && !knownSpammer.duplicatedEventAddresses.contains(address))
            ) {
                // Built only when read: at DEBUG, or when the spammer is hidden. The d-tag is the
                // sender's, so an over-long one must not throw on ingest.
                fun link2() = njumpLink(address.toNIP19OrFallback(relay, event))

                fun link1() = existingAddress?.let { njumpLink(it.toNIP19OrFallback(relay, null)) } ?: link2()

                // Debug, not warn: a duplicate detection is this filter working, not a fault, and
                // it is already reported where it can be acted on — relayStats.newSpam below and
                // the flowSpam emission that drives the UI. On a normal boot this fires ~34 times
                // with a pair of njump links each, which is the widest line in the log and says
                // nothing the spam counters don't. Keep the links at DEBUG for when you need to
                // open the two events and compare them.
                Log.d("Duplicated/SPAM") { "${relay?.url} ${link1()} ${link2()}" }

                // Log down offenders
                val spammer = logOffender(hash, event)

                // One article under a new address may be a renamed one: only a flagged author's are dropped.
                val drop = spammer.shouldHide() && hold(spammer, event, relay)

                if (spammer.shouldHide() && relay != null) {
                    host()
                        .relayStats
                        ?.get(relay)
                        ?.newSpam(link1(), link2())
                }

                flowSpam.tryEmit(AntiSpamState(this))

                return drop
            }

            recentAddressables.put(hash, Seen(address, event.createdAt))
        } else {
            // normal event
            val existingEvent = recentEventIds[hash]?.key
            val knownSpammer = spamMessages[hash]
            if (
                (existingEvent != null && existingEvent != event.id) ||
                (knownSpammer != null && !knownSpammer.duplicatedEventIds.contains(event.id))
            ) {
                // Built only when read: at DEBUG, or when the spammer is hidden.
                fun link2() = njumpLink(NEvent.create(event.id, null, null, relay))

                // existingEvent may be null if the first duplicate was evicted from the
                // LRU cache while the spammer record still matches this hash.
                fun link1() = existingEvent?.let { njumpLink(NEvent.create(it, null, null, relay)) } ?: link2()

                // Debug, not warn: a duplicate detection is this filter working, not a fault, and
                // it is already reported where it can be acted on — relayStats.newSpam below and
                // the flowSpam emission that drives the UI. On a normal boot this fires ~34 times
                // with a pair of njump links each, which is the widest line in the log and says
                // nothing the spam counters don't. Keep the links at DEBUG for when you need to
                // open the two events and compare them.
                Log.d("Duplicated/SPAM") { "${relay?.url} ${link1()} ${link2()}" }

                // Log down offenders
                val spammer = logOffender(hash, event)

                val drop = hold(spammer, event, relay)

                if (spammer.shouldHide() && relay != null) {
                    host()
                        .relayStats
                        ?.get(relay)
                        ?.newSpam(link1(), link2())
                }

                flowSpam.tryEmit(AntiSpamState(this))

                return drop
            }

            recentEventIds.put(hash, Seen(event.id, event.createdAt))
        }

        return false
    }

    // Was @Synchronized, which is a JVM-only annotation: same mutual exclusion, spelled
    // for every target. Only this method touches spamMessages for a given hash.
    private val offenderLock = KmpLock()

    private fun logOffender(
        hashCode: PostKey,
        event: Event,
    ): Spammer =
        offenderLock.withLock {
            val spammer = spamMessages.get(hashCode)

            if (spammer == null) {
                val newSpammer =
                    if (event is AddressableEvent) {
                        Spammer(
                            pubkeyHex = event.pubKey,
                            sample = event,
                            duplicatedEventIds = emptyMap(),
                            duplicatedEventAddresses = copies(recentAddressables[hashCode], event.address(), event.createdAt),
                        )
                    } else {
                        Spammer(
                            pubkeyHex = event.pubKey,
                            sample = event,
                            duplicatedEventIds = copies(recentEventIds[hashCode], event.id, event.createdAt),
                            duplicatedEventAddresses = emptyMap(),
                        )
                    }
                spamMessages.put(hashCode, newSpammer)
                newSpammer
            } else {
                if (event is AddressableEvent) {
                    spammer.duplicatedEventAddresses += event.address() to event.createdAt
                } else {
                    spammer.duplicatedEventIds += event.id to event.createdAt
                }
                spammer
            }
        }

    /** Keeps [event] to load it later if its author is cleared, or returns false if they already are. */
    private fun hold(
        spammer: Spammer,
        event: Event,
        relay: NormalizedRelayUrl?,
    ): Boolean =
        offenderLock.withLock {
            if (event.pubKey in released) return@withLock false
            if (spammer.held.none { it.event.id == event.id }) {
                spammer.held = (spammer.held + HeldPost(event, relay)).takeLast(Spammer.MAX_HELD_POSTS)
            }
            true
        }

    /** Stops dropping [pubkeyHex]'s copies for this session and returns the ones dropped so far. */
    fun release(pubkeyHex: HexKey): List<HeldPost> =
        offenderLock.withLock {
            released += pubkeyHex
            spamMessages
                .snapshot()
                .values
                .filter { it.pubkeyHex == pubkeyHex }
                .flatMap { spammer -> spammer.held.also { spammer.held = emptyList() } }
        }

    private fun <K> copies(
        first: Seen<K>?,
        key: K,
        createdAt: Long,
    ): Map<K, Long> = if (first == null) mapOf(key to createdAt) else mapOf(first.key to first.createdAt, key to createdAt)

    val flowSpam = MutableStateFlow(AntiSpamState(this))

    /** The posts that got [pubkeyHex] flagged, the most repeated first. Kept for this session only. */
    fun repeatedPosts(pubkeyHex: HexKey): List<RepeatedPost> =
        spamMessages
            .snapshot()
            .values
            .filter { it.pubkeyHex == pubkeyHex && it.shouldHide() }
            .map { RepeatedPost(it.sample, (it.duplicatedEventIds.values + it.duplicatedEventAddresses.values).sortedDescending()) }
            .sortedByDescending { it.postedAt.size }

    companion object {
        /** Only events created in the last three months can be spam. */
        const val MAX_AGE_SECONDS = TimeUtils.NINETY_DAYS
    }
}

class AntiSpamState(
    val cache: AntiSpamFilter,
)
