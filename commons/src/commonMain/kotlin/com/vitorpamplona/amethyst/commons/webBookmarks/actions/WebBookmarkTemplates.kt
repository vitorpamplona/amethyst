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
package com.vitorpamplona.amethyst.commons.webBookmarks.actions

import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nipB0WebBookmarks.WebBookmarkEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-B0 web bookmarks (kind 39701) as the app's bookmark editor (`Account.sendWebBookmark`) and
 * `amy webbookmark` build them: an edit keeps the date it was first saved.
 */
object WebBookmarkTemplates {
    fun bookmark(
        url: String,
        title: String?,
        description: String,
        hashtags: List<String> = emptyList(),
        editing: WebBookmarkEvent? = null,
        now: Long = TimeUtils.nextCreatedAt(editing?.createdAt),
    ): EventTemplate<WebBookmarkEvent> =
        WebBookmarkEvent.build(
            url.trim(),
            title?.trim()?.ifBlank { null },
            description,
            tags = hashtags,
            createdAt = now,
            firstPublishedAt = editing?.publishedAt() ?: now,
        )

    /**
     * Whether saving [newDTag] over [editing] leaves the old bookmark behind, so it must be
     * deleted: a different `d` is a different address (a changed URL, or one saved under the
     * pre-2026 rule that dropped `http://`).
     */
    fun leavesOldBehind(
        editing: WebBookmarkEvent?,
        newDTag: String,
    ): Boolean = editing != null && editing.dTag() != newDTag
}
