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
package com.vitorpamplona.amethyst.commons.ui.text

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.ui.text.TextRange
import com.vitorpamplona.amethyst.commons.service.uploads.MediaMarkers
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import kotlin.concurrent.Volatile

/**
 * Matches a complete Nostr mention token: `@npub1…`, `nostr:npub1…`,
 * `@nprofile1…`, `nostr:nprofile1…`. Shared with the app's `UrlUserTagOutputTransformation`
 * so the wedge it produces and the input-side guard below agree on what
 * counts as a mention.
 */
val MENTION_REGEX = Regex("(?:@|nostr:)(?:npub1[a-z0-9]{58}|nprofile1[a-z0-9]+)")

// A mention, or a bare `npub1…`/`nprofile1…` pasted without its prefix.
private val PROFILE_REGEX = Regex("(?:@|nostr:)?(?:npub1[a-z0-9]{58}|nprofile1[a-z0-9]+)")

/**
 * Keeps Nostr mentions atomic against IME edits that would only modify part of
 * the underlying bech32 (notably Microsoft SwiftKey, which re-enters word-edit
 * mode over a previously-committed display token and rewrites a single word of
 * a multi-word `@DisplayName`, leaving an orphan tail of the npub that no
 * longer matches the mention regex).
 *
 * Three change shapes are blocked and routed to atomic-collapse:
 *  - Partial overlap (the change's `originalRange` overlaps a mention but does
 *    not fully cover it).
 *  - Scope-exact replace (the change's `originalRange` matches the mention's
 *    range exactly and the replacement is non-empty — covers IMEs that
 *    fully-cover-replace a multi-word display token with one of its words).
 *
 * Neither is blocked when the edited text is a complete, decodable profile
 * reference: the author selected the chip and pasted another profile over it.
 *
 * Anything else passes through:
 *  - Pure delete that fully covers a mention (the user removed the chip).
 *  - A change whose range covers more than just the mention (select-all + type,
 *    select-paragraph + paste, etc.) — treated as deliberate broader edit.
 */
@OptIn(ExperimentalFoundationApi::class)
object MentionPreservingInputTransformation : InputTransformation {
    /** The text and cursor a mention pick ([replaceMentionQuery]) left, until the next edit. */
    private class AfterPick(
        val text: String,
        val cursor: Int,
    )

    @Volatile
    private var afterPick: AfterPick? = null

    /**
     * Arms the one-shot swallow of the space typed right after a picked mention: only the edit
     * that comes next, on exactly this [text] at this [cursor], is checked.
     */
    fun armAfterPick(
        text: CharSequence,
        cursor: Int,
    ) {
        afterPick = AfterPick(text.toString(), cursor)
    }

    override fun TextFieldBuffer.transformInput() {
        val changeCount = changes.changeCount
        if (changeCount == 0) return

        val pick = afterPick
        afterPick = null

        val original = originalText
        // Cheap gate — most keystrokes happen in mention-free text.
        if (!original.contains("npub1") && !original.contains("nprofile1") && !original.contains(MediaMarkers.PREFIX)) return

        if (changeCount == 1 && pick != null && typesSecondSpaceAfterMention(original, pick)) {
            revertAllChanges()
            return
        }

        val touched =
            MENTION_REGEX.findAll(original).firstOrNull { match ->
                val mStart = match.range.first
                val mEndExclusive = match.range.last + 1
                (0 until changeCount).any { i ->
                    val origRange = changes.getOriginalRange(i)
                    val origStart = origRange.min
                    val origEnd = origRange.max
                    val overlaps = origStart < mEndExclusive && origEnd > mStart
                    val fullyCovers = origStart <= mStart && origEnd >= mEndExclusive
                    val isScopeExact = origStart == mStart && origEnd == mEndExclusive
                    val newRange = changes.getRange(i)
                    val isPureDelete = newRange.length == 0
                    overlaps && (!fullyCovers || (isScopeExact && !isPureDelete)) && !landsInProfile(newRange)
                }
            } ?: touchedMediaMarker(original, changeCount) ?: return

        revertAllChanges()
        val mEndExclusive = touched.range.last + 1
        val deleteEnd =
            if (mEndExclusive < length && asCharSequence()[mEndExclusive].isWhitespace()) {
                mEndExclusive + 1
            } else {
                mEndExclusive
            }
        replace(touched.range.first, deleteEnd, "")
    }

    /**
     * The first edit after a [pick] types a space right after the space the picked mention ends
     * with: it already carries its trailing space, so the one the author types next out of habit
     * would send two (`nostr:npub1…  from`). Swallowed; the cursor stays after the mention's
     * space. A second space typed anywhere else, or later, goes in.
     */
    private fun TextFieldBuffer.typesSecondSpaceAfterMention(
        original: CharSequence,
        pick: AfterPick,
    ): Boolean {
        val origRange = changes.getOriginalRange(0)
        if (!origRange.collapsed) return false
        val at = origRange.min
        if (at != pick.cursor || !original.contentEquals(pick.text)) return false
        val newRange = changes.getRange(0)
        if (newRange.length != 1 || asCharSequence()[newRange.min] != ' ') return false
        if (at < 2 || original[at - 1] != ' ') return false
        val before = original.subSequence(0, at - 1)
        val lastWordStart = before.indexOfLast { it.isWhitespace() } + 1
        return MENTION_REGEX.matches(before.subSequence(lastWordStart, before.length))
    }

    /**
     * A media marker ([MediaMarkers]) the change edits only part of, or replaces with other text. A
     * marker is drawn as one chip, so like a mention it goes as a whole or stays as it was.
     */
    private fun TextFieldBuffer.touchedMediaMarker(
        original: CharSequence,
        changeCount: Int,
    ): MatchResult? {
        if (!original.contains(MediaMarkers.PREFIX)) return null
        return MediaMarkers.REGEX.findAll(original).firstOrNull { match ->
            val mStart = match.range.first
            val mEndExclusive = match.range.last + 1
            (0 until changeCount).any { i ->
                val origRange = changes.getOriginalRange(i)
                val overlaps = origRange.min < mEndExclusive && origRange.max > mStart
                val fullyCovers = origRange.min <= mStart && origRange.max >= mEndExclusive
                val isScopeExact = origRange.min == mStart && origRange.max == mEndExclusive
                overlaps && (!fullyCovers || (isScopeExact && changes.getRange(i).length != 0))
            }
        }
    }

    /**
     * Swapping one mention for another (select the chip, paste the new npub) is a deliberate edit,
     * not an IME rewriting the chip's display name. The IME path trims the prefix the two share
     * (`nostr:npub1`), so the change only covers part of the old mention: judge it by the result,
     * a complete profile reference that decodes and contains the edit.
     */
    private fun TextFieldBuffer.landsInProfile(range: TextRange): Boolean {
        val text = asCharSequence()
        // A profile reference holds no whitespace: only the run around the edit can be one.
        var start = range.min
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        var end = range.max
        while (end < text.length && !text[end].isWhitespace()) end++
        if (start == end) return false

        return PROFILE_REGEX.findAll(text.subSequence(start, end)).any { match ->
            match.range.first + start <= range.min &&
                match.range.last + 1 + start >= range.max &&
                decodePublicKeyAsHexOrNull(match.value.removePrefix("@").removePrefix("nostr:")) != null
        }
    }
}
