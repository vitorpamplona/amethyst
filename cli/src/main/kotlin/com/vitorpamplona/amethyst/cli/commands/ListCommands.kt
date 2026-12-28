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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.lists.actions.ListTemplates
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip51Lists.PinListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.EventBookmark
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent

/**
 * NIP-51 lists, edited the way the app's list states edit them (`BookmarkListState`,
 * `PinListState`, `FollowSetsState`) through commons' [ListTemplates] and quartz's list builders,
 * then sent to the user's outbox (or `--relay`):
 *
 * - `amy bookmark add|remove EVENT [--private]`: the kind-10003 bookmark list.
 * - `amy pin add|remove EVENT`: the kind-10001 profile pins.
 * - `amy list create TITLE [USER…] [--private]`, `amy list add|remove LIST USER… [--private]`:
 *   a kind-30000 people list. LIST is its `d` tag, an naddr or a `30000:pubkey:d` coordinate.
 * - `amy pack create NAME [USER…]`, `amy pack add|remove PACK USER…`: a kind-39089 follow pack.
 */
object ListCommands {
    private const val READ_TIMEOUT_MS = 8_000L

    const val BOOKMARK_USAGE = "bookmark <add|remove> EVENT [--private] [--relay URL]"
    const val PIN_USAGE = "pin <add|remove> EVENT [--relay URL]"
    const val LIST_USAGE = "list create TITLE [USER...] [--private] | list <add|remove> LIST USER... [--private] [--relay URL]"
    const val PACK_USAGE = "pack create NAME [USER...] | pack <add|remove> PACK USER... [--relay URL]"

    suspend fun bookmark(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "bookmark",
            tail,
            "bookmark <add|remove>",
            mapOf("add" to { rest -> bookmarkEdit(dataDir, rest, adding = true) }, "remove" to { rest -> bookmarkEdit(dataDir, rest, adding = false) }),
            help = BOOKMARK_USAGE,
        )

    suspend fun pin(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "pin",
            tail,
            "pin <add|remove>",
            mapOf("add" to { rest -> pinEdit(dataDir, rest, adding = true) }, "remove" to { rest -> pinEdit(dataDir, rest, adding = false) }),
            help = PIN_USAGE,
        )

    suspend fun list(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "list",
            tail,
            "list <create|add|remove>",
            mapOf(
                "create" to { rest -> listCreate(dataDir, rest) },
                "add" to { rest -> listEdit(dataDir, rest, adding = true) },
                "remove" to { rest -> listEdit(dataDir, rest, adding = false) },
            ),
            help = LIST_USAGE,
        )

    suspend fun pack(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "pack",
            tail,
            "pack <create|add|remove>",
            mapOf(
                "create" to { rest -> packCreate(dataDir, rest) },
                "add" to { rest -> packEdit(dataDir, rest, adding = true) },
                "remove" to { rest -> packEdit(dataDir, rest, adding = false) },
            ),
            help = PACK_USAGE,
        )

    private suspend fun bookmarkEdit(
        dataDir: DataDir,
        rest: Array<String>,
        adding: Boolean,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "event")
        val isPrivate = args.bool("private")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = ActionSupport.event(ctx, args, ref) ?: return@use Output.error("not_found", "event $ref")
            val tag = ListTemplates.bookmarkIdTag(target)
            val list = OwnLists.read<BookmarkListEvent>(ctx, BookmarkListEvent.KIND, READ_TIMEOUT_MS, relays = relays)
            if (list.unknown) return@use list.refuse("bookmark list")
            val current = list.latest
            val signed =
                when {
                    adding && current == null -> BookmarkListEvent.create(tag, isPrivate, ctx.signer)
                    adding -> BookmarkListEvent.add(current!!, tag, isPrivate, ctx.signer)
                    current == null -> return@use Output.error("not_found", "you have no bookmark list")
                    else -> BookmarkListEvent.remove(current, tag, ctx.signer)
                }
            ActionSupport.sendSigned(ctx, signed, relays) { mapOf("target" to target.id, "private" to isPrivate, "added" to adding) }
        }
    }

    private suspend fun pinEdit(
        dataDir: DataDir,
        rest: Array<String>,
        adding: Boolean,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "event")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = ActionSupport.event(ctx, args, ref) ?: return@use Output.error("not_found", "event $ref")
            val pin = EventBookmark(target.id)
            val list = OwnLists.read<PinListEvent>(ctx, PinListEvent.KIND, READ_TIMEOUT_MS, relays = relays)
            if (list.unknown) return@use list.refuse("list of pinned notes")
            val current = list.latest
            val signed =
                if (adding) {
                    ListTemplates.addPin(current, pin, ctx.signer)
                } else {
                    ListTemplates.removePin(current, pin, ctx.signer) ?: return@use Output.error("not_found", "you have no pinned notes")
                }
            ActionSupport.sendSigned(ctx, signed, relays) { mapOf("target" to target.id, "added" to adding) }
        }
    }

    private fun noChange(earlier: Event): Int {
        Output.emit(mapOf("event_id" to earlier.id, "no_change" to true))
        return 0
    }

    private suspend fun users(
        ctx: Context,
        inputs: List<String>,
    ): List<HexKey> = inputs.map { ctx.requireUserHex(it) }.distinct()

    private suspend fun findList(
        ctx: Context,
        args: Args,
        kind: Int,
        ref: String,
    ): Event? =
        if (ref.startsWith("naddr") || ref.contains(':')) {
            ActionSupport.event(ctx, args, ref)?.takeIf { it.kind == kind && it.pubKey == ctx.identity.pubKeyHex }
        } else {
            ActionSupport.latestAddressable(ctx, args, kind, ctx.identity.pubKeyHex, ref)
        }

    private suspend fun listCreate(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.positional(0, "title")
        val members = args.positional.drop(1)
        val isPrivate = args.bool("private")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val people = users(ctx, members).map { UserTag(it) }
            val signed =
                FollowSetEvent.create(
                    title = title,
                    publicMembers = if (isPrivate) emptyList() else people,
                    privateMembers = if (isPrivate) people else emptyList(),
                    signer = ctx.signer,
                )
            ActionSupport.sendSigned(ctx, signed, relays) { mapOf("address" to signed.address().toValue(), "d" to signed.dTag(), "members" to people.size) }
        }
    }

    private suspend fun listEdit(
        dataDir: DataDir,
        rest: Array<String>,
        adding: Boolean,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "list")
        val members = args.positional.drop(1)
        if (members.isEmpty()) return Output.error("bad_args", "name at least one USER")
        val isPrivate = args.bool("private")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val earlier = findList(ctx, args, FollowSetEvent.KIND, ref) as? FollowSetEvent ?: return@use Output.error("not_found", "people list $ref")
            val privateTags: TagArray =
                if (earlier.content.isBlank()) emptyArray() else earlier.privateTags(ctx.signer) ?: return@use Output.error("signer", "could not decrypt the list's private members")
            val keys = users(ctx, members)
            val signed =
                if (adding) {
                    val missing = ListTemplates.peopleToAdd(earlier.tags, privateTags, keys)
                    ListTemplates.addPeople(earlier, privateTags, missing.map { UserTag(it) }, isPrivate, ctx.signer)?.event
                        ?: return@use noChange(earlier)
                } else {
                    if (!ListTemplates.holdsAny(earlier.tags, privateTags, keys)) return@use noChange(earlier)
                    FollowSetEvent.removeAll(earlier, keys.map { UserTag(it) }, ctx.signer)
                }
            ActionSupport.sendSigned(ctx, signed, relays) { mapOf("address" to signed.address().toValue(), "added" to adding, "users" to keys) }
        }
    }

    private suspend fun packCreate(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val name = args.positional(0, "name")
        val members = args.positional.drop(1)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val people = users(ctx, members).map { UserTag(it) }
            val signed = StarterPackEvent.create(name, people, ctx.signer)
            ActionSupport.sendSigned(ctx, signed, relays) { mapOf("address" to signed.address().toValue(), "d" to signed.dTag(), "members" to people.size) }
        }
    }

    private suspend fun packEdit(
        dataDir: DataDir,
        rest: Array<String>,
        adding: Boolean,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "pack")
        val members = args.positional.drop(1)
        if (members.isEmpty()) return Output.error("bad_args", "name at least one USER")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val earlier = findList(ctx, args, StarterPackEvent.KIND, ref) as? StarterPackEvent ?: return@use Output.error("not_found", "follow pack $ref")
            val keys = users(ctx, members)
            val signed =
                if (adding) {
                    val missing = ListTemplates.peopleToAdd(earlier.tags, emptyArray(), keys)
                    if (missing.isEmpty()) return@use noChange(earlier)
                    StarterPackEvent.addUsers(earlier, missing.map { UserTag(it) }, ctx.signer)
                } else {
                    if (!ListTemplates.holdsAny(earlier.tags, emptyArray(), keys)) return@use noChange(earlier)
                    var next = earlier
                    keys.forEach { next = StarterPackEvent.remove(next, UserTag(it), ctx.signer) }
                    next
                }
            ActionSupport.sendSigned(ctx, signed, relays) { mapOf("address" to signed.address().toValue(), "added" to adding, "users" to keys) }
        }
    }
}
