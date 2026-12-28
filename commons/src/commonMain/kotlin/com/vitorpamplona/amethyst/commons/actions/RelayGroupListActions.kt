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

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.GroupTag
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/** The kind-10009 list of joined groups, edited outside the app's live state (`RelayGroupListState`). */
object RelayGroupListActions {
    private fun key(tag: GroupTag) = tag.groupId to (RelayUrlNormalizer.normalizeOrNull(tag.relayUrl)?.url ?: tag.relayUrl)

    /** The `(group id, relay url)` of every group on [list], its private items included. */
    suspend fun listed(
        list: SimpleGroupListEvent?,
        signer: NostrSigner,
    ): Set<Pair<String, String>> = (list?.publicGroups().orEmpty() + list?.privateGroups(signer).orEmpty()).mapTo(HashSet(), ::key)

    /**
     * [current] with [groups] added in one signed version, as public tags like the app's join (the
     * other NIP-29 clients read no others). Null when it names them all already.
     */
    suspend fun add(
        current: SimpleGroupListEvent?,
        groups: List<GroupTag>,
        signer: NostrSigner,
    ): SimpleGroupListEvent? {
        val held = listed(current, signer)
        val missing = groups.distinctBy(::key).filter { key(it) !in held }
        if (missing.isEmpty()) return null
        if (current == null) return SimpleGroupListEvent.create(publicGroups = missing, signer = signer)
        return SimpleGroupListEvent.resign(
            content = current.content,
            tags = current.tags + missing.map { it.toTagArray() },
            signer = signer,
            createdAt = TimeUtils.nextCreatedAt(current.createdAt),
        )
    }
}
