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
package com.vitorpamplona.amethyst.commons.lists.actions

import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.OldBookmarkListEvent

/**
 * The move out of the retired kind-30001 bookmarks, as the app's "Old bookmarks" screen
 * (`Account.migrateOldBookmarksToNew`) and `amy bookmark migrate` do it.
 */
object BookmarkMigration {
    /** The `d` tag of the one kind-30001 list that held the bookmarks. */
    const val OLD_D_TAG = OldBookmarkListEvent.DEFAULT_D_TAG_BOOKMARKS

    /**
     * [current] with every bookmark of [old] it does not have, each in the half it was in; null when
     * there is nothing to move. Throws the signer's error when either private half can't be read.
     */
    suspend fun merge(
        old: OldBookmarkListEvent,
        current: BookmarkListEvent?,
        signer: NostrSigner,
    ): BookmarkListEvent? {
        val from = ListDraft.of(old, signer)
        val into = ListDraft.of(current, signer)
        var moved = false
        for (side in ListSide.entries) {
            val tags = if (side == ListSide.PUBLIC) from.publicTags else from.privateTags
            tags.filter { it.isNotEmpty() && it[0] in BOOKMARK_TAGS }.forEach { if (into.add(it, side)) moved = true }
        }
        return if (moved) into.sign(BookmarkListEvent.KIND, signer) else null
    }

    private val BOOKMARK_TAGS = setOf("e", "a")
}
