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

/**
 * The app's tools that take back what another did with the same arguments: unfollow for follow,
 * unmute for mute, remove a reaction for a reaction. The chat offers to undo a call that went
 * through ([inverseOf]); undoing runs the other tool with the call's own input.
 */
object AssistantUndo {
    private val PAIRS: List<Pair<String, Pair<String, String>>> =
        listOf(
            SocialToolServer.NAME to (SocialToolServer.FOLLOW to SocialToolServer.UNFOLLOW),
            SocialToolServer.NAME to (SocialToolServer.FOLLOW_FEED to SocialToolServer.UNFOLLOW_FEED),
            SocialToolServer.NAME to (SocialToolServer.MUTE to SocialToolServer.UNMUTE),
            SocialToolServer.NAME to (SocialToolServer.MUTE_WORD to SocialToolServer.UNMUTE_WORD),
            SocialToolServer.NAME to (SocialToolServer.MUTE_THREAD to SocialToolServer.UNMUTE_THREAD),
            SocialToolServer.NAME to (SocialToolServer.REACT to SocialToolServer.UNREACT),
            SocialToolServer.NAME to (SocialToolServer.BOOKMARK to SocialToolServer.UNBOOKMARK),
            SocialToolServer.NAME to (SocialToolServer.PIN to SocialToolServer.UNPIN),
            ActivitiesToolServer.NAME to (ActivitiesToolServer.ADD_EMOJI_PACK to ActivitiesToolServer.REMOVE_EMOJI_PACK),
            ActivitiesToolServer.NAME to (ActivitiesToolServer.ACCEPT_BADGE to ActivitiesToolServer.REMOVE_BADGE),
        )

    /** By qualified name (`mcp__amethyst-social__follow_person`), the qualified name of its opposite. */
    private val INVERSE: Map<String, String> =
        buildMap {
            PAIRS.forEach { (server, pair) ->
                val (doIt, undoIt) = pair
                put(qualified(server, doIt), qualified(server, undoIt))
                put(qualified(server, undoIt), qualified(server, doIt))
            }
        }

    private fun qualified(
        server: String,
        tool: String,
    ) = "mcp__${server}__$tool"

    /** The tool that takes back [qualifiedName] with the same input, as it is called; null when none does. */
    fun inverseOf(qualifiedName: String): String? = INVERSE[qualifiedName]
}
