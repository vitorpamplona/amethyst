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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.Tag
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.EventTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.HashtagTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag

/**
 * Edits of the kind-10000 mute list (what `MuteListState` publishes when the app hides someone):
 * people, words, hashtags and threads, always added to the encrypted half. Unmuting also covers the
 * legacy kind-30000 `mute` set (`BlockPeopleListState`), which still hides whoever it names.
 */
object MuteListActions {
    fun user(pubkey: HexKey): Tag = UserTag(pubkey).toTagArray()

    /** Null when [word] is blank. */
    fun word(word: String): Tag? = word.trim().ifEmpty { null }?.let { WordTag(it).toTagArray() }

    /** With or without its `#`, in lowercase; null when nothing is left. */
    fun hashtag(hashtag: String): Tag? =
        hashtag
            .trim()
            .removePrefix("#")
            .lowercase()
            .ifEmpty { null }
            ?.let { HashtagTag(it).toTagArray() }

    /** A thread is muted by its root ([rootId]), so every reply in it is hidden. */
    fun thread(rootId: HexKey): Tag = EventTag(rootId).toTagArray()

    /** The next list, null when nothing changed, and which entries it changed. */
    class Edit<T>(
        val event: T?,
        val changed: List<Tag>,
    )

    /** [current] with [entries] in its private half. One already muted, publicly or not, stays as it is. */
    suspend fun mute(
        current: MuteListEvent?,
        entries: List<Tag>,
        signer: NostrSigner,
    ): Edit<MuteListEvent> = mute(ListDraft.of(current, signer), entries, signer)

    /** [mute] on a list already read, which an external signer is then not asked to decrypt twice. */
    suspend fun mute(
        draft: ListDraft,
        entries: List<Tag>,
        signer: NostrSigner,
    ): Edit<MuteListEvent> {
        val changed = entries.filter { draft.add(it, ListSide.PRIVATE) }
        return Edit(if (changed.isEmpty()) null else draft.sign(MuteListEvent.KIND, signer), changed)
    }

    /** [current] without [entries], wherever they are in it. */
    suspend fun unmute(
        current: MuteListEvent?,
        entries: List<Tag>,
        signer: NostrSigner,
    ): Edit<MuteListEvent> = if (current == null) Edit(null, emptyList()) else unmute(ListDraft.of(current, signer), entries, signer)

    suspend fun unmute(
        draft: ListDraft,
        entries: List<Tag>,
        signer: NostrSigner,
    ): Edit<MuteListEvent> {
        val changed = entries.filter { draft.remove(it) }
        return Edit(draft.sign(MuteListEvent.KIND, signer), changed)
    }

    /** [unmute] for the legacy block list. */
    suspend fun unblock(
        current: FollowSetEvent?,
        entries: List<Tag>,
        signer: NostrSigner,
    ): Edit<FollowSetEvent> = if (current == null) Edit(null, emptyList()) else unblock(ListDraft.of(current, signer), entries, signer)

    suspend fun unblock(
        draft: ListDraft,
        entries: List<Tag>,
        signer: NostrSigner,
    ): Edit<FollowSetEvent> {
        val changed = entries.filter { draft.remove(it) }
        return Edit(draft.sign(FollowSetEvent.KIND, signer), changed)
    }
}
