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
package com.vitorpamplona.amethyst.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The offline half of the media, site, podcast, music, listing, workout and bookmark verbs: argument
 * errors exit 2 before any account, server or relay is touched.
 */
class MediaAndContentVerbsTest {
    private fun refused(vararg commands: List<String>) {
        for (argv in commands) {
            val r = amy(*argv.toTypedArray())
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), r.stderr)
        }
    }

    @Test
    fun blossom() =
        refused(
            listOf("blossom", "servers", "add"),
            listOf("blossom", "servers", "clear"),
            listOf("blossom", "servers", "set"),
            listOf("blossom", "upload"),
            listOf("blossom", "upload", "/does/not/exist.png"),
            listOf("blossom", "delete", "a".repeat(64), "--all-servers"),
            listOf("blossom", "import"),
            listOf("blossom", "files", "--mising"),
        )

    @Test
    fun sites() =
        refused(
            listOf("nsite", "show"),
            listOf("nsite", "unpublish"),
            listOf("nsite", "publish"),
            listOf("nsite", "browse", "--follows", "--global"),
            listOf("napplet", "unpublish", "--d", "x"),
            listOf("napplet", "snapshot", "--limt", "1"),
        )

    @Test
    fun mediaVoiceAndGallery() =
        refused(
            listOf("media"),
            listOf("media", "post"),
            listOf("media", "post", "/does/not/exist.png"),
            listOf("media", "list", "--type", "song"),
            listOf("voice", "post"),
            listOf("voice", "reply", "a".repeat(64)),
            listOf("gallery", "add", "a".repeat(64)),
            listOf("gallery", "remove", "https://x/1.png"),
        )

    @Test
    fun podcasts() =
        refused(
            listOf("podcast", "metadata"),
            listOf("podcast", "authored", "set"),
            listOf("podcast", "authored", "clear"),
            listOf("podcast20", "metadata"),
            listOf("podcast20", "metadata", "--title", "T", "--explicit", "--no-explicit"),
            listOf("podcast20", "metadata", "--title", "T", "--value-json", "{"),
            listOf("podcast20", "metadata", "--title", "T", "--type", "weekly"),
            // A number that is not one is refused, not left out of the episode.
            listOf("podcast20", "episode", "--title", "T", "--audio", "https://x/a.mp3", "--duration", "12:30"),
            listOf("podcast20", "episode", "--title", "T", "--audio", "https://x/a.mp3", "--season", "two"),
            listOf("podcast20", "episode", "--title", "T"),
            listOf("podcast20", "trailer", "--title", "T", "--url", "https://x/t.mp3", "--length", "big"),
            listOf("podcast20", "show"),
        )

    @Test
    fun music() =
        refused(
            listOf("music", "publish", "--title", "T"),
            listOf("music", "playlist"),
            listOf("music", "playlist", "create"),
            listOf("music", "playlist", "add", "mix"),
            listOf("music", "playlist", "edit", "mix"),
            listOf("music", "playlist", "edit", "mix", "--private", "--public"),
            listOf("music", "list", "--limit", "0"),
        )

    @Test
    fun listingsWorkoutsAndBookmarks() =
        refused(
            listOf("classified", "publish", "--title", "T"),
            listOf("classified", "publish", "--title", "T", "--price", "cheap"),
            listOf("classified", "publish", "--title", "T", "--price", "1", "--stock", "-1"),
            listOf("classified", "publish", "--title", "T", "--price", "1", "--condition", "broken"),
            listOf("classified", "edit", "x"),
            listOf("classified", "status", "x", "gone"),
            listOf("classified", "publish", "--title", "T", "--price", "1e3"),
            listOf("classified", "publish", "--title", "T", "--price", "1.5"),
            listOf("classified", "publish", "--title", "T", "--price", "1", "--currency", "dollars"),
            listOf("classified", "publish", "--title", "T", "--price", "1", "--type", "ghost"),
            listOf("classified", "publish", "--title", "T", "--price", "1", "--weight", "heavy"),
            listOf("classified", "publish", "--title", "T", "--price", "1", "--dim", "3x4 cm"),
            listOf("classified", "publish", "--title", "T", "--price", "1", "--option", "Size"),
            listOf("classified", "delete"),
            listOf("classified", "collection", "create"),
            listOf("classified", "collection", "edit", "x"),
            listOf("classified", "shipping", "create", "--title", "T", "--price", "1"),
            listOf("classified", "shipping", "create", "--title", "T", "--price", "-1", "--country", "PT"),
            listOf("classified", "shipping", "create", "--title", "T", "--price", "1", "--country", "Portugal"),
            listOf("classified", "shipping", "edit", "x"),
            listOf("classified", "payment", "cash"),
            listOf("review", "write"),
            listOf("review", "write", "p:x", "--recommend", "maybe"),
            listOf("review", "write", "p:x", "--recommend", "yes", "--quality", "6"),
            listOf("workout", "log", "--exercise", "running", "--duration", "60", "--calories", "abc"),
            listOf("workout", "log", "--exercise", "napping", "--duration", "60"),
            listOf("workout", "log", "--exercise", "running", "--duration", "60", "--start", "99999999999"),
            listOf("webbookmark", "save", "example.com"),
            listOf("webbookmark", "delete", "https://x.example"),
        )

    @Test
    fun marketsAndTorrents() =
        refused(
            listOf("market", "list", "--type", "shop"),
            listOf("market", "bids"),
            listOf("p2p", "list", "--side", "both"),
            listOf("llamagarden", "request-model"),
            listOf("llamagarden", "add-torrent", "https://x.example/a.torrent"),
            listOf("llamagarden", "add-torrent", "not a url", "--name", "M"),
            listOf("llamagarden", "add-torrent", "https://x.example/a.torrent", "--name", "M", "--quant", "Q4"),
            listOf("llamagarden", "approve"),
        )

    @Test
    fun everyGroupHasHelp() {
        for (group in listOf("blossom", "media", "voice", "gallery", "nsite", "napplet", "podcast", "podcast20", "music", "classified", "review", "workout", "webbookmark", "market", "p2p", "llamagarden")) {
            val r = amy(group, "--help")
            assertEquals(0, r.exit, "$group: ${r.stderr}")
            assertTrue(r.stdout.contains("$group "), r.stdout)
        }
    }
}
