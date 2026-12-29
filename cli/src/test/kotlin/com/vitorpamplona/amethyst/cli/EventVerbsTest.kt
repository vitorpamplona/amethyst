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
 * Argument errors of the calendar, geocache, nest, live, poll, chess, releases and namecoin verbs
 * exit 2 before any account or relay is touched.
 */
class EventVerbsTest {
    private val key = "1".repeat(64)
    private val room = "30312:$key:room"
    private val cache = "37516:$key:oak"
    private val hunt = "37517:$key:walk"
    private val appointment = "31923:$key:dinner"

    private fun refused(vararg argv: String) {
        val r = amy(*argv)
        assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
        assertTrue(r.stderr.contains("bad_args"), r.stderr)
    }

    @Test
    fun calendar() {
        refused("calendar", "frobnicate")
        refused("calendar", "list", "--mine", "--global")
        refused("calendar", "list", "--limit", "0")
        refused("calendar", "list", "stray")
        refused("calendar", "show")
        refused("calendar", "event", "create", "--title", "T")
        refused("calendar", "event", "create", "--title", "T", "--start", "tomorrow")
        refused("calendar", "event", "create", "--title", "T", "--start", "2026-02-02", "--end", "2026-02-01")
        refused("calendar", "event", "create", "--title", "T", "--start", "2026-02-02", "--end", "1800000000")
        refused("calendar", "event", "edit", appointment)
        refused("calendar", "create")
        refused("calendar", "rsvp", appointment, "maybe")
        refused("calendar", "rsvp", appointment, "accepted", "stray")
    }

    @Test
    fun geocache() {
        refused("geocache", "create", "--geohash", "ezs42e44y")
        refused("geocache", "create", "--name", "Oak", "--geohash", "ez")
        refused("geocache", "create", "--name", "Oak", "--geohash", "ezs42e44y", "--difficulty", "6")
        refused("geocache", "create", "--name", "Oak", "--geohash", "ezs42e44y", "--size", "huge")
        refused("geocache", "edit", cache)
        refused("geocache", "found", cache, "hi", "--key", "nonsense")
        refused("geocache", "log", cache, "found", "hi")
        refused("geocache", "hunt", "create", "--title", "T")
        refused("geocache", "hunt", "move", hunt, cache, "0")
        refused("geocache", "hunt", "edit", hunt)
    }

    @Test
    fun nestAndLive() {
        refused("nest", "create")
        refused("nest", "create", "--name", "T", "--service", "moq.example.com", "--endpoint", "https://moq.example.com")
        refused("nest", "edit", room)
        refused("nest", "edit", room, "--status", "open")
        refused("nest", "hand", room, "sideways")
        refused("nest", "role", room, key, "king")
        refused("nest", "list", "--status", "open")
        refused("nest", "servers", "add", "ftp://x")
        refused("live", "list", "--status", "open")
        refused("live", "show", room)
    }

    @Test
    fun polls() {
        refused("poll", "vote", key)
        refused("poll", "vote", key, " , ")
        refused("poll", "vote", key, "1", "stray")
        refused("poll", "list", "--open", "--closed")
        refused("notes", "post", "Q", "--poll-zap")
        refused("notes", "post", "Q", "--poll-option", "A|B", "--poll-min", "5")
        refused("notes", "post", "Q", "--poll-option", "A|B", "--poll-zap", "--poll-min", "5", "--poll-max", "4")
        refused("notes", "post", "Q", "--poll-option", "A|B", "--poll-zap", "--poll-consensus", "101")
        refused("notes", "post", "Q", "--poll-option", "A|B", "--poll-zap", "--poll-multi")
    }

    @Test
    fun chessReleasesNamecoinAndStatus() {
        refused("chess", "show", "nonsense")
        refused("chess", "list", "--hashtag", "x")
        refused("chess", "challenge", "--color", "red")
        refused("chess", "resign", key, "stray")
        refused("chess", "await", key, "--poll-ms", "0")
        refused("releases", "list", "nonsense")
        refused("releases", "latest", "32267:$key:app", "stray")
        refused("namecoin", "test", "--name", "example")
        refused("namecoin", "resolve", "d/x", "stray")
        refused("namecoin", "settings", "set", "enabled", "maybe")
        refused("namecoin", "settings", "set", "servers", "nohost")
        refused("namecoin", "settings", "set", "core", "example.com:8336")
        refused("calendar", "going", "--within", "soon")
        refused("user-status", "set", "hi", "--expiration", "soon")
        refused("user-status", "set", "hi", "--expiration", "1000")
        refused("user-status", "clear", "stray")
        refused("chat", "list", room, "stray")
    }

    @Test
    fun helpListsTheVerbs() {
        for ((group, verbs) in mapOf(
            "calendar" to listOf("list", "show", "rsvps", "going", "export", "create", "edit", "add", "remove", "rsvp"),
            "geocache" to listOf("list", "show", "create", "edit", "found", "log", "hunt"),
            "nest" to listOf("list", "show", "create", "edit", "close", "mute", "kick", "servers"),
            "live" to listOf("list", "show", "chat"),
            "poll" to listOf("list", "vote", "results"),
            "chess" to listOf("list", "await", "challenge"),
            "releases" to listOf("apps", "list", "latest", "download", "publish"),
        )) {
            val r = amy(group, "--help")
            assertEquals(0, r.exit)
            for (verb in verbs) assertTrue(r.stdout.contains("$group $verb"), "help should mention $group $verb")
        }
    }
}
