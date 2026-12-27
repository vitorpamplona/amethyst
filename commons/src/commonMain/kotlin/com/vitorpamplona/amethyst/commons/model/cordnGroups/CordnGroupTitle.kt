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
package com.vitorpamplona.amethyst.commons.model.cordnGroups

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Hex

/**
 * What a cordn room is called, before any profile is looked up.
 *
 * A cordn group has no "direct message" kind: cordn-web's "Start chat" creates an ordinary group
 * with an empty name and invites one person, and its chat list files a chat with exactly two
 * members under DMs (`chatGroupFolders.svelte.ts`). It titles such a room by the other member
 * (`chatGroupDisplay.ts`, `getChatGroupDisplayTitle`), and so do we, so the same conversation does
 * not read "Lab CW1" on one side and "Group a7dd977c" on the other.
 *
 * The precedence is cordn-web's: an explicit name wins; else the one other member; else the target
 * of a legacy `:direct_chat:<pubkey>` name (older cordn-web DMs); else [Untitled], which the screens
 * word with the group id. A nameless group of three or more is [People], "Alice +2": the first other
 * member in member order and how many more, as cordn-web's `resolveMemberDisplayName` words it.
 */
@Immutable
sealed interface CordnGroupTitle {
    data class Named(
        val name: String,
    ) : CordnGroupTitle

    data class Person(
        val pubKey: HexKey,
    ) : CordnGroupTitle

    /** A nameless group with more than one other member: [first]'s name, then "+[more]". */
    data class People(
        val first: HexKey,
        val more: Int,
    ) : CordnGroupTitle

    data object Untitled : CordnGroupTitle

    fun personOrNull(): HexKey? = (this as? Person)?.pubKey

    companion object {
        /** cordn-web's marker for a legacy direct chat's name, followed by the other person's pubkey. */
        const val DIRECT_CHAT_NAME_PREFIX = ":direct_chat:"

        /** A two-member room: what cordn-web lists as a DM. */
        fun isDirect(members: Collection<HexKey>): Boolean = members.distinctBy { it.lowercase() }.size == 2

        fun of(
            name: String?,
            members: Collection<HexKey>,
            me: HexKey,
        ): CordnGroupTitle {
            val trimmed = name?.trim().orEmpty()
            if (trimmed.isNotEmpty() && !trimmed.startsWith(DIRECT_CHAT_NAME_PREFIX)) return Named(trimmed)

            val myKey = me.lowercase()
            val others = members.map { it.lowercase() }.filter { it != myKey }.distinct()
            if (others.size == 1) return Person(others.single())
            if (others.size > 1) return People(others.first(), others.size - 1)

            val target = trimmed.removePrefix(DIRECT_CHAT_NAME_PREFIX).lowercase()
            if (trimmed.startsWith(DIRECT_CHAT_NAME_PREFIX) && target.length == 64 && Hex.isHex(target, 0, 64) && target != myKey) {
                return Person(target)
            }
            return Untitled
        }
    }
}
