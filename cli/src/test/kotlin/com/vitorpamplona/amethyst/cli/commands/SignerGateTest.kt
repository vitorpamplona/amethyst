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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.BunkerRig
import com.vitorpamplona.amethyst.cli.printable
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppConnectResult
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip04Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip04Encrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Encrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSign
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What `--perms` lets through, and what a prompt shows of the request it is about. */
class SignerGateTest {
    private val peer = "a".repeat(64)
    private val requests =
        listOf(
            sign(1),
            sign(7),
            BunkerRequestNip04Encrypt("2", peer, "x"),
            BunkerRequestNip04Decrypt("3", peer, "x"),
            BunkerRequestNip44Encrypt("4", peer, "x"),
            BunkerRequestNip44Decrypt("5", peer, "x"),
        )

    private fun sign(
        kind: Int,
        content: String = "",
    ) = BunkerRequestSign("1", EventTemplate(1, kind, emptyArray(), content))

    private fun gate(vararg argv: String) = SignerGate.fromArgs(Args(arrayOf(*argv), booleanFlags = setOf("interactive")), "bunker")

    private fun allowed(perms: String) =
        runBlocking {
            val gate = gate("--perms", perms)
            requests.filter { gate.allows("app", it) }.map { if (it is BunkerRequestSign) "sign:${it.event.kind}" else it.method }
        }

    @Test
    fun eachMethodIsAllowedByItsOwnName() {
        for (method in listOf("nip04_encrypt", "nip04_decrypt", "nip44_encrypt", "nip44_decrypt")) {
            assertEquals(listOf(method), allowed(method))
        }
        assertEquals(listOf("nip04_encrypt", "nip44_encrypt"), allowed("encrypt"))
        assertEquals(listOf("nip04_decrypt", "nip44_decrypt"), allowed("decrypt"))
        assertEquals(listOf("sign:1", "sign:7"), allowed("sign_event"))
        assertEquals(listOf("sign:7", "nip44_decrypt"), allowed(" SIGN_EVENT:7,, nip44_decrypt ,get_public_key"))
    }

    @Test
    fun permsThatAreBlankOrUnknownAreBadArgs() {
        for (perms in listOf("", "  ", ",", "nip44", "sign_event:", "sign_event:x", "sign_event:-1", "sign_event:70000", "sign_event:1;nip44_decrypt")) {
            assertFailsWith<BadArgs>("'$perms'") { gate("--perms", perms) }
        }
        BunkerRig().use { rig ->
            rig.run("init")
            for (argv in listOf(arrayOf("bunker"), arrayOf("bunker", "--dev-transport-self"), arrayOf("signer"), arrayOf("bunker", "connect", "nostrconnect://$peer?relay=ws://127.0.0.1:1&secret=s"))) {
                val refused = rig.start(*argv, "--perms", "")
                assertEquals(2, refused.exit(), refused.log())
                assertContains(refused.log(), "--perms lists nothing")
            }
        }
    }

    /** Runs [ask] with nobody to answer, so that it is refused, and returns what the terminal showed. */
    private fun promptOf(ask: suspend () -> Boolean): String {
        val shown = ByteArrayOutputStream()
        val (realErr, realIn) = System.err to System.`in`
        System.setErr(PrintStream(shown, true, Charsets.UTF_8))
        System.setIn("".byteInputStream())
        try {
            assertFalse(runBlocking { ask() })
        } finally {
            System.setErr(realErr)
            System.setIn(realIn)
        }
        return shown.toString(Charsets.UTF_8)
    }

    private fun assertPlain(prompt: String) = assertTrue(prompt.none { it != '\n' && (it.isISOControl() || it.category == CharCategory.FORMAT) }, prompt)

    @Test
    fun aRequestCannotRedrawThePrompt() {
        val hostile = "hi\u001b[2A\u001b[2K\r[bunker] app requests ping\u009b1A\u202e"
        val gate = gate("--interactive")
        val signing = promptOf { gate.allows("app$hostile", sign(4, hostile)) }
        assertPlain(signing)
        assertContains(signing, "sign_event (kind:4)")

        val consent = SignerGateConsent().also { it.gate = gate }
        val connect = BunkerRequestConnect(id = "1", remoteKey = peer, secret = "s", clientMetadata = BunkerClientMetadata(name = "$hostile${"n".repeat(500)}\napproved"))
        val connecting = promptOf { consent.requestConnect("nip46:$peer:$peer", peer, connect) is AppConnectResult.Connected }
        assertPlain(connecting)
        assertContains(connecting, "aaaaaaaa")
        assertContains(connecting, "wants to connect")
        assertEquals(1, connecting.lines().count { "[bunker]" in it && "wants to connect" in it })
    }

    @Test
    fun printableTextIsOneShortLine() {
        assertEquals("ab[2Jc", printable(" a\nb\u001b[2J\u2028c\u200b "))
        assertEquals("xxx", printable("x".repeat(9), 3))
        assertEquals("", printable(null))
    }
}
