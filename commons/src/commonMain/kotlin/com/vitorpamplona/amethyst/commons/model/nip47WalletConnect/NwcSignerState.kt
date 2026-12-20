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
package com.vitorpamplona.amethyst.commons.model.nip47WalletConnect

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.INwcSignerState
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcInfoCache
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentQueryState
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.cache.NostrWalletConnectRequestCache
import com.vitorpamplona.quartz.nip47WalletConnect.cache.NostrWalletConnectResponseCache
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcInfoEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcNotificationEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcRequestEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcResponseEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransaction
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PaymentReceivedNotification
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.nip47WalletConnect.tags.ExtensionsTag
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile

/**
 * Manages NIP-47 (Nostr Wallet Connect) related signing operations and decryption caches for a given account.
 * Holds a connection per configured wallet; the payment order picks which one pays.
 */
class NwcSignerState(
    val signer: NostrSigner,
    val nwcFilterAssembler: () -> NWCPaymentFilterAssembler,
    val cache: LocalCache,
    val scope: CoroutineScope,
    val settings: AccountSettings,
    /**
     * Shared cache of wallets' kind 13194 info events, used here to negotiate
     * encryption. Injected by [com.vitorpamplona.amethyst.commons.model.Account] (which
     * owns the relay client). Null in tests / when unavailable — requests then
     * fall back to NIP-04.
     */
    val infoCache: NwcInfoCache? = null,
) : INwcSignerState {
    /**
     * The NWC wallet NWC-only payments use: the first NWC wallet the payment order has on, or
     * null when every one is off, so a wallet the user turned off pays nothing.
     */
    val defaultWalletUri: StateFlow<Nip47WalletConnect.Nip47URINorm?> =
        settings
            .payingNwcWalletFlow()
            .map { it?.uri }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, settings.payingNwcWallet()?.uri)

    /**
     * One wallet's client key, derived once from its connection secret, and the decryption
     * caches of the requests it signs and the replies addressed to it.
     */
    class WalletConnection(
        val uri: Nip47WalletConnect.Nip47URINorm,
        val signer: NostrSigner,
    ) {
        val requests = NostrWalletConnectRequestCache(signer)
        val responses = NostrWalletConnectResponseCache(signer)
    }

    @Volatile
    private var builtConnections: List<WalletConnection> = emptyList()

    /** A connection per wallet in [wallets], reusing the ones already built so their caches survive edits to the list. */
    private fun connectionsFor(wallets: List<NwcWalletEntryNorm>): List<WalletConnection> {
        val previous = builtConnections
        val next = wallets.map { wallet -> previous.firstOrNull { it.uri == wallet.uri } ?: WalletConnection(wallet.uri, buildSigner(wallet.uri) ?: signer) }
        builtConnections = next
        return next
    }

    /**
     * Every configured wallet's connection. A payment through any of them, the order's
     * fallbacks included, is read back as a pending zap, and none rebuilds its key per send.
     */
    val walletConnections: StateFlow<List<WalletConnection>> =
        settings.nwcWallets
            .map { connectionsFor(it) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, connectionsFor(settings.nwcWallets.value))

    private fun connectionFor(uri: Nip47WalletConnect.Nip47URINorm): WalletConnection = walletConnections.value.firstOrNull { it.uri == uri } ?: WalletConnection(uri, buildSigner(uri) ?: signer)

    /** The connection whose client key is [clientPubKey]: the author of a request, the `p` of a reply. */
    private fun connectionByClientKey(clientPubKey: HexKey?): WalletConnection? {
        clientPubKey ?: return null
        return walletConnections.value.firstOrNull { it.signer.pubKey == clientPubKey }
    }

    fun buildSigner(uri: Nip47WalletConnect.Nip47URINorm?) =
        uri?.secret?.hexToByteArray()?.let {
            NostrSignerInternal(KeyPair(it))
        }

    init {
        // Warm the info cache for every wallet whenever the list changes, so the payment hot
        // path, a fallback to a lower-ranked wallet included, reads the encryption preference
        // without waiting. refreshIfStale returns at once for a fresh entry.
        scope.launch(Dispatchers.IO) {
            settings.nwcWallets.collect { wallets ->
                wallets.forEach { infoCache?.refreshIfStale(it.uri) }
            }
        }
    }

    /**
     * The negotiated encryption preference for a wallet. NIP-47 says a client
     * "should always prefer nip44 if supported by the wallet service", so a false
     * here has to mean "the wallet does not offer NIP-44" — not "we have not asked
     * yet". [walletInfo] is what makes that distinction true.
     */
    private fun prefersNip44(info: NwcInfoEvent?): Boolean = info?.encryptionSchemes()?.any { it.equals("nip44_v2", ignoreCase = true) } == true

    /**
     * The wallet's advertised capabilities: the one place a send waits on them, and
     * it waits AT MOST ONCE.
     *
     * WAITING IS THE POINT. The info cache is per-account and in memory only, so it
     * starts empty on every app launch, and reading it without waiting makes "not
     * fetched yet" indistinguishable from "not supported". That shipped twice: the
     * first transaction to each wallet after a launch fell back to NIP-04 against a
     * wallet advertising `nip44_v2`, and a payment to a wallet that had been
     * advertising NWC-06 for twenty minutes still went out bare — with nothing, on
     * either side, reporting an error.
     *
     * ONCE, because both questions read the same event. Each used to fetch for
     * itself, which is free on a warm cache and doubles the stall on a cold one:
     * [NwcInfoCache] deliberately does not cache a FAILED fetch, so with the relay
     * down both waits ran in full and a 3s worst case became 6s.
     *
     * BOUNDED, because this sits in front of a payment the user has already tapped
     * and the no-response timer does not start until it returns. On expiry the
     * answer is null — read as NIP-04 and as no-metadata, both of them the safe
     * direction — while the fetch keeps running in the cache's own scope so the next
     * request gets the negotiated scheme. Never bound the fetch itself instead: a
     * null from it is cached as a definitive "no info event" for the whole TTL,
     * which would pin the wallet to NIP-04 for days.
     */
    private suspend fun walletInfo(uri: Nip47WalletConnect.Nip47URINorm?): NwcInfoEvent? {
        uri ?: return null
        return withTimeoutOrNull(NIP44_NEGOTIATION_WAIT_MS) { infoCache?.currentOrFetch(uri) }
    }

    /**
     * Strips NWC-06 `metadata` from a request bound for a wallet that never said it
     * understands the field — [MetadataCarrying] has the reason that matters.
     *
     * APPLIED WHERE THE REQUEST IS BUILT rather than at each call site, so populating
     * `metadata` anywhere upstream is safe by construction.
     *
     * MUTATES the request in place — see the callers' KDoc. Requests are built per
     * send and not reused, and stripping a copy would mean rebuilding a params object
     * whose field list would then drift from the original.
     */
    private fun Request.dropMetadataIfUnsupported(info: NwcInfoEvent?) {
        val carrier = metadataCarrier ?: return
        if (carrier.metadata == null || info?.supportsExtension(ExtensionsTag.METADATA_CONVENTIONS) == true) return
        carrier.metadata = null
    }

    fun hasWalletConnectSetup(): Boolean = settings.nwcWallets.value.isNotEmpty()

    override fun isNIP47Author(pubKey: HexKey?): Boolean = connectionByClientKey(pubKey) != null

    override suspend fun decryptRequest(event: NwcRequestEvent): Request? = connectionByClientKey(event.pubKey)?.requests?.decryptRequest(event)

    override suspend fun decryptResponse(event: NwcResponseEvent): Response? = connectionByClientKey(event.requestAuthor())?.responses?.decryptResponse(event)

    // Non-zap incoming payments reported by connected wallets (NIP-47
    // payment_received). Buffered + drop-oldest so a burst never blocks the
    // decrypt coroutine; consumers (e.g. the tray-notification poster) collect it.
    private val _incomingNonZapPayments =
        MutableSharedFlow<NwcTransaction>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val incomingNonZapPayments: SharedFlow<NwcTransaction> = _incomingNonZapPayments.asSharedFlow()

    /**
     * Decrypts an incoming NWC notification (kind 23197/23196) with the matching
     * wallet's connection secret and, when it is a non-zap `payment_received`,
     * publishes its transaction to [incomingNonZapPayments]. Zap-carrying payments
     * are dropped — those already surface via the kind-9735 ZapNotification path.
     */
    suspend fun handleIncomingNotification(event: NwcNotificationEvent) {
        if (!hasWalletConnectSetup()) return

        // The notification is `p`-tagged to the per-wallet client pubkey; match it
        // to the wallet whose connection secret derives that key.
        val walletSigner = connectionByClientKey(event.clientPubKey())?.signer ?: return

        val notification =
            try {
                event.decryptNotification(walletSigner)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return
            }

        val tx = (notification as? PaymentReceivedNotification)?.notification ?: return
        if (tx.parsedMetadata()?.nostr != null) return // zap — already shown by ZapNotification

        _incomingNonZapPayments.tryEmit(tx)
    }

    /**
     * Sends a generic NIP-47 request to the default wallet.
     */
    suspend fun sendNwcRequest(
        request: Request,
        onTimeout: () -> Unit = {},
        onResponse: (Response?) -> Unit,
    ): Pair<NwcRequestEvent, NormalizedRelayUrl> = sendNwcRequestToWallet(defaultWalletUri.value, request, onTimeout, onResponse)

    /**
     * Sends a generic NIP-47 request to a specific wallet.
     *
     * [request] MAY BE MUTATED: NWC-06 `metadata` is stripped in place when the
     * wallet has not advertised support for it. Build a fresh request per send
     * rather than retaining or re-reading this one.
     */
    suspend fun sendNwcRequestToWallet(
        walletUri: Nip47WalletConnect.Nip47URINorm?,
        request: Request,
        onTimeout: () -> Unit = {},
        onResponse: (Response?) -> Unit,
    ): Pair<NwcRequestEvent, NormalizedRelayUrl> {
        val walletService = walletUri ?: throw IllegalArgumentException("No NIP47 setup")
        val connection = connectionFor(walletService)
        val walletSigner = connection.signer

        val info = walletInfo(walletService)
        request.dropMetadataIfUnsupported(info)

        val event = NwcRequestEvent.createRequest(request, walletService.pubKeyHex, walletSigner, useNip44 = prefersNip44(info))

        val filter =
            NWCPaymentQueryState(
                toUserHex = event.pubKey,
                replyingToHex = event.id,
                relay = walletService.relayUri,
            )

        val assembler = nwcFilterAssembler()

        // Synchronous flush so the REQ frame is queued on the WebSocket before
        // the EVENT is published. Without this, the bundler may delay REQ up
        // to 500ms, and the wallet service's ephemeral kind 23195 reply can
        // be missed.
        assembler.subscribeAndFlush(filter)

        val timeoutJob = launchGiveUpTimer(assembler, filter, event.id, onTimeout)

        cache.consume(event, null, true, walletService.relayUri) {
            timeoutJob.cancel()
            onResponse(connection.responses.decryptResponse(it))
            assembler.unsubscribeSoon(filter)
        }

        return Pair(event, walletService.relayUri)
    }

    /**
     * Sends a zap payment request to [walletUri], the default wallet unless the payment
     * order picked another one.
     *
     * [metadata] is NWC-06's per-payment blob and is dropped unless the wallet
     * advertises `06`; see [dropMetadataIfUnsupported].
     */
    suspend fun sendZapPaymentRequestFor(
        bolt11: String,
        zappedNote: Note?,
        onTimeout: () -> Unit = {},
        metadata: Map<String, Any?>? = null,
        walletUri: Nip47WalletConnect.Nip47URINorm? = defaultWalletUri.value,
        onResponse: (Response?) -> Unit,
    ): Pair<NwcRequestEvent, NormalizedRelayUrl> {
        val walletService = walletUri ?: throw IllegalArgumentException("No NIP47 setup")
        val connection = connectionFor(walletService)
        val walletSigner = connection.signer

        val info = walletInfo(walletService)
        val request = PayInvoiceMethod.create(bolt11, metadata)
        request.dropMetadataIfUnsupported(info)

        val event =
            NwcRequestEvent.createRequest(
                request,
                walletService.pubKeyHex,
                walletSigner,
                useNip44 = prefersNip44(info),
            )

        val filter =
            NWCPaymentQueryState(
                toUserHex = event.pubKey,
                replyingToHex = event.id,
                relay = walletService.relayUri,
            )

        val assembler = nwcFilterAssembler()

        // Synchronous flush so the REQ frame is queued before the EVENT.
        // See sendNwcRequestToWallet above for the rationale.
        assembler.subscribeAndFlush(filter)

        val timeoutJob = launchGiveUpTimer(assembler, filter, event.id, onTimeout)

        cache.consume(event, zappedNote, true, walletService.relayUri) {
            timeoutJob.cancel()
            onResponse(connection.responses.decryptResponse(it))
            assembler.unsubscribeSoon(filter)
        }

        return Pair(event, walletService.relayUri)
    }

    /**
     * Safety net for a wallet that never replies: drops the subscription filter and retires
     * the request. The happy path cancels this job and unsubscribes through
     * [NWCPaymentFilterAssembler.unsubscribeSoon] instead, which debounces.
     */
    private fun launchGiveUpTimer(
        assembler: NWCPaymentFilterAssembler,
        filter: NWCPaymentQueryState,
        requestId: HexKey,
        onTimeout: () -> Unit,
    ) = scope.launch(Dispatchers.IO) {
        delay(NWC_RESPONSE_TIMEOUT_MS)
        assembler.unsubscribe(filter)
        giveUpWaiting(requestId, onTimeout)
    }

    /**
     * Retires a request whose response never arrived: removes the tracker entry so it
     * does not leak, and tells the caller so the user hears about it. A silent give-up
     * is the worst outcome for a payment UI — the action just appears not to have
     * happened, which is indistinguishable from a refusal the wallet did send.
     *
     * A `cleanup` that returns false means a response beat us to the tracker entry,
     * so the response path is already reporting and this must stay quiet.
     */
    private fun giveUpWaiting(
        requestId: HexKey,
        onTimeout: () -> Unit,
    ) {
        val wasStillPending = cache.paymentTracker.cleanup(requestId)
        if (wasStillPending) {
            Log.w("NwcSignerState") {
                "No NIP-47 response for request $requestId after ${NWC_RESPONSE_TIMEOUT_MS}ms; giving up and dropping the subscription."
            }
            onTimeout()
        }
    }

    companion object {
        /**
         * How long a NIP-47 request waits for its kind-23195 reply before the client
         * gives up. Exposed in seconds so the UI can name the number it shows the user.
         */
        const val NWC_RESPONSE_TIMEOUT_SECONDS = 60

        const val NWC_RESPONSE_TIMEOUT_MS = NWC_RESPONSE_TIMEOUT_SECONDS * 1000L

        /**
         * How long a request will wait for a cold info cache before falling back to
         * NIP-04. Comfortably over a healthy single-relay round trip, far under the
         * 30s the fetch itself would otherwise allow in front of a payment tap.
         */
        const val NIP44_NEGOTIATION_WAIT_MS = 3_000L
    }
}
