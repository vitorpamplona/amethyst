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
package com.vitorpamplona.amethyst.commons.ui.components.visual

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.visual_access_find
import com.vitorpamplona.amethyst.commons.resources.visual_access_join
import com.vitorpamplona.amethyst.commons.resources.visual_access_post
import com.vitorpamplona.amethyst.commons.resources.visual_access_read
import com.vitorpamplona.amethyst.commons.resources.visual_who_anyone
import com.vitorpamplona.amethyst.commons.resources.visual_who_invited
import com.vitorpamplona.amethyst.commons.resources.visual_who_members
import com.vitorpamplona.amethyst.commons.ui.stringRes
import org.jetbrains.compose.resources.StringResource

/** Who may do one thing in a group: anyone, its members, or only people it invites. */
enum class AccessWho(
    val symbol: MaterialSymbol,
    val label: StringResource,
    val tone: VisualTone,
) {
    ANYONE(MaterialSymbols.Public, Res.string.visual_who_anyone, VisualTone.NEUTRAL),
    MEMBERS(MaterialSymbols.Groups, Res.string.visual_who_members, VisualTone.ACCENT),
    INVITED(MaterialSymbols.Key, Res.string.visual_who_invited, VisualTone.WARN),
}

/** The four doors of a group, each with who may pass it: find it, join it, read it, post in it. */
@Immutable
data class GroupAccess(
    val find: AccessWho,
    val join: AccessWho,
    val read: AccessWho,
    val post: AccessWho,
) {
    val isWideOpen: Boolean get() = find == AccessWho.ANYONE && join == AccessWho.ANYONE && read == AccessWho.ANYONE && post == AccessWho.ANYONE

    companion object {
        /** NIP-29's flags, one per door: `hidden`, `closed`, `private`, `restricted`. */
        fun fromNip29Flags(
            hidden: Boolean,
            closed: Boolean,
            private: Boolean,
            restricted: Boolean,
        ) = GroupAccess(
            find = if (hidden) AccessWho.MEMBERS else AccessWho.ANYONE,
            join = if (closed) AccessWho.INVITED else AccessWho.ANYONE,
            read = if (private) AccessWho.MEMBERS else AccessWho.ANYONE,
            post = if (restricted) AccessWho.MEMBERS else AccessWho.ANYONE,
        )
    }
}

private enum class AccessDoor(
    val symbol: MaterialSymbol,
    val label: StringResource,
) {
    FIND(MaterialSymbols.Search, Res.string.visual_access_find),
    JOIN(MaterialSymbols.PersonAdd, Res.string.visual_access_join),
    READ(MaterialSymbols.Visibility, Res.string.visual_access_read),
    POST(MaterialSymbols.AutoMirrored.Send, Res.string.visual_access_post),
}

private fun GroupAccess.who(door: AccessDoor): AccessWho =
    when (door) {
        AccessDoor.FIND -> find
        AccessDoor.JOIN -> join
        AccessDoor.READ -> read
        AccessDoor.POST -> post
    }

/**
 * What someone outside a group can do there, as four glyphs (find, join, read, post), each badged
 * with who may: a globe for anyone, people for members, a key for the invited. Replaces a paragraph
 * per permission switch, and reads the same on group cards.
 *
 * [compact] draws only the doors that are not open to anyone, small and without labels, for a card
 * or a list row; a wide-open group then draws nothing.
 */
@Composable
fun GroupAccessStrip(
    access: GroupAccess,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val doors = if (compact) AccessDoor.entries.filter { access.who(it) != AccessWho.ANYONE } else AccessDoor.entries
    if (doors.isEmpty()) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 16.dp),
    ) {
        doors.forEach { door -> AccessDoorCell(door, access.who(door), compact) }
    }
}

@Composable
private fun AccessDoorCell(
    door: AccessDoor,
    who: AccessWho,
    compact: Boolean,
) {
    val doorLabel = stringRes(door.label)
    val whoLabel = stringRes(who.label)
    val description = "$doorLabel · $whoLabel"
    val glyphSize = if (compact) 16.dp else 24.dp
    val badgeSize = if (compact) 11.dp else 15.dp
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(glyphSize + badgeSize / 2)) {
            Icon(
                symbol = door.symbol,
                contentDescription = null,
                tint = if (who == AccessWho.ANYONE) MaterialTheme.colorScheme.onSurfaceVariant else who.tone.color(),
                modifier = Modifier.size(glyphSize),
            )
            GlyphDisc(
                symbol = who.symbol,
                tone = who.tone,
                contentDescription = null,
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = 1.dp, y = 1.dp),
                size = badgeSize,
            )
        }
        if (!compact) {
            Text(doorLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(whoLabel, style = MaterialTheme.typography.labelSmall, color = who.tone.color())
        }
    }
}
