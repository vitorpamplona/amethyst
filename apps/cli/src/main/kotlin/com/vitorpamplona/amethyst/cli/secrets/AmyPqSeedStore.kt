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
package com.vitorpamplona.amethyst.cli.secrets

import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqSeedStore
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArrayOrNull
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * amy's [AccountPqSeedStore]: the account's 32-byte ML-DSA-44 seed kept in the same [SecretStore]
 * backend as its key (OS keychain under the name `marmot-pq:<pubkey hex>`, a NIP-49 blob, or plaintext),
 * with [DataDir.pqSeedFile] holding only the reference, as `identity.json` does for the key.
 *
 * Fail closed: no reference file is the one "no seed" answer; a reference whose backend cannot
 * resolve it (a denied keychain prompt, a wrong passphrase) throws, so no seed is minted over it.
 */
class AmyPqSeedStore(
    private val dataDir: DataDir,
) : AccountPqSeedStore {
    override suspend fun load(account: HexKey): ByteArray? =
        withContext(Dispatchers.IO) {
            val file = dataDir.pqSeedFile
            if (!file.exists()) return@withContext null
            val reference = CliJson.sparseFiles.decodeFromString<IdentitySecret>(file.readText())
            val seed = dataDir.secrets.resolve(reference).hexToByteArrayOrNull()
            check(seed != null && seed.size == SEED_SIZE) { "the stored post-quantum seed is not $SEED_SIZE bytes" }
            seed
        }

    override suspend fun save(
        account: HexKey,
        seed: ByteArray,
    ) = withContext(Dispatchers.IO) {
        val like = checkNotNull(dataDir.loadIdentityFileOrNull()?.secret) { "a read-only account keeps no post-quantum seed" }
        val reference = dataDir.secrets.storeLike(like, ALIAS_PREFIX + account.lowercase(), seed.toHexKey())
        SecureFileIO.secureMkdirs(dataDir.marmotDir)
        SecureFileIO.writeTextAtomic(dataDir.pqSeedFile, CliJson.sparseFiles.encodeToString(IdentitySecret.serializer(), reference))
    }

    override suspend fun delete(account: HexKey) = withContext(Dispatchers.IO) { deleteAll() }

    /** Forgets the seed and its reference (the account is deleted). */
    fun deleteAll() {
        val file = dataDir.pqSeedFile
        if (!file.exists()) return
        try {
            dataDir.secrets.delete(CliJson.sparseFiles.decodeFromString<IdentitySecret>(file.readText()))
        } catch (e: Exception) {
            Log.w("AmyPqSeedStore", "could not delete the post-quantum seed from the secret store", e)
        }
        if (!file.delete() && file.exists()) Log.w("AmyPqSeedStore") { "could not delete ${file.absolutePath}" }
    }

    companion object {
        const val ALIAS_PREFIX = "marmot-pq:"
        const val SEED_SIZE = 32
    }
}
