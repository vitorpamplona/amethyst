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

import com.vitorpamplona.amethyst.cli.AmyPlatformFactories
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Identity
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.PendingLogin
import com.vitorpamplona.amethyst.cli.RelaySockets
import com.vitorpamplona.amethyst.cli.RemoteSignerException
import com.vitorpamplona.amethyst.cli.SignerClientKeys
import com.vitorpamplona.amethyst.cli.printable
import com.vitorpamplona.amethyst.cli.printableUrl
import com.vitorpamplona.amethyst.cli.secrets.IdentitySecret
import com.vitorpamplona.amethyst.commons.domain.nip46.BunkerLoginUseCase
import com.vitorpamplona.amethyst.commons.domain.nip46.SignerRelaysUnreachableException
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.TcpNoDelaySocketFactory
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import kotlinx.coroutines.CancellationException

/**
 * `amy login bunker://…`. The pubkey in the address is the REMOTE SIGNER's key, which for many signer
 * apps (Amber, Amethyst) is a transport key distinct from the user's: log in as the app does
 * ([BunkerLoginUseCase]: connect, then get_public_key) and save the account it names. A signer that
 * can't say which account it signs for fails the login: guessing would save one that is not the user's.
 *
 * Our key is stored before the signer is asked, and kept as a [PendingLogin] while it has not
 * answered: a single-use address is spent on the key that asked first.
 */
object BunkerLogin {
    /** How quartz begins the error of a refused `connect`: the signer took nothing for our key. */
    private const val CONNECT_REFUSED = "Could not connect"

    suspend fun login(
        dataDir: DataDir,
        uri: String,
        clientKey: KeyPair?,
        timeoutMs: Long,
    ): Int {
        val asked = Identity.fromBunkerUri(uri, clientKey ?: KeyPair())
        val pending =
            PendingLogin
                .load(dataDir)
                ?.takeIf { it.isFor(asked.bunker!!) && (clientKey == null || clientKey.pubKey.toHexKey() == it.clientPubkey) }
        // Another address's: replaced once this one's signer is asked, for one pending login is kept.
        val earlier = if (pending == null) PendingLogin.load(dataDir) else null
        val storedKey: IdentitySecret
        val identity: Identity
        if (pending != null) {
            System.err.println("[nip46] finishing the login this address started, with the same client key")
            storedKey = pending.secret
            identity = asked.copy(bunker = asked.bunker!!.copy(clientPrivKeyHex = dataDir.secrets.resolve(storedKey)))
        } else {
            storedKey = dataDir.storeClientKey(asked.clientKeyPair())
            identity = asked
        }
        val clientPubkey = identity.clientKeyPair().pubKey.toHexKey()
        PendingLogin.save(dataDir, PendingLogin.of(identity.bunker!!, clientPubkey, storedKey))

        val user =
            try {
                askForAccount(uri, identity.clientKeyPair(), timeoutMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignerRelaysUnreachableException) {
                // Nothing was asked in this run, so it spent nothing. An earlier one may have.
                if (pending != null) return stillPending("${e.message}.", clientPubkey)
                PendingLogin.forget(dataDir, storedKey, earlier)
                return Output.error("signer_error", "${e.message}; nothing was saved")
            } catch (e: SignerExceptions.ManuallyUnauthorizedException) {
                earlier?.let { PendingLogin.deleteKey(dataDir, it, keep = storedKey) }
                val refusal = "the bunker refused: ${printable(e.message, 300)}"
                // Refused after it let us in, or a key an earlier run may have paired: the address may be spent on it.
                if (pending != null || e.message?.startsWith(CONNECT_REFUSED) != true) return stillPending("$refusal.", clientPubkey)
                PendingLogin.discard(dataDir)
                return Output.error("signer_error", "$refusal; nothing was saved. It knows this client as $clientPubkey", mapOf("client_pubkey" to clientPubkey))
            } catch (e: Exception) {
                earlier?.let { PendingLogin.deleteKey(dataDir, it, keep = storedKey) }
                System.err.println("[nip46] could not resolve identity via get_public_key: ${printable(e.message, 300)}")
                return stillPending("the bunker did not say which account it signs for (get_public_key).", clientPubkey)
            }
        earlier?.let { PendingLogin.deleteKey(dataDir, it, keep = storedKey) }

        val account = identity.copy(pubKeyHex = user, npub = user.hexToByteArray().toNpub())
        dataDir.saveIdentity(account, storedKey)
        PendingLogin.clear(dataDir)
        Output.emit(
            mapOf(
                "npub" to account.npub,
                "hex" to account.pubKeyHex,
                "read_only" to false,
                "signer" to "bunker",
                "bunker_relays" to account.bunker?.relays,
                "client_pubkey" to clientPubkey,
                "data_dir" to dataDir.root.absolutePath,
            ),
        )
        return 0
    }

    private fun stillPending(
        why: String,
        clientPubkey: String,
    ) = Output.error(
        "signer_error",
        "$why The address may be spent on this client, $clientPubkey: " +
            "run the same `amy login` again to finish with it, or `amy login --discard-pending` to forget it",
        mapOf("client_pubkey" to clientPubkey, "pending_login" to true),
    )

    /**
     * The account behind [uri] for one run (`--sec bunker://…`), which saves nothing but the client key:
     * [clientKey], or the one kept for this signer ([SignerClientKeys]).
     */
    suspend fun forOneRun(
        uri: String,
        clientKey: KeyPair?,
        timeoutMs: Long,
    ): Identity {
        val signer = requireNotNull(NostrConnectURI.parseBunker(uri)) { "not a bunker:// address with the signer's key" }.remoteSignerPubKey.lowercase()
        val identity = Identity.fromBunkerUri(uri, clientKey ?: SignerClientKeys.load(DataDir.DEFAULT_ROOT, signer))
        val clientPubkey = identity.clientKeyPair().pubKey.toHexKey()
        val user =
            try {
                askForAccount(uri, identity.clientKeyPair(), timeoutMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignerRelaysUnreachableException) {
                throw RemoteSignerException(e.message ?: "the bunker's relays can't be reached", clientPubkey)
            } catch (e: Exception) {
                throw RemoteSignerException("the bunker did not say which account it signs for: ${e.message}. It knows this client as $clientPubkey", clientPubkey)
            }
        return identity.copy(pubKeyHex = user, npub = user.hexToByteArray().toNpub())
    }

    /** Pairs with the signer at [uri] as [clientKey] and asks whose key it holds. */
    private suspend fun askForAccount(
        uri: String,
        clientKey: KeyPair,
        timeoutMs: Long,
    ): HexKey {
        val http = RelaySockets.over(LocalOnly.httpClientBuilder().socketFactory(TcpNoDelaySocketFactory).build())
        val client = RelaySockets.traced(NostrClient(websocketBuilder = BasicOkHttpWebSocket.Builder { http }))
        try {
            client.connect()
            val result =
                BunkerLoginUseCase.execute(
                    bunkerUri = uri,
                    ephemeralSigner = NostrSignerInternal(clientKey),
                    client = client,
                    clientMetadata = AmyPlatformFactories.CLIENT_METADATA,
                    onAuthUrl = { url -> System.err.println("[nip46] authorize this request in a browser, then it will continue:\n  ${printableUrl(url)}") },
                    answerTimeoutMs = timeoutMs,
                )
            result.signer.closeSubscription()
            return result.pubKeyHex.lowercase()
        } finally {
            client.close()
        }
    }
}
