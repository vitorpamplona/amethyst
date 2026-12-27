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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Events written field by field: a whole one, or any part of one read from JSON, completed and changed
 * before it is signed. Any kind, with no tag added that was not asked for.
 */
object RawEventActions {
    /** What the caller wants different from the event it was given: single values replace, [tags] are added after the event's own. */
    class Overrides(
        val kind: Int? = null,
        val content: String? = null,
        val createdAt: Long? = null,
        val tags: TagArray = emptyArray(),
    ) {
        val isEmpty get() = kind == null && content == null && createdAt == null && tags.isEmpty()
    }

    /** An event's fields before it is signed. [changed] when they are not exactly those that were read. */
    class Draft(
        val kind: Int,
        val content: String,
        val createdAt: Long,
        val tags: TagArray,
        /** The author the input named, who need not be who signs. */
        val pubKey: HexKey?,
        val changed: Boolean,
    )

    /**
     * [partial] with [overrides] on it. A field that neither has gets its default: kind 1, no tags, no
     * content, and [now]. A `null` in [partial] is a field that was not there, which `EventTemplate`
     * would read as a 0.
     */
    fun merge(
        partial: Rumor?,
        overrides: Overrides,
        now: Long = TimeUtils.now(),
    ): Draft {
        val complete = partial?.kind != null && partial.content != null && partial.createdAt != null && partial.tags != null
        return Draft(
            kind = overrides.kind ?: partial?.kind ?: TextNoteEvent.KIND,
            content = overrides.content ?: partial?.content ?: "",
            createdAt = overrides.createdAt ?: partial?.createdAt ?: now,
            tags = (partial?.tags ?: emptyArray()) + overrides.tags,
            pubKey = partial?.pubKey,
            changed = !complete || !overrides.isEmpty,
        )
    }

    /** Whether [original], the event [draft] was made from, still stands as it is: nothing changed, and its id and signature are good. */
    fun stands(
        original: Event?,
        draft: Draft,
    ): Boolean = !draft.changed && original != null && original.verify()

    suspend fun sign(
        draft: Draft,
        signer: NostrSigner,
    ): Event = signer.sign(EventTemplate<Event>(draft.createdAt, draft.kind, draft.tags, draft.content))

    /** [draft] as [pubKey]'s event with its id and no signature, for somebody else to sign. */
    fun unsigned(
        draft: Draft,
        pubKey: HexKey,
    ): Event {
        val id = EventHasher.hashId(pubKey, draft.createdAt, draft.kind, draft.tags, draft.content)
        return EventFactory.create(id, pubKey, draft.createdAt, draft.kind, draft.tags, draft.content, "")
    }
}
