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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.commons.model.clink.ClinkDebitWalletEntry
import kotlinx.serialization.Serializable
import java.io.File

/**
 * amy's CLINK debit pointers, `<account>/debits.json`: the app's own [ClinkDebitWalletEntry]. A
 * pointer holds no secret (the wallet authorizes this account's key), so the file is all there is.
 */
internal class DebitWalletStore(
    dataDir: DataDir,
) {
    @Serializable
    data class StoreFile(
        val debits: List<ClinkDebitWalletEntry> = emptyList(),
    )

    private val file = File(dataDir.root, "debits.json")

    fun list(): List<ClinkDebitWalletEntry> = if (file.exists()) CliJson.sparseFiles.decodeFromString(StoreFile.serializer(), file.readText()).debits else emptyList()

    /** The debit named [nameOrId], or the first one when null. */
    fun find(nameOrId: String?): ClinkDebitWalletEntry? {
        val all = list()
        if (nameOrId == null) return all.firstOrNull()
        return all.firstOrNull { it.id == nameOrId } ?: all.firstOrNull { it.name.equals(nameOrId, ignoreCase = true) }
    }

    fun add(entry: ClinkDebitWalletEntry) = save(list() + entry)

    fun remove(entry: ClinkDebitWalletEntry) = save(list().filter { it.id != entry.id })

    private fun save(debits: List<ClinkDebitWalletEntry>) = SecureFileIO.writeTextAtomic(file, CliJson.sparseFiles.encodeToString(StoreFile.serializer(), StoreFile(debits)))
}
