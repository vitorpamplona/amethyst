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
package com.vitorpamplona.amethyst.commons.model.nip60Cashu

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip87Ecash.cashu.CashuMintEvent
import com.vitorpamplona.quartz.nip87Ecash.recommendation.MintRecommendationEvent

/**
 * The NIP-87 mint directory as a pure function of its events: who announced which mint, and who
 * recommends it. [CashuMintDirectoryState] keeps it live in the app; `amy cashu mint list` builds
 * it once.
 */
object CashuMintDirectory {
    /** Followed recommenders first, then all of them, then the URL as a stable tiebreaker. */
    val ranking: Comparator<CashuMintDirectoryEntry> =
        compareByDescending<CashuMintDirectoryEntry> { it.followsRecommendationCount }
            .thenByDescending { it.recommendationCount }
            .thenBy { it.url }

    /** Every mint with an announcement or a recommendation, unsorted. */
    fun entries(
        announcements: Collection<CashuMintEvent>,
        recommendations: Collection<MintRecommendationEvent>,
        follows: Set<HexKey>,
    ): List<CashuMintDirectoryEntry> {
        // 1. Group announcements by mint URL — most recent wins for display.
        val byUrl: MutableMap<String, CashuMintEvent> = HashMap()
        announcements.forEach { e ->
            val url = e.mintUrl() ?: return@forEach
            val existing = byUrl[url]
            if (existing == null || e.createdAt > existing.createdAt) byUrl[url] = e
        }

        // 2. Build a per-URL set of announcement event ids so a recommendation
        //    aTag → that mint's bucket. We use the d-tag (mint pubkey) per
        //    NIP-87 to match recommendations to announcements — but many
        //    clients also store the mint URL in the `u` tag of the
        //    recommendation, so we accept both.
        val urlByDTag: MutableMap<String, String> = HashMap()
        announcements.forEach { e ->
            val d = e.dTag()
            val url = e.mintUrl()
            // dTag() is "" when the tag is missing: such announcements can't be matched by d-tag.
            if (d.isNotEmpty() && url != null) urlByDTag[d] = url
        }

        // 3. Count recommendations per URL, deduplicating by (recommender, mint URL).
        val perUrlAll: MutableMap<String, MutableSet<HexKey>> = HashMap()
        val perUrlFollows: MutableMap<String, MutableSet<HexKey>> = HashMap()

        recommendations.forEach { rec ->
            // Mints recommended via `u` tag(s) — directly carry the URL.
            val urlsFromU = rec.mintUrls()
            // Mints recommended via `a` tag(s) — look up the URL by mint d-tag.
            val urlsFromA =
                rec
                    .mintEventAddresses()
                    .mapNotNull { aTag ->
                        // a-tag is "kind:pubkey:dTag" — we want the dTag.
                        aTag.split(":").getOrNull(2)?.let(urlByDTag::get)
                    }
            (urlsFromU + urlsFromA).distinct().forEach { url ->
                perUrlAll.getOrPut(url) { mutableSetOf() }.add(rec.pubKey)
                if (rec.pubKey in follows) {
                    perUrlFollows.getOrPut(url) { mutableSetOf() }.add(rec.pubKey)
                }
            }
        }

        // 4. Build the final entries list — every URL with either an
        //    announcement or a recommendation gets surfaced.
        val allUrls = byUrl.keys + perUrlAll.keys
        return allUrls.map { url ->
            val followsRecs = perUrlFollows[url].orEmpty()
            CashuMintDirectoryEntry(
                url = url,
                announcement = byUrl[url],
                recommendationCount = perUrlAll[url]?.size ?: 0,
                followsRecommendationCount = followsRecs.size,
                // Cap the per-row pubkey list — the row only renders
                // a small avatar gallery; the full count is preserved
                // in followsRecommendationCount for the "+N more" suffix.
                followsRecommenderPubkeys =
                    followsRecs.take(CashuMintDirectoryEntry.MAX_FOLLOWS_RECOMMENDER_AVATARS).toList(),
            )
        }
    }

    /** Whether [query] is part of the mint's URL, its announcement or its pubkey. Blank matches all. */
    fun matches(
        entry: CashuMintDirectoryEntry,
        query: String,
    ): Boolean {
        val needle = query.trim().lowercase()
        return needle.isEmpty() ||
            entry.url.lowercase().contains(needle) ||
            (entry.announcement?.content ?: "").lowercase().contains(needle) ||
            (entry.announcement?.dTag() ?: "").lowercase().contains(needle)
    }
}
