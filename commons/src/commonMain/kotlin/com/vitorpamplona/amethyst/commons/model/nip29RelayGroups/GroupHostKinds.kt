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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent

/**
 * Which kinds a NIP-29 group's host relay is known to refuse, so the app neither offers nor sends
 * an action that relay would answer with "unknown event kind".
 *
 * No relay advertises the kinds it takes: NIP-11 has no field for it, and `supported_nips` can't
 * stand in, since most relays take reposts without listing NIP-18 (strfry, geode). So a refusal is
 * known only per relay software, read from the dialect detection the app already runs:
 * - Buzz ([BuzzRelayDialect]) accepts an allowlist of kinds (`required_scope_for_kind` in
 *   `buzz-relay/src/handlers/ingest.rs`) without kind 6 or 16, so it refuses every repost.
 *
 * An unknown relay is assumed to take everything; a host only ever moves from "takes it" to
 * "refuses it" once its dialect is detected.
 */
object GroupHostKinds {
    /** The kinds Amethyst sends into a group that a Buzz relay refuses. */
    private val BUZZ_REFUSED = setOf(RepostEvent.KIND, GenericRepostEvent.KIND)

    /** Whether [host] is known to refuse events of [kind]. */
    fun refuses(
        host: NormalizedRelayUrl,
        kind: Int,
    ): Boolean = kind in BUZZ_REFUSED && BuzzRelayDialect.isBuzz(host)

    /**
     * Whether a host in [hosts] is known to refuse [kind]. One is enough: a group lives on its host,
     * and the other "hosts" of a Buzz channel are relays a member's client copied its messages to
     * (an outbox that lists the Buzz relay and a plain one). Sending there would put the event where
     * the channel's members never look, while the channel itself refuses it.
     */
    fun anyRefuses(
        hosts: Collection<NormalizedRelayUrl>,
        kind: Int,
    ): Boolean = hosts.any { refuses(it, kind) }

    /** The kind of a repost of an event of [targetKind]: kind 6 for a text note, kind 16 for anything else (NIP-18). */
    fun repostKindFor(targetKind: Int): Int = if (targetKind == TextNoteEvent.KIND) RepostEvent.KIND else GenericRepostEvent.KIND
}
