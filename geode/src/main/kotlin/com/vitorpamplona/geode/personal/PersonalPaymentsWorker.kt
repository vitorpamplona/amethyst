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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OwnerPaymentSettings
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OwnerPayments
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointInfo
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlForm
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpClient
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.offer.Bolt12OfferListEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Keeps [payments] in step with what the owner published on the inbox: the `nostrPubkey` of the
 * LNURL service behind their profile's `lud16`/`lud06`, the offers of their kind 10058, and the
 * P2PK key and mints of their kind 10019 with each mint's keys. It refetches when one of those
 * events changes, and every [refetchMs] anyway (mints rotate keysets). A fetch that fails keeps
 * what it gave before and is tried again on the next pass; until one first answers, the matching
 * payments fall back to the payer's web of trust.
 *
 * On start it replays the payments already stored into [payments], so one paid once is still
 * counted once after a restart.
 *
 * [fetchText] (a GET, the body or null) must only reach public addresses: it fetches URLs the
 * owner's events name. [httpFetcher] is the real one.
 */
class PersonalPaymentsWorker(
    private val owner: HexKey,
    private val payments: OwnerPayments,
    private val inbox: IEventStore,
    private val fetchText: suspend (String) -> String?,
    private val mintTransport: MintHttpTransport,
    private val everyMs: Long = 30_000,
    private val refetchMs: Long = 3_600_000,
) {
    private var sources: List<String>? = null
    private var fetchedAt = 0L

    fun start(scope: CoroutineScope): Job =
        scope.launch {
            logged("stored payments") { rememberStored() }
            while (true) {
                logged("payment settings") { refresh() }
                delay(everyMs)
            }
        }

    suspend fun rememberStored() {
        val kinds = listOf(Bolt12ZapEvent.KIND, NutzapEvent.KIND, OnchainZapEvent.KIND)
        inbox.query<Event>(Filter(kinds = kinds, tags = mapOf("p" to listOf(owner)))).forEach(payments::remember)
    }

    /** Reloads [payments]' settings when the owner's profile, 10058 or 10019 changed. */
    suspend fun refresh() {
        val profile = latest<MetadataEvent>(MetadataEvent.KIND)
        val offers = latest<Bolt12OfferListEvent>(Bolt12OfferListEvent.KIND)
        val nutzap = latest<NutzapInfoEvent>(NutzapInfoEvent.KIND)
        val now = System.currentTimeMillis()
        val current = listOfNotNull(profile?.id, offers?.id, nutzap?.id)
        if (current == sources && now - fetchedAt < refetchMs) return

        // A fetch that fails keeps what it gave before and leaves the pass incomplete, so the
        // next one, [everyMs] later, asks again instead of waiting out [refetchMs].
        val previous = payments.settings
        var complete = true
        val providers =
            profile?.contactMetaData()?.lnAddress()?.let { address ->
                when (val found = lnurlProvider(address)) {
                    Lookup.Failed -> {
                        complete = false
                        previous.zapProviders
                    }

                    is Lookup.Found -> {
                        setOfNotNull(found.pubkey)
                    }
                }
            } ?: emptySet()
        val mints =
            nutzap
                ?.mints()
                .orEmpty()
                .mapNotNull { tag ->
                    val keys =
                        mintKeys(tag.mintUrl) ?: run {
                            complete = false
                            previous.nutzapMints[tag.mintUrl]
                        }
                    keys?.let { tag.mintUrl to it }
                }.toMap()
        payments.settings =
            OwnerPaymentSettings(
                zapProviders = providers,
                bolt12Offers = offers?.offers().orEmpty().toSet(),
                nutzapKey = nutzap?.p2pkPubkey(),
                nutzapMints = mints,
            )
        if (complete) {
            sources = current
            fetchedAt = now
        }
        Log.d(TAG) { "payments: ${providers.size} lightning service, ${offers?.offers()?.size ?: 0} offers, ${mints.size} mints" }
    }

    private suspend inline fun <reified T : Event> latest(kind: Int): T? = inbox.query<T>(Filter(kinds = listOf(kind), authors = listOf(owner), limit = 1)).maxByOrNull { it.createdAt }

    private sealed interface Lookup {
        /** The endpoint answered: [pubkey] when it takes zaps, null when it doesn't. */
        class Found(
            val pubkey: HexKey?,
        ) : Lookup

        /** No answer, or one that isn't LNURL-pay: worth asking again. */
        data object Failed : Lookup
    }

    /** The `nostrPubkey` the owner's LNURL-pay endpoint advertises, when it takes zaps. */
    private suspend fun lnurlProvider(address: String): Lookup {
        val url = LnurlForm.toUrl(address) ?: return Lookup.Found(null)
        val body = fetchText(url) ?: return Lookup.Failed
        val info = LnurlEndpointInfo.parse(body) ?: return Lookup.Failed
        return Lookup.Found(info.nostrPubkey?.takeIf { info.allowsNostr })
    }

    /** `keyset id → amount → mint pubkey` from the mint's `/v1/keys`; null when it can't be read. */
    private suspend fun mintKeys(mintUrl: String): Map<String, Map<String, String>>? =
        try {
            MintHttpClient(mintUrl, transport = mintTransport).activeKeysets().keysets.associate { it.id to it.keys }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not read the keys of $mintUrl", e)
            null
        }

    private suspend fun logged(
        what: String,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$what failed", e)
        }
    }

    companion object {
        private const val TAG = "PersonalPayments"

        /** GETs a URL with [http]; the body on a 2xx, else null. */
        fun httpFetcher(http: OkHttpClient): suspend (String) -> String? =
            { url ->
                withContext(Dispatchers.IO) {
                    http.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body.string() else null }
                }
            }
    }
}
