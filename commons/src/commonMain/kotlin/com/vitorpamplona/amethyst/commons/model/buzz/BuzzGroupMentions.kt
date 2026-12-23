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
package com.vitorpamplona.amethyst.commons.model.buzz

import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzGroupHandleTag

/**
 * Finding the group a Buzz `@handle` mentions (buzz #10470), shared by `amy buzz post --mention-group`
 * and any composer: among the relay-signed 39000s of mentionable groups (read with
 * `{"kinds":[39000], "#t":["mentionable"]}`), the one unarchived, mentionable group with that handle.
 * Two groups sharing a handle are refused as ambiguous rather than guessed, as Buzz's CLI does.
 */
object BuzzGroupMentions {
    sealed interface Resolution {
        data class Found(
            val groupId: String,
            val handle: String,
        ) : Resolution

        data class Invalid(
            val input: String,
        ) : Resolution

        data class NotFound(
            val handle: String,
        ) : Resolution

        data class Ambiguous(
            val handle: String,
            val groupIds: List<String>,
        ) : Resolution
    }

    /** Resolves [input] (`design` or `@Design`) against [snapshots], keeping the newest 39000 of each group. */
    fun resolve(
        input: String,
        snapshots: Collection<GroupMetadataEvent>,
    ): Resolution {
        val handle = BuzzGroupHandleTag.normalize(input) ?: return Resolution.Invalid(input)
        val newest =
            snapshots
                .groupBy { it.groupId() }
                .mapNotNull { (_, events) -> events.maxByOrNull { it.createdAt } }
        val matches =
            newest
                .filter { it.isBuzzMentionableGroup() && !it.isArchived() && it.buzzGroupHandle() == handle }
                .mapNotNull { it.groupId() }
                .distinct()
        return when (matches.size) {
            0 -> Resolution.NotFound(handle)
            1 -> Resolution.Found(matches.single(), handle)
            else -> Resolution.Ambiguous(handle, matches.sorted())
        }
    }
}
