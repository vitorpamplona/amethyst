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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.commands.lists.FollowPeople
import com.vitorpamplona.amethyst.cli.commands.lists.ListKinds

/**
 * `amy follow …` and `amy unfollow …`: people (the NIP-02 kind:3 contact list), and with a first
 * word that names them, hashtags (NIP-51 kind 10015) and geohashes (kind 10081). Anything else in
 * that place is a USER: npub / nprofile / 64-hex / `name@domain.tld` / an alias.
 */
object FollowCommand {
    val USAGE: String =
        """
        |amy follow / unfollow — people, hashtags and places
        |
        |  follow USER…                               add people to your contact list, in one kind 3
        |  unfollow USER…                             take them off
        |  follow list [USER]                         whom USER follows (default: you), with relay and petname
        |  follow quiet [--since DAYS]                your follows who stopped posting (default: 6 months)
        |  follow hashtag TAG… | unfollow hashtag TAG…    your followed hashtags (kind 10015)
        |  follow geohash CELL… | unfollow geohash CELL…  your followed places (kind 10081)
        |  follow hashtags [USER] | follow geohashes [USER]   list them
        |
        |USER: npub|nprofile|hex|name@domain. Hashtags and geohashes are kept private, as the app keeps
        |them; --public puts them in the open half (and moves one that was private), --private back.
        |Every verb takes --timeout SECS (default 8). An edit reads your newest list first and fails
        |with no_relays when no relay answers. A whole follow pack: amy pack follow PACK.
        """.trimMargin()

    suspend fun follow(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = run(dataDir, rest, following = true)

    suspend fun unfollow(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = run(dataDir, rest, following = false)

    private suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
        following: Boolean,
    ): Int {
        val tail = rest.drop(1).toTypedArray()
        return when (rest.firstOrNull()) {
            null -> Output.error("bad_args", "${if (following) "follow" else "unfollow"} USER… | hashtag TAG… | geohash CELL…")
            "--help", "-h", "help" -> usage()
            "hashtag" -> ListKinds.followedHashtags.edit(dataDir, tail, following, isSet = false)
            "geohash" -> ListKinds.followedGeohashes.edit(dataDir, tail, following, isSet = false)
            "list" if following -> FollowPeople.list(dataDir, tail)
            "quiet" if following -> FollowPeople.quiet(dataDir, tail)
            "hashtags" if following -> ListKinds.followedHashtags.listEntries(dataDir, tail)
            "geohashes" if following -> ListKinds.followedGeohashes.listEntries(dataDir, tail)
            else -> FollowPeople.edit(dataDir, rest, following)
        }
    }

    private fun usage(): Int {
        System.err.println(USAGE)
        return 0
    }
}
