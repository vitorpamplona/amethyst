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
import com.vitorpamplona.amethyst.commons.actions.ReplyActions
import com.vitorpamplona.amethyst.commons.actions.SearchActions
import com.vitorpamplona.amethyst.commons.home.dal.HomeNewThreadFeedFilter
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.ThreadAssembler
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.composer.messageTags
import com.vitorpamplona.amethyst.commons.model.rooms.isInRoom
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync
import com.vitorpamplona.amethyst.commons.relays.eventsync.SyncDates
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.service.uploads.CompressorQuality
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState
import com.vitorpamplona.amethyst.commons.service.uploads.mediaUriOfFile
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import com.vitorpamplona.quartz.utils.toLongValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okio.Path.Companion.toPath

/**
 * What the user does in Amethyst, as tools the assistant can call: read a note, post, reply,
 * upload a file, zap, pay an invoice, sync their events across relays. Each runs the path the
 * app's own screen runs. Reading runs without asking; every post, upload, payment and sync asks
 * the user, every time ([alwaysAsks]), with [describe] saying exactly what would go out.
 */
class AccountToolServer(
    private val accountViewModel: BaseAccountViewModel,
) : HostToolServer,
    ApprovalCards {
    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountViewModel.account

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    /** The notes a read's [result] names, for the chat to keep with the call ([NoteCards.notesOf]). */
    fun notesIn(
        tool: String,
        result: String,
    ): List<Note> = NoteCards.notesOf(tool, result, account)

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool in ALWAYS_ASK && !account.isWriteable()) return readOnlyRefusal()
        return when (tool) {
            GET_NOTE -> {
                note(arguments)?.let { HostToolResult(explain(it)) } ?: unknownNote(arguments.string("note"))
            }

            POST -> {
                post(arguments.string("text"))
            }

            REPLY -> {
                reply(arguments)
            }

            UPLOAD -> {
                upload(arguments)
            }

            ZAP -> {
                zap(arguments)
            }

            PAY -> {
                pay(arguments.string("invoice"))
            }

            WALLET -> {
                HostToolResult(walletStatus())
            }

            SYNC -> {
                startSync(arguments)
            }

            RESUME_SYNC -> {
                resumeSync()
            }

            STOP_SYNC -> {
                stopSync()
            }

            SYNC_STATUS -> {
                HostToolResult(syncStatus())
            }

            SEARCH_NOTES -> {
                searchNotes(arguments)
            }

            SEARCH_PEOPLE -> {
                searchPeople(arguments)
            }

            READ_THREAD -> {
                readThread(arguments)
            }

            READ_PROFILE -> {
                readProfile(arguments)
            }

            READ_FEED -> {
                readFeed(arguments, notifications = false)
            }

            READ_NOTIFICATIONS -> {
                readFeed(arguments, notifications = true)
            }

            READ_ACCOUNT -> {
                HostToolResult(myAccount())
            }

            CATCH_UP -> {
                catchUp(arguments)
            }

            else -> {
                HostToolResult("No tool named $tool", isError = true)
            }
        }
    }

    /** For the approval card: the post as it would go out, the payment and who receives it. */
    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? =
        when (tool) {
            POST -> {
                cardOf(phrase(CardKey.POST_PUBLICLY), verbatim(arguments.string("text").orEmpty()))
            }

            CATCH_UP -> {
                cardOf(counted(CardCountKey.CATCH_UP, (arguments.long("hours")?.takeIf { it > 0 } ?: DEFAULT_HOURS).coerceAtMost(MAX_CATCH_UP_HOURS)))
            }

            REPLY -> {
                cardOf(phrase(CardKey.REPLY_PUBLICLY, noteCard(cachedNote(arguments.string("note")))), verbatim(arguments.string("text").orEmpty()))
            }

            UPLOAD -> {
                val file = arguments.string("path")?.toPath()
                val name = nameOr(file?.name, CardKey.A_FILE)
                val server = verbatim(account.settings.defaultFileServer.name)
                val kb =
                    file
                        ?.let { platformFileSystem.metadataOrNull(it) }
                        ?.takeIf { it.isRegularFile }
                        ?.size
                        ?.div(1024)
                cardOf(if (kb != null) counted(CardCountKey.UPLOAD_SIZED, kb, name, server) else phrase(CardKey.UPLOAD, name, server))
            }

            ZAP -> {
                val note = cachedNote(arguments.string("note"))
                cardOf(
                    phrase(CardKey.ZAP_NOTE, satsCard(arguments.long("sats")), noteCard(note)),
                    commentLine(arguments),
                )
            }

            PAY -> {
                val invoice = arguments.string("invoice").orEmpty()
                val sats = runCatching { LnInvoiceUtil.getAmountInSats(invoice) }.getOrNull()
                cardOf(phrase(CardKey.PAY_INVOICE, satsCard(sats?.toLongValue())))
            }

            SYNC -> {
                val sync = accountViewModel.eventSync
                val isReplacing = sync.checkpoint.value != null && !sync.isUnderWay
                cardOf(phrase(CardKey.SYNC_EVENTS), syncDatesOf(arguments)?.let(::syncDatesCard), if (isReplacing) phrase(CardKey.SYNC_REPLACES) else null)
            }

            RESUME_SYNC -> {
                cardOf(phrase(CardKey.SYNC_RESUME))
            }

            STOP_SYNC -> {
                cardOf(phrase(CardKey.SYNC_STOP))
            }

            else -> {
                null
            }
        }

    private suspend fun post(text: String?): HostToolResult {
        if (text.isNullOrBlank()) return HostToolResult("Give the text to post.", isError = true)
        val event =
            try {
                account.signAndComputeBroadcast(TextNoteEvent.build(text.trim()) { messageTags(text.trim()) })
            } catch (e: UserNoticeException) {
                return noticeRefusal(e, PRIVATE_REFUSAL)
            }
        return HostToolResult("Posted. Its id is ${noteIdOf(event)}.")
    }

    private suspend fun reply(arguments: JsonObject): HostToolResult {
        val text = arguments.string("text")?.trim()
        if (text.isNullOrBlank()) return HostToolResult("Give the text of the reply.", isError = true)
        val parentNote = note(arguments) ?: return unknownNote(arguments.string("note"))
        parentNote.event ?: return unknownNote(arguments.string("note"))
        // These replies are public: a private note or a room's message has no public reply.
        if (account.refusesPrivateNote(parentNote, "reply to")) return HostToolResult(PRIVATE_REFUSAL, isError = true)
        // The composer's reply (ReplyActions over the cache): a NIP-10 reply, or the NIP-22 comment
        // the composer writes for that parent, with the thread's members notified.
        val signed = ReplyActions.reply(parentNote, text, account.signer, account.cache)
        try {
            account.broadcaster.refuseIfCitesPrivateNote(signed.tags, signed.content)
        } catch (e: UserNoticeException) {
            return HostToolResult(PRIVATE_REFUSAL, isError = true)
        }
        // The composer's routing: our outbox and the inboxes of everyone the reply notifies.
        account.cache.justConsumeMyOwnEvent(signed)
        account.client.publish(signed, account.computeRelayListToBroadcast(signed))
        return HostToolResult("Replied. The reply's id is ${noteIdOf(signed)}.")
    }

    private suspend fun upload(arguments: JsonObject): HostToolResult {
        val path = arguments.string("path") ?: return HostToolResult("Give the file's path.", isError = true)
        val file = path.toPath()
        if (platformFileSystem.metadataOrNull(file)?.isRegularFile != true) return HostToolResult("There is no file at $path.", isError = true)
        val result =
            UploadOrchestrator().upload(
                uri = mediaUriOfFile(platformFileSystem.canonicalize(file)),
                mimeType = null,
                alt = arguments.string("alt")?.takeIf { it.isNotBlank() },
                contentWarningReason = null,
                compressionQuality = CompressorQuality.MEDIUM,
                server = account.settings.defaultFileServer,
                account = account,
                uploader = accountViewModel.mediaUploader,
            )
        return when (result) {
            is UploadingState.Finished -> {
                when (val done = result.result) {
                    is UploadOrchestrator.OrchestratorResult.ServerResult -> HostToolResult("Uploaded: ${done.url}\nPut this link in a post to share it.")
                }
            }

            is UploadingState.Error -> {
                HostToolResult("The upload failed: ${result.error.name.lowercase().replace('_', ' ')} ${result.params.joinToString(" ")}".trim(), isError = true)
            }
        }
    }

    private suspend fun zap(arguments: JsonObject): HostToolResult {
        val sats = arguments.long("sats")?.takeIf { it > 0 } ?: return HostToolResult("Give a whole number of sats above zero.", isError = true)
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        return accountViewModel.zapAndWait(note, sats, pollOption = null, comment = arguments.string("comment").orEmpty(), done = "Sent the zap of $sats sats to your wallet")
    }

    private suspend fun pay(invoice: String?): HostToolResult {
        val bolt11 = invoice?.trim()?.removePrefix("lightning:")
        if (bolt11.isNullOrEmpty()) return HostToolResult("Give the invoice.", isError = true)
        if (account.settings.nwcWallets.value
                .isEmpty()
        ) {
            return HostToolResult(NO_WALLET, isError = true)
        }
        return account.payAndWait(bolt11, "Paid.")
    }

    /** Notes matching [arguments]' query: the relays that search (NIP-50), and what this app already holds. */
    private suspend fun searchNotes(arguments: JsonObject): HostToolResult {
        val limit = limitOf(arguments, DEFAULT_LIMIT, MAX_LIMIT)
        val since = arguments.long("hours")?.takeIf { it > 0 }?.let { TimeUtils.now() - it * HOUR }
        val kinds =
            when (arguments.string("type")) {
                null, "all" -> SEARCH_KINDS
                "notes" -> NOTE_KINDS
                "articles" -> ARTICLE_KINDS
                else -> return HostToolResult("type is one of: all, notes, articles.", isError = true)
            }
        // The search screen's parser: chips (from:, kind:, #tag) become filter fields.
        val query = arguments.string("query").orEmpty().trim()
        val filters = SearchActions.searchNotesFilters(query, kinds, limit = limit, since = since)
        if (filters.isEmpty()) return HostToolResult("Give something to search for.", isError = true)
        val relays = account.searchOnlyRelays()
        account.loadIntoCache(relays.associateWith { filters }, FETCH_TIMEOUT_MS)
        val found =
            withContext(Dispatchers.Default) {
                account.cache
                    .findNotesMatching(filters, account.hiddenUsers.flow.value)
                    .filter { note -> since == null || (note.event?.createdAt ?: 0) >= since }
                    .sortedByDescending { it.event?.createdAt ?: 0 }
                    .take(limit)
            }
        if (found.isEmpty()) return HostToolResult("No notes found for “$query”.")
        account.loadNamesOf(found)
        return HostToolResult(found.joinToString("\n\n") { noteLine(it, NOTE_CHARS) })
    }

    private suspend fun searchPeople(arguments: JsonObject): HostToolResult {
        val query = arguments.string("query")?.trim().orEmpty()
        val filter = SearchActions.searchProfilesFilter(query, limit = PEOPLE_LIMIT) ?: return HostToolResult("Give a name to search for.", isError = true)
        account.fetchIntoCache(account.searchOnlyRelays(), filter)
        val found = withContext(Dispatchers.Default) { account.cache.search.findUsersStartingWith(query, account, PEOPLE_LIMIT) }
        // A NIP-05 its domain refuses is an impersonation: drop it. An unreachable domain proves nothing.
        val refused = nip05Refusals(found)
        val people = found.filter { it.pubkeyHex !in refused }
        if (people.isEmpty()) return HostToolResult("No one found for “$query”." + if (refused.isNotEmpty()) " (${plural(refused.size, "profile")} left out: their NIP-05 address is refused by its domain.)" else "")
        return HostToolResult(
            people.joinToString("\n") { user ->
                val about =
                    user
                        .metadataOrNull()
                        ?.flow
                        ?.value
                        ?.info
                        ?.about
                        ?.let { " — " + oneLine(it).take(SNIPPET) } ?: ""
                val follows = if (account.isFollowing(user.pubkeyHex)) " (you follow them)" else ""
                val nip05 =
                    user
                        .metadataOrNull()
                        ?.flow
                        ?.value
                        ?.info
                        ?.nip05
                        ?.let { " $it" } ?: ""
                "${user.toBestDisplayName()} ${user.pubkeyNpub()}$nip05$follows$about"
            } + if (refused.isNotEmpty()) "\n(${plural(refused.size, "more profile")} left out: their NIP-05 address is refused by its domain.)" else "",
        )
    }

    /** The pubkeys among [users] whose NIP-05 claim its domain answers with another key, or none. */
    private suspend fun nip05Refusals(users: List<User>): Set<HexKey> {
        val client = accountViewModel.nip05ClientBuilder()
        val claims =
            users.mapNotNull { user ->
                val claim =
                    user
                        .metadataOrNull()
                        ?.flow
                        ?.value
                        ?.info
                        ?.nip05
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                Nip05Id.parse(claim)?.let { user.pubkeyHex to it }
            }
        if (claims.isEmpty()) return emptySet()
        // Each domain gets its own deadline: a slow one proves nothing about the others.
        return coroutineScope {
            claims
                .map { (pubkey, id) ->
                    async {
                        val refused = withTimeoutOrNull(NIP05_TIMEOUT_MS) { runCatchingCancellable { !client.verify(id, pubkey) }.getOrDefault(false) }
                        pubkey.takeIf { refused == true }
                    }
                }.awaitAll()
                .filterNotNull()
                .toSet()
        }
    }

    /** Who the user is signed in as: npub, name, NIP-05, follows, relays, and whether the app can sign. */
    private fun myAccount(): String {
        val me = account.userProfile()
        val info =
            me
                .metadataOrNull()
                ?.flow
                ?.value
                ?.info
        return buildString {
            appendLine("Signed in as ${me.toBestDisplayName()} ${me.pubkeyNpub()} (hex ${me.pubkeyHex}).")
            info?.nip05?.let { appendLine("NIP-05: $it") }
            me.lnAddress()?.let { appendLine("Lightning address: $it") }
            appendLine("Follows ${plural(account.kind3FollowList.userList.value.size, "person", "people")}.")
            appendLine("Relays: ${account.homeRelays.flow.value.size} outbox/home, ${account.dmRelays.flow.value.size} for DMs, ${account.searchRelayList.flow.value.size} for search.")
            append(if (account.isWriteable()) "The app can sign as this account." else "Opened with a public key only: the app can't sign or send as this account.")
        }
    }

    /** A person: their profile, and their latest notes from the relays and the cache. */
    private suspend fun readProfile(arguments: JsonObject): HostToolResult {
        val pubkey = pubkeyOf(arguments.string("user")) ?: return HostToolResult("Give the person's npub, nprofile or hex key. search_people finds it from a name.", isError = true)
        val limit = limitOf(arguments, DEFAULT_LIMIT, MAX_LIMIT)
        val relays = account.lookupRelays()
        account.fetchIntoCache(relays, Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(pubkey), limit = 1))
        val notesFilter = Filter(kinds = SEARCH_KINDS, authors = listOf(pubkey), limit = limit)
        account.fetchIntoCache(relays, notesFilter)
        val user = account.cache.getOrCreateUser(pubkey)
        val notes =
            withContext(Dispatchers.Default) {
                account.cache
                    .findNotesMatching(listOf(notesFilter), account.hiddenUsers.flow.value)
                    .sortedByDescending { it.event?.createdAt ?: 0 }
                    .take(limit)
            }
        val info =
            user
                .metadataOrNull()
                ?.flow
                ?.value
                ?.info
        return HostToolResult(
            buildString {
                appendLine("${user.toBestDisplayName()} ${user.pubkeyNpub()}" + if (account.isFollowing(pubkey)) " (you follow them)" else "")
                info?.about?.let { appendLine("Bio: " + oneLine(it).take(NOTE_CHARS)) }
                user.lnAddress()?.let { appendLine("Takes zaps at $it.") }
                appendLine()
                if (notes.isEmpty()) append("No notes found.") else append("Latest notes:\n\n" + notes.joinToString("\n\n") { noteLine(it, NOTE_CHARS) })
            },
        )
    }

    /** The whole conversation around a note, root first, after asking the relays for its replies. */
    private suspend fun readThread(arguments: JsonObject): HostToolResult {
        val note = note(arguments) ?: return unknownNote(arguments.string("note"))
        val root = ThreadAssembler(account.cache).findRoot(note.idHex) ?: note
        // A private thread's replies come in gift wraps: asking relays for them would hand them its id.
        if (!root.isKnownOnlyPrivately() && !root.isInRoom()) {
            val relays = account.lookupRelays()
            account.fetchIntoCache(relays, Filter(kinds = REPLY_KINDS, tags = mapOf("e" to listOf(root.idHex)), limit = MAX_THREAD))
            account.fetchIntoCache(relays, Filter(kinds = REPLY_KINDS, tags = mapOf("E" to listOf(root.idHex)), limit = MAX_THREAD))
        }
        val thread = withContext(Dispatchers.Default) { ThreadAssembler(account.cache).findThreadFor(root.idHex) }
        val notes =
            thread
                ?.allNotes
                ?.filter { note -> note.event != null && note.author?.let { account.isHidden(it) } != true }
                ?.sortedBy { it.event?.createdAt ?: 0 }
                ?.take(MAX_THREAD)
                .orEmpty()
        if (notes.isEmpty()) return HostToolResult(explain(note))
        account.loadNamesOf(notes)
        return HostToolResult("${plural(notes.size, "note")}, oldest first:\n\n" + notes.joinToString("\n\n") { noteLine(it, NOTE_CHARS) })
    }

    /**
     * What the home feed or the notifications show now, newest first, over the last [arguments]
     * hours: what this app has loaded, as the screens show it, the user's mutes applied.
     */
    private suspend fun readFeed(
        arguments: JsonObject,
        notifications: Boolean,
    ): HostToolResult {
        val limit = limitOf(arguments, DEFAULT_LIMIT, MAX_LIMIT)
        val hours = arguments.long("hours")?.takeIf { it > 0 } ?: DEFAULT_HOURS
        val since = TimeUtils.now() - hours * HOUR
        val refreshed = !notifications && arguments.bool("refresh") == true
        if (refreshed) refreshHome(since)
        val window =
            withContext(Dispatchers.Default) {
                val feed = if (notifications) NotificationFeedFilter(account).feed() else HomeNewThreadFeedFilter(account).feed()
                // Private messages show among the notifications when the user lets them; their text is for the DM tools, which ask first.
                feed.filter { (it.event?.createdAt ?: 0) >= since && !it.isPrivateMessage() }
            }
        if (window.isEmpty()) {
            val more =
                when {
                    notifications -> "The app loads more while its feeds are open."
                    refreshed -> "The relays had nothing newer either."
                    else -> "Try refresh=true to ask the relays."
                }
            return HostToolResult("Nothing in the last $hours hours that the app has loaded. $more")
        }
        val notes = window.take(limit)
        val digest = if (notifications) "" else digestOf(window, hours) + "\n\n"
        account.loadNamesOf(notes)
        return HostToolResult(digest + notes.joinToString("\n\n") { noteLine(it, NOTE_CHARS) })
    }

    /**
     * What the user missed over the last `hours`: their notifications by kind (reactions, zaps,
     * reposts) with who sent them, the replies and mentions themselves, and who wrote to them in
     * private, by name and count only: what those messages say stays for read_recent_messages.
     */
    private suspend fun catchUp(arguments: JsonObject): HostToolResult {
        val hours = (arguments.long("hours")?.takeIf { it > 0 } ?: DEFAULT_HOURS).coerceAtMost(MAX_CATCH_UP_HOURS)
        val since = TimeUtils.now() - hours * HOUR
        val me = account.signer.pubKey
        val window =
            withContext(Dispatchers.Default) {
                // Private messages are counted by sender below, from the DM relays; their text stays out.
                NotificationFeedFilter(account).feed().filter { (it.event?.createdAt ?: 0) >= since && !it.isPrivateMessage() }
            }
        val reactions = window.filter { it.event?.kind == ReactionEvent.KIND }
        val zaps = window.filter { it.event is ZapReceiptEvent }
        val reposts = window.filter { it.event?.kind in REPOST_KINDS }
        val talk = window - (reactions + zaps + reposts).toSet()
        val dms = account.downloadDms(since, null).filter { it.author?.let { author -> account.isHidden(author) } != true && it.author?.pubkeyHex != me }
        val zappers = zaps.mapNotNull { (it.event as? ZapReceiptEvent)?.zapRequest?.pubKey }
        account.loadNamesOf(window + dms, zappers)

        fun name(pubkey: HexKey) = account.cache.getOrCreateUser(pubkey).let { "${it.toBestDisplayName()} ${it.pubkeyNpub()}" }

        fun whoOf(pubkeys: List<HexKey>): String {
            val counted =
                pubkeys
                    .groupingBy { it }
                    .eachCount()
                    .entries
                    .sortedByDescending { it.value }
            val named = counted.take(CATCH_UP_NAMES).joinToString { (pubkey, count) -> name(pubkey) + if (count > 1) " ×$count" else "" }
            val rest = counted.size - CATCH_UP_NAMES
            return if (rest > 0) "$named and ${plural(rest, "other")}" else named
        }
        val lines =
            buildList {
                if (reactions.isNotEmpty()) add("${plural(reactions.size, "reaction")} from ${whoOf(reactions.mapNotNull { it.event?.pubKey })}")
                if (zaps.isNotEmpty()) add("${plural(zaps.size, "zap")}" + if (zappers.isEmpty()) "" else " from ${whoOf(zappers)}")
                if (reposts.isNotEmpty()) add("${plural(reposts.size, "repost")} by ${whoOf(reposts.mapNotNull { it.event?.pubKey })}")
                if (talk.isNotEmpty()) add("${plural(talk.size, "reply or mention", "replies and mentions")} (below)")
                if (dms.isNotEmpty()) add("${plural(dms.size, "private message")} from ${whoOf(dms.mapNotNull { it.author?.pubkeyHex })} (read_recent_messages reads them; it asks the user first)")
            }
        if (lines.isEmpty()) return HostToolResult("Nothing new in the last $hours hours that the app has loaded or the DM relays hold.")
        val shown = talk.take(CATCH_UP_NOTES)
        return HostToolResult(
            "The last $hours hours:\n" + lines.joinToString("\n") { "- $it" } +
                (if (shown.isEmpty()) "" else "\n\nReplies and mentions, newest first:\n\n" + shown.joinToString("\n\n") { noteLine(it, NOTE_CHARS) }),
        )
    }

    /**
     * Asks where the people the user follows post (their outbox relays, the busiest first) for what
     * they posted since [since], into the cache, a bounded number of authors per filter.
     */
    private suspend fun refreshHome(since: Long) {
        val perRelay =
            account.followsPerRelay.value.entries
                .sortedByDescending { it.value.size }
                .take(REFRESH_RELAYS)
        if (perRelay.isEmpty()) return
        account.loadIntoCache(
            perRelay.associate { (relay, authors) ->
                relay to authors.chunked(AUTHORS_PER_FILTER).map { Filter(kinds = HOME_KINDS, authors = it, since = since, limit = REFRESH_LIMIT) }
            },
        )
    }

    /** The window at a glance: how many notes from how many people, the top hashtags and the most-mentioned people. */
    private fun digestOf(
        notes: List<Note>,
        hours: Long,
    ): String {
        val hashtags = HashMap<String, Int>()
        val mentions = HashMap<HexKey, Int>()
        val authors = HashSet<HexKey>()
        notes.forEach { note ->
            val event = note.event ?: return@forEach
            authors.add(event.pubKey)
            event.tags.forEach { tag ->
                if (tag.size >= 2) {
                    when (tag[0]) {
                        "t" -> {
                            tag[1]
                                .trim()
                                .removePrefix("#")
                                .lowercase()
                                .takeIf { it.isNotEmpty() }
                                ?.let { hashtags[it] = (hashtags[it] ?: 0) + 1 }
                        }

                        "p" -> {
                            // A repost's p tag names the reposted author, not a mention.
                            if (event.kind !in REPOST_KINDS && tag[1].length == 64 && tag[1] != event.pubKey) mentions[tag[1]] = (mentions[tag[1]] ?: 0) + 1
                        }
                    }
                }
            }
        }
        return buildString {
            append("Last $hours hours: ${plural(notes.size, "note")} from ${plural(authors.size, "person", "people")}.")
            hashtags.entries.sortedByDescending { it.value }.take(TOP_DIGEST).takeIf { it.isNotEmpty() }?.let { top ->
                append(" Top hashtags: " + top.joinToString { "#${it.key} (${it.value})" } + ".")
            }
            mentions.entries.sortedByDescending { it.value }.take(TOP_DIGEST).takeIf { it.isNotEmpty() }?.let { top ->
                append(" Most mentioned: " + top.joinToString { "${account.cache.getOrCreateUser(it.key).toBestDisplayName()} (${it.value})" } + ".")
            }
        }
    }

    private fun walletStatus(): String {
        val wallets = account.settings.nwcWallets.value
        return if (wallets.isEmpty()) {
            "No wallet is connected, so zaps and payments would go to a wallet app instead. The user can connect one (Nostr Wallet Connect) in Settings › Zaps."
        } else {
            "${plural(wallets.size, "wallet")} connected over Nostr Wallet Connect. Zaps and invoices are paid from the default one."
        }
    }

    /** The dates a start would cover: the ones given, else the ones picked on the Relay Sync screen. Null when they make no sense. */
    private fun syncDatesOf(arguments: JsonObject): SyncDates? {
        val zone = LocalClock.zoneId()
        // One it can't read is an error: taking it for absent would sync everything instead.
        val isUnreadable =
            SYNC_DATE_ARGS.any { key ->
                arguments.has(key) &&
                    when (key) {
                        "last_days" -> arguments.long(key) == null
                        "all_time" -> arguments.bool(key) == null
                        else -> arguments.string(key) == null
                    }
            }
        if (isUnreadable) return null
        val since = arguments.string("since")
        val until = arguments.string("until")
        val lastDays = arguments.long("last_days")
        val isAll = arguments.bool("all_time") == true
        if (listOf(since != null || until != null, lastDays != null, isAll).count { it } > 1) return null
        return when {
            isAll -> {
                SyncDates.ALL_TIME
            }

            lastDays != null -> {
                if (lastDays in 1..MAX_SYNC_DAYS) SyncDates.Last(lastDays.toInt()) else null
            }

            since != null || until != null -> {
                val from = since?.let { AssistantTime.parseIso(it, zone) ?: return null }
                // A day given as the end is part of what is synced.
                val to = until?.let { AssistantTime.parseIso(if ('T' in it) it else "${it}T23:59:59", zone) ?: return null }
                if ((from != null && to != null && from >= to) || (to != null && to <= 0)) null else SyncDates.Range(from, to)
            }

            else -> {
                accountViewModel.eventSync.dates.value
            }
        }
    }

    private fun hasSyncDates(arguments: JsonObject) = SYNC_DATE_ARGS.any { arguments.has(it) }

    private fun JsonObject.has(key: String) = get(key).let { it != null && it !is JsonNull }

    private fun syncDatesCard(dates: SyncDates): CardText? =
        when (dates) {
            is SyncDates.Last -> {
                counted(CardCountKey.SYNC_LAST_DAYS, dates.days.toLong())
            }

            is SyncDates.Range -> {
                val since = dates.since?.let { verbatim(AssistantTime.formatDay(it)) }
                val until = dates.until?.let { verbatim(AssistantTime.formatDay(it, isEnd = true)) }
                when {
                    since != null && until != null -> phrase(CardKey.SYNC_BETWEEN, since, until)
                    since != null -> phrase(CardKey.SYNC_SINCE, since)
                    until != null -> phrase(CardKey.SYNC_UNTIL, until)
                    else -> null
                }
            }
        }

    private suspend fun startSync(arguments: JsonObject): HostToolResult {
        val sync = accountViewModel.eventSync
        val dates =
            syncDatesOf(arguments)
                ?: return HostToolResult("Not started: give one of last_days (1 to $MAX_SYNC_DAYS), since and/or until (ISO dates, since before until), or all_time.", isError = true)
        val replaced = sync.loadCheckpoint()
        if (!sync.start(dates)) return HostToolResult("A relay sync is already running: this started no other. Ask $SYNC_STATUS for progress.")
        // The user may have forgotten about the dates they once picked on the screen.
        val origin = if (!hasSyncDates(arguments) && dates != SyncDates.ALL_TIME) ", as set on the Relay Sync screen" else ""
        return HostToolResult(
            "Relay sync started (${RelaySyncReport.dates(dates)}$origin). It copies your events to your outbox, mentions to your inbox and DMs to your DM relays. Ask $SYNC_STATUS for progress." +
                if (replaced != null) " It takes the place of the unfinished sync there was." else "",
        )
    }

    private suspend fun resumeSync(): HostToolResult {
        val sync = accountViewModel.eventSync
        if (sync.syncState.value is EventSync.SyncState.Running) return HostToolResult("A relay sync is already running. Ask $SYNC_STATUS for progress.")
        val left = sync.loadCheckpoint() ?: return HostToolResult("There is no unfinished relay sync to resume. $SYNC starts a new one.")
        if (!sync.resume()) return HostToolResult("A relay sync is already running. Ask $SYNC_STATUS for progress.")
        return HostToolResult("Relay sync resumed from where it left off (${RelaySyncReport.dates(SyncDates.Range(left.spec.since, left.spec.until))}). Ask $SYNC_STATUS for progress.")
    }

    private suspend fun stopSync(): HostToolResult {
        val sync = accountViewModel.eventSync
        if (!sync.isUnderWay) return HostToolResult("No relay sync is running.")
        // Until it has written down where it got to, a start or a resume would be told it is running.
        val stopped = withTimeoutOrNull(STOP_WAIT_MS) { sync.stop() } != null
        return HostToolResult("The relay sync ${if (stopped) "stopped" else "is stopping"}. What it copied stays, and $RESUME_SYNC goes on from there.")
    }

    private suspend fun syncStatus(): String {
        val sync = accountViewModel.eventSync
        val left = sync.loadCheckpoint()
        return RelaySyncReport.of(sync.syncState.value, sync.liveActivity.value, left)
    }

    private fun explain(note: Note): String {
        val event = note.event ?: return "That note hasn't loaded."
        return buildString {
            appendLine("${noteIdOf(event)} — kind ${event.kind}, by ${note.author?.toBestDisplayName() ?: event.pubKey}")
            note.author?.lnAddress()?.let { appendLine("Its author takes zaps at $it.") } ?: appendLine("Its author has no Lightning address: it can't be zapped.")
            append(event.content.take(MAX_CONTENT))
        }
    }

    /** The note [arguments] names (`note1…`, `nevent1…`, `naddr1…`, `nostr:` or hex), from the cache or the relays. */
    private suspend fun note(arguments: JsonObject): Note? = account.findNote(arguments.string("note"))

    private fun cachedNote(text: String?): Note? = account.cachedNote(text)

    companion object {
        const val NAME = "amethyst-account"
        const val PRIVATE_REFUSAL = "Not sent: it would cite a private note (a gift-wrapped note or an encrypted room's message) on public relays."
        const val GET_NOTE = "get_note"
        const val POST = "post_note"
        const val REPLY = "reply_to_note"
        const val UPLOAD = "upload_file"
        const val ZAP = "zap_note"
        const val PAY = "pay_invoice"
        const val WALLET = "wallet_status"
        const val SYNC = "start_relay_sync"
        const val RESUME_SYNC = "resume_relay_sync"
        const val STOP_SYNC = "stop_relay_sync"
        const val SYNC_STATUS = "relay_sync_status"
        const val SEARCH_NOTES = "search_notes"
        const val SEARCH_PEOPLE = "search_people"
        const val READ_THREAD = "read_thread"
        const val READ_PROFILE = "read_profile"
        const val READ_FEED = "read_home_feed"
        const val READ_NOTIFICATIONS = "read_notifications"
        const val READ_ACCOUNT = "read_my_account"
        const val CATCH_UP = "catch_up"

        /** How long a stop waits for the sync to end before it answers. */
        private const val STOP_WAIT_MS = 10_000L
        private const val MAX_SYNC_DAYS = 36_500L
        private val SYNC_DATE_ARGS = listOf("last_days", "since", "until", "all_time")
        private const val TAG = "AccountToolServer"

        /** Every call that publishes, sends a file away or moves money. */
        val ALWAYS_ASK = setOf(POST, REPLY, UPLOAD, ZAP, PAY, SYNC, RESUME_SYNC, CATCH_UP)

        /** The ones that only read: they run without asking. */
        val READ_ONLY_TOOLS = listOf(GET_NOTE, WALLET, SYNC_STATUS, SEARCH_NOTES, SEARCH_PEOPLE, READ_THREAD, READ_PROFILE, READ_FEED, READ_NOTIFICATIONS, READ_ACCOUNT)

        /**
         * What a read returns at most. Every note read goes to the model, and on the user's own AI
         * key it is billed to them: a page of results, more only when asked.
         */
        private const val DEFAULT_LIMIT = 30
        private const val MAX_LIMIT = 50
        private const val NOTE_CHARS = 500
        private const val PEOPLE_LIMIT = 15
        private const val MAX_THREAD = 60
        private const val DEFAULT_HOURS = 24L

        /** How far back catch_up goes at most: a week, as far as the DM download looks. */
        private const val MAX_CATCH_UP_HOURS = 168L

        /** How many people catch_up names for each kind before "and N others". */
        private const val CATCH_UP_NAMES = 5

        /** How many replies and mentions catch_up shows. */
        private const val CATCH_UP_NOTES = 10
        private const val HOUR = 3_600L
        private val SEARCH_KINDS = listOf(TextNoteEvent.KIND, LongFormContentEvent.KIND, CommentEvent.KIND)
        private val REPLY_KINDS = listOf(TextNoteEvent.KIND, CommentEvent.KIND)
        private val NOTE_KINDS = listOf(TextNoteEvent.KIND, CommentEvent.KIND)
        private val ARTICLE_KINDS = listOf(LongFormContentEvent.KIND)
        private val HOME_KINDS = listOf(TextNoteEvent.KIND, LongFormContentEvent.KIND)
        private const val REFRESH_LIMIT = 300
        private const val REFRESH_RELAYS = 20
        private const val AUTHORS_PER_FILTER = 250
        private val REPOST_KINDS = setOf(RepostEvent.KIND, GenericRepostEvent.KIND)
        private const val TOP_DIGEST = 5
        private const val NIP05_TIMEOUT_MS = 5_000L

        private const val SNIPPET = 80
        private const val MAX_CONTENT = 4_000

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val LIMIT_ARG = """"limit":{"type":"integer","minimum":1,"maximum":50,"description":"At most this many (30 by default)"}"""

        private const val NOTE_ARG = """"note":{"type":"string","description":"The note's id: note1…, nevent1…, nostr:… or hex"}"""

        val TOOLS =
            listOf(
                HostTool(GET_NOTE, "Reads one note: who wrote it, whether it can be zapped, and its text.", schema("""{"type":"object","properties":{$NOTE_ARG},"required":["note"]}""")),
                HostTool(
                    POST,
                    "Publishes a public note (kind 1) as the user. The user approves each post, so write it in their voice and show it before calling. Links and nostr: mentions in the text are tagged as the app's composer does.",
                    schema("""{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}"""),
                ),
                HostTool(REPLY, "Publishes a public reply to a note as the user. The user approves each reply.", schema("""{"type":"object","properties":{$NOTE_ARG,"text":{"type":"string"}},"required":["note","text"]}""")),
                HostTool(
                    UPLOAD,
                    "Uploads a file from this computer to the user's media server and returns its link, to put in a post. The user approves each upload.",
                    schema("""{"type":"object","properties":{"path":{"type":"string","description":"The file's full path"},"alt":{"type":"string","description":"A description of the image for people who can't see it"}},"required":["path"]}"""),
                ),
                HostTool(
                    ZAP,
                    "Zaps a note: pays its author (and any zap splits) in sats from the user's wallet. The user approves each zap.",
                    schema("""{"type":"object","properties":{$NOTE_ARG,"sats":{"type":"integer","minimum":1},"comment":{"type":"string"}},"required":["note","sats"]}"""),
                ),
                HostTool(PAY, "Pays a Lightning invoice (bolt11) from the user's connected wallet. The user approves each payment.", schema("""{"type":"object","properties":{"invoice":{"type":"string"}},"required":["invoice"]}""")),
                HostTool(WALLET, "Says whether a wallet is connected for zaps and payments.", schema("""{"type":"object","properties":{}}""")),
                HostTool(
                    SYNC,
                    "Starts a relay sync: downloads the user's events from every relay the app knows and sends them to the user's own relays. Takes minutes, or hours for everything a busy account has. " +
                        "Limit it with last_days, or since and until, when the user names dates; without any of them it covers the dates picked on the Relay Sync screen (all of them, unless the user changed it). " +
                        "It replaces an unfinished sync: to go on with that one, use resume_relay_sync. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"last_days":{"type":"integer","minimum":1,"description":"Only events of the last this many days"},""" +
                            """"since":{"type":"string","description":"Only events since this ISO date or date-time, such as 2026-01-31"},""" +
                            """"until":{"type":"string","description":"Only events until this ISO date (the whole day) or date-time"},""" +
                            """"all_time":{"type":"boolean","description":"Every event, whatever dates the Relay Sync screen has"}}}""",
                    ),
                ),
                HostTool(
                    RESUME_SYNC,
                    "Goes on with the relay sync that was stopped, cut short or left incomplete, also before the app was last closed, from where it left off. The user approves it.",
                    schema("""{"type":"object","properties":{}}"""),
                ),
                HostTool(STOP_SYNC, "Stops the relay sync that is running. What it copied stays, and resume_relay_sync goes on from there.", schema("""{"type":"object","properties":{}}""")),
                HostTool(
                    SYNC_STATUS,
                    "Reports the relay sync's progress or result, and what went wrong: which of the user's relays refused events and the reason each gave (payment required, blocked, rate-limited), which stopped answering, " +
                        "which relays quit early or couldn't be reached, and whether an unfinished sync can be resumed.",
                    schema("""{"type":"object","properties":{}}"""),
                ),
                HostTool(
                    SEARCH_NOTES,
                    "Searches notes and articles by words, on the user's search relays and in what the app has loaded. Returns up to `limit` notes, newest first: id, author, age, kind and text (shortened). Use read_thread or get_note for more of one.",
                    schema("""{"type":"object","properties":{"query":{"type":"string"},"type":{"type":"string","enum":["all","notes","articles"],"description":"Only notes, only long-form articles, or both (the default)"},"hours":{"type":"integer","minimum":1,"description":"Only notes from the last this many hours"},$LIMIT_ARG},"required":["query"]}"""),
                ),
                HostTool(SEARCH_PEOPLE, "Finds people by name or NIP-05 address: their name, npub, NIP-05, whether the user follows them, and their bio. Profiles whose NIP-05 address its domain refuses are left out, as impersonations.", schema("""{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}""")),
                HostTool(
                    READ_PROFILE,
                    "Reads a person: their name, bio, whether the user follows them, their Lightning address, and their latest notes.",
                    schema("""{"type":"object","properties":{"user":{"type":"string","description":"npub1…, nprofile1… or hex key"},$LIMIT_ARG},"required":["user"]}"""),
                ),
                HostTool(READ_THREAD, "Reads the whole conversation a note is part of, oldest first, asking the relays for replies the app hasn't loaded.", schema("""{"type":"object","properties":{$NOTE_ARG},"required":["note"]}""")),
                HostTool(
                    READ_FEED,
                    "Reads the user's home feed (new posts from the people they follow) as the app shows it, newest first, over the last `hours` (24 by default), " +
                        "after a digest: how many notes from how many people, the top hashtags and the most-mentioned people. " +
                        "Only what the app has loaded, unless refresh=true asks the relays first.",
                    schema("""{"type":"object","properties":{"hours":{"type":"integer","minimum":1},"refresh":{"type":"boolean","description":"Ask the relays for new posts first (slower)"},$LIMIT_ARG}}"""),
                ),
                HostTool(
                    READ_ACCOUNT,
                    "Says who the user is signed in as: npub and hex key, name, NIP-05, Lightning address, how many people they follow, their relay counts, and whether the app can sign for them.",
                    schema("""{"type":"object","properties":{}}"""),
                ),
                HostTool(
                    CATCH_UP,
                    "What the user missed over the last `hours` (24 by default, 168 at most), for \"what did I miss?\": their notifications by kind " +
                        "(reactions, zaps, reposts) with who sent them, the replies and mentions themselves, and who wrote to them in private " +
                        "(names and counts only, not what they wrote). The user approves it.",
                    schema("""{"type":"object","properties":{"hours":{"type":"integer","minimum":1,"maximum":168}}}"""),
                ),
                HostTool(
                    READ_NOTIFICATIONS,
                    "Reads the user's notifications (replies, mentions, reactions, zaps, reposts) as the app shows them, newest first, over the last `hours` (24 by default).",
                    schema("""{"type":"object","properties":{"hours":{"type":"integer","minimum":1},$LIMIT_ARG}}"""),
                ),
            )

        /** A note id the tools take, as the cache's key: hex for `note1…`/`nevent1…`/hex, `kind:pubkey:d` for `naddr1…`. */
        fun idOf(text: String): String? = noteRefOf(text)?.key
    }
}
