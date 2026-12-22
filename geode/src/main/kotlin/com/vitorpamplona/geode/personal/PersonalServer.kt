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

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.OptionalSignInPolicy
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.geode.StoreFactory
import com.vitorpamplona.geode.blossom.BlossomServer
import com.vitorpamplona.geode.blossom.FileBlobStore
import com.vitorpamplona.geode.blossom.OwnerBlossomPolicy
import com.vitorpamplona.geode.config.RuntimeConfig
import com.vitorpamplona.geode.config.RuntimeConfigData
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.geode.extraPragmas
import com.vitorpamplona.geode.server.PublicOnlyDns
import com.vitorpamplona.geode.server.RelayHttpExtension
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OwnerDmPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OwnerInboxPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OwnerOnlyPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OwnerPayments
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.VerifyAuthOnlyPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.VerifyPolicy
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.store.owner
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nip86RelayManagement.server.BanListPolicy
import com.vitorpamplona.quartz.nipB7Blossom.server.BlossomAuthVerifier
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import java.io.File
import java.net.URI

/**
 * One person's server ([StaticConfig.PersonalSection]): three relays on one port, each with its
 * own store so nothing private can answer a public query.
 *
 *  - [inbox] at [inboxUrl]: [OwnerInboxPolicy], the web of trust from [trust]. A kind 5 from
 *    someone in it is taken too, though it tags nobody: it is how a friend takes back a reply, and
 *    the store applies a deletion only to its signer's own events.
 *  - [dm] at `[personal].dm_path`: [OwnerDmPolicy], over optional NIP-42.
 *  - [private] at `[personal].private_path`: [OwnerOnlyPolicy], over optional NIP-42.
 *
 * The owner is the NIP-86 admin of all three: bans and `banevent` (how the app deletes a spam
 * DM) are kept in `<data_dir>/<name>.state.json`, and the `stats` method answers [status].
 *
 * Signatures are checked like the plain relay's: [VerifyPolicy], or the ingest queue when
 * [parallelVerify] (then [VerifyAuthOnlyPolicy] for AUTH alone).
 */
class PersonalServer(
    config: StaticConfig,
    val inboxUrl: NormalizedRelayUrl,
    verify: Boolean,
    private val parallelVerify: Boolean,
    fullTextSearch: Boolean,
    private val info: Nip11RelayInformation,
    private val negentropySettings: NegentropySettings,
) : AutoCloseable {
    private val section = config.personal

    /** The owner's image updates, when the host runs the update unit ([PersonalUpdate]). Before the engines, which offer its method. */
    private val updates: PersonalUpdate? = section.update_dir?.let { PersonalUpdate(File(it)) }

    /** geode's recent log lines and the host's reports ([PersonalLogs]); [Main] installs it as a log sink. */
    val logs = PersonalLogs(section.update_dir?.let(::File))

    val owner = requireNotNull(decodePublicKeyAsHexOrNull(requireNotNull(section.owner))) { "[personal].owner" }
    val trust = PersonalTrust(owner, section.min_rank)

    val dmUrl = inboxUrl.withPath(section.dm_path)
    val privateUrl = inboxUrl.withPath(section.private_path)

    private val verifyPolicy: IRelayPolicy? =
        if (!verify) {
            null
        } else if (parallelVerify) {
            VerifyAuthOnlyPolicy
        } else {
            VerifyPolicy
        }

    private fun stack(vararg policies: IRelayPolicy): IRelayPolicy = (listOfNotNull(verifyPolicy) + policies).reduce { acc, p -> acc + p }

    // Never the operator's [database].file: three relays must not share one file. Three stores
    // share one small machine, so unless the operator says otherwise each keeps 2 readers and an
    // 8 MiB page cache per connection (24 MiB a store) instead of quartz's 4 readers at 32 MiB.
    private val storeConfig =
        config.copy(
            database = config.database.copy(file = null, readers = config.database.readers ?: PERSONAL_READERS),
        )
    private val pragmas = config.database.extraPragmas(config.database.cache_size_kib ?: PERSONAL_CACHE_KIB)

    private fun store(
        name: String,
        url: NormalizedRelayUrl,
        search: Boolean,
    ) = StoreFactory.open(
        storeConfig,
        url,
        search,
        dbOverride = section.data_dir?.let { File(it, "$name.sqlite").path },
        extraPragmas = pragmas,
    )

    private fun engine(
        url: NormalizedRelayUrl,
        name: String,
        search: Boolean,
        policy: () -> IRelayPolicy,
    ) = RelayEngine(
        url = url,
        store = store(name, url, search),
        // The owner's bans and event removals (NIP-86, e.g. a spam DM) outlive a restart.
        runtimeConfig = RuntimeConfig(file = section.data_dir?.let { File(it, "$name.state.json") }, seed = RuntimeConfigData(info = info)),
        policyBuilder = policy,
        parallelVerify = parallelVerify,
        negentropySettings = negentropySettings,
        adminPubkeys = setOf(owner),
        nip86Extras =
            buildMap {
                put(PersonalStatus.METHOD) { _ -> status() }
                updates?.let { u -> put(PersonalUpdate.METHOD) { params -> u.request(params) } }
                put(PersonalLogs.METHOD) { params -> logs.read(params) }
            },
    )

    /** Payments to the owner, proven against what the owner published; shared by every connection. */
    val payments = OwnerPayments(owner)

    // Fetches URLs the owner's events name (their LNURL service, mints): public addresses only.
    private val publicHttp = OkHttpClient.Builder().dns(PublicOnlyDns).build()

    /** The inbox's write rule, one instance for every connection and for [admit]. */
    val inboxRule =
        OwnerInboxPolicy(
            owner,
            trust::isTrusted,
            acceptDeletion = { trust.isTrusted(it.pubKey) },
            payments = payments,
        )

    val inbox = engine(inboxUrl, "inbox", fullTextSearch) { stack(inboxRule) }

    val paymentsWorker = PersonalPaymentsWorker(owner, payments, inbox.store, PersonalPaymentsWorker.httpFetcher(publicHttp), OkHttpMintTransport { publicHttp })

    // Wraps are ciphertext: nothing to search.
    val dm = engine(dmUrl, "dm", search = false) { stack(OptionalSignInPolicy(dmUrl), OwnerDmPolicy(owner)) }

    val private = engine(privateUrl, "private", fullTextSearch) { stack(OptionalSignInPolicy(privateUrl), OwnerOnlyPolicy(owner)) }

    val mounts =
        listOf(
            KtorRelay.RelayMount(section.dm_path, dm),
            KtorRelay.RelayMount(section.private_path, private),
        )

    /** The Blossom server, at the domain root beside the inbox; needs `[personal].data_dir`. */
    val blossom: BlossomServer? =
        section.data_dir?.takeIf { section.blossom }?.let { dir ->
            val base = inboxUrl.httpBase()
            BlossomServer(
                store = FileBlobStore(File(dir, "blobs")),
                policy = OwnerBlossomPolicy(owner),
                publicBase = { base },
                verifier = BlossomAuthVerifier(URI(base).host?.lowercase()),
            )
        }

    val extensions: List<RelayHttpExtension> = listOfNotNull(blossom)

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // One client for every outbound relay connection: the trust provider and the owner's old relays.
    private val relayClient: NostrClient = NostrClient(BasicOkHttpWebSocket.Builder { OkHttpClient() }, scope)

    val trustWorker =
        PersonalTrustWorker(
            trust = trust,
            inbox = inbox.store,
            client = relayClient.takeIf { section.trust_relay != null },
            provider = section.trust_provider?.let(::decodePublicKeyAsHexOrNull),
            relay = section.trust_relay?.normalizeRelayUrl(),
            cacheDir = section.data_dir?.let(::File),
            refreshMs = section.trust_refresh_minutes * 60_000,
        )

    /**
     * Stores [event] from outside a client session (the puller) if a client could have published
     * it: a gift wrap for the owner to [dm], anything else by [inboxRule] to [inbox]. Both check
     * the signature.
     */
    suspend fun admit(event: Event): Boolean =
        if (event is GiftWrapEvent) {
            event.owner() == owner && notBanned(dm, event) && dm.ingest(event)
        } else {
            notBanned(inbox, event) && inboxRule.accept(EventCmd(event)) is PolicyResult.Accepted && inbox.ingest(event)
        }

    // What the owner removed over NIP-86 (a spam DM's wrap, a pubkey) stays out when an old relay offers it again.
    private fun notBanned(
        engine: RelayEngine,
        event: Event,
    ) = BanListPolicy(engine.nip86Server.banStore).accept(EventCmd(event)) is PolicyResult.Accepted

    val puller: PersonalPuller? =
        if (section.pull) {
            PersonalPuller(
                owner = owner,
                own = setOf(inboxUrl, dmUrl, privateUrl),
                inbox = inbox.store,
                client = relayClient,
                admit = ::admit,
                stateFile = section.data_dir?.let { File(it, "pull.state") },
                backfillDays = section.pull_mentions_days,
            )
        } else {
            null
        }

    private val startedAt = TimeUtils.now()

    /** The owner's view of this server: [PersonalStatus], the same from each of the three relays. */
    fun status(): JsonObject = PersonalStatus.of(startedAt, section.data_dir?.let(::File), trust, trustWorker.header(), puller?.cursors(), updates?.status())

    fun start() {
        trustWorker.start(scope)
        paymentsWorker.start(scope)
        puller?.start(scope)
    }

    override fun close() {
        puller?.save()
        scope.cancel()
        relayClient.disconnect()
        listOf(inbox, dm, private).forEach { val _ = runCatching { it.close() } }
    }
}

/** This relay's address with [path] in place of its own. */
fun NormalizedRelayUrl.withPath(path: String): NormalizedRelayUrl {
    val uri = URI(url)
    return URI(uri.scheme, uri.rawAuthority, path, null, null).toString().normalizeRelayUrl()
}

/** `https://host[:port]` for a `wss://host[:port]/path` relay: where its HTTP files are served. */
fun NormalizedRelayUrl.httpBase(): String {
    val uri = URI(url)
    val scheme = if (uri.scheme == "wss") "https" else "http"
    return URI(scheme, uri.rawAuthority, null, null, null).toString()
}

/** Reader connections per personal store unless `[database].readers` is set. */
internal const val PERSONAL_READERS = 2

/** Page cache per connection of a personal store, in KiB, unless `[database].cache_size_kib` is set. */
internal const val PERSONAL_CACHE_KIB = 8 * 1024
