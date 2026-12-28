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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.utils.Secp256k1Instance
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files

/**
 * The key amy is to each remote signer it signs through without an account (`--sec bunker://…`), kept so
 * that the next run is the same client: a single-use address pairs one key once. One random key per
 * signer, so two signers can't tell they serve one machine. It signs nothing of the user's, but whoever
 * has it can ask the signer in amy's place: owner-only, `shared/bunker-clients/<signer>`.
 */
object SignerClientKeys {
    private const val FOLDER = "bunker-clients"

    fun fileFor(
        root: File,
        signer: HexKey,
    ) = File(root, "shared/$FOLDER/$signer")

    /** The key kept for [signer], made now if there is none. In a folder amy can't write to it lasts one run. */
    fun load(
        root: File,
        signer: HexKey,
    ): KeyPair {
        val file = fileFor(root, signer)
        read(file)?.let { return it }
        val fresh = KeyPair()
        val mine = File(file.parentFile, ".$signer-${fresh.pubKey.toHexKey().take(16)}")
        return try {
            SecureFileIO.secureMkdirs(file.parentFile)
            SecureFileIO.writeTextAtomic(mine, checkNotNull(fresh.privKey).toHexKey())
            try {
                // Never over another run's: both would then be paired with a key only one of them has.
                Files.move(mine.toPath(), file.toPath())
                fresh
            } catch (e: FileAlreadyExistsException) {
                if (!mine.delete()) System.err.println("warning: could not delete $mine")
                read(file) ?: throw e
            }
        } catch (e: IOException) {
            System.err.println("warning: could not keep the client key in $file (${e::class.simpleName}): this run is a new client to the signer")
            fresh
        }
    }

    private fun read(file: File): KeyPair? {
        if (!file.isFile) return null
        SecureFileIO.tighten(file)
        val key = file.readText().trim()
        check(HEX_KEY.matches(key) && Secp256k1Instance.isPrivateKeyValid(key.hexToByteArray())) { "$file does not hold a key: delete it to pair again as a new client" }
        return KeyPair(privKey = key.hexToByteArray())
    }

    private val HEX_KEY = Regex("^[0-9a-f]{64}$")
}
