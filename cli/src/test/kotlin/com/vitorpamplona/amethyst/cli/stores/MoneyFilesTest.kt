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

import com.vitorpamplona.amethyst.cli.AmyNwcStore
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.DebitWalletStore
import com.vitorpamplona.amethyst.cli.commands.cashu.UnsavedClaimsException
import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaim
import com.vitorpamplona.amethyst.commons.model.clink.ClinkDebitWalletEntry
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The files that hold money or the way to it: one that does not read is refused and left as it is. */
class MoneyFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun refuses(
        file: File,
        vararg calls: suspend () -> Any?,
    ) = runBlocking {
        val damaged = """{"keyset_counters":{"k":26},"claims":{"a":{"secret-of-mine"""
        file.writeText(damaged)
        for (call in calls) {
            val e = assertFailsWith<CliFailure> { call() }
            assertEquals("unreadable_file", e.code)
            assertTrue("secret-of-mine" !in e.message.orEmpty())
        }
        assertEquals(damaged, file.readText())
    }

    @Test
    fun aDamagedCounterFileIsNotOneThatStartsAtZero() {
        val file = File(tmp.root, "cashu.json")
        val store = FileCashuKeysetCounterStore(file)
        refuses(file, { store.peek("k") }, { store.reserve("k", 1) }, { store.isSettled("k") }, { store.markSettled("k") }, { store.rememberMint("m") }, { store.knownMints() })
    }

    @Test
    fun aDamagedNoteIsNotOneThatOwesNothing() {
        val store = FileCashuKeysetCounterStore(File(tmp.root, "cashu.json"))
        refuses(File(tmp.root, "cashu-unsaved.json"), { store.unsavedClaims() }, { store.editUnsavedClaims { it + ("b" to CashuUnsavedClaim("m", 1, "token")) } })
    }

    @Test
    fun theOtherWalletsAreNotForgottenEither() {
        val dir = DataDir(tmp.root, tmp.root.resolve("events"), "test", SecretStore.from("plaintext", null))
        refuses(File(tmp.root, "nwc.json"), { AmyNwcStore(dir).list() })
        refuses(File(tmp.root, "debits.json"), { DebitWalletStore(dir).add(ClinkDebitWalletEntry("i", "n", "ndebit")) })
    }

    /** `{"claims":{"<id>":{mint,amount,kind}}}`, as the first version of the file wrote it. */
    @Test
    fun theNoteKeepsItsShape() =
        runBlocking {
            val file = File(tmp.root, "cashu-unsaved.json").apply { writeText("""{"claims":{"a":{"mint":"m","amount":null,"kind":"nutzap"}}}""") }
            val store = FileCashuUnsavedClaimStore(file)
            store.editUnsavedClaims { it + ("b" to CashuUnsavedClaim("m", 3, "melt")) }
            assertEquals(mapOf("a" to CashuUnsavedClaim("m", null, "nutzap"), "b" to CashuUnsavedClaim("m", 3, "melt")), FileCashuUnsavedClaimStore(file).unsavedClaims())
        }

    @Test
    fun theRefusalSaysWhatIsAtStakeAndWhere() {
        val message = UnsavedClaimsException(listOf(CashuUnsavedClaim("https://a", 3, "token"), CashuUnsavedClaim("https://a", 4, "melt"), CashuUnsavedClaim("https://b", null, "nutzap"))).message.orEmpty()
        assertTrue("up to 7 sats at https://a" in message, message)
        assertTrue("an unknown amount at https://b" in message, message)
        assertTrue("lost for good" in message, message)
    }
}
