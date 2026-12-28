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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEntry
import com.vitorpamplona.quartz.concord.cord02Community.HeldRoot
import com.vitorpamplona.quartz.concord.cord02Community.PrivateChannelKey
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelKeyring
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * One membership as two places hold it: a local store and the account's Community List (CORD-02 §8).
 * Either can be behind, so neither wins whole. The higher `root_epoch` names the community's keys, each
 * Private Channel keeps the key of its higher epoch, and what loses stays as history.
 */
object ConcordListMerge {
    /**
     * [mine] and [listed] as one entry, [mine] winning where neither is newer. The List's unmodelled
     * fields ride through, with the channel cuts of both.
     */
    fun merge(
        mine: ConcordCommunityListEntry,
        listed: ConcordCommunityListEntry?,
        addedAt: Long = maxOf(mine.addedAt, listed?.addedAt ?: 0),
    ): ConcordCommunityListEntry {
        val newer = if (listed != null && listed.rootEpoch > mine.rootEpoch) listed else mine
        val older = if (newer === mine) listed else mine
        // Control keys belong to one epoch (CORD-02 §2), so the older side only fills gaps within it.
        val sameEpoch = older?.takeIf { it.rootEpoch == newer.rootEpoch && it.root.equals(newer.root, ignoreCase = true) }
        val cuts = listed?.let { l -> ConcordChannelKeyring.cutsOf(mine).entries.fold(l) { e, (id, epoch) -> ConcordChannelKeyring.withCut(e, id, epoch) } } ?: mine
        return ConcordCommunityListEntry(
            id = mine.id,
            owner = mine.owner,
            ownerSalt = mine.ownerSalt,
            root = newer.root,
            rootEpoch = newer.rootEpoch,
            controlPk = newer.controlPk ?: sameEpoch?.controlPk,
            controlRoot = newer.controlRoot ?: sameEpoch?.controlRoot,
            heldRoots = heldRoots(newer, older),
            privateChannels = channels(newer, older).filterNot { ConcordChannelKeyring.isCutOff(cuts, it.channelId, it.epoch) },
            relays = newer.relays.ifEmpty { older?.relays.orEmpty() },
            name = newer.name.ifBlank { older?.name ?: "" },
            addedAt = addedAt,
            inviteRef = newer.inviteRef ?: older?.inviteRef,
            excludedAtEpoch = listOfNotNull(mine.excludedAtEpoch, listed?.excludedAtEpoch).maxOrNull()?.takeIf { it >= newer.rootEpoch },
            residue = cuts.residue,
        )
    }

    /** Every past root of both, the older side's current one included: its era is still readable with it. */
    private fun heldRoots(
        newer: ConcordCommunityListEntry,
        older: ConcordCommunityListEntry?,
    ): List<HeldRoot> {
        val left = older?.let { listOf(HeldRoot(it.rootEpoch, it.root, it.controlPk, it.controlRoot)) }.orEmpty()
        return (newer.heldRoots + older?.heldRoots.orEmpty() + left)
            .filterNot { it.epoch == newer.rootEpoch && it.key.equals(newer.root, ignoreCase = true) }
            .distinctBy { it.epoch to it.key.lowercase() }
    }

    private fun channels(
        newer: ConcordCommunityListEntry,
        older: ConcordCommunityListEntry?,
    ): List<PrivateChannelKey> {
        val out = LinkedHashMap<HexKey, PrivateChannelKey>()
        for (c in newer.privateChannels + older?.privateChannels.orEmpty()) {
            val id = c.channelId.lowercase()
            val held = out[id]
            out[id] =
                when {
                    held == null -> c
                    held.key.isBlank() -> c
                    c.key.isBlank() -> held
                    c.epoch > held.epoch -> withHistoryOf(c, held)
                    else -> withHistoryOf(held, c)
                }
        }
        return out.values.toList()
    }

    /** [kept] with the retired keys of [dropped], and [dropped]'s own key, among its `priors`. */
    private fun withHistoryOf(
        kept: PrivateChannelKey,
        dropped: PrivateChannelKey,
    ): PrivateChannelKey {
        val mine = priorsOf(kept)
        val own = JsonObject(mapOf("key" to JsonPrimitive(dropped.key.lowercase()), "epoch" to JsonPrimitive(dropped.epoch)))
        val seen = mine.mapTo(HashSet()) { epochAndKey(it) }
        seen += kept.epoch to kept.key.lowercase()
        val added = (priorsOf(dropped) + own).filter { seen.add(epochAndKey(it)) }
        if (added.isEmpty()) return kept
        val all = (mine + added).sortedByDescending { epochAndKey(it).first }.take(ConcordChannelKeyring.MAX_PRIORS)
        return PrivateChannelKey(kept.channelId, kept.key, kept.epoch, kept.name.ifBlank { dropped.name }, JsonObject(kept.extras + (ConcordChannelKeyring.PRIORS to JsonArray(all))))
    }

    private fun priorsOf(key: PrivateChannelKey): List<JsonElement> = (key.extras[ConcordChannelKeyring.PRIORS] as? JsonArray).orEmpty()

    private fun epochAndKey(prior: JsonElement): Pair<Long, String?> {
        val o = prior as? JsonObject
        return ((o?.get("epoch") as? JsonPrimitive)?.longOrNull ?: Long.MIN_VALUE) to (o?.get("key") as? JsonPrimitive)?.contentOrNull?.lowercase()
    }
}
