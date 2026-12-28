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
package com.vitorpamplona.amethyst.cli.commands.lists

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.commands.ActionSupport
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import com.vitorpamplona.amethyst.cli.commands.route
import com.vitorpamplona.amethyst.commons.lists.actions.BookmarkMigration
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.OldBookmarkListEvent
import kotlinx.coroutines.CancellationException

/**
 * The NIP-51 list verbs: `bookmark` (kind 10003 and its 30003 groups), `pin` (10001), `list`
 * (30000), `pack` (39089) and `interest` (30015). Every edit starts from the newest version on the
 * account's relays, goes through commons' `ListDraft`, and is sent to the outbox (or `--relay`).
 */
object ListCommands {
    private const val COMMON =
        """
        |Every verb takes --relay URL[,URL] and --timeout SECS (default 8). An edit reads your newest
        |list first and fails with fetch_failed when no relay answers; it reports changed, based_on and,
        |per entry, what changed and what already was that way."""

    val BOOKMARK_USAGE: String =
        """
        |amy bookmark — NIP-51 bookmarks (kind 10003) and bookmark groups (kind 30003)
        |
        |  bookmark list [USER]                       USER's bookmarks (default: yours, private ones too)
        |  bookmark add EVENT… [--private|--public]   the flag also moves one that is in the other half
        |  bookmark remove EVENT… [--private|--public]   only from that half; from both without a flag
        |  bookmark migrate                           copy your old kind-30001 bookmarks into the list
        |  bookmark group list [USER] | show GROUP
        |  bookmark group create TITLE [EVENT…] [--description D] [--image URL] [--d DTAG] [--private]
        |  bookmark group edit GROUP [--title T] [--description D] [--image URL]
        |  bookmark group add|remove GROUP EVENT… [--private|--public]
        |  bookmark group move GROUP EVENT… --to public|private
        |  bookmark group clone GROUP [--title T]     a new group of yours with the same entries
        |  bookmark group delete GROUP --yes
        |
        |EVENT is a hex id, note1…, nevent1…, naddr1… or <kind>:<pubkey>:<d>; GROUP your group's d tag or
        |title, an naddr1… or 30003:<pubkey>:<d>.$COMMON
        """.trimMargin()

    val PIN_USAGE: String =
        """
        |amy pin — the notes pinned on a profile (NIP-51 kind 10001)
        |
        |  pin list [USER]                            USER's pinned notes (default: yours)
        |  pin add EVENT… | pin remove EVENT…$COMMON
        """.trimMargin()

    val LIST_USAGE: String =
        """
        |amy list — people lists (NIP-51 kind 30000)
        |
        |  list list [USER]                           USER's lists (default: yours)
        |  list show LIST                             its people; your private ones too
        |  list create TITLE [USER…] [--description D] [--image URL] [--d DTAG] [--private]
        |  list edit LIST [--title T] [--description D] [--image URL]     an empty value clears it
        |  list add LIST USER… [--private|--public]   the flag also moves one that is in the other half
        |  list remove LIST USER… [--private|--public]
        |  list clone LIST [--title T]                a new list of yours; anyone's, public entries only
        |  list delete LIST --yes
        |  list favorites [USER]                      the lists and packs USER favorited (kind 10021)
        |  list favorite LIST… | unfavorite LIST…     LIST may be a list or a pack
        |
        |LIST is your list's d tag or title, an naddr1… or 30000:<pubkey>:<d>. Your block list is not
        |one of them: see `amy mute`.$COMMON
        """.trimMargin()

    val PACK_USAGE: String =
        """
        |amy pack — follow packs (kind 39089)
        |
        |  pack list [USER]                           USER's packs (default: yours)
        |  pack show PACK
        |  pack create NAME [USER…] [--description D] [--image URL] [--d DTAG]
        |  pack edit PACK [--title T] [--description D] [--image URL]     an empty value clears it
        |  pack add PACK USER… | pack remove PACK USER…
        |  pack clone PACK [--title T]                a new pack of yours with the same people
        |  pack follow PACK                           follow everyone in it you don't, in one kind 3
        |  pack delete PACK --yes
        |
        |PACK is your pack's d tag or title, an naddr1… or 39089:<pubkey>:<d>.$COMMON
        """.trimMargin()

    val INTEREST_USAGE: String =
        """
        |amy interest — interest sets: named groups of hashtags (NIP-51 kind 30015)
        |
        |  interest list [USER] | show SET
        |  interest create TITLE [HASHTAG…] [--description D] [--image URL] [--d DTAG] [--private]
        |  interest edit SET [--title T] [--description D] [--image URL]     (rename = edit --title)
        |  interest add|remove SET HASHTAG… [--private|--public]
        |  interest move SET HASHTAG… --to public|private
        |  interest clone SET [--title T] | interest delete SET --yes
        |
        |SET is your set's d tag or title, an naddr1… or 30015:<pubkey>:<d>. The hashtags you follow on
        |their own are `amy follow hashtag`.$COMMON
        """.trimMargin()

    private fun setRoutes(
        dataDir: DataDir,
        verbs: ListVerbs,
    ): Map<String, suspend (Array<String>) -> Int> =
        mapOf(
            "list" to { rest -> verbs.listSets(dataDir, rest) },
            "show" to { rest -> verbs.showSet(dataDir, rest) },
            "create" to { rest -> verbs.createSet(dataDir, rest) },
            "edit" to { rest -> verbs.editSet(dataDir, rest) },
            "add" to { rest -> verbs.edit(dataDir, rest, adding = true, isSet = true) },
            "remove" to { rest -> verbs.edit(dataDir, rest, adding = false, isSet = true) },
            "clone" to { rest -> verbs.cloneSet(dataDir, rest) },
            "delete" to { rest -> verbs.deleteSet(dataDir, rest) },
        )

    private fun listRoutes(
        dataDir: DataDir,
        verbs: ListVerbs,
    ): Map<String, suspend (Array<String>) -> Int> =
        mapOf(
            "list" to { rest -> verbs.listEntries(dataDir, rest) },
            "add" to { rest -> verbs.edit(dataDir, rest, adding = true, isSet = false) },
            "remove" to { rest -> verbs.edit(dataDir, rest, adding = false, isSet = false) },
        )

    private suspend fun group(
        name: String,
        tail: Array<String>,
        help: String,
        routes: Map<String, suspend (Array<String>) -> Int>,
    ): Int = route(name, tail, "$name <${routes.keys.joinToString("|")}>", routes, help = help)

    suspend fun bookmark(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        group(
            "bookmark",
            tail,
            BOOKMARK_USAGE,
            listRoutes(dataDir, ListKinds.bookmarks) +
                mapOf(
                    "migrate" to { rest -> migrate(dataDir, rest) },
                    "group" to { rest ->
                        val verbs = ListKinds.bookmarkGroups
                        group("bookmark group", rest, BOOKMARK_USAGE, setRoutes(dataDir, verbs) + mapOf("move" to { moved -> verbs.move(dataDir, moved) }))
                    },
                ),
        )

    suspend fun pin(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = group("pin", tail, PIN_USAGE, listRoutes(dataDir, ListKinds.pins))

    suspend fun list(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        group(
            "list",
            tail,
            LIST_USAGE,
            setRoutes(dataDir, ListKinds.people) +
                mapOf(
                    "favorites" to { rest -> ListKinds.favorites.listEntries(dataDir, rest) },
                    "favorite" to { rest -> ListKinds.favorites.edit(dataDir, rest, adding = true, isSet = false) },
                    "unfavorite" to { rest -> ListKinds.favorites.edit(dataDir, rest, adding = false, isSet = false) },
                ),
        )

    suspend fun pack(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = group("pack", tail, PACK_USAGE, setRoutes(dataDir, ListKinds.packs) + mapOf("follow" to { rest -> FollowPeople.followPack(dataDir, rest) }))

    suspend fun interest(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val verbs = ListKinds.interests
        return group("interest", tail, INTEREST_USAGE, setRoutes(dataDir, verbs) + mapOf("move" to { rest -> verbs.move(dataDir, rest) }))
    }

    /** `bookmark migrate`: the retired kind 30001 is only read, so running it twice changes nothing. */
    private suspend fun migrate(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.editing(dataDir) { ctx ->
            val old = ListSupport.ownSet(ctx, args, OldBookmarkListEvent.KIND, BookmarkMigration.OLD_D_TAG, timeoutMs) as? OldBookmarkListEvent ?: return@editing Output.error("not_found", "you have no old bookmark list")
            val current = ListSupport.ownList(ctx, args, BookmarkListEvent.KIND, timeoutMs) as? BookmarkListEvent
            val merged =
                try {
                    BookmarkMigration.merge(old, current, ctx.signer)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw CliFailure("decrypt_failed", "could not read the private bookmarks; nothing was changed")
                }
            val fields = mapOf("old_event_id" to old.id, "based_on" to current?.id)
            if (merged == null) {
                Output.emit(fields + mapOf("event_id" to current?.id, "changed" to false))
                return@editing 0
            }
            ActionSupport.sendSigned(ctx, merged, relays) { fields + ("changed" to true) }
        }
    }
}
