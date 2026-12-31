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
package com.vitorpamplona.amethyst.commons.chats.privateDM.history

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip40Expiration.isExpired
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent

/**
 * The rumors of a NIP-17 inbox that a chat still shows, from the rumors its gift wraps carried:
 * each is consumed into [cache] the way the app's seal handler consumes an unsealed rumor
 * (`justConsume(rumor, null, true)`: the seal's signature vouched for its author), so a gift-wrapped
 * kind 5 removes the messages and reactions its author sent, in either arrival order; then the
 * expired ones (NIP-40) and the deletions themselves are left out. `amy dm list` reads its inbox
 * through this, so a message deleted or expired in the app is gone there too.
 */
fun visibleDmRumors(
    rumors: List<Event>,
    cache: EventCache = EventCache(),
): List<Event> = visibleDmNotes(rumors, cache).map { it.first }

/** [visibleDmRumors] with the note [cache] made of each: hold it for as long as it is needed, the cache does so weakly. */
fun visibleDmNotes(
    rumors: List<Event>,
    cache: EventCache,
): List<Pair<Event, Note>> {
    val loaded =
        rumors.mapNotNull { rumor ->
            cache.justConsume(rumor, null, true)
            cache.getNoteIfExists(rumor.id)?.let { rumor to it }
        }
    return loaded.filter { (rumor, note) ->
        rumor !is DeletionRequestEvent &&
            (rumor is OrderMessageEvent || !rumor.isExpired()) &&
            !cache.deletionIndex.hasBeenDeleted(rumor) &&
            note.event != null
    }
}
