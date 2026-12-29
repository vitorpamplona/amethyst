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

import com.vitorpamplona.amethyst.commons.model.marmot.MarmotPqIdentity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqIdentity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqSeedUnavailableException
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PasswordPqSeedStoreTest {
    /** What a browser keeps, as [PasswordKeys] answers: null for a locked entry, and a refusal to save. */
    private class Slots : PasswordPqSeedStore.PasswordSlots {
        val values = HashMap<String, String>()
        override var isUnlocked = true
        var declined = false
        var diskFails = false
        var asked = 0

        override fun has(alias: String) = alias in values

        override suspend fun askAgain() {
            asked++
            isUnlocked = true
            declined = false
        }

        override suspend fun save(
            alias: String,
            secretHex: String,
        ) {
            if (declined) throw KeyNotKeptException("not kept")
            if (!isUnlocked) throw KeyFileLockedException("locked")
            values[alias] = secretHex
            if (diskFails) throw SecureStorageException("the disk is full")
        }

        override suspend fun loadOrThrow(alias: String) = values[alias].takeIf { isUnlocked }

        override suspend fun delete(alias: String) = values.remove(alias) != null
    }

    private val keyPair = KeyPair()
    private val owner = keyPair.pubKey.toHexKey()
    private val alias = SecureAccountPqSeedStore.alias(owner)
    private val slots = Slots()
    private val store = PasswordPqSeedStore(slots)

    @Test
    fun theSeedFollowsTheAccountsOwnKey() {
        assertEquals(PqSeedState.ACCOUNT_KEY_NOT_KEPT, store.stateOf(owner, ownsKey = true))
        slots.values[keyPair.pubKey.toNpub()] = "11".repeat(32)
        assertEquals(PqSeedState.KEPT, store.stateOf(owner, ownsKey = true))
    }

    @Test
    fun aSeedLeftBehindDoesNotCountOnceTheAccountsKeyIsGone() {
        slots.values[alias] = "22".repeat(32)
        assertEquals(PqSeedState.ACCOUNT_KEY_NOT_KEPT, store.stateOf(owner, ownsKey = true))
    }

    @Test
    fun anAccountThatSignsElsewhereWaitsForTheUser() {
        assertEquals(PqSeedState.NOT_SET_UP, store.stateOf(owner, ownsKey = false))
        slots.values[alias] = "22".repeat(32)
        slots.isUnlocked = false
        assertEquals(PqSeedState.KEPT, store.stateOf(owner, ownsKey = false))
    }

    @Test
    fun aLockedSeedIsNeitherReplacedNorDeleted() =
        runTest {
            val stored = ByteArray(32) { 7 }
            slots.values[alias] = stored.toHexKey()
            slots.isUnlocked = false
            val identity = AccountPqIdentity(store, owner)

            val failure = assertFailsWith<AccountPqSeedUnavailableException> { identity.keyPair() }
            assertTrue(MarmotPqIdentity.isUsersChoice(failure))
            assertEquals(stored.toHexKey(), slots.values[alias])

            store.askAgain()
            val opened = identity.keyPair()
            assertFalse(assertIs<AccountPqIdentity.Status.Active>(identity.status.value).generatedNow)
            assertContentEquals(stored, store.load(owner))
            assertContentEquals(AccountPqIdentity(store, owner).keyPair().publicKey, opened.publicKey)
        }

    @Test
    fun nothingIsUsedWhenTheUserKeepsNothing() =
        runTest {
            slots.declined = true
            val identity = AccountPqIdentity(store, owner)
            val failure = assertFailsWith<AccountPqSeedUnavailableException> { identity.keyPair() }
            assertTrue(MarmotPqIdentity.isUsersChoice(failure))
            assertTrue(slots.values.isEmpty())
        }

    @Test
    fun aSeedThatIsNotOnDiskIsNotUsed() =
        runTest {
            slots.diskFails = true
            val identity = AccountPqIdentity(store, owner)
            val failure = assertFailsWith<AccountPqSeedUnavailableException> { identity.keyPair() }
            assertFalse(MarmotPqIdentity.isUsersChoice(failure))
            assertIs<AccountPqIdentity.Status.Unavailable>(identity.status.value)
            assertTrue(slots.values.isEmpty())
        }

    @Test
    fun logoutDeletesALockedSeed() =
        runTest {
            slots.values[alias] = "22".repeat(32)
            slots.isUnlocked = false
            store.delete(owner)
            assertTrue(slots.values.isEmpty())
        }
}
