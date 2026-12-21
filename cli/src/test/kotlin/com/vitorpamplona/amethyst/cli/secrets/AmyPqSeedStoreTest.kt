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

import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Identity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqIdentity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqSeedUnavailableException
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AmyPqSeedStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val key = KeyPair()
    private val pub = key.pubKey.toHexKey()

    private fun dataDir(withKey: Boolean): DataDir {
        val root = tmp.newFolder()
        val dir = DataDir(root, root.resolve("events"), "test", SecretStore.from("plaintext", null))
        if (withKey) dir.saveIdentity(Identity(key.privKey!!.toHexKey(), pub, "nsec1test", "npub1test"))
        return dir
    }

    @Test
    fun theSeedSitsInTheKeysBackendBehindAReferenceFile() =
        runBlocking {
            val dir = dataDir(withKey = true)
            val store = AmyPqSeedStore(dir)
            assertNull(store.load(pub))
            val seed = ByteArray(32) { (it * 3).toByte() }
            store.save(pub, seed)
            assertTrue(dir.pqSeedFile.exists())
            assertContentEquals(seed, store.load(pub))
            store.deleteAll()
            assertFalse(dir.pqSeedFile.exists())
            assertNull(store.load(pub))
        }

    @Test
    fun aReadOnlyAccountKeepsNoSeed() {
        val dir = dataDir(withKey = false)
        assertFailsWith<IllegalStateException> { runBlocking { AmyPqSeedStore(dir).save(pub, ByteArray(32)) } }
        assertFalse(dir.pqSeedFile.exists())
    }

    @Test
    fun anUnreadableReferenceFailsClosed() =
        runBlocking {
            val dir = dataDir(withKey = true)
            dir.marmotDir.mkdirs()
            dir.pqSeedFile.writeText("""{"type":"plaintext","privKeyHex":"abcd"}""")
            val identity = AccountPqIdentity(AmyPqSeedStore(dir), pub)
            assertFailsWith<AccountPqSeedUnavailableException> { identity.keyPair() }
            // Nothing was minted over it.
            assertContentEquals("""{"type":"plaintext","privKeyHex":"abcd"}""".encodeToByteArray(), dir.pqSeedFile.readBytes())
        }
}
