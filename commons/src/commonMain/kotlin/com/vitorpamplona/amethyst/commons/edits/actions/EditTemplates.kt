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
package com.vitorpamplona.amethyst.commons.edits.actions

import com.vitorpamplona.quartz.experimental.edits.TextNoteModificationEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag

/**
 * NIP-41 edits (kind 1010) as the app's edit screen and `amy edit` build them: the new text of
 * [original]. Its author's edit replaces the text; anyone else's is a proposal, which notifies
 * the author so they can take it. Pure: the callers sign and send.
 */
object EditTemplates {
    /** Who an edit by [editor] notifies: the author, unless they made it. */
    fun notifyFor(
        original: Event,
        editor: HexKey,
    ): HexKey? = original.pubKey.takeIf { it != editor }

    /** Null when the new text is blank. */
    fun edit(
        original: Event,
        message: String,
        notify: HexKey? = null,
        summary: String? = null,
    ): EventTemplate<TextNoteModificationEvent>? {
        if (message.isBlank()) return null
        return TextNoteModificationEvent.build(message, ETag(original.id), notify?.let { PTag(it) }, summary?.ifBlank { null })
    }
}
