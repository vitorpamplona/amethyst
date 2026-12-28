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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.commands.ActionSupport
import com.vitorpamplona.amethyst.cli.commands.GitSupport
import com.vitorpamplona.amethyst.cli.commands.NoteSupport
import com.vitorpamplona.amethyst.commons.lists.actions.ListDraft
import com.vitorpamplona.amethyst.commons.lists.actions.ListSide
import com.vitorpamplona.amethyst.commons.lists.actions.ListTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.LocatedEvent
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.Tag
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip51Lists.PinListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.EventBookmark
import com.vitorpamplona.quartz.nip51Lists.bookmarkSet.BookmarkSetEvent
import com.vitorpamplona.quartz.nip51Lists.favoriteFollowSetsList.FavoriteFollowSetsListEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.geohashList.GeohashListEvent
import com.vitorpamplona.quartz.nip51Lists.interestList.InterestListEvent
import com.vitorpamplona.quartz.nip51Lists.interestSet.InterestSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent

/** The NIP-51 lists amy edits: which kind each is, what its entries are, and how the command line names them. */
internal object ListKinds {
    val bookmarks =
        ListVerbs(
            ListKind(
                command = "bookmark",
                noun = "bookmark list",
                kind = BookmarkListEvent.KIND,
                listsKey = "lists",
                entriesKey = "bookmarks",
                targetsKey = "targets",
                entryTags = setOf("e", "a"),
                setName = "LIST",
                entryName = "EVENT",
                resolve = ::bookmarkTargets,
                describe = ::describeBookmark,
            ),
        )

    val pins =
        ListVerbs(
            ListKind(
                command = "pin",
                noun = "pinned notes",
                kind = PinListEvent.KIND,
                listsKey = "lists",
                entriesKey = "pins",
                targetsKey = "targets",
                entryTags = setOf("e"),
                setName = "LIST",
                entryName = "EVENT",
                hasPrivate = false,
                resolve = ::pinTargets,
                describe = ::describeBookmark,
            ),
        )

    val bookmarkGroups =
        ListVerbs(
            ListKind(
                command = "bookmark group",
                noun = "bookmark group",
                kind = BookmarkSetEvent.KIND,
                listsKey = "groups",
                entriesKey = "bookmarks",
                targetsKey = "targets",
                entryTags = setOf("e", "a"),
                setName = "GROUP",
                entryName = "EVENT",
                resolve = ::bookmarkTargets,
                describe = ::describeBookmark,
            ),
        )

    val people =
        ListVerbs(
            ListKind(
                command = "list",
                noun = "people list",
                kind = FollowSetEvent.KIND,
                listsKey = "lists",
                entriesKey = "people",
                targetsKey = "users",
                entryTags = setOf("p"),
                setName = "LIST",
                entryName = "USER",
                reserved = mapOf(FollowSetEvent.BLOCK_LIST_D_TAG to "'${FollowSetEvent.BLOCK_LIST_D_TAG}' is your block list, not a people list: use amy mute"),
                resolve = ::userTargets,
                describe = ::describeUser,
            ),
        )

    val packs =
        ListVerbs(
            ListKind(
                command = "pack",
                noun = "follow pack",
                kind = StarterPackEvent.KIND,
                listsKey = "packs",
                entriesKey = "people",
                targetsKey = "users",
                entryTags = setOf("p"),
                setName = "PACK",
                entryName = "USER",
                hasPrivate = false,
                resolve = ::userTargets,
                describe = ::describeUser,
            ),
        )

    val interests =
        ListVerbs(
            ListKind(
                command = "interest",
                noun = "interest set",
                kind = InterestSetEvent.KIND,
                listsKey = "sets",
                entriesKey = "hashtags",
                targetsKey = "tags",
                entryTags = setOf("t"),
                setName = "SET",
                entryName = "HASHTAG",
                resolve = { _, _, refs, _, _ -> refs.map(::hashtagTarget) },
                describe = { mapOf("hashtag" to it[1]) },
            ),
        )

    /** Kept private unless `--public`, as the app follows them. */
    val followedHashtags =
        ListVerbs(
            ListKind(
                command = "follow hashtag",
                noun = "followed hashtags",
                kind = InterestListEvent.KIND,
                listsKey = "lists",
                entriesKey = "hashtags",
                targetsKey = "tags",
                entryTags = setOf("t"),
                setName = "LIST",
                entryName = "HASHTAG",
                defaultSide = ListSide.PRIVATE,
                resolve = { _, _, refs, _, _ -> refs.map(::hashtagTarget) },
                describe = { mapOf("hashtag" to it[1]) },
            ),
        )

    val followedGeohashes =
        ListVerbs(
            ListKind(
                command = "follow geohash",
                noun = "followed geohashes",
                kind = GeohashListEvent.KIND,
                listsKey = "lists",
                entriesKey = "geohashes",
                targetsKey = "cells",
                entryTags = setOf("g"),
                setName = "LIST",
                entryName = "GEOHASH",
                defaultSide = ListSide.PRIVATE,
                resolve = { _, _, refs, _, _ -> refs.map(::geohashTarget) },
                describe = { mapOf("geohash" to it[1]) },
            ),
        )

    val favorites =
        ListVerbs(
            ListKind(
                command = "list favorite",
                noun = "favorite lists",
                kind = FavoriteFollowSetsListEvent.KIND,
                listsKey = "lists",
                entriesKey = "favorites",
                targetsKey = "targets",
                entryTags = setOf("a"),
                setName = "LIST",
                entryName = "LIST",
                resolve = ::favoriteTargets,
                describe = ::describeBookmark,
            ),
        )

    private fun hashtagTarget(ref: String): ListTarget {
        val tag = ref.trim().removePrefix("#").lowercase()
        require(tag.isNotEmpty() && tag.none { it.isWhitespace() }) { "not a hashtag: '$ref'" }
        return ListTarget(tag, listOf(arrayOf("t", tag)))
    }

    private const val GEOHASH_ALPHABET = "0123456789bcdefghjkmnpqrstuvwxyz"

    private fun geohashTarget(ref: String): ListTarget {
        val cell = ref.trim().lowercase()
        require(cell.isNotEmpty() && cell.all { it in GEOHASH_ALPHABET }) { "not a geohash: '$ref'" }
        return ListTarget(cell, listOf(arrayOf("g", cell)))
    }

    /** With the relay each person writes to, as the app's lists name their members. */
    private suspend fun userTargets(
        ctx: Context,
        args: Args,
        refs: List<String>,
        draft: ListDraft?,
        timeoutMs: Long,
    ): List<ListTarget> {
        val users = refs.map { ctx.requireUserHex(it) }.distinct()
        if (draft != null || users.isEmpty()) return users.map { ListTarget(it, listOf(UserTag(it).toTagArray())) }
        val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
        notes.addUsers(users, fetchMissing = true)
        return users.map { ListTarget(it, listOf(UserTag(it, notes.user(it).bestRelayHint()).toTagArray())) }
    }

    private fun describeUser(tag: Tag): Map<String, Any?> =
        mapOf(
            "pubkey" to tag[1],
            "npub" to if (tag[1].length == 64) runCatching { tag[1].hexToByteArray().toNpub() }.getOrNull() else null,
            "relay" to hint(tag),
        )

    private fun hint(tag: Tag) = tag.getOrNull(2)?.ifBlank { null }

    private fun describeBookmark(tag: Tag): Map<String, Any?> =
        if (tag[0] == "a") {
            val address = Address.parse(tag[1])
            mapOf(
                "type" to "address",
                "address" to tag[1],
                "naddr" to address?.let { ListSupport.naddr(it) },
                "kind" to address?.kind,
                "author" to address?.pubKeyHex,
                "relay" to hint(tag),
            )
        } else {
            mapOf("type" to "event", "id" to tag[1], "relay" to hint(tag))
        }

    private suspend fun found(
        ctx: Context,
        args: Args,
        ref: String,
        timeoutMs: Long,
    ): LocatedEvent = ListSupport.locate(ctx, args, ref, timeoutMs) ?: throw CliFailure("not_found", "event $ref")

    /** An addressable event is bookmarked by its address, anything else by its id ([ListTemplates.bookmarkIdTag]). */
    private suspend fun bookmarkTargets(
        ctx: Context,
        args: Args,
        refs: List<String>,
        draft: ListDraft?,
        timeoutMs: Long,
    ): List<ListTarget> =
        refs.map { ref ->
            if (draft != null) {
                heldBookmark(ctx, args, ref, draft, timeoutMs)
            } else {
                val located = found(ctx, args, ref, timeoutMs)
                ListTarget(located.event.id, listOf(ListTemplates.bookmarkIdTag(located.event, located.seenOn.firstOrNull()).toTagArray()))
            }
        }

    /**
     * What [draft] may hold for [ref]: its id or address as typed, and for the id of an addressable
     * event its address. The event is only looked for when the list has no such id, so one that is
     * gone from every relay can still be removed.
     */
    private suspend fun heldBookmark(
        ctx: Context,
        args: Args,
        ref: String,
        draft: ListDraft,
        timeoutMs: Long,
    ): ListTarget {
        ActionSupport.address(ref)?.let { return ListTarget(it.address.toValue(), listOf(AddressBookmark(it.address).toTagArray())) }
        val id = GitSupport.resolveEventId(ref) ?: throw IllegalArgumentException("not an event: '$ref' (a 64-hex id, note1…, nevent1…, naddr1… or <kind>:<pubkey>:<d>)")
        val byId = EventBookmark(id).toTagArray()
        if (draft.sideOf(byId) != null) return ListTarget(id, listOf(byId))
        val event = ctx.store.query<Event>(Filter(ids = listOf(id), limit = 1)).firstOrNull() ?: ListSupport.locate(ctx, args, ref, timeoutMs)?.event
        val address = (event as? AddressableEvent)?.address()
        return ListTarget(id, listOfNotNull(byId, address?.let { AddressBookmark(it).toTagArray() }))
    }

    private suspend fun pinTargets(
        ctx: Context,
        args: Args,
        refs: List<String>,
        draft: ListDraft?,
        timeoutMs: Long,
    ): List<ListTarget> =
        refs.map { ref ->
            val typed = if (draft != null) GitSupport.resolveEventId(ref) else null
            if (typed != null) {
                ListTarget(typed, listOf(EventBookmark(typed).toTagArray()))
            } else {
                val located = found(ctx, args, ref, timeoutMs)
                ListTarget(located.event.id, listOf(EventBookmark(located.event.id, located.seenOn.firstOrNull()).toTagArray()))
            }
        }

    /** Lists and packs, anyone's, by address; the user's own also by `d` tag. */
    private suspend fun favoriteTargets(
        ctx: Context,
        args: Args,
        refs: List<String>,
        draft: ListDraft?,
        timeoutMs: Long,
    ): List<ListTarget> =
        refs.map { ref ->
            val address = ActionSupport.address(ref)?.address ?: Address(FollowSetEvent.KIND, ctx.identity.pubKeyHex, ref)
            require(address.kind == FollowSetEvent.KIND || address.kind == StarterPackEvent.KIND) { "a favorite is a people list (${FollowSetEvent.KIND}) or a follow pack (${StarterPackEvent.KIND}), not kind ${address.kind}" }
            if (draft != null) {
                ListTarget(address.toValue(), listOf(AddressBookmark(address).toTagArray()))
            } else {
                val located = found(ctx, args, if (ActionSupport.address(ref) != null) ref else address.toValue(), timeoutMs)
                ListTarget(address.toValue(), listOf(AddressBookmark(address, located.seenOn.firstOrNull()).toTagArray()))
            }
        }
}
