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
package com.vitorpamplona.amethyst.appfunctions

import com.vitorpamplona.amethyst.commons.claudecode.ServerToolServer

/**
 * How Android's App Functions (for Gemini) line up with the Amethyst assistant's tools
 * ([com.vitorpamplona.amethyst.commons.claudecode.AssistantTools.ALL]): every assistant tool has
 * an App Function, hand-written or generated, unless [SKIPPED] says why it can't; every
 * hand-written App Function names the assistant tools that do its job.
 *
 * `AppFunctionParityTest` holds both sides to this and regenerates the generated region of
 * [AmethystAppFunctions] from the assistant's tool specs. Adding a tool or a function:
 * - a new assistant tool gets its App Function by running the test with
 *   `REGENERATE_APP_FUNCTIONS=1`, or goes in [SKIPPED] with the reason;
 * - a new hand-written App Function goes in [HAND_WRITTEN] with its assistant twins (add the
 *   tool to the assistant first when there is none), and in [COVERED] when it does all the
 *   tool does, so no generated copy shows Gemini the same job twice.
 */
object AppFunctionParity {
    /** Each hand-written App Function, and the assistant tools that do the same job. */
    val HAND_WRITTEN: Map<String, List<String>> =
        mapOf(
            "searchProfiles" to listOf("search_people"),
            "getRecentFromFollows" to listOf("read_home_feed"),
            "getFeedDigest" to listOf("read_home_feed"),
            "getNotesByUser" to listOf("read_profile"),
            "getProfile" to listOf("read_profile"),
            "searchByHashtag" to listOf("read_feed"),
            "getActiveAccountInfo" to listOf("read_my_account"),
            "getMyRecentNotes" to listOf("read_my_notes"),
            "getMyMentions" to listOf("read_mentions"),
            "getRepliesToNote" to listOf("read_thread"),
            "getZapsReceived" to listOf("read_zaps_received"),
            "getRecentDms" to listOf("read_recent_messages"),
            "searchArticles" to listOf("search_notes"),
            "getLiveStreams" to listOf("read_live_streams"),
            "postNote" to listOf("post_note"),
            "followUser" to listOf("follow_person"),
            "unfollowUser" to listOf("unfollow_person"),
            "sendDm" to listOf("send_message"),
            "zapUser" to listOf("zap_person"),
            "zapEvent" to listOf("zap_note"),
            "searchNotes" to listOf("search_notes"),
            "getFollowing" to listOf("read_follows"),
        )

    /**
     * Assistant tools a hand-written App Function already does in full: they get no generated
     * one. A tool a hand-written function only partly does (read_feed beside searchByHashtag,
     * read_thread beside getRepliesToNote, send_message beside sendDm) is generated too.
     */
    val COVERED: Set<String> =
        setOf(
            "search_people",
            "read_home_feed",
            "read_profile",
            "read_my_account",
            "read_my_notes",
            "read_mentions",
            "read_zaps_received",
            "read_recent_messages",
            "read_live_streams",
            "search_notes",
            "read_follows",
            "post_note",
            "follow_person",
            "unfollow_person",
            "zap_person",
            "zap_note",
        )

    private const val ALWAYS_ASKS =
        "Changes or bills the user's own server, which the assistant asks about on a card every time; an App Function has no card, so it is done in Amethyst."

    private const val OPENS_A_SCREEN = "Opens a screen in the app, and an App Function runs with the app in the background."

    /** Assistant tools with no App Function, and why. */
    val SKIPPED: Map<String, String> =
        mapOf(
            "list_screens" to OPENS_A_SCREEN,
            "open_screen" to OPENS_A_SCREEN,
            "open_link" to OPENS_A_SCREEN,
            "open_note" to OPENS_A_SCREEN,
            "open_profile" to OPENS_A_SCREEN,
            "open_hashtag" to OPENS_A_SCREEN,
            "open_search" to OPENS_A_SCREEN,
            "open_composer" to OPENS_A_SCREEN,
            "go_back" to OPENS_A_SCREEN,
            "open_settings_screen" to OPENS_A_SCREEN,
            "what_is_on_screen" to "Reads the screen beside the assistant; Gemini has its own view of the screen.",
            "screenshot" to "Captures the screen beside the assistant; Gemini has its own view of the screen.",
            "upload_file" to "Takes a path on the device's disk, which Gemini can't hand over; blossom_upload takes the content as text.",
        ) + ServerToolServer.ALWAYS_ASK.associateWith { ALWAYS_ASKS }
}
