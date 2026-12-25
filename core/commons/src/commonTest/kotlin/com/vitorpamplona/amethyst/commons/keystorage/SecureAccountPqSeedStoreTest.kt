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
package com.vitorpamplona.amethyst.commons.keystorage

import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqIdentity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqSeedUnavailableException
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SecureAccountPqSeedStoreTest {
    /** Stands in for the platform keychain; [locked] makes every read fail as a locked store does. */
    private class MemorySlots : SecureAccountPqSeedStore.SecretSlots {
        val values = HashMap<String, String>()
        var locked = false
        var writes = 0

        override suspend fun save(
            alias: String,
            secretHex: String,
        ) {
            writes++
            values[alias] = secretHex
        }

        override suspend fun loadOrThrow(alias: String): String? {
            if (locked) throw SecureStorageException("locked")
            return values[alias]
        }

        override suspend fun delete(alias: String) = values.remove(alias) != null
    }

    private val owner = KeyPair().pubKey.toHexKey()

    @Test
    fun theSeedLivesUnderTheMarmotPqAliasAndRoundTrips() =
        runTest {
            val slots = MemorySlots()
            val store = SecureAccountPqSeedStore(slots)
            assertNull(store.load(owner))
            val seed = ByteArray(32) { it.toByte() }
            store.save(owner, seed)
            assertEquals(setOf("marmot-pq:$owner"), slots.values.keys)
            assertContentEquals(seed, store.load(owner))
            store.delete(owner)
            assertNull(store.load(owner))
        }

    @Test
    fun aMalformedValueThrowsInsteadOfReadingAsAbsent() =
        runTest {
            val slots = MemorySlots()
            val store = SecureAccountPqSeedStore(slots)
            slots.values[SecureAccountPqSeedStore.alias(owner)] = "abcd"
            assertFailsWith<SecureStorageException> { store.load(owner) }
            slots.values[SecureAccountPqSeedStore.alias(owner)] = "not hex"
            assertFailsWith<SecureStorageException> { store.load(owner) }
        }

    @Test
    fun aLockedStoreMintsNoSeedAndALaterReadUsesTheStoredOne() =
        runTest {
            val slots = MemorySlots()
            val stored = ByteArray(32) { 7 }
            slots.values[SecureAccountPqSeedStore.alias(owner)] = stored.toHexKey()
            slots.locked = true
            val identity = AccountPqIdentity(SecureAccountPqSeedStore(slots), owner)

            assertFailsWith<AccountPqSeedUnavailableException> { identity.keyPair() }
            assertIs<AccountPqIdentity.Status.Unavailable>(identity.status.value)
            assertEquals(0, slots.writes, "no seed is written over one the store could not read")
            assertEquals(stored.toHexKey(), slots.values[SecureAccountPqSeedStore.alias(owner)])

            slots.locked = false
            val active = identity.keyPair()
            assertIs<AccountPqIdentity.Status.Active>(identity.status.value)
            assertContentEquals(AccountPqIdentity(SecureAccountPqSeedStore(slots), owner).keyPair().publicKey, active.publicKey)
            assertEquals(0, slots.writes)
        }

    @Test
    fun aConfirmedAbsentSeedIsGeneratedOnceAndKept() =
        runTest {
            val slots = MemorySlots()
            val identity = AccountPqIdentity(SecureAccountPqSeedStore(slots), owner)
            val first = identity.keyPair()
            assertEquals(1, slots.writes)
            val status = assertIs<AccountPqIdentity.Status.Active>(identity.status.value)
            assertTrue(status.generatedNow)
            // Another run reads the same seed back.
            val again = AccountPqIdentity(SecureAccountPqSeedStore(slots), owner).keyPair()
            assertContentEquals(first.publicKey, again.publicKey)
            assertEquals(1, slots.writes)
        }
}
