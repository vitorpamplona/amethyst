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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip10Notes.threadRootIdOrSelf
import com.vitorpamplona.quartz.utils.DualCase

/**
 * The subscribed mute set that hid a note, and what of it matched: [word], a hashtag with its `#`,
 * or null when it is the author or the thread, which the reader can see for themselves.
 */
@Immutable
data class HiddenWordSource(
    val set: SubscribedMuteSet,
    val word: String?,
)

/**
 * The subscribed mute set, and its word or other entry, that hides this note under [choices], when nothing else
 * does; null otherwise. [subscribedSets] are the rows [choices] was built from, in subscription list
 * order; when several sets match, the first one names the reason.
 *
 * Null when the author is blocked or flagged as a spammer, the thread is muted, the content is
 * sensitive and hidden, a hashtag is muted, or one of the account's own words matches, on this
 * note or on the target a repost or an approval is hidden with: the placeholder keeps its general
 * wording then. A list word is looked for on this note first, then on that target.
 *
 * Allocates: it runs when a hidden note's placeholder is drawn, never per feed item.
 */
fun Note.hiddenWordSource(
    choices: LiveHiddenUsers,
    subscribedSets: List<SubscribedMuteSet>,
): HiddenWordSource? {
    if (choices.listWords.isEmpty() && choices.listEntries.isEmpty()) return null
    if (isHiddenFor(choices.withoutLists())) return null
    return listEntryIn(choices.listEntries, subscribedSets) ?: listWordIn(choices.listWords, subscribedSets)
}

private fun Note.listEntryIn(
    listEntries: MuteSetEntries,
    subscribedSets: List<SubscribedMuteSet>,
): HiddenWordSource? {
    if (listEntries.isEmpty()) return null
    val thisEvent = event ?: return null
    val author = thisEvent.pubKey.takeIf { it in listEntries.users }
    val thread = if (listEntries.threads.isEmpty()) null else thisEvent.threadRootIdOrSelf().takeIf { it in listEntries.threads }
    val hashtags =
        if (listEntries.hashtags.isEmpty()) {
            emptyList()
        } else {
            thisEvent.tags
                .hashtags()
                .map { it.lowercase() }
                .filter { it in listEntries.hashtags }
        }
    subscribedSets.forEach { set ->
        val entries = set.appliedEntries
        if (author in entries.users || thread in entries.threads) return HiddenWordSource(set, null)
        hashtags.firstOrNull { it in entries.hashtags }?.let { return HiddenWordSource(set, "#$it") }
    }
    return hiddenWithTarget(thisEvent)?.listEntryIn(listEntries, subscribedSets)
}

private fun Note.listWordIn(
    listWords: Set<String>,
    subscribedSets: List<SubscribedMuteSet>,
): HiddenWordSource? {
    val thisEvent = event ?: return null
    subscribedSets.forEach { set ->
        set.appliedWords.forEach { word ->
            // A row newer than [listWords] could hold a word that is not hiding anything yet.
            if (word in listWords && containsAnyWord(thisEvent, listOf(DualCase(word)))) return HiddenWordSource(set, word)
        }
    }
    return hiddenWithTarget(thisEvent)?.listWordIn(listWords, subscribedSets)
}
