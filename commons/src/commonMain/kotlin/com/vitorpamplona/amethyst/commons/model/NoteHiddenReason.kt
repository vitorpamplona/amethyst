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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.quartz.nip01Core.tags.hashtags.anyHashTag
import com.vitorpamplona.quartz.nip10Notes.threadRootIdOrSelf
import com.vitorpamplona.quartz.nip36SensitiveContent.isSensitiveOrNSFW

/** Why the account hides a note: the one reason its placeholder names, with that reason's glyph. */
enum class NoteHiddenReason {
    /** The account is deleting it: the deletion is being signed. */
    DELETING,

    /** The author is on the account's mute or block list. */
    HIDDEN_AUTHOR,

    /** The author was flagged as a spammer. */
    SPAMMER,

    /** The thread it belongs to is muted. */
    MUTED_THREAD,

    /** Sensitive content, and the account hides sensitive content. */
    SENSITIVE,

    /** One of its hashtags is muted. */
    HIDDEN_HASHTAG,

    /** It contains a hidden word, the account's own or a subscribed list's. */
    HIDDEN_WORD,

    /** A stranger's reply posted too fast after its parent to be a person's. */
    TOO_FAST,
}

/**
 * The first reason [Note.isHiddenFor] holds for this note, checked in the same order, or null when
 * it is not hidden for [accountChoices]. A repost or an approval answers for the note it carries.
 */
fun Note.hiddenReason(accountChoices: LiveHiddenUsers): NoteHiddenReason? {
    val thisEvent = event ?: return null
    if (accountChoices.pendingDeletedNotes.isNotEmpty() && idHex in accountChoices.pendingDeletedNotes) return NoteHiddenReason.DELETING
    val hash = thisEvent.pubKey.hashCode()
    if (accountChoices.hiddenUsersHashCodes.contains(hash)) return NoteHiddenReason.HIDDEN_AUTHOR
    if (accountChoices.spammersHashCodes.contains(hash)) return NoteHiddenReason.SPAMMER
    if (accountChoices.mutedThreads.isNotEmpty() && accountChoices.mutedThreads.contains(thisEvent.threadRootIdOrSelf())) {
        return NoteHiddenReason.MUTED_THREAD
    }
    if (accountChoices.showSensitiveContent == false && thisEvent.isSensitiveOrNSFW()) return NoteHiddenReason.SENSITIVE
    hiddenWithTarget(thisEvent)?.hiddenReason(accountChoices)?.let { return it }
    if (accountChoices.hiddenHashtags.isNotEmpty() && thisEvent.anyHashTag { it.lowercase() in accountChoices.hiddenHashtags }) {
        return NoteHiddenReason.HIDDEN_HASHTAG
    }
    val words = accountChoices.hiddenWordsMatcher
    return if (!words.isEmpty && containsAnyWord(thisEvent, words)) NoteHiddenReason.HIDDEN_WORD else null
}
