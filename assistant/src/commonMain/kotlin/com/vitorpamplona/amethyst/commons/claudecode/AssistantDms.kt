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

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.unwrapToNote
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKeyable
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Downloads the DMs of the window from [since] to [until] (now when null), as the app's own subscriptions ask for
 * them: NIP-17 gift wraps to the user on their DM inbox relays, NIP-04 messages to the user
 * there and from the user on their home relays, each only while Settings › Messages has it on.
 * Returns the messages found, the wraps opened ([unwrapToNote], which skips what is already
 * open), with `peer` in the conversation when given. Read-only logins can't open them: none.
 */
internal suspend fun Account.downloadDms(
    since: Long,
    peer: HexKey?,
    until: Long? = null,
): List<Note> {
    if (!isWriteable()) return emptyList()
    val me = signer.pubKey
    val toggles = chatFeedToggles
    val inbox = dmRelays.flow.value
    val home = homeRelays.flow.value
    val filters = HashMap<NormalizedRelayUrl, MutableList<Filter>>()

    fun ask(
        relays: Collection<NormalizedRelayUrl>,
        filter: Filter,
    ) = relays.take(MAX_DM_RELAYS).forEach { filters.getOrPut(it) { ArrayList() }.add(filter) }
    if (toggles.isEnabled(ChatFeedType.NIP17)) {
        // A wrap's created_at is set up to two days before the message's, as the app's own filter allows for.
        ask(inbox, Filter(kinds = listOf(GiftWrapEvent.KIND), tags = mapOf("p" to listOf(me)), since = since - TimeUtils.twoDays(), until = until, limit = DM_FETCH_LIMIT))
    }
    if (toggles.isEnabled(ChatFeedType.NIP04)) {
        val toMe = Filter(kinds = listOf(EncryptedDmEvent.KIND), authors = peer?.let { listOf(it) }, tags = mapOf("p" to listOf(me)), since = since, until = until, limit = DM_FETCH_LIMIT)
        val fromMe = Filter(kinds = listOf(EncryptedDmEvent.KIND), authors = listOf(me), tags = peer?.let { mapOf("p" to listOf(it)) }, since = since, until = until, limit = DM_FETCH_LIMIT)
        ask(inbox, toMe)
        ask(home, fromMe)
    }
    if (filters.isEmpty()) return emptyList()
    // Relays answer at once: the events they send are kept under a lock.
    val events = LinkedHashMap<HexKey, Event>()
    val lock = KmpLock()
    try {
        client.fetchAllWithHooks(filters = filters, idleTimeoutMs = DM_FETCH_TIMEOUT_MS) { relay, event ->
            cache.justConsume(event, relay, wasVerified = false)
            lock.withLock { events.getOrPut(event.id) { event } }
            true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Downloading DMs failed", e)
    }
    // Each wrap takes two decryptions, a round trip each with a bunker: open them side by side, as
    // many as the signer takes. A signer app on the phone (NIP-55) gets one at a time: more would
    // stack its prompts.
    val gate =
        Semaphore(
            when (signer) {
                is NostrSignerInternal -> UNWRAP_PARALLELISM
                is NostrSignerRemote -> REMOTE_UNWRAP_PARALLELISM
                else -> 1
            },
        )
    val opened =
        coroutineScope {
            lock
                .withLock { events.values.toList() }
                .map { event ->
                    async {
                        gate.withPermit {
                            when (event) {
                                // The cache's copy of a wrap the app opened already names what is inside, so it isn't decrypted again.
                                is GiftWrapEvent -> orNullUnlessCancelled { unwrapToNote(cache.getNoteIfExists(event.id)?.event as? GiftWrapEvent ?: event, signer) }

                                else -> cache.getNoteIfExists(event.id)?.takeIf { it.event != null }
                            }
                        }
                    }
                }.awaitAll()
        }
    val found = ArrayList<Note>()
    for (note in opened) {
        if (note == null) continue
        val dm = note.event as? ChatroomKeyable ?: continue
        val at = note.createdAt() ?: 0
        if (at < since || (until != null && at > until)) continue
        if (peer != null && peer !in dm.chatroomKey(me).users) continue
        found.add(note)
    }
    return found
}

/** How many wraps the key in the app opens at once. */
private const val UNWRAP_PARALLELISM = 8

/** How many wraps a bunker (NIP-46) opens at once: each request is a relay round trip. */
private const val REMOTE_UNWRAP_PARALLELISM = 4

/**
 * A tool server's last DM download, kept for [reuseSeconds]: a read whose window it covers uses
 * its messages instead of asking the relays again, so reading a few conversations in a row
 * downloads once. Only windows that end now are kept; a page back in time always downloads.
 */
internal class DmDownloads(
    private val reuseSeconds: Long = DM_REUSE_SECONDS,
) {
    private class Last(
        val pubKey: HexKey,
        val since: Long,
        val at: Long,
        val notes: List<Note>,
    )

    private val mutex = Mutex()
    private var last: Last? = null

    /** [Account.downloadDms] of the window, from the last download when it covers it. */
    suspend fun of(
        account: Account,
        since: Long,
        peer: HexKey?,
        until: Long? = null,
    ): List<Note> {
        if (until != null) return account.downloadDms(since, peer, until)
        val me = account.signer.pubKey
        val notes =
            mutex.withLock {
                val now = TimeUtils.now()
                last?.takeIf { it.pubKey == me && it.since <= since && now - it.at < reuseSeconds }?.notes
                    ?: account.downloadDms(since, peer = null).also { last = Last(me, since, now, it) }
            }
        return notes.filter { note ->
            (note.createdAt() ?: 0) >= since && (peer == null || (note.event as? ChatroomKeyable)?.chatroomKey(me)?.users?.contains(peer) == true)
        }
    }
}

/** The words a message search looks for, lowercased: each must be in a message's text. */
internal fun searchWordsOf(query: String?): List<String> =
    query
        ?.lowercase()
        ?.split(' ', '\n', '\t')
        ?.filter { it.isNotBlank() }
        .orEmpty()

/**
 * The DMs whose text has every one of [words] (from [searchWordsOf]), newest first, at most [limit]:
 * the window from [since] is downloaded first ([downloadDms]), then every message the app holds is
 * searched here, its text decrypted as the app shows it. Muted authors are left out. Also says how
 * many messages were searched.
 */
internal suspend fun Account.searchDms(
    words: List<String>,
    peer: HexKey?,
    since: Long,
    limit: Int,
    downloaded: List<Note>? = null,
): Pair<List<Note>, Int> {
    val fresh = downloaded ?: downloadDms(since, peer)
    return withContext(Dispatchers.Default) {
        // Only the window: a search that matches nothing would otherwise decrypt the whole history.
        val candidates = LinkedHashMap<HexKey, Note>()
        chatroomList.rooms.forEach { key, room ->
            if (peer == null || peer in key.users) room.messages.forEach { if ((it.createdAt() ?: 0) >= since) candidates[it.idHex] = it }
        }
        fresh.forEach { if (it.idHex !in candidates) candidates[it.idHex] = it }
        val found = ArrayList<Note>()
        for (note in candidates.values.sortedByDescending { it.createdAt() ?: 0 }) {
            if (note.author?.let { isHidden(it) } == true) continue
            val text = decryptContent(note)?.lowercase() ?: continue
            if (words.all { it in text }) found.add(note)
            if (found.size >= limit) break
        }
        found to candidates.size
    }
}

private const val TAG = "AssistantDms"

/** How many DM relays of each kind a download asks, and how much of each it takes at most. */
private const val MAX_DM_RELAYS = 10
private const val DM_FETCH_LIMIT = 500
private const val DM_FETCH_TIMEOUT_MS = 8_000L

/** How long a DM download is reused by the next read whose window it covers. */
private const val DM_REUSE_SECONDS = 120L
