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
package com.vitorpamplona.amethyst.commons.relays.settings

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.serialization.Serializable

/** One version of a relay list, by the event that carries it. */
@Serializable
data class RelayListVersion(
    val id: HexKey,
    val createdAt: Long,
) {
    constructor(event: Event) : this(event.id, event.createdAt)
}

/**
 * An edit of one relay list that is not published yet: the event holding it ([draft]) and the
 * newest version known to be published that it was made on ([base]), null when it was made on
 * nothing.
 */
@Serializable
data class RelayListDraft(
    val draft: HexKey,
    val base: RelayListVersion? = null,
)

/** Whether publishing the held version of a list would lose a version it has not seen. */
enum class RelayListPublishCheck {
    /** It is published already, or it was made on what is. */
    SAFE,

    /** The relays hold a version this edit was never made on: publishing would drop what that one says. */
    UNMERGED,

    /** The edit is gone: a newer version, published elsewhere, took its place. */
    REPLACED,
}

/**
 * The unpublished relay-list edits of an account whose client edits first and publishes later. A
 * replaceable event carries no parent, and an edit made without its relays is dated after whatever
 * they hold, so the date alone never tells an edit of the published list from one that would wipe
 * it. This remembers it, by kind.
 */
@Serializable
data class RelayListDrafts(
    val lists: Map<Int, RelayListDraft> = emptyMap(),
) {
    fun draftOf(kind: Int): RelayListDraft? = lists[kind]

    /** [next] was made on [previous], the version held until now, and is not published. */
    fun edited(
        previous: Event?,
        next: Event,
    ): RelayListDrafts {
        val current = lists[next.kind]
        // What came from anywhere but an edit here is published: relays, or a tool that publishes itself.
        val base = if (previous != null && previous.id != current?.draft) RelayListVersion(previous) else current?.base
        return copy(lists = lists + (next.kind to RelayListDraft(next.id, base)))
    }

    /** The held version of [kind] is the published one now. */
    fun settled(kind: Int): RelayListDrafts = if (kind in lists) copy(lists = lists - kind) else this

    /** Can [held], the newest version here, be sent over [published], the newest the relays hold? */
    fun check(
        kind: Int,
        held: Event?,
        published: Event?,
    ): RelayListPublishCheck {
        val current = lists[kind] ?: return RelayListPublishCheck.SAFE
        val base = current.base
        return when {
            held?.id != current.draft -> RelayListPublishCheck.REPLACED
            published == null || published.id == held.id -> RelayListPublishCheck.SAFE
            base != null && published.createdAt <= base.createdAt -> RelayListPublishCheck.SAFE
            else -> RelayListPublishCheck.UNMERGED
        }
    }
}
