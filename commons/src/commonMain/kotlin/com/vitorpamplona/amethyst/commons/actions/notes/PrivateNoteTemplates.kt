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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate

/** Private notes: a kind 1 gift-wrapped to the people it p-tags, as the composer and `amy notes post --private` send it. */
object PrivateNoteTemplates {
    /**
     * The p tags of a private note are its recipients. The text also p-tags whoever it names
     * (`nostr:npub`, the tagger and the quote tags) and the author of every quoted note, which
     * would wrap the note to people the user never picked. Only [audience] receives it.
     */
    fun onlyTo(
        template: EventTemplate<out Event>,
        audience: Set<HexKey>,
    ): EventTemplate<out Event> {
        val tags = template.tags.filter { it.size < 2 || it[0] != "p" || it[1] in audience }.toTypedArray()
        return if (tags.size == template.tags.size) template else EventTemplate<Event>(template.createdAt, template.kind, tags, template.content)
    }
}
