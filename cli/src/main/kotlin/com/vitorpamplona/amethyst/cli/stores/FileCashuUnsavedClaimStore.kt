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
import com.vitorpamplona.amethyst.cli.readStoredOrNull
import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaim
import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaimStore
import kotlinx.serialization.Serializable
import java.io.File

/**
 * [CashuUnsavedClaim]s in `~/.amy/<account>/cashu-unsaved.json`. The commands that have a mint sign hold
 * the account's `cashu.lock`, and so do the ones that change the wallet's key.
 */
class FileCashuUnsavedClaimStore(
    private val file: File,
) : CashuUnsavedClaimStore {
    @Serializable
    private data class Persisted(
        /** By the id of the nutzap or kind:7374, or a hash of the proofs spent. */
        val claims: Map<String, CashuUnsavedClaim> = emptyMap(),
    )

    private fun load(): Map<String, CashuUnsavedClaim> = readStoredOrNull<Persisted>(file, "the ecash your Cashu wallet has not saved yet")?.claims ?: emptyMap()

    override suspend fun unsavedClaims(): Map<String, CashuUnsavedClaim> = synchronized(this) { load() }

    override suspend fun editUnsavedClaims(edit: (Map<String, CashuUnsavedClaim>) -> Map<String, CashuUnsavedClaim>) =
        synchronized(this) {
            val before = load()
            val after = edit(before)
            if (after != before) SecureFileIO.writeTextAtomic(file, CliJson.files.encodeToString(Persisted(after)))
        }
}
