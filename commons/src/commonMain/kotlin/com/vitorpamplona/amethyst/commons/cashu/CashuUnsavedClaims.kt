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
package com.vitorpamplona.amethyst.commons.cashu

import com.vitorpamplona.amethyst.commons.cashu.ops.normalizeMintUrl
import com.vitorpamplona.amethyst.commons.service.http.MintNotReachedException
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpException
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Ecash a mint may have signed for this wallet that is in no wallet event. */
@Serializable
data class CashuUnsavedClaim(
    val mint: String,
    /** The most that can be missing; null when nothing says how much. */
    val amount: Long?,
    /** What was asked: `nutzap`, `token`, `mint_quote`, `send_token`, `send_nutzap`, `melt` or `migrate`. */
    val kind: String,
)

/**
 * Durable storage of the claims, by id. A store that can't be read or written throws: it must never
 * read as "nothing is owed".
 */
interface CashuUnsavedClaimStore {
    suspend fun unsavedClaims(): Map<String, CashuUnsavedClaim>

    /** Replaces them with what [edit] makes of them, in one step. Persists before returning. */
    suspend fun editUnsavedClaims(edit: (Map<String, CashuUnsavedClaim>) -> Map<String, CashuUnsavedClaim>)
}

/** The store of a host that never changes the wallet's key. */
object NoCashuUnsavedClaimStore : CashuUnsavedClaimStore {
    override suspend fun unsavedClaims(): Map<String, CashuUnsavedClaim> = emptyMap()

    override suspend fun editUnsavedClaims(edit: (Map<String, CashuUnsavedClaim>) -> Map<String, CashuUnsavedClaim>) = Unit
}

/**
 * Notes what is at stake each time a mint is asked to sign, until the new proofs are saved. Between
 * the two, only the wallet's seed gets them back, and the seed is derived from the wallet's key: so
 * the key must not change or be deleted while [all] names a claim ([changeKey]).
 *
 * A claim is written right before the request leaves and dropped once it is known to be saved or never
 * made, so an app that is killed, or loses the mint's answer, leaves it behind for a restore
 * ([restoring]) to settle.
 */
class CashuUnsavedClaims(
    private val store: CashuUnsavedClaimStore,
) {
    private val gate = Mutex()

    /** Claims whose request is under way in this process. */
    private val underWay = HashSet<String>()
    private var keyChanges = 0

    /** By mint, the tokens asked for in this process that ended without saying what became of their ecash. */
    private val unansweredTokens = HashMap<String, Int>()

    /** How often a token was asked of [mint] and may have been made without reaching the wallet. It only grows, and starts at 0 with the app. */
    suspend fun unansweredTokens(mint: String): Int = gate.withLock { unansweredTokens[normalizeMintUrl(mint)] ?: 0 }

    suspend fun all(): Map<String, CashuUnsavedClaim> = store.unsavedClaims()

    suspend fun drop(ids: Collection<String>) {
        if (all().keys.any { it in ids }) store.editUnsavedClaims { it - ids.toSet() }
    }

    /**
     * Runs [change], which gives up or replaces the wallet's key, unless a claim still needs it: then
     * throws what [refusal] makes of the claims. No request that signs starts in between, and one
     * prepared under the old key is stopped before it is sent.
     */
    suspend fun <T> changeKey(
        refusal: (Collection<CashuUnsavedClaim>) -> Exception,
        change: suspend () -> T,
    ): T =
        gate.withLock {
            val owed = all().values
            if (owed.isNotEmpty()) throw refusal(owed)
            try {
                change()
            } finally {
                keyChanges++
            }
        }

    /**
     * Runs [scan] of what [mint] signed for the wallet's seed. When it says it missed nothing, the
     * claims noted at that mint before it are settled: whatever the mint signed for them is saved now.
     */
    suspend fun <T> restoring(
        mint: String,
        missedNothing: (T) -> Boolean,
        scan: suspend () -> T,
    ): T {
        val before = gate.withLock { all().filter { (id, claim) -> id !in underWay && normalizeMintUrl(claim.mint) == normalizeMintUrl(mint) }.keys }
        val outcome = scan()
        if (missedNothing(outcome)) drop(before)
        return outcome
    }

    /** Runs [block], whose [stake] is noted from its first signing request on until it ends saved or never made. */
    suspend fun <T> track(block: suspend () -> T): T {
        val attempt = Attempt(emptyMap())
        return attempt.asking(block).also { attempt.close(null) }
    }

    /** Says what the running [track] has at stake. Before its first signing request. */
    suspend fun stake(
        id: String,
        claim: CashuUnsavedClaim,
    ) {
        currentCoroutineContext()[AttemptKey]?.claims?.put(id, claim)
    }

    /** Says that, should the running [track] fail, [sats] are what only the seed gets back: 0 for nothing. */
    suspend fun leaves(sats: Long) {
        currentCoroutineContext()[AttemptKey]?.left = sats
    }

    /** One operation at a mint: in the coroutine context, so that the transport can tell when it asks. */
    inner class Attempt(
        claims: Map<String, CashuUnsavedClaim>,
    ) : AbstractCoroutineContextElement(AttemptKey) {
        internal val claims = HashMap(claims)
        internal var left: Long? = null
        private val preparedUnder = keyChanges

        /** The claims this attempt was the first to note, once it has asked the mint. */
        private var new: Set<String>? = null

        /** Runs [block], which asks the mint; closes this when it throws. */
        suspend fun <T> asking(block: suspend () -> T): T =
            try {
                withContext(this) { block() }
            } catch (e: Throwable) {
                close(e)
                throw e
            }

        internal suspend fun note() =
            gate.withLock {
                check(preparedUnder == keyChanges) { "The wallet's key changed meanwhile; nothing was sent. Try again" }
                if (new != null || claims.isEmpty()) return@withLock
                val before = all().keys
                store.editUnsavedClaims { claims + it }
                underWay += claims.keys
                new = claims.keys - before
            }

        /** Ended, saved unless [error]. One noted before may have gone through then, whatever the mint says of it now. */
        suspend fun close(error: Throwable?) {
            val new = new ?: return
            withContext(NonCancellable) {
                gate.withLock {
                    underWay -= claims.keys
                    val isUnanswered = error != null && left != 0L && (left != null || !error.saysNothingWasMade())
                    if (isUnanswered) {
                        claims.values.filter { it.kind == SEND_TOKEN }.forEach {
                            val mint = normalizeMintUrl(it.mint)
                            unansweredTokens[mint] = (unansweredTokens[mint] ?: 0) + 1
                        }
                    }
                    runCatchingCancellable {
                        val left = left
                        when {
                            error == null || left == 0L -> drop(claims.keys)
                            left != null -> store.editUnsavedClaims { it + claims.mapValues { (_, claim) -> claim.copy(amount = left) } }
                            error.saysNothingWasMade() -> drop(new)
                        }
                    }.onFailure { Log.w("CashuUnsavedClaims", "Could not settle the note of a claim; restoring from that mint does", it) }
                }
            }
        }
    }

    companion object {
        /** The [CashuUnsavedClaim.kind] of ecash taken out as a token. */
        const val SEND_TOKEN = "send_token"

        private val SIGNING_PATHS = listOf("/v1/swap", "/v1/mint/bolt11", "/v1/melt/bolt11")
    }

    /** [transport], which notes what is at stake before a request that makes the mint sign leaves. */
    fun noting(transport: MintHttpTransport): MintHttpTransport =
        object : MintHttpTransport {
            override suspend fun get(url: String): MintHttpResponse = transport.get(url)

            override suspend fun postJson(
                url: String,
                json: String,
            ): MintHttpResponse {
                if (SIGNING_PATHS.any { url.endsWith(it) }) currentCoroutineContext()[AttemptKey]?.note()
                return transport.postJson(url, json)
            }
        }
}

private object AttemptKey : CoroutineContext.Key<CashuUnsavedClaims.Attempt>

/** The mint refused the request, or it never left. A 408 or 499 is a proxy giving up on a mint that may go on. */
private fun Throwable.saysNothingWasMade(): Boolean =
    when (this) {
        is MintHttpException -> httpStatus in 400..499 && httpStatus != 408 && httpStatus != 499
        is MintNotReachedException -> true
        else -> false
    }
