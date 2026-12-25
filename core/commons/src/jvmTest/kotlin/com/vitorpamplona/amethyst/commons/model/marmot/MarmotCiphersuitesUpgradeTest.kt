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
package com.vitorpamplona.amethyst.commons.model.marmot

import com.vitorpamplona.amethyst.commons.marmot.EncryptedKeyPackageBundleStore
import com.vitorpamplona.amethyst.commons.marmot.EncryptedMlsGroupStateStore
import com.vitorpamplona.amethyst.commons.model.preferences.SecretEncryption
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.client.MarmotPublisher
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageSlots
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageUtils
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.io.encoding.Base64

/**
 * The app runs the post-quantum `0x0020` beside `0x0001` by default ([MarmotCiphersuites.DEFAULT]).
 * An account whose KeyPackages a classical-only release minted keeps working, and its next
 * KeyPackage pass (the one `AccountMarmotActions.ensureMarmotKeyPackagePublished` runs at start)
 * replaces the primary, now listing `0x0020`, and fills the `0x0020` slot derived from it.
 */
class MarmotCiphersuitesUpgradeTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val signer = NostrSignerInternal(KeyPair())
    private val accepting = MarmotPublisher { _, _ -> true }

    private fun manager(
        dir: File,
        encryption: SecretEncryption,
        suites: List<Int>,
    ) = MarmotManager(
        signer,
        EncryptedMlsGroupStateStore(dir.toOkioPath(), encryption),
        null,
        EncryptedKeyPackageBundleStore(dir.toOkioPath(), encryption),
        publisher = accepting,
    ).also { it.supportedCiphersuites = suites }

    @Test
    fun theDefaultRunsBothSuites() {
        assertEquals(listOf(0x0001, 0x0020), MarmotCiphersuites.DEFAULT)
    }

    @Test
    fun aChatWithLinkedDevicesStartsOnThePostQuantumSuiteAndOneAloneOnTheClassical() {
        assertEquals(MlsCiphersuite.PQ, MarmotCiphersuites.founding(MarmotCiphersuites.DEFAULT, alone = false))
        // Founded alone, before anyone is invited: an invitee on a classical-only app can still join.
        assertEquals(MlsCiphersuite.DEFAULT, MarmotCiphersuites.founding(MarmotCiphersuites.DEFAULT, alone = true))
        assertEquals(MlsCiphersuite.DEFAULT, MarmotCiphersuites.founding(MarmotCiphersuites.CLASSICAL_ONLY, alone = false))
    }

    @Test
    fun aClassicalOnlyAccountFillsItsPostQuantumSlotOnTheNextPass() =
        runTest {
            val dir = folder.newFolder("account")
            val encryption = SecretEncryption(File(folder.root, "secret.key"))

            // A release that ran 0x0001 alone published one KeyPackage, in its primary slot.
            val classical = manager(dir, encryption, MarmotCiphersuites.CLASSICAL_ONLY)
            val primary = classical.generateKeyPackageEvent(relays = emptyList())
            assertEquals("0x0001", primary.mlsCiphersuite())
            assertTrue("nothing to replace while 0x0001 is all it runs", classical.replaceStaleKeyPackages(emptyList()).isEmpty())

            // The next start runs the default and restores what the old one stored.
            val upgraded = manager(dir, encryption, MarmotCiphersuites.DEFAULT)
            upgraded.restoreAll()
            assertTrue(upgraded.hasActiveKeyPackages())
            val replaced = upgraded.replaceStaleKeyPackages(emptyList())

            assertEquals(listOf("0x0001", "0x0020"), replaced.map { it.mlsCiphersuite() })
            assertEquals("the primary is replaced in its own slot", primary.dTag(), replaced[0].dTag())
            val primaryLeaf = KeyPackageUtils.decodeKeyPackage(Base64.decode(replaced[0].content)).leafNode
            assertTrue("the new primary lists 0x0020", MlsCiphersuite.PQ.id in primaryLeaf.capabilities.ciphersuites)
            assertEquals(
                "the 0x0020 KeyPackage sits in the slot derived from the primary",
                KeyPackageSlots.deriveSuiteSlotHex(primary.dTag(), MlsCiphersuite.PQ.id),
                replaced[1].dTag(),
            )

            // Done once: a later start finds nothing stale.
            val again = manager(dir, encryption, MarmotCiphersuites.DEFAULT)
            again.restoreAll()
            assertTrue(again.replaceStaleKeyPackages(emptyList()).isEmpty())
        }
}
