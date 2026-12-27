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
package com.vitorpamplona.amethyst.commons.actions.notes

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent

/** Naming an event by the start of its id, as the lists people read print it. */
object EventIdPrefix {
    /** Shorter ones match by chance. */
    const val MIN_LENGTH = 4

    /** Whether [text] is part of an id: long enough, hex, and not a whole one. */
    fun isPrefix(text: String): Boolean = text.length in MIN_LENGTH until ID_LENGTH && text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    /** Every one of [events] whose id starts with [prefix]: only a single match names one. */
    fun <T : Event> matches(
        events: Collection<T>,
        prefix: String,
    ): List<T> = events.filter { it.id.startsWith(prefix, ignoreCase = true) }.distinctBy { it.id }

    private const val ID_LENGTH = 64
}

/** The `nevent` of this event, saying it can be found at [relays]. */
fun Event.toNEvent(relays: List<NormalizedRelayUrl>): String = NEvent.create(id, pubKey, kind, relays)
