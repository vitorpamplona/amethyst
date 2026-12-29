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

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.PeopleList
import com.vitorpamplona.amethyst.commons.model.rooms.reactionsOfAuthorLike
import com.vitorpamplona.amethyst.commons.model.rooms.roomFor
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip56Reports.ReportType
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * What the user does to notes and people: react, repost, delete their own note, follow and
 * unfollow people and feeds, mute, report, bookmark, pin, keep people lists, and zap a person.
 * Each runs what the app's own button runs, on [BaseAccountViewModel]'s account. Every action asks
 * the user each time ([alwaysAsks]), with [describe] naming the person or quoting the note; the
 * reads (relationship, lists, a note's state) run without asking.
 */
class SocialToolServer(
    private val accountViewModel: BaseAccountViewModel,
) : HostToolServer,
    ApprovalCards,
    UndoableTools {
    private val undoLog = UndoLog(NAME)

    override fun undoOf(
        tool: String,
        arguments: JsonObject,
    ): UndoStep? = undoLog.undoOf(tool, arguments)

    override fun takeUndo(
        tool: String,
        arguments: JsonObject,
    ): UndoStep? = undoLog.takeUndo(tool, arguments)

    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountViewModel.account

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool in ALWAYS_ASK && !account.isWriteable()) return readOnlyRefusal()
        return undoLog.record(tool, arguments) { run(tool, arguments) }
    }

    private suspend fun run(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult =
        when (tool) {
            RELATIONSHIP -> relationship(arguments)
            LISTS -> HostToolResult(myLists())
            REACTIONS -> HostToolResult(myReactions())
            NOTE_STATE -> noteState(arguments)
            REACT -> react(arguments)
            UNREACT -> unreact(arguments)
            REPOST -> repost(arguments)
            DELETE -> delete(arguments)
            FOLLOW -> follow(arguments, follow = true)
            UNFOLLOW -> follow(arguments, follow = false)
            FOLLOW_FEED -> followFeed(arguments, follow = true)
            UNFOLLOW_FEED -> followFeed(arguments, follow = false)
            MUTE -> mute(arguments, mute = true)
            UNMUTE -> mute(arguments, mute = false)
            MUTE_WORD -> muteWord(arguments, mute = true)
            UNMUTE_WORD -> muteWord(arguments, mute = false)
            MUTE_THREAD -> muteThread(arguments, mute = true)
            UNMUTE_THREAD -> muteThread(arguments, mute = false)
            REPORT -> report(arguments)
            BOOKMARK -> bookmark(arguments)
            UNBOOKMARK -> unbookmark(arguments)
            PIN -> pin(arguments, pin = true)
            UNPIN -> pin(arguments, pin = false)
            ADD_TO_LIST -> editList(arguments, add = true)
            REMOVE_FROM_LIST -> editList(arguments, add = false)
            ZAP_PERSON -> zapPerson(arguments)
            else -> HostToolResult("No tool named $tool", isError = true)
        }

    /** For the approval card: who or which note, and what will change, in plain words. */
    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        val note by lazy { noteCard(account.cachedNote(arguments.string("note"))) }
        // One person, or several at once (`users`), on one card.
        val person by lazy { peopleArgs(arguments)?.let { texts -> if (texts.size == 1) personCard(texts.single()) else CardText.Items(texts.map { personCard(it) }) } ?: personCard(null) }
        val reaction = arguments.string("reaction")?.takeIf { it.isNotBlank() }
        val line =
            when (tool) {
                REACT -> {
                    if (reaction != null) phrase(CardKey.REACT_WITH, verbatim(reaction), note) else phrase(CardKey.REACT_DEFAULT, note)
                }

                UNREACT -> {
                    if (reaction != null) phrase(CardKey.UNREACT_WITH, verbatim(reaction), note) else phrase(CardKey.UNREACT, note)
                }

                REPOST -> {
                    phrase(CardKey.REPOST, note)
                }

                DELETE -> {
                    phrase(CardKey.DELETE_NOTE, note)
                }

                FOLLOW -> {
                    phrase(CardKey.FOLLOW, person)
                }

                UNFOLLOW -> {
                    phrase(CardKey.UNFOLLOW, person)
                }

                FOLLOW_FEED -> {
                    phrase(CardKey.FOLLOW_FEED, feedCard(arguments))
                }

                UNFOLLOW_FEED -> {
                    phrase(CardKey.UNFOLLOW_FEED, feedCard(arguments))
                }

                MUTE -> {
                    phrase(CardKey.MUTE, person)
                }

                UNMUTE -> {
                    phrase(CardKey.UNMUTE, person)
                }

                MUTE_WORD -> {
                    phrase(CardKey.MUTE_WORD, verbatim(arguments.string("word").orEmpty()))
                }

                UNMUTE_WORD -> {
                    phrase(CardKey.UNMUTE_WORD, verbatim(arguments.string("word").orEmpty()))
                }

                MUTE_THREAD -> {
                    phrase(CardKey.MUTE_THREAD, note)
                }

                UNMUTE_THREAD -> {
                    phrase(CardKey.UNMUTE_THREAD, note)
                }

                REPORT -> {
                    val type = verbatim(arguments.string("type").orEmpty())
                    val reason = arguments.string("reason")?.takeIf { it.isNotBlank() }?.let { phrase(CardKey.REASON, verbatim(it)) }
                    return if (arguments.string("note") != null) {
                        cardOf(phrase(CardKey.REPORT_NOTE, note, type), reason)
                    } else {
                        cardOf(phrase(CardKey.REPORT_PERSON, person, type), reason)
                    }
                }

                BOOKMARK -> {
                    phrase(if (arguments.bool("private") == false) CardKey.BOOKMARK_PUBLIC else CardKey.BOOKMARK_PRIVATE, note)
                }

                UNBOOKMARK -> {
                    phrase(CardKey.UNBOOKMARK, note)
                }

                PIN -> {
                    phrase(CardKey.PIN, note)
                }

                UNPIN -> {
                    phrase(CardKey.UNPIN, note)
                }

                ADD_TO_LIST -> {
                    val title = verbatim(listTitle(arguments.string("list")))
                    val private = arguments.bool("private") == true
                    when {
                        // A follow pack has public members only: edit_list refuses a private add to one.
                        isFollowPack(arguments.string("list")) -> phrase(if (private) CardKey.LIST_ADD_PACK_PRIVATE_REFUSED else CardKey.LIST_ADD_PACK, person, title)

                        private -> phrase(CardKey.LIST_ADD_PRIVATE, person, title)

                        else -> phrase(CardKey.LIST_ADD_PUBLIC, person, title)
                    }
                }

                REMOVE_FROM_LIST -> {
                    phrase(CardKey.LIST_REMOVE, person, verbatim(listTitle(arguments.string("list"))))
                }

                ZAP_PERSON -> {
                    val user = pubkeyOf(arguments.string("user"))?.let { account.cache.getUserIfExists(it) }
                    val sats = satsCard(arguments.long("sats"))
                    val address = user?.lnAddress()
                    return cardOf(
                        if (address != null) phrase(CardKey.ZAP_PERSON_AT, sats, person, verbatim(address)) else phrase(CardKey.ZAP_PERSON, sats, person),
                        commentLine(arguments),
                    )
                }

                else -> {
                    null
                }
            }
        return line?.let { cardOf(it) }
    }

    // ---- reads ----

    private suspend fun relationship(arguments: JsonObject): HostToolResult {
        val pubkey = pubkeyOf(arguments.string("user")) ?: return unknownUser()
        val user = account.cache.getOrCreateUser(pubkey)
        if (pubkey == account.signer.pubKey) return HostToolResult("${who(user)} is the user themselves.")
        val followsMe = followsMe(pubkey)
        val lists = listsWith(user)
        return HostToolResult(
            buildString {
                appendLine(who(user))
                appendLine("You follow them: " + yesNo(account.isFollowing(pubkey)))
                appendLine(
                    "They follow you: " +
                        when (followsMe) {
                            null -> "unknown (their follow list wasn't found)"
                            else -> yesNo(followsMe)
                        },
                )
                appendLine("Muted by you: " + yesNo(account.isHidden(pubkey)))
                appendLine("In your lists: " + lists.ifEmpty { listOf("none") }.joinToString(", "))
                append(user.lnAddress()?.let { "Takes zaps at $it." } ?: "Has no Lightning address: can't be zapped.")
            },
        )
    }

    /**
     * Whether [pubkey]'s follow list has the user: the cached one, else the newest the relays
     * have. Every answer goes to the cache, which keeps the newest, rather than the first to come.
     */
    private suspend fun followsMe(pubkey: HexKey): Boolean? {
        val address = ContactListEvent.createAddress(pubkey)
        if (account.cache.getAddressableNoteIfExists(address)?.event == null) {
            account.fetchIntoCache(account.lookupRelays(), Filter(kinds = listOf(ContactListEvent.KIND), authors = listOf(pubkey), limit = 1))
        }
        val list = account.cache.getAddressableNoteIfExists(address)?.event as? ContactListEvent
        return list?.isFollowing(account.signer.pubKey)
    }

    private fun listsWith(user: User): List<String> =
        account.followSets.uiListFlow.value.mapNotNull { list ->
            when (user) {
                in list.privateMembers -> "“${list.title}” (private)"
                in list.publicMembers -> "“${list.title}”"
                else -> null
            }
        } +
            account.starterPacks.uiListFlow.value
                .filter { user in it.publicMembers }
                .map { "follow pack “${it.title}”" }

    private fun myLists(): String {
        val people = account.followSets.uiListFlow.value
        val packs = account.starterPacks.uiListFlow.value
        if (people.isEmpty() && packs.isEmpty()) return "The user has no people lists or follow packs. They can make one on the Lists screen."
        return buildString {
            if (people.isNotEmpty()) {
                appendLine("People lists (members can be public or private):")
                people.take(MAX_LISTS).forEach { appendLine("- “${it.title}” [${it.identifierTag}]: ${it.publicMembers.size} public, ${it.privateMembers.size} private") }
            }
            if (packs.isNotEmpty()) {
                appendLine("Follow packs (all members public):")
                packs.take(MAX_LISTS).forEach { appendLine("- “${it.title}” [${it.identifierTag}]: ${it.publicMembers.size} people") }
            }
        }.trim()
    }

    private fun myReactions(): String {
        val choices = accountViewModel.reactionChoices()
        val emojis = account.emoji.myEmojis.value
        return buildString {
            append("Reaction choices (the first is the default): ")
            append(choices.joinToString(" ") { EmojiUrlTag.decode(it)?.let { e -> ":${e.code}:" } ?: it })
            if (emojis.isNotEmpty()) {
                append("\nCustom emoji from the user's packs: ")
                append(emojis.take(MAX_EMOJIS).joinToString(" ") { ":${it.code}:" })
                if (emojis.size > MAX_EMOJIS) append(" (and ${emojis.size - MAX_EMOJIS} more)")
            }
        }
    }

    private suspend fun noteState(arguments: JsonObject): HostToolResult {
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        val me = account.userProfile()
        val reactions = note.allReactionsByAuthor(me).map { EmojiUrlTag.decode(it)?.let { e -> ":${e.code}:" } ?: it }
        return HostToolResult(
            buildString {
                appendLine(noteLine(note, SNIPPET))
                appendLine("Yours: " + yesNo(isMine(note)))
                appendLine("Your reactions: " + reactions.ifEmpty { listOf("none") }.joinToString(" "))
                appendLine("Reposted by you: " + yesNo(note.boostedBy(me).isNotEmpty()))
                appendLine(
                    "Bookmarked: " +
                        when {
                            account.bookmarkState.isInPrivateBookmarks(note) -> "privately"
                            account.bookmarkState.isInPublicBookmarks(note) -> "publicly"
                            else -> "no"
                        },
                )
                appendLine("Pinned on your profile: " + yesNo(note.idHex in account.pinState.pinnedEventIdSet.value))
                append("Thread muted: " + yesNo(account.isThreadMuted(account.resolveThreadRoot(note))))
            },
        )
    }

    // ---- notes ----

    private suspend fun react(arguments: JsonObject): HostToolResult {
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        val reaction =
            reactionFor(
                arguments.string("reaction"),
                accountViewModel.reactionChoices(),
                account.emoji.myEmojis.value
                    .map { it.code to it.link },
            )
                ?: return HostToolResult("No custom emoji named ${arguments.string("reaction")} in the user's packs. $LIST_REACTIONS_HINT", isError = true)
        val me = account.userProfile()
        if (note.reactionsOfAuthorLike(me, reaction).isNotEmpty()) return HostToolResult("You already reacted to it with $reaction.")
        val room = note.roomFor(account)
        return act("Reacted $reaction to ${noteRef(note)}.", undo = noteInput(arguments, "reaction" to JsonPrimitive(reaction))) {
            if (room != null) {
                if (!room.react(account, note, reaction, accountViewModel.notices)) error("the group did not take the reaction")
            } else {
                account.reactTo(note, reaction)
            }
        }
    }

    private suspend fun unreact(arguments: JsonObject): HostToolResult {
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        val me = account.userProfile()
        val wanted = arguments.string("reaction")?.takeIf { it.isNotBlank() }
        val mine =
            if (wanted == null) {
                note.allReactionsByAuthor(me).flatMap { note.allReactionsOfContentByAuthor(me, it) }
            } else {
                val reaction =
                    reactionFor(
                        wanted,
                        accountViewModel.reactionChoices(),
                        account.emoji.myEmojis.value
                            .map { it.code to it.link },
                    ) ?: wanted
                note.reactionsOfAuthorLike(me, reaction)
            }
        if (mine.isEmpty()) return HostToolResult("You have no ${wanted?.let { "“$it” " } ?: ""}reaction on that note to take back.", isError = true)
        val room = note.roomFor(account)
        // One reaction comes back as it was; several of them, the app can't put back one by one.
        val single = mine.singleOrNull()?.event?.content
        return act("Took back ${plural(mine.size, "reaction")} on ${noteRef(note)}.", undoable = single != null, undo = single?.let { noteInput(arguments, "reaction" to JsonPrimitive(it)) }) {
            if (room != null) {
                if (!room.delete(account, mine)) error("the group did not take the deletion")
            } else {
                val (privateRumors, publicReactions) = mine.partition { it.isPrivateRumor() }
                if (publicReactions.isNotEmpty()) account.delete(publicReactions)
                if (privateRumors.isNotEmpty()) account.deletePrivately(privateRumors, note)
            }
        }
    }

    private suspend fun repost(arguments: JsonObject): HostToolResult {
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        if (account.refusesPrivateNote(note, "repost")) return HostToolResult(PRIVATE_REFUSAL, isError = true)
        if (note.hasBoostedInTheLast5Minutes(account.userProfile())) return HostToolResult("You reposted it in the last five minutes already.")
        return act("Reposted ${noteRef(note)}.") { account.boost(note) }
    }

    private suspend fun delete(arguments: JsonObject): HostToolResult {
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        if (!isMine(note)) return HostToolResult("That note isn't the user's: only their own notes can be deleted. To hide someone else's, mute them or the thread.", isError = true)
        val room = note.roomFor(account)
        return act("Asked relays to delete ${noteRef(note)}.") {
            if (room != null) {
                if (!room.delete(account, listOf(note))) error("the group did not take the deletion")
            } else {
                account.delete(note)
            }
        }
    }

    private suspend fun muteThread(
        arguments: JsonObject,
        mute: Boolean,
    ): HostToolResult {
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        val root = account.resolveThreadRoot(note)
        if (account.isThreadMuted(root) == mute) return HostToolResult(if (mute) "That thread is already muted." else "That thread isn't muted.")
        return if (mute) {
            act("Muted the thread. You won't be notified of its replies.") { account.muteThread(root) }
        } else {
            act("Unmuted the thread.") { account.unmuteThread(root) }
        }
    }

    private suspend fun report(arguments: JsonObject): HostToolResult {
        val type =
            reportTypeOf(arguments.string("type"))
                ?: return HostToolResult("Give the report type, one of: ${REPORT_TYPES.joinToString { it.code }}.", isError = true)
        val reason = arguments.string("reason")?.trim().orEmpty()
        if (arguments.string("note") != null) {
            val note = note(arguments) ?: return unknownNote(arguments.string("note"))
            if (isMine(note)) return HostToolResult("That is the user's own note.", isError = true)
            val room = note.roomFor(account)
            return act("Reported ${noteRef(note)} as ${type.code}.") {
                if (room != null) {
                    if (!room.report(account, note, type, reason)) error("the group did not take the report")
                } else {
                    account.report(note, type, reason)
                }
            }
        }
        val pubkey = pubkeyOf(arguments.string("user")) ?: return HostToolResult("Give the note or the person to report.", isError = true)
        if (pubkey == account.signer.pubKey) return HostToolResult("That is the user themselves.", isError = true)
        val user = account.cache.getOrCreateUser(pubkey)
        // As the profile's report dialog does: the report, then the mute.
        return act("Reported ${who(user)} as ${type.code} and muted them.") {
            account.report(user, type, reason)
            account.hideUser(pubkey)
        }
    }

    private suspend fun bookmark(arguments: JsonObject): HostToolResult {
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        if (note.isDraft()) return HostToolResult("That is a draft: drafts can't be bookmarked.", isError = true)
        val private = arguments.bool("private") != false
        if (!private && account.refusesPrivateNote(note, "bookmark publicly")) return HostToolResult(PRIVATE_REFUSAL + " Bookmark it privately instead.", isError = true)
        val already = if (private) account.bookmarkState.isInPrivateBookmarks(note) else account.bookmarkState.isInPublicBookmarks(note)
        if (already) return HostToolResult("It's already in your ${if (private) "private" else "public"} bookmarks.")
        // Unbookmarking takes it out of both lists: not undoable when it was in the other one already.
        val inOther = if (private) account.bookmarkState.isInPublicBookmarks(note) else account.bookmarkState.isInPrivateBookmarks(note)
        return act("Bookmarked ${noteRef(note)} ${if (private) "privately" else "publicly"}.", undoable = !inOther) { account.addBookmark(note, private) }
    }

    private suspend fun unbookmark(arguments: JsonObject): HostToolResult {
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        val inPrivate = account.bookmarkState.isInPrivateBookmarks(note)
        val inPublic = account.bookmarkState.isInPublicBookmarks(note)
        if (!inPrivate && !inPublic) return HostToolResult("That note isn't in your bookmarks.", isError = true)
        return act("Removed ${noteRef(note)} from your bookmarks.", undoable = inPrivate != inPublic, undo = noteInput(arguments, "private" to JsonPrimitive(inPrivate))) { account.removeBookmark(note) }
    }

    private suspend fun pin(
        arguments: JsonObject,
        pin: Boolean,
    ): HostToolResult {
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        val pinned = note.idHex in account.pinState.pinnedEventIdSet.value
        if (!pin) {
            if (!pinned) return HostToolResult("That note isn't pinned on your profile.", isError = true)
            return act("Unpinned ${noteRef(note)}.") { account.removePin(note) }
        }
        if (pinned) return HostToolResult("It's already pinned on your profile.")
        if (note.isDraft()) return HostToolResult("That is a draft: drafts can't be pinned.", isError = true)
        if (account.refusesPrivateNote(note, "pin")) return HostToolResult(PRIVATE_REFUSAL, isError = true)
        return act("Pinned ${noteRef(note)} on your profile.") { account.addPin(note) }
    }

    // ---- people ----

    private suspend fun follow(
        arguments: JsonObject,
        follow: Boolean,
    ): HostToolResult {
        tooManyPeople(arguments)?.let { return it }
        val people = peopleOf(arguments) ?: return unknownUser()
        if (people.size == 1 && people.single() == account.signer.pubKey) return HostToolResult("That is the user themselves.", isError = true)
        val users = people.filter { it != account.signer.pubKey }.map { account.cache.getOrCreateUser(it) }
        val (already, toChange) = users.partition { account.isFollowing(it.pubkeyHex) == follow }
        val unchanged = if (already.isEmpty()) "" else (if (follow) " Already followed: " else " Not followed anyway: ") + already.joinToString { who(it) } + "."
        if (toChange.isEmpty()) return HostToolResult((if (follow) "Nothing to follow." else "Nothing to unfollow.") + unchanged)
        val names = toChange.joinToString { who(it) }
        return if (follow) {
            act("Followed $names.$unchanged", undo = peopleInput(toChange)) { account.follow(toChange) }
        } else {
            act("Unfollowed $names.$unchanged", undo = peopleInput(toChange)) { account.unfollow(toChange) }
        }
    }

    private suspend fun mute(
        arguments: JsonObject,
        mute: Boolean,
    ): HostToolResult {
        tooManyPeople(arguments)?.let { return it }
        val people = peopleOf(arguments) ?: return unknownUser()
        if (people.size == 1 && people.single() == account.signer.pubKey) return HostToolResult("That is the user themselves.", isError = true)
        val users = people.filter { it != account.signer.pubKey }.map { account.cache.getOrCreateUser(it) }
        val (already, toChange) = users.partition { account.isHidden(it.pubkeyHex) == mute }
        val unchanged = if (already.isEmpty()) "" else (if (mute) " Already muted: " else " Not muted anyway: ") + already.joinToString { who(it) } + "."
        if (toChange.isEmpty()) return HostToolResult((if (mute) "Nothing to mute." else "Nothing to unmute.") + unchanged)
        val names = toChange.joinToString { who(it) }
        return if (mute) {
            act("Muted $names.$unchanged", undo = peopleInput(toChange)) { account.hideUsers(toChange.map { it.pubkeyHex }) }
        } else {
            act("Unmuted $names.$unchanged", undo = peopleInput(toChange)) { account.showUsers(toChange.map { it.pubkeyHex }) }
        }
    }

    /** The input that names just [users]: what takes back a change to them and no one else. */
    private fun peopleInput(users: List<User>) = JsonObject(mapOf("users" to JsonArray(users.map { JsonPrimitive(it.pubkeyNpub()) })))

    /** The call's note, with [extra] beside it: what takes back a change to that note. */
    private fun noteInput(
        arguments: JsonObject,
        vararg extra: Pair<String, JsonPrimitive>,
    ) = JsonObject(listOfNotNull(arguments["note"]?.let { "note" to it }).toMap() + extra)

    /** The people a call names, as given: `user`, then each of `users`. Null when it names none. */
    private fun peopleArgs(arguments: JsonObject): List<String>? {
        val many = (arguments["users"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.takeIf { t -> t.isNotBlank() } }.orEmpty()
        val all = listOfNotNull(arguments.string("user")?.takeIf { it.isNotBlank() }) + many
        return all.takeIf { it.isNotEmpty() }
    }

    /** [peopleArgs] as keys, each once; null when it names none or one isn't a person. */
    private fun peopleOf(arguments: JsonObject): List<HexKey>? {
        val texts = peopleArgs(arguments) ?: return null
        val keys = texts.map { pubkeyOf(it) ?: return null }
        return keys.distinct()
    }

    /** The refusal of a call naming more than [MAX_PEOPLE], before anything changes: the card named them all. */
    private fun tooManyPeople(arguments: JsonObject): HostToolResult? {
        val count = peopleArgs(arguments)?.size ?: return null
        return if (count > MAX_PEOPLE) HostToolResult("That names $count people; one call takes at most $MAX_PEOPLE. Split it, and nothing was changed.", isError = true) else null
    }

    private suspend fun muteWord(
        arguments: JsonObject,
        mute: Boolean,
    ): HostToolResult {
        val word = arguments.string("word")?.trim()?.takeIf { it.isNotEmpty() } ?: return HostToolResult("Give the word.", isError = true)
        val hidden = account.hiddenUsers.flow.value
        if (word.startsWith("#") && word.length > 1) {
            val tag = word.removePrefix("#").lowercase()
            val muted = tag in hidden.hiddenHashtags
            if (muted == mute) return HostToolResult(if (mute) "#$tag is already muted." else "#$tag isn't muted.")
            return if (mute) act("Muted #$tag.") { account.hideHashtag(tag) } else act("Unmuted #$tag.") { account.showHashtag(tag) }
        }
        val muted = hidden.hiddenWords.any { it.equals(word, ignoreCase = true) }
        if (muted == mute) return HostToolResult(if (mute) "“$word” is already muted." else "“$word” isn't muted.")
        return if (mute) act("Muted “$word”.") { account.hideWord(word) } else act("Unmuted “$word”.") { account.showWord(word) }
    }

    private suspend fun followFeed(
        arguments: JsonObject,
        follow: Boolean,
    ): HostToolResult {
        val value = arguments.string("value")?.trim().orEmpty()
        return when (val feed = feedOf(arguments.string("type"), value)) {
            is Feed.Problem -> {
                HostToolResult(feed.message, isError = true)
            }

            is Feed.Hashtag -> {
                if ((feed.tag in account.interestList.flow.value) == follow) return HostToolResult(if (follow) "You already follow #${feed.tag}." else "You don't follow #${feed.tag}.")
                if (follow) act("Followed #${feed.tag}.") { account.followHashtag(feed.tag) } else act("Unfollowed #${feed.tag}.") { account.unfollowHashtag(feed.tag) }
            }

            is Feed.Geohash -> {
                if ((feed.geohash in account.geohashList.flow.value) == follow) return HostToolResult(if (follow) "You already follow the place ${feed.geohash}." else "You don't follow the place ${feed.geohash}.")
                if (follow) act("Followed the place ${feed.geohash}.") { account.followGeohash(feed.geohash) } else act("Unfollowed the place ${feed.geohash}.") { account.unfollowGeohash(feed.geohash) }
            }

            is Feed.Relay -> {
                val url: NormalizedRelayUrl = RelayUrlNormalizer.normalizeOrNull(feed.url) ?: return HostToolResult("$value isn't a relay address.", isError = true)
                if ((url in account.favoriteRelayList.flowNoDefaults.value) == follow) return HostToolResult(if (follow) "You already follow ${url.url}." else "You don't follow ${url.url}.")
                if (follow) act("Followed the relay feed ${url.url}.") { account.followRelayFeed(url) } else act("Unfollowed the relay feed ${url.url}.") { account.unfollowRelayFeed(url) }
            }
        }
    }

    private suspend fun editList(
        arguments: JsonObject,
        add: Boolean,
    ): HostToolResult {
        val pubkey = pubkeyOf(arguments.string("user")) ?: return unknownUser()
        val user = account.cache.getOrCreateUser(pubkey)
        val query = arguments.string("list")?.trim().orEmpty()
        val people = account.followSets.uiListFlow.value
        val packs = account.starterPacks.uiListFlow.value
        val list =
            when (val found = matchList(people.map { it.identifierTag to it.title } + packs.map { it.identifierTag to it.title }, query)) {
                is ListMatch.Found -> found.id
                is ListMatch.Problem -> return HostToolResult(found.message + " $LIST_HINT", isError = true)
            }
        people.firstOrNull { it.identifierTag == list }?.let { return editPeopleList(it, user, add, arguments.bool("private") == true) }
        val pack = packs.first { it.identifierTag == list }
        if (add && arguments.bool("private") == true) {
            return HostToolResult("“${pack.title}” is a follow pack: its members are all public, so it can't hold a private member. Nothing changed. Add them publicly, or to a people list privately.", isError = true)
        }
        val member = user in pack.publicMembers
        if (member == add) return HostToolResult(if (add) "${who(user)} is already in “${pack.title}”." else "${who(user)} isn't in “${pack.title}”.")
        return if (add) {
            act("Added ${who(user)} to the follow pack “${pack.title}”.") { account.starterPacks.addUserToSet(user, pack.identifierTag, account) }
        } else {
            act("Removed ${who(user)} from the follow pack “${pack.title}”.") { account.starterPacks.removeUserFromSet(user, pack.identifierTag, account) }
        }
    }

    private suspend fun editPeopleList(
        list: PeopleList,
        user: User,
        add: Boolean,
        private: Boolean,
    ): HostToolResult {
        val inPrivate = user in list.privateMembers
        val inPublic = user in list.publicMembers
        if (add) {
            if (inPrivate || inPublic) return HostToolResult("${who(user)} is already in “${list.title}”${if (inPrivate) " (private)" else ""}.")
            return act("Added ${who(user)} to “${list.title}”${if (private) " privately" else ""}.") {
                account.followSets.addUserToSet(user, list.identifierTag, private, account)
            }
        }
        if (!inPrivate && !inPublic) return HostToolResult("${who(user)} isn't in “${list.title}”.")
        return act("Removed ${who(user)} from “${list.title}”.") {
            account.followSets.removeUserFromSet(user, inPrivate, list.identifierTag, account)
        }
    }

    /** The profile's zap: an invoice from their Lightning address, paid from the connected wallet. */
    private suspend fun zapPerson(arguments: JsonObject): HostToolResult {
        val sats = arguments.long("sats")?.takeIf { it > 0 } ?: return HostToolResult("Give a whole number of sats above zero.", isError = true)
        val pubkey = pubkeyOf(arguments.string("user")) ?: return unknownUser()
        val user = account.cache.getOrCreateUser(pubkey)
        val lnAddress = user.lnAddress() ?: return HostToolResult("${who(user)} has no Lightning address, so they can't be zapped.", isError = true)
        if (account.settings.nwcWallets.value
                .isEmpty()
        ) {
            return HostToolResult(NO_WALLET, isError = true)
        }
        val invoice = CompletableDeferred<String>()
        val failed = CompletableDeferred<HostToolResult>()
        accountViewModel.sendSats(
            lnAddress = lnAddress,
            user = user,
            milliSats = sats * 1000,
            message = arguments.string("comment").orEmpty(),
            onNewInvoice = { invoice.complete(it) },
            onError = { title, message -> failed.complete(HostToolResult("$title: $message", isError = true)) },
            onProgress = {},
        )
        val bolt11 =
            try {
                withTimeout(INVOICE_TIMEOUT_MS) {
                    select<String?> {
                        invoice.onAwait { it }
                        failed.onAwait { null }
                    }
                }
            } catch (_: TimeoutCancellationException) {
                return HostToolResult("$lnAddress didn't send an invoice. Nothing was paid.", isError = true)
            } ?: return failed.await()
        return account.payAndWait(bolt11, "Zapped ${who(user)} $sats sats.")
    }

    // ---- helpers ----

    /**
     * Runs [action] (a signed change going out) and says [done] when it returns. A failure says
     * what went wrong instead: the signer refused, or the app refused for its own reason.
     */
    private suspend fun act(
        done: String,
        undoable: Boolean = true,
        undo: JsonObject? = null,
        action: suspend () -> Unit,
    ): HostToolResult =
        try {
            withContext(Dispatchers.IO) { action() }
            // What takes it back: [undo], else the call's own input (it changed just what it names).
            if (undoable) markChanged(undo)
            HostToolResult(done)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignerExceptions) {
            HostToolResult("The signer didn't sign it (${e.message ?: e::class.simpleName}). Nothing was sent.", isError = true)
        } catch (e: UserNoticeException) {
            noticeRefusal(e, PRIVATE_REFUSAL)
        } catch (e: Exception) {
            Log.w(TAG, "A social action failed", e)
            HostToolResult("It failed: ${e.message ?: e::class.simpleName}.", isError = true)
        }

    private fun isMine(note: Note): Boolean = (note.event?.pubKey ?: note.author?.pubkeyHex) == account.signer.pubKey

    private fun who(user: User): String = "${user.toBestDisplayName()} (${user.pubkeyNpub()})"

    private fun noteRef(note: Note): String = (note.author?.let { "${it.toBestDisplayName()}'s note " } ?: "the note ") + noteIdOf(note)

    /** A person for a card: name and npub when the cache knows them, else the npub, else what was given. */
    private fun personCard(text: String?): CardText {
        val pubkey = pubkeyOf(text) ?: return text?.let(::verbatim) ?: phrase(CardKey.SOMEONE)
        return personCard(account.cache.getOrCreateUser(pubkey), withNpub = true)
    }

    private fun listTitle(text: String?): String {
        val query = text?.trim().orEmpty()
        val all =
            account.followSets.uiListFlow.value
                .map { it.identifierTag to it.title } +
                account.starterPacks.uiListFlow.value
                    .map { it.identifierTag to it.title }
        return when (val found = matchList(all, query)) {
            is ListMatch.Found -> all.first { it.first == found.id }.second
            is ListMatch.Problem -> query
        }
    }

    /** Whether the list [text] names is a follow pack (public members only) rather than a people list. */
    private fun isFollowPack(text: String?): Boolean {
        val people = account.followSets.uiListFlow.value
        val packs = account.starterPacks.uiListFlow.value
        val found = matchList(people.map { it.identifierTag to it.title } + packs.map { it.identifierTag to it.title }, text?.trim().orEmpty()) as? ListMatch.Found ?: return false
        return people.none { it.identifierTag == found.id } && packs.any { it.identifierTag == found.id }
    }

    private fun feedCard(arguments: JsonObject): CardText =
        when (val feed = feedOf(arguments.string("type"), arguments.string("value")?.trim().orEmpty())) {
            is Feed.Hashtag -> phrase(CardKey.FEED_HASHTAG, verbatim(feed.tag))
            is Feed.Geohash -> phrase(CardKey.FEED_PLACE, verbatim(feed.geohash))
            is Feed.Relay -> phrase(CardKey.FEED_RELAY, verbatim(feed.url))
            is Feed.Problem -> verbatim(arguments.string("value").orEmpty())
        }

    /** The note [arguments] names, from the cache or the relays; a note only private notes cite is not asked for. */
    private suspend fun note(arguments: JsonObject): Note? = account.findNote(arguments.string("note"))

    private fun unknownUser() = HostToolResult("Give the person's npub, nprofile or hex key. search_people finds it from a name.", isError = true)

    /** What a list argument resolved to. */
    sealed interface ListMatch {
        class Found(
            val id: String,
        ) : ListMatch

        class Problem(
            val message: String,
        ) : ListMatch
    }

    /** What follow_feed's `type` and `value` name. */
    sealed interface Feed {
        class Hashtag(
            val tag: String,
        ) : Feed

        class Geohash(
            val geohash: String,
        ) : Feed

        class Relay(
            val url: String,
        ) : Feed

        class Problem(
            val message: String,
        ) : Feed
    }

    companion object {
        const val NAME = "amethyst-social"
        const val RELATIONSHIP = "relationship"
        const val LISTS = "list_my_people_lists"
        const val REACTIONS = "list_my_reactions"
        const val NOTE_STATE = "my_note_state"
        const val REACT = "react_to_note"
        const val UNREACT = "remove_reaction"
        const val REPOST = "repost_note"
        const val DELETE = "delete_my_note"
        const val FOLLOW = "follow_person"
        const val UNFOLLOW = "unfollow_person"
        const val FOLLOW_FEED = "follow_feed"
        const val UNFOLLOW_FEED = "unfollow_feed"
        const val MUTE = "mute_person"
        const val UNMUTE = "unmute_person"
        const val MUTE_WORD = "mute_word"
        const val UNMUTE_WORD = "unmute_word"
        const val MUTE_THREAD = "mute_thread"
        const val UNMUTE_THREAD = "unmute_thread"
        const val REPORT = "report"
        const val BOOKMARK = "bookmark_note"
        const val UNBOOKMARK = "unbookmark_note"
        const val PIN = "pin_note"
        const val UNPIN = "unpin_note"
        const val ADD_TO_LIST = "add_to_people_list"
        const val REMOVE_FROM_LIST = "remove_from_people_list"
        const val ZAP_PERSON = "zap_person"
        private const val TAG = "SocialToolServer"

        val READ_ONLY_TOOLS = listOf(RELATIONSHIP, LISTS, REACTIONS, NOTE_STATE)

        /** Every call that publishes, changes one of the user's lists or spends. */
        val ALWAYS_ASK =
            setOf(
                REACT,
                UNREACT,
                REPOST,
                DELETE,
                FOLLOW,
                UNFOLLOW,
                FOLLOW_FEED,
                UNFOLLOW_FEED,
                MUTE,
                UNMUTE,
                MUTE_WORD,
                UNMUTE_WORD,
                MUTE_THREAD,
                UNMUTE_THREAD,
                REPORT,
                BOOKMARK,
                UNBOOKMARK,
                PIN,
                UNPIN,
                ADD_TO_LIST,
                REMOVE_FROM_LIST,
                ZAP_PERSON,
            )

        /** The report types a user picks from; `explicit` is no longer offered by the app. */
        val REPORT_TYPES = ReportType.entries.filter { it != ReportType.EXPLICIT }

        private const val PRIVATE_REFUSAL = "Not done: it would name a private note (a gift-wrapped note or an encrypted group's message) on public relays."
        private const val LIST_HINT = "list_my_people_lists shows the user's lists."
        private const val LIST_REACTIONS_HINT = "list_my_reactions shows what the user can react with."
        private const val SNIPPET = 100
        private const val MAX_LISTS = 50
        private const val MAX_EMOJIS = 60
        private const val INVOICE_TIMEOUT_MS = 30_000L
        private const val GEOHASH_CHARS = "0123456789bcdefghjkmnpqrstuvwxyz"

        /**
         * The reaction to send for [text]: the default (the first of [choices]) when blank; a
         * `:shortcode:` resolved against [myEmojis] (code to image link) into the `:code:url` form
         * the app reacts with, or null when no pack has it; anything else as given ("+", "🔥").
         */
        fun reactionFor(
            text: String?,
            choices: List<String>,
            myEmojis: List<Pair<String, String>>,
        ): String? {
            val wanted = text?.trim()
            if (wanted.isNullOrEmpty()) return choices.firstOrNull() ?: "+"
            if (EmojiUrlTag.decode(wanted) != null) return wanted
            val code = Regex("^:([^:\\s]+):$").find(wanted)?.groupValues?.get(1) ?: return wanted
            choices.firstOrNull { EmojiUrlTag.decode(it)?.code == code }?.let { return it }
            return myEmojis.firstOrNull { it.first == code }?.let { EmojiUrlTag(it.first, it.second).encode() }
        }

        fun reportTypeOf(text: String?): ReportType? {
            val wanted = text?.trim()?.lowercase() ?: return null
            return REPORT_TYPES.firstOrNull { it.code == wanted || it.name.lowercase() == wanted }
        }

        /** The list [query] names among [lists] (id to title): by id, else by title, ignoring case. */
        fun matchList(
            lists: List<Pair<String, String>>,
            query: String,
        ): ListMatch {
            val wanted = query.trim().removeSurrounding("“", "”").removeSurrounding("\"")
            if (wanted.isEmpty()) return ListMatch.Problem("Give the list's name.")
            lists.firstOrNull { it.first == wanted }?.let { return ListMatch.Found(it.first) }
            val byTitle = lists.filter { it.second.equals(wanted, ignoreCase = true) }
            if (byTitle.size == 1) return ListMatch.Found(byTitle.single().first)
            if (byTitle.size > 1) return ListMatch.Problem("Several lists are called “$wanted”: give its id in brackets.")
            val partial = lists.filter { it.second.contains(wanted, ignoreCase = true) }
            if (partial.size == 1) return ListMatch.Found(partial.single().first)
            if (partial.size > 1) return ListMatch.Problem("“$wanted” matches ${partial.joinToString { "“${it.second}”" }}: say which.")
            return ListMatch.Problem("The user has no list called “$wanted”.")
        }

        /** follow_feed's arguments: a hashtag (without #, lowercase), a geohash, or a relay's address. */
        fun feedOf(
            type: String?,
            value: String,
        ): Feed {
            if (value.isEmpty()) return Feed.Problem("Give the hashtag, geohash or relay address.")
            return when (type?.trim()?.lowercase()) {
                "hashtag" -> {
                    value
                        .removePrefix("#")
                        .trim()
                        .lowercase()
                        .takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
                        ?.let { Feed.Hashtag(it) } ?: Feed.Problem("$value isn't a hashtag.")
                }

                "geohash" -> {
                    value.lowercase().takeIf { it.all { c -> c in GEOHASH_CHARS } }?.let { Feed.Geohash(it) } ?: Feed.Problem("$value isn't a geohash (letters and digits from $GEOHASH_CHARS).")
                }

                "relay" -> {
                    Feed.Relay(if ("://" in value) value else "wss://$value")
                }

                else -> {
                    Feed.Problem("The type is hashtag, geohash or relay.")
                }
            }
        }

        private fun yesNo(value: Boolean) = if (value) "yes" else "no"

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val NOTE_ARG = """"note":{"type":"string","description":"The note's id: note1…, nevent1…, nostr:… or hex"}"""
        private const val USER_ARG = """"user":{"type":"string","description":"The person's npub1…, nprofile1… or hex key"}"""
        private const val NOTE_ONLY = """{"type":"object","properties":{$NOTE_ARG},"required":["note"]}"""
        private const val USER_ONLY = """{"type":"object","properties":{$USER_ARG},"required":["user"]}"""

        /** At most this many people in one follow or mute call. */
        private const val MAX_PEOPLE = 50

        /** One person (`user`) or several at once (`users`), approved on one card. */
        private const val PEOPLE =
            """{"type":"object","properties":{$USER_ARG,"users":{"type":"array","items":{"type":"string"},"description":"Several people at once, instead of user: npubs, nprofiles or hex keys. One approval covers them all."}}}"""
        private const val FEED =
            """{"type":"object","properties":{"type":{"type":"string","enum":["hashtag","geohash","relay"]},"value":{"type":"string","description":"The hashtag, the geohash, or the relay's address (wss://…)"}},"required":["type","value"]}"""
        private const val LIST_ARGS =
            """{"type":"object","properties":{$USER_ARG,"list":{"type":"string","description":"The list's name or its id in brackets, from list_my_people_lists"},"private":{"type":"boolean","description":"Add as an encrypted, private member (people lists only)"}},"required":["user","list"]}"""

        val TOOLS =
            listOf(
                HostTool(
                    RELATIONSHIP,
                    "Says how the user relates to a person: whether they follow them, are followed back, have muted them, which of their lists they are in, and whether they take zaps.",
                    schema(USER_ONLY),
                ),
                HostTool(LISTS, "Lists the user's people lists and follow packs, with each one's id and member counts, to add or remove people.", schema("""{"type":"object","properties":{}}""")),
                HostTool(REACTIONS, "Lists what the user can react with: their reaction choices (the first is the default) and their custom emoji shortcodes.", schema("""{"type":"object","properties":{}}""")),
                HostTool(
                    NOTE_STATE,
                    "Says what the user has done to a note: whether it is theirs, their reactions, whether they reposted, bookmarked or pinned it, and whether its thread is muted.",
                    schema(NOTE_ONLY),
                ),
                HostTool(
                    REACT,
                    "Reacts to a note as the user: their default reaction when none is given, an emoji (\"🔥\", \"+\" for a like), or one of their custom emoji as :shortcode:. The user approves each one.",
                    schema("""{"type":"object","properties":{$NOTE_ARG,"reaction":{"type":"string"}},"required":["note"]}"""),
                ),
                HostTool(
                    UNREACT,
                    "Takes back the user's reaction to a note (that reaction only when given, else all of theirs) with a deletion. The user approves it.",
                    schema("""{"type":"object","properties":{$NOTE_ARG,"reaction":{"type":"string"}},"required":["note"]}"""),
                ),
                HostTool(REPOST, "Reposts a note to the user's followers. The user approves it.", schema(NOTE_ONLY)),
                HostTool(DELETE, "Deletes one of the user's own notes (a deletion request to relays). Refuses other people's notes. The user approves it.", schema(NOTE_ONLY)),
                HostTool(FOLLOW, "Follows a person (adds them to the user's follow list). Give `users` to follow several at once. The user approves it.", schema(PEOPLE)),
                HostTool(UNFOLLOW, "Unfollows a person. Give `users` to unfollow several at once. The user approves it.", schema(PEOPLE)),
                HostTool(FOLLOW_FEED, "Follows a hashtag, a place (geohash) or a relay's feed, so it shows among the user's feeds. The user approves it.", schema(FEED)),
                HostTool(UNFOLLOW_FEED, "Unfollows a hashtag, a place (geohash) or a relay's feed. The user approves it.", schema(FEED)),
                HostTool(MUTE, "Mutes a person: hides their notes and messages everywhere in the app. Give `users` to mute several at once. The user approves it.", schema(PEOPLE)),
                HostTool(UNMUTE, "Unmutes a person. Give `users` to unmute several at once. The user approves it.", schema(PEOPLE)),
                HostTool(
                    MUTE_WORD,
                    "Mutes a word or phrase: hides notes that contain it. A #hashtag mutes that hashtag. The user approves it.",
                    schema("""{"type":"object","properties":{"word":{"type":"string"}},"required":["word"]}"""),
                ),
                HostTool(UNMUTE_WORD, "Unmutes a word, phrase or #hashtag. The user approves it.", schema("""{"type":"object","properties":{"word":{"type":"string"}},"required":["word"]}""")),
                HostTool(MUTE_THREAD, "Mutes the whole thread a note is in: no more notifications from it. The user approves it.", schema(NOTE_ONLY)),
                HostTool(UNMUTE_THREAD, "Unmutes the thread a note is in. The user approves it.", schema(NOTE_ONLY)),
                HostTool(
                    REPORT,
                    "Reports a note or a person publicly (NIP-56) with a type and an optional reason. Reporting a person also mutes them, as the app does. Give `note` or `user`. The user approves it.",
                    schema(
                        """{"type":"object","properties":{$NOTE_ARG,$USER_ARG,"type":{"type":"string","enum":[${REPORT_TYPES.joinToString(",") { "\"${it.code}\"" }}]},"reason":{"type":"string"}},"required":["type"]}""",
                    ),
                ),
                HostTool(
                    BOOKMARK,
                    "Bookmarks a note, privately (encrypted, the default) or publicly. The user approves it.",
                    schema("""{"type":"object","properties":{$NOTE_ARG,"private":{"type":"boolean","description":"false for a public bookmark"}},"required":["note"]}"""),
                ),
                HostTool(UNBOOKMARK, "Removes a note from the user's bookmarks, public and private. The user approves it.", schema(NOTE_ONLY)),
                HostTool(PIN, "Pins a note on the user's profile. The user approves it.", schema(NOTE_ONLY)),
                HostTool(UNPIN, "Unpins a note from the user's profile. The user approves it.", schema(NOTE_ONLY)),
                HostTool(ADD_TO_LIST, "Adds a person to one of the user's people lists or follow packs (see list_my_people_lists). The user approves it.", schema(LIST_ARGS)),
                HostTool(REMOVE_FROM_LIST, "Removes a person from one of the user's people lists or follow packs. The user approves it.", schema(LIST_ARGS)),
                HostTool(
                    ZAP_PERSON,
                    "Zaps a person (not a note): pays sats to their Lightning address from the user's connected wallet, as the profile's zap button does. The user approves each zap.",
                    schema("""{"type":"object","properties":{$USER_ARG,"sats":{"type":"integer","minimum":1},"comment":{"type":"string"}},"required":["user","sats"]}"""),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "You can act on notes and people as the user (amethyst-social): react, repost, delete their own notes, follow, mute, " +
                        "report, bookmark, pin, edit their people lists and zap a person; relationship and my_note_state say what is already so. " +
                        "Each action is approved on a card: name the person or the note and never call one the user didn't ask for.",
            )
    }
}
