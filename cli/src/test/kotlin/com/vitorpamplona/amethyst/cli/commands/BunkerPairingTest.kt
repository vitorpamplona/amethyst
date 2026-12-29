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

import com.vitorpamplona.amethyst.cli.BunkerRig
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Who gets in to a running bunker, and what its log says about it. */
class BunkerPairingTest {
    private suspend fun connect(app: NostrSignerRemote) = withTimeout(20_000) { app.connect() }

    /** Every operation of [app], which never paired or no longer is, is refused. */
    private suspend fun assertRefused(app: NostrSignerRemote) {
        assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { ask(app) { sign(TimeUtils.now(), 1, emptyArray(), "hello") } }
        assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { ask(app) { nip44Encrypt("x", remotePubkey) } }
        assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { ask(app) { nip04Encrypt("x", remotePubkey) } }
    }

    private suspend fun <T> ask(
        app: NostrSignerRemote,
        request: suspend NostrSignerRemote.() -> T,
    ): T = withTimeout(20_000) { app.request() }

    /**
     * `--dev-transport-self` prints its address before it listens; a ping needs no pairing.
     *
     * Each ping gets longer than the 3 seconds quartz holds a request back for when it missed the relay's
     * EOSE, as it does on a relay already connected that answers before the app listens: with less, every
     * ping was cancelled before it was sent.
     */
    private suspend fun awaitAnswers(app: NostrSignerRemote) =
        withTimeout(30_000) {
            while (withTimeoutOrNull(5_000) { app.ping() } == null) delay(100)
        }

    /** The transport key is public on the relay, so knowing it must not be enough. */
    @Test
    fun anAppThatNeverPairedIsRefused(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            for (argv in listOf(emptyArray(), arrayOf("--perms", "sign_event,encrypt"), arrayOf("--one-time"), arrayOf("--dev-transport-self"), arrayOf("--dev-transport-self", "--perms", "sign_event,encrypt"))) {
                val bunker = rig.start("bunker", "--relay", relay, *argv)
                val address = bunker.json()["bunker_uri"].asText()
                runBlocking {
                    val stranger = rig.app(address)
                    awaitAnswers(stranger)
                    assertRefused(stranger)
                    val app = rig.app(address)
                    connect(app)
                    assertEquals(1, rig.sign(app).kind, argv.joinToString(" "))
                }
                bunker.interrupt()
            }
        }

    @Test
    fun aForgottenAppIsRefusedUntilItPairsAgain(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val address = rig.start("bunker", rig.relay()).json()["bunker_uri"].asText()
            val key = KeyPair()
            runBlocking {
                val app = rig.app(address, key)
                connect(app)
                assertEquals(1, rig.sign(app).kind)
                rig.run("bunker", "forget", key.pubKey.toNpub())
                assertRefused(app)
                connect(app)
                assertEquals(1, rig.sign(app).kind)
            }
        }

    /** The transport is stopped before the socket goes, so the next run finds everything saved. */
    @Test
    fun anInterruptedBunkerEndsPromptlyAndFreesTheAccount(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val bunker = rig.start("bunker", relay)
            bunker.json()
            val started = System.nanoTime()
            bunker.interrupt()
            assertTrue(System.nanoTime() - started < 8_000_000_000, "it did not wait out the time a stuck run gets")
            rig.start("bunker", relay).json()
        }

    @Test
    fun aOneTimeAddressPairsOneApp(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val kept = rig.start("bunker", relay).run { json()["bunker_uri"].asText().also { interrupt() } }

            val bunker = rig.start("bunker", relay, "--one-time")
            val first = bunker.json()["bunker_uri"].asText()
            assertNotEquals(kept, first)
            runBlocking {
                val paired = rig.app(first)
                connect(paired)
                assertEquals(1, rig.sign(paired).kind)

                val next = bunker.json(1)
                assertEquals("address", next["type"].asText())
                val second = next["bunker_uri"].asText()
                assertNotEquals(first, second)

                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { connect(rig.app(first)) }
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { connect(rig.app(kept)) }
                connect(rig.app(second))
                // The one that spent the first secret still has it saved, and keeps signing with it.
                connect(paired)
                assertEquals(1, rig.sign(paired).kind)
            }
            bunker.interrupt()

            // The account's own address was not touched.
            assertEquals(kept, rig.start("bunker", relay).json()["bunker_uri"].asText())
        }

    @Test
    fun twoAppsAtOnceDoNotShareAOneTimeSecret(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val address = rig.start("bunker", rig.relay(), "--one-time").json()["bunker_uri"].asText()
            val paired =
                runBlocking {
                    coroutineScope { List(4) { async { runCatching { connect(rig.app(address)) }.isSuccess } }.awaitAll() }
                }
            assertEquals(1, paired.count { it }, paired.toString())
        }

    @Test
    fun aClientKeyIsLetInForTheRunOnly(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val key = KeyPair()
            val bunker = rig.start("bunker", relay, "-k", key.pubKey.toNpub(), "--perms", "sign_event:7")
            val noSecret = bunker.json()["bunker_uri"].asText().substringBefore("&secret=")
            runBlocking {
                val app = rig.app(noSecret, key)
                connect(app)
                assertEquals(7, rig.sign(app, kind = 7).kind)
                assertFailsWith<SignerExceptions> { rig.sign(app, kind = 1) }
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { connect(rig.app(noSecret)) }
            }
            assertEquals(0, rig.run("bunker", "clients")["clients"].size())
            bunker.interrupt()

            rig.start("bunker", relay).json()
            runBlocking { assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { connect(rig.app(noSecret, key)) } }
        }

    /** A comma is part of the secret, as in nak. */
    @Test
    fun moreSecretsAreAcceptedForTheRunOnly(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val bunker = rig.start("bunker", relay, "-s", "a,b", "-s", "third")
            val address = bunker.json()["bunker_uri"].asText().substringBefore("&secret=")
            runBlocking {
                connect(rig.app("$address&secret=a%2Cb"))
                connect(rig.app("$address&secret=a%2Cb"))
                connect(rig.app("$address&secret=third"))
                for (wrong in listOf("&secret=a", "&secret=b", "&secret=", "")) {
                    assertFailsWith<SignerExceptions.ManuallyUnauthorizedException>("with \"$wrong\"") { connect(rig.app(address + wrong)) }
                }
            }
            assertFalse(bunker.log().contains("a,b"), "a secret given is not repeated")
            bunker.interrupt()
            rig.start("bunker", relay).json()
            runBlocking { assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { connect(rig.app("$address&secret=third")) } }
        }

    @Test
    fun anEmptySecretIsRefused(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            for (argv in listOf(arrayOf("-s", ""), arrayOf("--secret", ""), arrayOf("--one-time", "--secret", "x"), arrayOf("-k", "nsec1abc"))) {
                assertEquals(2, rig.start("bunker", "ws://127.0.0.1:1/", *argv).exit(), argv.joinToString(" "))
            }
        }

    @Test
    fun requestsAreLoggedWithoutThePairingSecret(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val bunker = rig.start("bunker", rig.relay(), "--log-requests", "--perms", "sign_event:7")
            val first = bunker.json()
            val key = KeyPair()
            val who = key.pubKey.toHexKey().take(8)
            runBlocking {
                val app = rig.app(first["bunker_uri"].asText(), key)
                connect(app)
                rig.sign(app, kind = 7)
                assertFailsWith<SignerExceptions> { rig.sign(app, kind = 1) }
            }
            val connect = bunker.json(1)
            assertEquals(listOf("request", "connect"), listOf(connect["type"].asText(), connect["method"].asText()))
            assertEquals("[redacted]", connect["params"][1].asText())
            assertTrue(bunker.json(2)["ok"].asBoolean())
            assertFalse(bunker.json(3)["ok"].asBoolean())
            bunker.awaitThat("the refusal's line") { bunker.stderr.any { "sign_event kind:1 from $who… -> " in it } }
            assertContains(bunker.log(), "[bunker] paired with $who…")
            assertContains(bunker.log(), "[bunker] sign_event kind:7 from $who… -> ok")
            assertFalse(bunker.stdout.drop(1).any { first["secret"].asText() in it })
        }

    @Test
    fun aPlainRunPrintsOneObject(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val bunker = rig.start("bunker", rig.relay(), "--qrcode")
            val address = bunker.json()["bunker_uri"].asText()
            runBlocking { rig.app(address).let { connect(it).also { _ -> rig.sign(it) } } }
            rig.run("bunker", "rotate")
            bunker.awaitThat("the new address") { bunker.stderr.any { "the address changed" in it } }
            assertEquals(1, bunker.stdout.size)
            assertTrue(bunker.stderr.any { '\u2588' in it }, "the QR code is on stderr")
        }

    /** The key is saved before the signer is asked, or a single-use address is spent on a key that is gone. */
    @Test
    fun aLoginThatCannotSaveItsKeyLeavesTheAddressUnused(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val address = rig.start("bunker", rig.relay(), "--one-time").json()["bunker_uri"].asText()
            // An encrypted key, and nowhere to get its passphrase from.
            val process = rig.start("login", address, account = "bob", keptIn = "ncryptsec")
            assertEquals(1, process.exit(), process.log())
            assertFalse(File(rig.home, ".amy/bob/identity.json").exists())
            rig.run("login", address, account = "carol")
        }
}
