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
package com.vitorpamplona.amethyst.commons.routstr

import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.model.preferences.SecretEncryption
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreRoutstrPurchaseStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val account = "a".repeat(64)

    private val held =
        RoutstrPendingPurchase(
            id = "1",
            payment = RoutstrPayment.CASHU,
            purpose = RoutstrPurpose.CREATE,
            stage = RoutstrStage.KEY_UNSAVED,
            nodeRoot = "https://node.example",
            amountSats = 100,
            createdAt = 1,
            apiKey = "sk-the-key",
        )

    private fun stores() = AppPreferenceStores(rootFilesDir = { folder.root.toOkioPath() })

    private fun fileText(stores: AppPreferenceStores) =
        stores
            .file(DataStoreRoutstrPurchaseStore.FILE_NAME)
            .toFile()
            .readBytes()
            .decodeToString()

    @Test
    fun anEncryptedStoreReadsBackAndShowsNoKeyInItsFile() =
        runTest {
            val stores = stores()
            val store = DataStoreRoutstrPurchaseStore(stores, SecretEncryption())
            store.save(account, listOf(held))
            assertEquals(listOf(held), store.load(account))
            assertFalse("sk-the-key" in fileText(stores))
        }

    @Test
    fun withoutEncryptionItStaysTheJsonItWas() =
        runTest {
            val stores = stores()
            val store = DataStoreRoutstrPurchaseStore(stores)
            store.save(account, listOf(held))
            assertEquals(listOf(held), store.load(account))
            assertTrue("sk-the-key" in fileText(stores))
        }
}
