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
import com.vitorpamplona.amethyst.commons.domain.nip46.NostrConnectLoginUseCase
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** `--perms` binds every client of that run, whatever an earlier run trusted it with. */
class BunkerGateTest {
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
}
