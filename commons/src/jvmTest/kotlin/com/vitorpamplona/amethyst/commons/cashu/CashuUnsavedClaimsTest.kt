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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.takingToken
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.http.MintNotReachedException
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpException
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import okio.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MemoryClaims : CashuUnsavedClaimStore {
    var claims = emptyMap<String, CashuUnsavedClaim>()

    var unreadable = false

    override suspend fun unsavedClaims() = claims.also { check(!unreadable) { "unreadable" } }

    override suspend fun editUnsavedClaims(edit: (Map<String, CashuUnsavedClaim>) -> Map<String, CashuUnsavedClaim>) {
        claims = edit(claims)
    }
}

/** What a key change is refused over: a claim is dropped only when its proofs can't be owed. */
class CashuUnsavedClaimsTest {
    private val mint = "https://mint.example"
    private val claim = CashuUnsavedClaim(mint, 4, "token")
    private val store = MemoryClaims()
    private val unsaved = CashuUnsavedClaims(store)

    /** Answers a POST with [answer]. */
    private class Mint(
        val answer: suspend () -> MintHttpResponse,
    ) : MintHttpTransport {
        override suspend fun get(url: String) = MintHttpResponse(200, "{}")

        override suspend fun postJson(
            url: String,
            json: String,
        ) = answer()
    }

    private val ok = MintHttpResponse(200, "{}")
    private val refused = MintHttpException(400, "spent", 11001, "spent")

    private suspend fun claiming(
        path: String = "/v1/swap",
        answer: suspend () -> MintHttpResponse,
    ) = unsaved.track {
        unsaved.stake("t", claim)
        unsaved.noting(Mint(answer)).postJson(mint + path, "{}")
    }

    private suspend fun changeKey(change: suspend () -> Unit = {}) = unsaved.changeKey({ IllegalStateException("owed: $it") }, change)

    @Test
    fun itIsNotedBeforeTheMintHearsOfItAndDroppedOnceSaved() =
        runTest {
            claiming {
                assertEquals(mapOf("t" to claim), store.claims)
                ok
            }
            assertTrue(store.claims.isEmpty())
        }

    @Test
    fun aRequestThatSignsNothingNotesNothing() =
        runTest {
            assertFailsWith<IOException> { claiming("/v1/checkstate") { throw IOException("gone") } }
            assertTrue(store.claims.isEmpty())
        }

    @Test
    fun onlyWhatMayHaveBeenMadeStays() =
        runTest {
            assertFailsWith<MintNotReachedException> { claiming { throw MintNotReachedException(IOException("refused")) } }
            assertFailsWith<MintHttpException> { claiming { throw refused } }
            assertTrue(store.claims.isEmpty())

            assertFailsWith<IOException> { claiming { throw IOException("no answer") } }
            assertEquals(mapOf("t" to claim), store.claims)
            // The same again: "spent" now means the first try went through.
            assertFailsWith<MintHttpException> { claiming { throw refused } }
            assertEquals(mapOf("t" to claim), store.claims)
            claiming { ok }
            assertTrue(store.claims.isEmpty())
        }

    /** A token asked of [mint], as the wallet does it. */
    private suspend fun tokenFrom(answer: suspend () -> MintHttpResponse) =
        unsaved.takingToken(mint) {
            unsaved.track {
                unsaved.stake("t", claim.copy(kind = CashuUnsavedClaims.SEND_TOKEN))
                unsaved.noting(Mint(answer)).postJson("$mint/v1/swap", "{}").body
            }
        }

    @Test
    fun anOldTokenWithoutAnAnswerSaysNothingAboutTheNextOne() =
        runTest {
            store.claims = mapOf("old" to CashuUnsavedClaim(mint, 9, CashuUnsavedClaims.SEND_TOKEN))
            assertFailsWith<UserNoticeException> { tokenFrom { throw refused } }
            assertFailsWith<UserNoticeException> { tokenFrom { throw MintNotReachedException(IOException("offline")) } }
            assertFailsWith<UserNoticeException>("it never asked the mint") { unsaved.takingToken(mint) { error("Insufficient balance") } }
            assertEquals(setOf("old"), store.claims.keys)
        }

    @Test
    fun aTokenThatMayHaveBeenMadeIsNeverCalledUnpaid() =
        runTest {
            assertFailsWith<IOException> { tokenFrom { throw IOException("no answer") } }
            // The same ecash again, with the claim of the first try still there.
            assertFailsWith<IOException> { tokenFrom { throw IOException("no answer") } }
            assertFailsWith<MintHttpException> { tokenFrom { throw MintHttpException(500, "broken", null, "broken") } }
            assertEquals("{}", tokenFrom { ok })
        }

    @Test
    fun whatIsLeftReplacesTheAmount() =
        runTest {
            suspend fun failing(left: Long) =
                assertFailsWith<IllegalStateException> {
                    unsaved.track {
                        unsaved.stake("t", claim)
                        unsaved.noting(Mint { ok }).postJson("$mint/v1/swap", "{}")
                        unsaved.leaves(left)
                        error("signer said no")
                    }
                }
            failing(3)
            assertEquals(3L, store.claims.getValue("t").amount)
            failing(0)
            assertTrue(store.claims.isEmpty())
        }

    @Test
    fun aCancelledClaimStaysAndTheKeyIsKeptUntilARestoreThatMissedNothing() =
        runTest {
            val asked = CompletableDeferred<Unit>()
            val run =
                launch {
                    claiming {
                        asked.complete(Unit)
                        awaitCancellation()
                    }
                }
            asked.await()
            // Under way: a scan that started now could have come before the mint signed.
            unsaved.restoring(mint, { true }) { }
            assertEquals(setOf("t"), store.claims.keys)
            run.cancel()
            run.join()

            var changed = false
            assertFailsWith<IllegalStateException> { changeKey { changed = true } }
            unsaved.restoring("https://other.example", { true }) { }
            unsaved.restoring(mint, { false }) { }
            assertFailsWith<IllegalStateException> { changeKey { changed = true } }
            assertEquals(false, changed)

            unsaved.restoring("$mint/", { true }) { }
            changeKey { changed = true }
            assertTrue(changed)
        }

    @Test
    fun aRequestPreparedUnderTheOldKeyIsNotSent() =
        runTest {
            val prepared = CompletableDeferred<Unit>()
            val go = CompletableDeferred<Unit>()
            var sent = false
            val run =
                async {
                    runCatching {
                        unsaved.track {
                            unsaved.stake("t", claim)
                            prepared.complete(Unit)
                            go.await()
                            unsaved
                                .noting(
                                    Mint {
                                        sent = true
                                        ok
                                    },
                                ).postJson("$mint/v1/swap", "{}")
                        }
                    }
                }
            prepared.await()
            changeKey { yield() }
            go.complete(Unit)
            assertTrue(run.await().exceptionOrNull() is IllegalStateException)
            assertEquals(false, sent)
        }
}
