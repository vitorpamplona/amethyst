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

import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.rooms.isInRoom
import com.vitorpamplona.amethyst.commons.notices.NoteActionNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKeyable
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.IErrorResponseLike
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceSuccessResponse
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * What every assistant tool server shares: reading arguments, naming notes and people the way
 * the model writes them, finding a note in the cache or on the relays, one-line renderings, and
 * handing a payment to the wallet. Written once here so a fix reaches every tool.
 */

private const val TAG = "AssistantToolSupport"

// ---- arguments ----

/** A string argument; a number or a boolean given where a string goes is not one. */
fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

/** A whole-number argument, given as a number or as a string of one (`"5"`, `5.0`). */
internal fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()

/** A `true`/`false` argument, given as a boolean or as a string of one. */
internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()

/** The `limit` argument, [default] when absent, kept within 1..[max]. */
internal fun limitOf(
    arguments: JsonObject,
    default: Int,
    max: Int,
): Int = (arguments.long("limit") ?: default.toLong()).coerceIn(1, max.toLong()).toInt()

// ---- text ----

private val WHITESPACE = Regex("\\s+")

/** [text] on one line: every run of whitespace, newlines included, becomes one space. */
internal fun oneLine(text: String): String = text.replace(WHITESPACE, " ").trim()

/** [text] on one line, cut at [max] characters with an ellipsis when it was longer. */
internal fun shorten(
    text: String,
    max: Int,
): String = oneLine(text).let { if (it.length > max) it.take(max) + "…" else it }

/** `1 note`, `2 notes`: a count with its noun in the right number. [many] for irregular plurals. */
internal fun plural(
    count: Long,
    one: String,
    many: String = one + "s",
): String = "$count ${if (count == 1L) one else many}"

internal fun plural(
    count: Int,
    one: String,
    many: String = one + "s",
): String = plural(count.toLong(), one, many)

private const val HOUR = 3_600L
private const val DAY = 86_400L

/** How old something made at [createdAt] is: `5 min`, `3 h`, `2 d`. */
internal fun ageOf(
    createdAt: Long,
    now: Long = TimeUtils.now(),
): String {
    val seconds = (now - createdAt).coerceAtLeast(0)
    return when {
        seconds < HOUR -> "${seconds / 60} min"
        seconds < DAY -> "${seconds / HOUR} h"
        else -> "${seconds / DAY} d"
    }
}

/** [ageOf] as the model reads it in a list: `5 min ago`. */
internal fun agoOf(
    createdAt: Long,
    now: Long = TimeUtils.now(),
): String = ageOf(createdAt, now) + " ago"

/**
 * [block]'s value, or null when it throws. Unlike `runCatching`, a cancellation is rethrown: a
 * tool call the user stopped (or a timeout around it) must not run on as if the step failed.
 */
internal inline fun <T> orNullUnlessCancelled(block: () -> T): T? =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.d(TAG) { "A best-effort step failed: ${e.message}" }
        null
    }

// ---- people ----

/** A person the tools take, as hex: `npub1…`, `nprofile1…`, `nostr:…` or hex. Null when it names no one. */
internal fun pubkeyOf(text: String?): HexKey? =
    text
        ?.trim()
        ?.removePrefix("nostr:")
        ?.takeIf { it.isNotEmpty() }
        ?.let(::decodePublicKeyAsHexOrNull)

// ---- notes ----

/** A note a tool was given: an event id, or the address of an addressable note (`naddr1…`). */
internal sealed interface NoteRef {
    /** What the cache files it under: the hex id, or `kind:pubkey:d`. */
    val key: String

    data class Id(
        val hex: HexKey,
    ) : NoteRef {
        override val key get() = hex
    }

    class Addr(
        val address: Address,
    ) : NoteRef {
        override val key: String get() = address.toValue()

        override fun equals(other: Any?) = other is Addr && other.key == key

        override fun hashCode() = key.hashCode()

        override fun toString() = "Addr($key)"
    }
}

/**
 * The note [text] names: `note1…`, `nevent1…`, `naddr1…`, any of them after `nostr:`, a 64-char
 * hex id, or a `kind:pubkey:d` address. Null for anything else, people's keys included.
 */
internal fun noteRefOf(text: String?): NoteRef? {
    val bare = text?.trim()?.removePrefix("nostr:")?.takeIf { it.isNotEmpty() } ?: return null
    val entity =
        try {
            Nip19Parser.uriToRoute(bare)?.entity
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
    return when (entity) {
        is NAddress -> {
            NoteRef.Addr(entity.address())
        }

        is NNote -> {
            NoteRef.Id(entity.hex)
        }

        is NEvent -> {
            NoteRef.Id(entity.hex)
        }

        null -> {
            when {
                bare.length == 64 && Hex.isHex(bare) -> NoteRef.Id(bare.lowercase())
                else -> Address.parse(bare)?.let { NoteRef.Addr(it) }
            }
        }

        else -> {
            null
        }
    }
}

/** How a note is named back to the model: `naddr1…` for an addressable note, `note1…` otherwise. */
internal fun noteIdOf(note: Note): String = if (note is AddressableNote) note.toNAddr() else NNote.create(note.idHex)

/** The model-facing id of an event just signed: `note1…`. */
internal fun noteIdOf(event: Event): String = NNote.create(event.id)

/** The answer when a note argument named nothing that could be found. */
internal fun unknownNote(text: String?): HostToolResult = HostToolResult("Could not find the note ${text.orEmpty()}. Give its note1…, nevent1…, naddr1… or hex id.", isError = true)

/**
 * A private message in a feed: a NIP-17 or NIP-04 DM, or any rumor that came gift-wrapped. Feeds
 * such as the notifications hold them when the user shows messages there; reads that go to the
 * model without asking leave them out, since what they say is only for the DM tools.
 */
internal fun Note.isPrivateMessage(): Boolean = event is ChatroomKeyable || isPrivateRumor()

/** Marks a private note in a one-line rendering, so nothing public quotes or answers it. */
internal const val PRIVATE_MARK = " · PRIVATE (do not quote or reply publicly)"

/**
 * One note for the model: id, author, age, kind, the private mark, [details] (already starting
 * with ` · `), then [title] and its text on the next line, cut at [maxChars].
 */
internal fun noteLine(
    note: Note,
    maxChars: Int,
    details: String = "",
    title: String? = null,
    now: Long = TimeUtils.now(),
): String {
    val event = note.event ?: return "${noteIdOf(note)} (not loaded)"
    val private = if (note.isPrivateRumor() || note.isInRoom()) PRIVATE_MARK else ""
    return "${noteIdOf(note)} · ${note.author?.toBestDisplayName() ?: event.pubKey.take(8)} · ${agoOf(event.createdAt, now)} · kind ${event.kind}$private$details\n" +
        (title?.let { "$it — " } ?: "") + shorten(event.content, maxChars)
}

/** How long a one-off relay read waits for the line to go quiet. */
internal const val FETCH_TIMEOUT_MS = 8_000L

/** How many relays a one-off read asks at most. */
internal const val MAX_FETCH_RELAYS = 20

/** Where a one-off read looks: the user's home relays, then the default global ones, capped. */
internal fun Account.lookupRelays(): Set<NormalizedRelayUrl> = (homeRelays.flow.value + defaultGlobalRelays.flow.value).take(MAX_FETCH_RELAYS).toSet()

/**
 * Asks each relay its filters once, on a fresh subscription id, and hands what comes back to
 * the cache with the relay it came from (a NIP-29 group message is filed under its relay). A
 * failure is logged and reads as "nothing found".
 */
internal suspend fun Account.loadIntoCache(
    filters: Map<NormalizedRelayUrl, List<Filter>>,
    timeoutMs: Long = FETCH_TIMEOUT_MS,
) {
    if (filters.isEmpty()) return
    try {
        client.fetchAllWithHooks(filters = filters, idleTimeoutMs = timeoutMs) { relay, event ->
            cache.justConsume(event, relay, wasVerified = false)
            true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Reading from ${filters.size} relays failed", e)
    }
}

/** How long a read waits for the profiles of the people it names. */
internal const val NAMES_TIMEOUT_MS = 3_000L

/** At most this many profiles asked for at once. */
internal const val MAX_NAMES = 100

/** How long a person whose profile no relay gave is left out of [loadNamesOf]: each try waits. */
internal const val NAME_MISS_SECONDS = 10 * 60L

/** Who had no profile when last asked for, and when: every read would wait for them again. */
private val nameMisses = HashMap<HexKey, Long>()
private val nameMissesLock = KmpLock()

/**
 * Asks the relays, in one request, for the profiles of the authors of [notes] and of [people] that
 * the app doesn't hold yet, so what a read tells the model names them instead of giving a key.
 * Waits [NAMES_TIMEOUT_MS] at most; whoever doesn't answer keeps their key, and is not asked for
 * again for [NAME_MISS_SECONDS]. The relays are those the app's own user finder asks for the same
 * people when it draws them (the indexers, then the user's own).
 */
internal suspend fun Account.loadNamesOf(
    notes: Collection<Note>,
    people: Collection<HexKey> = emptyList(),
) {
    val now = TimeUtils.now()
    val missing =
        (notes.mapNotNull { it.author?.pubkeyHex ?: it.event?.pubKey } + people)
            .distinct()
            .filter { cache.getUserIfExists(it)?.metadataOrNull() == null }
            .let { unnamed -> nameMissesLock.withLock { unnamed.filter { (nameMisses[it] ?: 0) + NAME_MISS_SECONDS < now } } }
            .take(MAX_NAMES)
    if (missing.isEmpty()) return
    val relays = (indexerRelayList.flow.value + lookupRelays()).take(MAX_FETCH_RELAYS)
    fetchIntoCache(relays, Filter(kinds = listOf(MetadataEvent.KIND), authors = missing), NAMES_TIMEOUT_MS)
    val stillMissing = missing.filter { cache.getUserIfExists(it)?.metadataOrNull() == null }
    nameMissesLock.withLock {
        nameMisses.entries.removeAll { it.value + NAME_MISS_SECONDS < now }
        stillMissing.forEach { nameMisses[it] = now }
    }
}

/** [loadIntoCache] of one [filter] on every relay in [relays]. */
internal suspend fun Account.fetchIntoCache(
    relays: Collection<NormalizedRelayUrl>,
    filter: Filter,
    timeoutMs: Long = FETCH_TIMEOUT_MS,
) = loadIntoCache(relays.associateWith { listOf(filter) }, timeoutMs)

/** The filter that asks relays for the note [ref] names. */
internal fun filterOf(ref: NoteRef): Filter =
    when (ref) {
        is NoteRef.Id -> Filter(ids = listOf(ref.hex))
        is NoteRef.Addr -> Filter(kinds = listOf(ref.address.kind), authors = listOf(ref.address.pubKeyHex), tags = mapOf("d" to listOf(ref.address.dTag)), limit = 1)
    }

/**
 * The note [text] names as the cache holds it now, loaded or not; null when it names no note or
 * the cache has never heard of it. Creates nothing: approval cards call it for every draft call.
 */
internal fun Account.cachedNote(text: String?): Note? =
    when (val ref = noteRefOf(text)) {
        is NoteRef.Id -> cache.getNoteIfExists(ref.hex)
        is NoteRef.Addr -> cache.getAddressableNoteIfExists(ref.address)
        null -> null
    }

/**
 * The note [text] names (see [noteRefOf]), from the cache or else the relays. Null when it
 * names no note, when nothing answers, and for a note only private notes cite: asking relays
 * for it would hand them a private id.
 */
internal suspend fun Account.findNote(text: String?): Note? {
    val ref = noteRefOf(text) ?: return null
    val note = cache.checkGetOrCreateNote(ref.key) ?: return null
    if (note.event != null) return note
    if (note.isKnownOnlyPrivately()) return null
    fetchIntoCache(lookupRelays(), filterOf(ref))
    // A hex id of an addressable event is filed again under its address once it loads.
    return (cache.checkGetOrCreateNote(ref.key) ?: note).takeIf { it.event != null }
}

// ---- refusals ----

/** The refusal when the account holds only a public key: [nothing] says what didn't happen. */
internal fun readOnlyRefusal(nothing: String = "Nothing was sent."): HostToolResult = HostToolResult("This account can't sign: it was opened with a public key only. $nothing", isError = true)

/**
 * The answer to an app refusal ([UserNoticeException]): [privateRefusal] when the broadcaster
 * refused to cite a private note on a public path, otherwise the notice itself, and [nothing].
 */
internal fun noticeRefusal(
    e: UserNoticeException,
    privateRefusal: String,
    nothing: String = "Nothing was sent.",
): HostToolResult =
    if (e.notice == NoteActionNotice.CitesPrivateNote) {
        HostToolResult(privateRefusal, isError = true)
    } else {
        HostToolResult("The app refused: ${e.notice}. $nothing", isError = true)
    }

// ---- payments ----

/** How long a payment waits for the wallet to answer. */
internal const val PAYMENT_TIMEOUT_MS = 90_000L

/** How long a zap handed to the wallet waits for the wallet to refuse it. */
internal const val WALLET_REFUSAL_WINDOW_MS = 10_000L

internal const val NO_WALLET = "No wallet is connected, so nothing was paid. The user can connect one (Nostr Wallet Connect) in Settings › Zaps."

internal const val NO_ANSWER = "The wallet hasn't answered. The payment may or may not have gone through: check the wallet before trying again."

/**
 * Zaps [note] the way the zap button does and waits: until the wallet has the invoices (or
 * fails), then [WALLET_REFUSAL_WINDOW_MS] more for a refusal. Without one it answers [done],
 * followed by how long it waited.
 */
internal suspend fun BaseAccountViewModel.zapAndWait(
    note: Note,
    sats: Long,
    pollOption: Int?,
    comment: String,
    done: String,
): HostToolResult {
    val failed = CompletableDeferred<HostToolResult>()
    val handedOver = CompletableDeferred<Unit>()
    zap(
        note = note,
        amountInMillisats = sats * 1000,
        pollOption = pollOption,
        message = comment,
        onError = { title, message, _ -> failed.complete(HostToolResult("$title: $message", isError = true)) },
        // Full progress means the invoices went to the wallet, not that it paid them: a refusal
        // still comes later, on onError.
        onProgress = { if (it >= 1f) handedOver.complete(Unit) },
        onPayViaIntent = { failed.complete(HostToolResult(NO_WALLET, isError = true)) },
    )
    val early =
        try {
            withTimeout(PAYMENT_TIMEOUT_MS) {
                select<HostToolResult?> {
                    failed.onAwait { it }
                    handedOver.onAwait { null }
                }
            }
        } catch (_: TimeoutCancellationException) {
            return HostToolResult(NO_ANSWER, isError = true)
        }
    if (early != null) return early
    return withTimeoutOrNull(WALLET_REFUSAL_WINDOW_MS) { failed.await() }
        ?: HostToolResult("$done: the wallet raised no error in ${WALLET_REFUSAL_WINDOW_MS / 1000} s. It counts once the zap receipt arrives.")
}

/**
 * Pays [bolt11] from the default Nostr Wallet Connect wallet and waits for its answer: [paid]
 * on success, the wallet's own reason on a refusal, [NO_ANSWER] when it stays quiet.
 */
internal suspend fun Account.payAndWait(
    bolt11: String,
    paid: String,
): HostToolResult {
    val outcome = CompletableDeferred<HostToolResult>()
    try {
        zaps.sendZapPaymentRequestFor(
            bolt11 = bolt11,
            zappedNote = null,
            onTimeout = { outcome.complete(HostToolResult(NO_ANSWER, isError = true)) },
        ) { response ->
            outcome.complete(
                when (response) {
                    is PayInvoiceSuccessResponse -> HostToolResult(paid)
                    null -> HostToolResult(NO_ANSWER, isError = true)
                    else -> HostToolResult("The wallet refused: ${(response as? IErrorResponseLike)?.errorMessage() ?: "no reason given"}", isError = true)
                },
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Sending a payment to the wallet failed", e)
        return HostToolResult("Couldn't reach the wallet: ${e.message ?: e::class.simpleName}. Nothing was paid.", isError = true)
    }
    return try {
        withTimeout(PAYMENT_TIMEOUT_MS) { outcome.await() }
    } catch (_: TimeoutCancellationException) {
        HostToolResult(NO_ANSWER, isError = true)
    }
}
