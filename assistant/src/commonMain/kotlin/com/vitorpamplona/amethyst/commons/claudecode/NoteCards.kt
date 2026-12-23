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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note

/**
 * The tool calls whose result the assistant's chat draws as the app draws those notes, and the
 * notes each one names, so the user sees what was read the way the app's own screens show it:
 * messages as chat bubbles, everything else as note cards. Shared by every chat that shows the
 * assistant: they draw, this decides.
 */
object NoteCards {
    enum class Style {
        /** Chat bubbles, oldest at the top, as the Messages screen shows them. */
        MESSAGES,

        /** Note cards, in the tool's order, as a feed shows them. */
        NOTES,
    }

    private val BY_TOOL: Map<String, Style> =
        buildMap {
            listOf(MessagesToolServer.READ, MessagesToolServer.READ_RECENT, MessagesToolServer.SEARCH).forEach { put(key(MessagesToolServer.NAME, it), Style.MESSAGES) }
            listOf(
                AccountToolServer.GET_NOTE,
                AccountToolServer.SEARCH_NOTES,
                AccountToolServer.READ_THREAD,
                AccountToolServer.READ_PROFILE,
                AccountToolServer.READ_FEED,
            ).forEach { put(key(AccountToolServer.NAME, it), Style.NOTES) }
            listOf(
                ReadingToolServer.READ_FEED,
                ReadingToolServer.READ_BOOKMARKS,
                ReadingToolServer.READ_PINNED,
                ReadingToolServer.READ_ARTICLES,
                ReadingToolServer.READ_LIVE,
                ReadingToolServer.READ_COMMUNITIES,
                ReadingToolServer.READ_CALENDAR,
                ReadingToolServer.READ_MY_NOTES,
                ReadingToolServer.READ_MENTIONS,
                ReadingToolServer.READ_PRIVATE,
            ).forEach { put(key(ReadingToolServer.NAME, it), Style.NOTES) }
            put(key(ActivitiesToolServer.NAME, ActivitiesToolServer.READ_BADGES), Style.NOTES)
        }

    /** The tool names each server's tools go by, bare, for the chats that drop the server. */
    private val BARE: Map<String, Style> = BY_TOOL.mapKeys { it.key.substringAfterLast("__") }

    private fun key(
        server: String,
        tool: String,
    ) = "mcp__${server}__$tool"

    /**
     * How [tool]'s result shows, or null when it shows as text: by its bare name, or as Claude
     * Code calls it (`mcp__amethyst-reading__read_feed`). Another server's tool of the same name
     * is not the app's.
     */
    fun styleOf(tool: String): Style? = if (tool.startsWith("mcp__")) BY_TOOL[tool] else BARE[tool]

    /**
     * The `note1…` and `naddr1…` ids that start the entries of a read's [result], in its order.
     * Empty for anything else (an error, "No notes found.").
     */
    fun idsOf(result: String): List<String> =
        result
            .lineSequence()
            .filter { it.startsWith("note1") || it.startsWith("naddr1") }
            .map { it.substringBefore(' ') }
            .filter { noteRefOf(it) != null }
            .distinct()
            .toList()

    /**
     * The notes [tool]'s [result] names, in its order, for the chat to keep with the call: the cache
     * forgets a note nothing holds, so the row holds them, and a card draws each once it is loaded.
     * Empty for a tool whose result shows as text.
     */
    fun notesOf(
        tool: String,
        result: String,
        account: Account,
    ): List<Note> {
        if (styleOf(tool) == null) return emptyList()
        val private = privateIdsOf(result)
        return idsOf(result)
            .mapNotNull { id ->
                val key = noteRefOf(id)?.key ?: return@mapNotNull null
                // A private note is only drawn as the cache holds it (a chat read back after a
                // restart has lost it): an empty one would have the card ask relays for its id.
                if (id in private) account.cache.getNoteIfExists(key)?.takeIf { it.event != null } else account.cache.checkGetOrCreateNote(key)
            }.distinct()
    }

    /** The ids of [result]'s entries that it marks private: gift-wrapped, never on a relay by id. */
    private fun privateIdsOf(result: String): Set<String> =
        result
            .lineSequence()
            .filter { (it.startsWith("note1") || it.startsWith("naddr1")) && PRIVATE_MARK in it }
            .map { it.substringBefore(' ') }
            .toSet()
}
