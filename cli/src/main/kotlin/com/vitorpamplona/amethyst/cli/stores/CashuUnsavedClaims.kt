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
package com.vitorpamplona.amethyst.cli.stores

import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.amethyst.commons.cashu.ops.normalizeMintUrl
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpException
import kotlinx.serialization.Serializable
import java.io.File
import java.net.ConnectException
import java.net.UnknownHostException

/**
 * Ecash claims a mint may have carried out without their new proofs reaching the wallet, in
 * `~/.amy/<account>/cashu-unsaved.json`. Only the wallet's seed, which is its key, gets such proofs
 * back, so the key must not change while [all] names one; `maintenance restore` settles them.
 *
 * A claim is written before the mint hears of it and dropped once it is known to be saved or not
 * made, so a run that is killed, or loses the mint's answer, leaves it behind. Every caller holds the
 * account's `cashu.lock`. A file that can't be read throws: it must not read as "nothing is owed".
 */
class CashuUnsavedClaims(
    private val file: File,
) {
    /** [kind] is `nutzap`, `token` or `mint_quote`. */
    @Serializable
    data class Claim(
        val mint: String,
        val amount: Long?,
        val kind: String,
    )

    @Serializable
    private data class Persisted(
        /** By the id of the nutzap or kind:7374, or a token hash. */
        val claims: Map<String, Claim> = emptyMap(),
    )

    fun all(): Map<String, Claim> =
        if (!file.exists()) {
            emptyMap()
        } else {
            try {
                CliJson.files.decodeFromString<Persisted>(file.readText()).claims
            } catch (e: Exception) {
                throw IllegalStateException("could not read $file, which lists ecash not saved yet", e)
            }
        }

    private fun save(claims: Map<String, Claim>) {
        if (claims != all()) SecureFileIO.writeTextAtomic(file, CliJson.files.encodeToString(Persisted(claims)))
    }

    /** Notes [claims] ahead of asking the mint; returns the ids that were not noted before. */
    fun begin(claims: Map<String, Claim>): Set<String> {
        val before = all()
        save(claims + before)
        return claims.keys - before.keys
    }

    fun put(claims: Map<String, Claim>) = save(all() + claims)

    fun drop(ids: Collection<String>) = save(all() - ids.toSet())

    /** The seed was scanned at [mint]: whatever it signed for this wallet is in it now. */
    fun restored(mint: String) = save(all().filterValues { normalizeMintUrl(it.mint) != normalizeMintUrl(mint) })

    /** Runs [block], the claim [id], leaving it noted unless it ended saved or certainly not made. */
    suspend fun <T> track(
        id: String,
        claim: Claim,
        block: suspend () -> T,
    ): T {
        val new = begin(mapOf(id to claim)).isNotEmpty()
        val result =
            try {
                block()
            } catch (e: Exception) {
                // One noted before may have gone through then, whatever the mint says of it now.
                if (new && notMade(e)) drop(listOf(id))
                throw e
            }
        drop(listOf(id))
        return result
    }

    companion object {
        /** Whether [e] says the mint did nothing: it refused the claim, or the claim never left. */
        fun notMade(e: Throwable): Boolean =
            when (e) {
                is MintHttpException -> e.httpStatus in 400..499 && e.httpStatus != 408
                is IllegalArgumentException, is ConnectException, is UnknownHostException -> true
                else -> false
            }
    }
}
