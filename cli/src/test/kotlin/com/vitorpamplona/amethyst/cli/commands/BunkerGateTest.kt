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
import com.vitorpamplona.amethyst.cli.BunkerRig
import com.vitorpamplona.amethyst.cli.amy
import com.vitorpamplona.amethyst.cli.withSharedAmyHome
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46RunGate
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppConnectResult
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.amethyst.commons.connectedApps.signers.InMemoryNostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerPermissionLedger
import com.vitorpamplona.amethyst.commons.domain.nip46.NostrConnectLoginUseCase
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** What `amy bunker`'s gate flags let a client do, and the words that must not start a signer. */
class BunkerGateTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val client = "c".repeat(64)

    private fun sign(kind: Int) = BunkerRequestSign("1", EventTemplate<Event>(createdAt = 1L, kind = kind, tags = emptyArray(), content = "x"))

    private fun gate(vararg argv: String) = SignerGate.fromArgs(Args(arrayOf(*argv)), "bunker")

    /** The authorizer the account wires, over a ledger where an earlier run gave [client] [stored]. */
    private suspend fun authorizer(
        stored: AppSignerPolicy,
        vararg argv: String,
    ): Nip46PermissionAuthorizer {
        val gate = gate(*argv)
        val consent = SignerGateConsent().also { it.gate = gate }
        val ledger = NostrSignerPermissionLedger(InMemoryNostrSignerPermissionStore())
        ledger.setPolicy(Nip46PermissionAuthorizer.coordinateFor(signer.pubKey, client), stored)
        return Nip46PermissionAuthorizer(
            ledger,
            signerPubKey = signer.pubKey,
            validateSecret = { _, _ -> true },
            opConsent = { coordinate, key, op, request -> consent.requestOp(coordinate, key, op, request, signer) },
            runGate = if (gate.decidesEveryOp) Nip46RunGate { who, request -> gate.allows(who, request) } else null,
        )
    }

    @Test
    fun permsGateAClientAnEarlierUngatedRunTrusted() =
        runBlocking {
            val gated = authorizer(AppSignerPolicy.FULL_TRUST, "--perms", "sign_event:22242")
            assertFalse(gated.authorize(client, sign(1)))
            assertTrue(gated.authorize(client, sign(22242)))

            assertTrue(authorizer(AppSignerPolicy.FULL_TRUST).authorize(client, sign(1)), "ungated approves everything")
            assertTrue(authorizer(AppSignerPolicy.PARANOID).authorize(client, sign(1)))
        }

    @Test
    fun trustRunsByWhatIsStored() =
        runBlocking {
            assertTrue(authorizer(AppSignerPolicy.FULL_TRUST, "--trust", "paranoid").authorize(client, sign(0)))
            val reasonable = authorizer(AppSignerPolicy.REASONABLE, "--trust", "full")
            assertTrue(reasonable.authorize(client, sign(1)))
            assertFalse(reasonable.authorize(client, sign(0)), "a profile edit asks, and nobody is there to answer")

            val answer = SignerGateConsent().also { it.gate = gate("--trust", "reasonable") }.requestNostrConnectConsent("c", "app", null, null, listOf(NostrSignerOp.SignKind(0)))
            assertEquals(AppConnectResult.Connected(AppSignerPolicy.REASONABLE, grantsRequestedOps = false), assertIs<AppConnectResult.Connected>(answer))
        }

    @Test
    fun badGatesAreRefused() {
        for (argv in listOf(arrayOf("--perms"), arrayOf("--perms", ""), arrayOf("--trust", "most"), arrayOf("--trust", "full", "--perms", "encrypt"))) {
            val _ = assertFailsWith<IllegalArgumentException>(argv.joinToString(" ")) { gate(*argv) }
        }
    }

    @Test
    fun operationsAreParsedOrRefused() {
        assertEquals(listOf(NostrSignerOp.SignKind(1), NostrSignerOp.Encrypt, NostrSignerOp.DecryptFrom(client)), BunkerAppCommands.parseOps("sign_event:1, encrypt,decrypt:$client"))
        for (bad in listOf("sign_event", "sign_event:x", "", "encrypt,", "decrypt:bob", "decrypt:ab", "zap")) {
            val _ = assertFailsWith<IllegalArgumentException>(bad) { BunkerAppCommands.parseOps(bad) }
        }
    }

    @Test
    fun anUnknownWordNeverStartsASigner() {
        for (argv in listOf(
            arrayOf("bunker", "list"),
            arrayOf("bunker", "--timeout", "1", "list"),
            arrayOf("bunker", "--perms", "--timeout", "1"),
            arrayOf("bunker", "connect"),
            arrayOf("bunker", "forget"),
            arrayOf("bunker", "renew-secret", "extra"),
            arrayOf("bunker", "trust", client),
            arrayOf("bunker", "trust", client, "most"),
            arrayOf("bunker", "allow", client, "sign_event"),
            arrayOf("bunker", "allow", client, "encrypt", "--for", "soon"),
            arrayOf("bunker", "deny", client, "encrypt", "decrypt"),
            arrayOf("bunker", "apps", "extra"),
            arrayOf("signer", "list"),
            arrayOf("signer", "--timeout", "1", "list"),
            arrayOf("signer", "--perms", "", "--timeout", "1"),
            arrayOf("signer", "logout"),
        )) {
            val r = withSharedAmyHome { amy(*argv) }
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stdout}${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), r.stderr)
        }
    }

    // `--perms` binds every client of that run, whatever an earlier run trusted it with.

    @Test
    fun aClientPairedInAnOpenRunIsHeldToTheNextRunsPerms() =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val open = rig.start("bunker", "--relay", relay)
            val app = rig.app(open.json()["bunker_uri"].asText())
            runBlocking(Dispatchers.Default) {
                withTimeout(20_000) { app.connect() }
                assertEquals(1, rig.sign(app, 1).kind)
                open.interrupt()

                rig.start("bunker", "--relay", relay, "--perms", "sign_event:22242").json()
                val refused = assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { rig.sign(app, 1) }
                assertEquals("Could not sign: Remote signer returned an error: unauthorized", refused.message)
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { withTimeout(20_000) { app.nip44Encrypt("x", app.remotePubkey) } }
                assertEquals(22242, rig.sign(app, 22242).kind)
            }
        }

    /** `nostrconnect://` also stores an ALLOW for each permission the app asked for. */
    @Test
    fun theOpsAnAppAskedForAreHeldToTheNextRunsPerms() =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val code = NostrConnectLoginUseCase.generateUri(KeyPair(), listOf(relay), BunkerClientMetadata(name = "App"), perms = "sign_event:1,nip44_encrypt")
            runBlocking(Dispatchers.Default) {
                val login = async { NostrConnectLoginUseCase.awaitAndLogin(code, rig.client) }
                delay(1_000)
                val open = rig.start("bunker", "connect", code.uri)
                val app = withTimeout(60_000) { login.await() }.signer
                assertEquals(1, rig.sign(app, 1).kind)
                open.interrupt()

                rig.start("bunker", "--relay", relay, "--perms", "sign_event:22242").json()
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { rig.sign(app, 1) }
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { withTimeout(20_000) { app.nip44Encrypt("x", app.remotePubkey) } }
                assertEquals(22242, rig.sign(app, 22242).kind)
                app.closeSubscription()
            }
        }

    /** Trust and overrides are edited in the running bunker, and hold from the app's next request. */
    @Test
    fun aRunningBunkerTakesTrustAndOverridesAtOnce() =
        BunkerRig().use { rig ->
            rig.run("init")
            val open = rig.start("bunker", "--relay", rig.relay(), "--trust", "reasonable")
            val app = rig.app(open.json()["bunker_uri"].asText())
            val client = app.signer.pubKey
            runBlocking(Dispatchers.Default) {
                withTimeout(20_000) { app.connect() }
                assertEquals(1, rig.sign(app, 1).kind)
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { rig.sign(app, 0) }

                val allowed = rig.run("bunker", "allow", client.take(8), "sign_event:0", "--for", "600")
                assertEquals("reasonable", allowed["trust"].asText())
                assertEquals("sign_event:0", allowed["overrides"][0]["op"].asText())
                assertEquals(0, rig.sign(app, 0).kind)

                rig.run("bunker", "deny", client, "sign_event:1")
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { rig.sign(app, 1) }
                assertEquals("full", rig.run("bunker", "trust", client, "full")["trust"].asText())
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { rig.sign(app, 1) }
                assertEquals(0, rig.run("bunker", "reset", client)["overrides"].size())
                assertEquals(1, rig.sign(app, 1).kind)
            }
        }

    /** The address printed ahead is the one the next bunker serves. */
    @Test
    fun theOfflineAddressIsTheOneServedLater() =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val ahead = rig.run("bunker", "uri", "--offline", "--relay", relay)["bunker_uri"].asText()
            assertEquals(ahead, rig.start("bunker", relay).json()["bunker_uri"].asText())
        }
}
