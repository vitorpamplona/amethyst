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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.secrets.IdentitySecret
import com.vitorpamplona.amethyst.commons.model.NwcReply
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcConnectionCheck
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.toConnectionString
import com.vitorpamplona.amethyst.commons.service.nwc.NwcNotSentException
import com.vitorpamplona.amethyst.commons.service.nwc.NwcRequestPolicy
import com.vitorpamplona.amethyst.commons.service.nwc.NwcTransport
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47Client
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcInfoEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcResponseEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.utils.Log
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * amy's NIP-47 wallets, `<account>/nwc.json`. Each connection secret sits in the same secret
 * backend as the account key (OS keychain under `nwc:<id>`, a NIP-49 blob, or plaintext), and
 * the file holds only the reference, as `identity.json` does for the key.
 */
internal class AmyNwcStore(
    private val dataDir: DataDir,
) {
    @Serializable
    data class Wallet(
        val id: String,
        val name: String,
        val pubKeyHex: String,
        val relay: String,
        val lud16: String? = null,
        val secret: IdentitySecret,
    )

    @Serializable
    data class StoreFile(
        val wallets: List<Wallet> = emptyList(),
    )

    private val file = File(dataDir.root, "nwc.json")

    fun list(): List<Wallet> = if (file.exists()) CliJson.sparseFiles.decodeFromString(StoreFile.serializer(), file.readText()).wallets else emptyList()

    /** The wallet named [nameOrId], or the first one when null. */
    fun find(nameOrId: String?): Wallet? {
        val all = list()
        if (nameOrId == null) return all.firstOrNull()
        return all.firstOrNull { it.id == nameOrId } ?: all.firstOrNull { it.name.equals(nameOrId, ignoreCase = true) }
    }

    /** Stores [uri] (with its secret) as a new wallet; null when that connection is already stored. */
    fun add(
        id: String,
        name: String,
        uri: Nip47WalletConnect.Nip47URINorm,
    ): Wallet? {
        val all = list()
        if (all.any { it.pubKeyHex == uri.pubKeyHex && it.relay == uri.relayUri.url && resolveSecret(it) == uri.secret }) return null
        val secretHex = checkNotNull(uri.secret) { "the connection string has no secret" }
        val like = dataDir.loadIdentityFileOrNull()?.secret
        val alias = ALIAS_PREFIX + id
        val reference = if (like != null) dataDir.secrets.storeLike(like, alias, secretHex) else dataDir.secrets.selectBackend().store(alias, secretHex)
        val wallet = Wallet(id, name, uri.pubKeyHex, uri.relayUri.url, uri.lud16, reference)
        save(all + wallet)
        return wallet
    }

    fun remove(wallet: Wallet) {
        dataDir.secrets.delete(wallet.secret)
        save(list().filter { it.id != wallet.id })
    }

    private fun save(wallets: List<Wallet>) {
        SecureFileIO.writeTextAtomic(file, CliJson.sparseFiles.encodeToString(StoreFile.serializer(), StoreFile(wallets)))
    }

    private fun resolveSecret(wallet: Wallet): String? =
        try {
            dataDir.secrets.resolve(wallet.secret)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w("AmyNwcStore", "could not read the secret of wallet ${wallet.id}", e)
            null
        }

    /** The wallet as the app's entry, its secret resolved from the backend. */
    fun entry(wallet: Wallet): NwcWalletEntryNorm {
        val relay = checkNotNull(RelayUrlNormalizer.normalizeOrNull(wallet.relay)) { "wallet ${wallet.name} has an invalid relay ${wallet.relay}" }
        val secret = checkNotNull(resolveSecret(wallet)) { "could not read the secret of wallet ${wallet.name}" }
        return NwcWalletEntryNorm(wallet.id, wallet.name, Nip47WalletConnect.Nip47URINorm(wallet.pubKeyHex, relay, secret, wallet.lud16))
    }

    /** A stored wallet's entry, or why it cannot be used; checked as `nwc add` checks a new one. */
    sealed interface Usable {
        data class Ok(
            val entry: NwcWalletEntryNorm,
        ) : Usable

        data class Broken(
            val message: String,
        ) : Usable
    }

    /**
     * [entry], but a wallet stored before `nwc add` checked it, edited by hand or whose secret
     * cannot be read comes back [Usable.Broken] instead of failing deep in a request.
     */
    fun usable(wallet: Wallet): Usable {
        if (RelayUrlNormalizer.normalizeOrNull(wallet.relay) == null) return Usable.Broken("stored wallet ${wallet.name} has an invalid relay ${wallet.relay}")
        if (resolveSecret(wallet) == null) return Usable.Broken("could not read the secret of stored wallet ${wallet.name}")
        val entry = entry(wallet)
        return when (val checked = NwcConnectionCheck.check(entry.uri.toConnectionString())) {
            is NwcConnectionCheck.Result.Valid -> Usable.Ok(entry)
            is NwcConnectionCheck.Result.Invalid -> Usable.Broken("stored wallet ${wallet.name}: ${checked.message}; remove it and add it again")
        }
    }

    companion object {
        const val ALIAS_PREFIX = "nwc:"
    }
}

/**
 * amy's [NwcTransport]: the request built the way the app builds it (encryption negotiated from
 * the wallet's kind:13194, NWC-06 `metadata` only when advertised; [NwcRequestPolicy]), sent to
 * the wallet's relay, and the signed kind:23195 answer to it awaited for [timeoutMs].
 */
internal class CliNwcTransport(
    private val ctx: Context,
    private val timeoutMs: Long,
) : NwcTransport {
    private val infos = HashMap<String, NwcInfoEvent?>()

    override suspend fun info(wallet: Nip47WalletConnect.Nip47URINorm): NwcInfoEvent? =
        infos.getOrPut(wallet.pubKeyHex + wallet.relayUri.url) {
            val probe = Nip47Client(wallet.pubKeyHex, wallet.relayUri, NostrSignerInternal(KeyPair()))
            ctx
                .drain(mapOf(wallet.relayUri to listOf(probe.infoFilter())), minOf(timeoutMs, INFO_TIMEOUT_MS))
                .map { it.second }
                .filterIsInstance<NwcInfoEvent>()
                .filter { it.pubKey == wallet.pubKeyHex }
                .maxByOrNull { it.createdAt }
        }

    override suspend fun send(
        wallet: Nip47WalletConnect.Nip47URINorm,
        request: Request,
    ): NwcReply {
        val secret = requireNotNull(wallet.secret) { "the wallet connection has no secret" }
        // requestResponse answers null both for "no relay to send to" and for "no reply in time";
        // only the second may still pay, so the first is told apart here, before anything is sent.
        if (ctx.dialable(setOf(wallet.relayUri)).isEmpty()) throw NwcNotSentException(notDialable(wallet))
        val info = info(wallet)
        NwcRequestPolicy.dropMetadataIfUnsupported(request, info)
        val client = Nip47Client(wallet.pubKeyHex, wallet.relayUri, NostrSignerInternal(KeyPair(secret.hexToByteArray())), NwcRequestPolicy.prefersNip44(info))
        val event = client.buildRequest(request)
        val reply =
            when (val outcome = ctx.requestOutcome(event, setOf(wallet.relayUri), client.responseFilter(event.id), timeoutMs)) {
                is RequestOutcome.Reply -> outcome.event
                is RequestOutcome.TimedOut -> return NwcReply.TimedOut
                is RequestOutcome.NotSent -> throw NwcNotSentException(notSent(wallet, outcome))
            }
        val response =
            try {
                (reply as? NwcResponseEvent)?.let { client.parseResponse(it) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
        return NwcReply.Answered(response)
    }

    companion object {
        fun notDialable(wallet: Nip47WalletConnect.Nip47URINorm) = "the wallet's relay ${wallet.relayUri.url} is blocked or not dialable here"

        fun notSent(
            wallet: Nip47WalletConnect.Nip47URINorm,
            outcome: RequestOutcome.NotSent,
        ) = outcome.acks.values
            .firstOrNull()
            ?.let { "the wallet's relay ${wallet.relayUri.url} did not take the request: ${it.message}" } ?: notDialable(wallet)

        /** As the app's `NIP44_NEGOTIATION_WAIT_MS`: the info lookup never holds a request up for long. */
        const val INFO_TIMEOUT_MS = 3_000L
    }
}
