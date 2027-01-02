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
import com.vitorpamplona.geode.StoreMaintenance
import com.vitorpamplona.geode.blossom.BlossomServer
import com.vitorpamplona.geode.blossom.FileBlobStore
import com.vitorpamplona.geode.blossom.OwnerBlossomPolicy
import com.vitorpamplona.geode.config.RelayIdentity
import com.vitorpamplona.geode.config.RuntimeConfig
import com.vitorpamplona.geode.config.RuntimeConfigData
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.geode.extraPragmas
import com.vitorpamplona.geode.server.RelayHttpExtension
import com.vitorpamplona.geode.server.publicOnly
import com.vitorpamplona.geode.transfer.OwnerDmOrGrantedPolicy
import com.vitorpamplona.geode.transfer.OwnerOnlyOrGrantedPolicy
import com.vitorpamplona.geode.transfer.ReadGrants
import com.vitorpamplona.geode.transfer.RelayTransfer
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OwnerInboxPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OwnerPayments
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.VerifyAuthOnlyPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.VerifyPolicy
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.owner
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Method
import com.vitorpamplona.quartz.nip86RelayManagement.server.BanListPolicy
import com.vitorpamplona.quartz.nipB7Blossom.server.BlossomAuthVerifier
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import java.io.File
import java.net.URI
import kotlin.time.Duration.Companion.seconds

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
 * The owner is the NIP-86 admin of all three: bans, `banevent` (how the app deletes a spam DM) and
 * each relay's name, description and icon are kept in `<data_dir>/<name>.state.json`, and the
 * `stats` method answers [status]. Each relay's NIP-11 doc says what it is for ([PersonalRelayInfo]).
 *
 * Moving to another machine: the server has its own key ([relayKey], NIP-11 `self`, kept in
 * `<data_dir>/relay.key`). The owner grants the new server's key reads on the old one
 * ([ReadGrants], `grantread`), then asks the new one to copy the old ([RelayTransfer],
 * `importfrom`), which it does signed in as its own key.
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
    /** What [transfer] connects through; null for one that only reaches public addresses. Tests pass their own to copy from 127.0.0.1. */
    transferHttp: OkHttpClient? = null,
) : AutoCloseable {
    private val section = config.personal

    /** How often expired events (NIP-40) are deleted from each store; 0 = never. */
    private val expirationSweepSeconds = config.database.expiration_sweep_seconds

    /** This server's own key: NIP-11 `self`, and who it signs in as when it copies another server. */
    val relayKey: KeyPair = section.data_dir?.let { RelayIdentity.loadOrCreate(File(it, RELAY_KEY_FILE)) } ?: KeyPair()

    /** Keys the owner let read the DM and private relays and list the files: a new server copying this one. */
    val grants = ReadGrants(section.data_dir?.let { File(it, GRANTS_FILE) })

    /** The owner's image updates, when the host runs the update unit ([PersonalUpdate]). Before the engines, which offer its method. */
    private val updates: PersonalUpdate? = section.update_dir?.let { PersonalUpdate(File(it)) }

    /** geode's recent log lines and the host's reports ([PersonalLogs]); [Main] installs it as a log sink. */
    val logs = PersonalLogs(section.update_dir?.let(::File))

    /** The machine's and geode's health every few minutes, and how each run ended ([PersonalHealth]). */
    val health = PersonalHealth(section.data_dir?.let(::File))

    val owner = requireNotNull(decodePublicKeyAsHexOrNull(requireNotNull(section.owner))) { "[personal].owner" }
    val trust = PersonalTrust(owner, section.min_rank)

    /** The owner's own domain, when they set one ([PersonalDomain]): every address below also answers there. */
    val domain = PersonalDomain(section.data_dir?.let { File(it, PersonalDomain.FILE) })

    /**
     * The server's other addresses from `[http].alternate_urls` (its .onion, which the setup's Tor
     * hidden service serves), at the server's root: each relay also answers at its path there.
     */
    private val alternates = config.http.alternateUrls()

    /** [url] at each of [alternates] and at the owner's domain: what a client that reached it there signs in for. */
    private fun aliases(url: NormalizedRelayUrl): List<NormalizedRelayUrl> {
        val path = URI(url.url).rawPath.ifEmpty { "/" }
        return domain.aliases(url) + alternates.map { it.withPath(path) }
    }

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

    private val pragmas = config.database.personalPragmas()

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
        route: PersonalRelayInfo,
        policy: () -> IRelayPolicy,
    ) = RelayEngine(
        aliases = { aliases(url) },
        url = url,
        store = store(name, url, search),
        // The owner's bans, event removals (NIP-86, e.g. a spam DM) and this relay's name, description
        // and icon outlive a restart.
        runtimeConfig = RuntimeConfig(file = section.data_dir?.let { File(it, "$name.state.json") }, seed = RuntimeConfigData(info = route.seed(info, owner))),
        bootInfo = { saved -> route.boot(info, owner, saved) },
        policyBuilder = policy,
        parallelVerify = parallelVerify,
        negentropySettings = negentropySettings,
        adminPubkeys = setOf(owner),
        nip86Offered = { it !in NOT_OFFERED },
        nip86Extras =
            buildMap {
                put(PersonalStatus.METHOD) { _ -> status() }
                updates?.let { u -> put(PersonalUpdate.METHOD) { params -> u.request(params) } }
                put(PersonalLogs.METHOD) { params -> logs.read(params) }
                put(PersonalHealth.METHOD) { params -> health.read(params) }
                put(ReadGrants.METHOD_GRANT) { params -> grants.grant(params) }
                put(ReadGrants.METHOD_REVOKE) { params -> grants.revoke(params) }
                put(ReadGrants.METHOD_LIST) { _ -> grants.list() }
                put(RelayTransfer.METHOD_START) { params -> importFrom(params) }
                put(RelayTransfer.METHOD_STATUS) { _ -> transfer.status() }
                put(PersonalDomain.METHOD) { params -> domain.set(params) }
            },
        relayKey = relayKey,
    )

    /** Payments to the owner, proven against what the owner published; shared by every connection. */
    val payments = OwnerPayments(owner)

    // Fetches URLs the owner's events name (their LNURL service, mints): public addresses only.
    private val publicHttp = OkHttpClient.Builder().publicOnly().build()

    /** The inbox's write rule, one instance for every connection and for [admit]. */
    val inboxRule =
        OwnerInboxPolicy(
            owner,
            trust::isTrusted,
            acceptDeletion = { trust.isTrusted(it.pubKey) },
            payments = payments,
        )

    val inbox = engine(inboxUrl, "inbox", fullTextSearch, PersonalRelayInfo.INBOX) { stack(inboxRule) }

    val paymentsWorker = PersonalPaymentsWorker(owner, payments, inbox.store, PersonalPaymentsWorker.httpFetcher(publicHttp), OkHttpMintTransport { publicHttp })

    // Wraps are ciphertext: nothing to search.
    val dm = engine(dmUrl, "dm", search = false, PersonalRelayInfo.DM) { stack(OptionalSignInPolicy(addresses(dmUrl)), OwnerDmOrGrantedPolicy(owner, grants)) }

    val private = engine(privateUrl, "private", fullTextSearch, PersonalRelayInfo.PRIVATE) { stack(OptionalSignInPolicy(addresses(privateUrl)), OwnerOnlyOrGrantedPolicy(owner, grants)) }

    /** [url] and the same address at the owner's domain and the alternates: what a client may sign in for, read per connection. */
    private fun addresses(url: NormalizedRelayUrl): Set<NormalizedRelayUrl> = setOf(url) + aliases(url)

    val mounts =
        listOf(
            KtorRelay.RelayMount(section.dm_path, dm),
            KtorRelay.RelayMount(section.private_path, private),
        )

    /** The hosts of [alternates] (the .onion): a Blossom token may name them too. */
    private val alternateHosts = alternates.mapNotNull { URI(it.url).host?.lowercase() }

    /** Where the Blossom files live, in `[personal].data_dir`; null when it serves none. */
    private val blobStore: FileBlobStore? = section.data_dir?.takeIf { section.blossom }?.let { FileBlobStore(File(it, "blobs")) }

    /** The Blossom server, at the domain root beside the inbox; needs `[personal].data_dir`. */
    val blossom: BlossomServer? =
        blobStore?.let { blobs ->
            val base = inboxUrl.httpBase()
            val ownHost = URI(base).host?.lowercase()
            BlossomServer(
                store = blobs,
                policy = OwnerBlossomPolicy(owner, grants::isGranted),
                // Links name the domain once the owner set one: it outlives a move to another machine.
                publicBase = { domain.current?.let { "https://$it" } ?: base },
                verifier = BlossomAuthVerifier(serverDomains = { listOfNotNull(ownHost, domain.current) + alternateHosts }),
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
                own = { listOf(inboxUrl, dmUrl, privateUrl).flatMapTo(mutableSetOf(), ::addresses) },
                inbox = inbox.store,
                client = relayClient,
                admit = ::admit,
                stateFile = section.data_dir?.let { File(it, "pull.state") },
                backfillDays = section.pull_mentions_days,
            )
        } else {
            null
        }

    /** Copies another server into this one, signed in as [relayKey]. */
    val transfer = RelayTransfer(NostrSignerInternal(relayKey), transferHttp ?: publicHttp, scope)

    /**
     * `[inbox, dm?, private?, files?]`: copies the server whose inbox is `inbox` into this one. The
     * others default to that server's addresses laid out like this one's (the same paths, Blossom
     * at its root). Answers [RelayTransfer.status]; refused while a copy runs.
     */
    internal fun importFrom(params: JsonArray): JsonElement {
        val source = requireNotNull(RelayTransfer.relayParam(RelayTransfer.stringAt(params, 0))) { "invalid: expected [\"wss://<old server>/\", dm?, private?, files?]" }
        require(source != inboxUrl && source !in aliases(inboxUrl)) { "invalid: that is this server" }
        val dmSource = RelayTransfer.stringAt(params, 1)?.let { requireNotNull(RelayTransfer.relayParam(it)) { "invalid: dm" } } ?: source.withPath(section.dm_path)
        val privateSource = RelayTransfer.stringAt(params, 2)?.let { requireNotNull(RelayTransfer.relayParam(it)) { "invalid: private" } } ?: source.withPath(section.private_path)
        val filesSource = RelayTransfer.stringAt(params, 3)?.let { requireNotNull(RelayTransfer.filesParam(it)) { "invalid: files" } } ?: source.httpBase()
        val relays =
            listOf(
                RelayTransfer.Relay("inbox", source, inbox.store, inbox::notBanned),
                RelayTransfer.Relay("dm", dmSource, dm.store, dm::notBanned),
                RelayTransfer.Relay("private", privateSource, private.store, private::notBanned),
            )
        val files = blobStore?.let { RelayTransfer.Files(filesSource, owner, it) }
        check(transfer.start(relays, files)) { "error: a copy is already running" }
        return transfer.status()
    }

    private val startedAt = TimeUtils.now()

    /** The owner's view of this server: [PersonalStatus], the same from each of the three relays. */
    fun status(): JsonObject = PersonalStatus.of(startedAt, section.data_dir?.let(::File), trust, trustWorker.header(), puller?.cursors(), updates?.status(), relayKey.pubKey.toHexKey(), transfer.status(), health.latest, domain.current, section.domain_ask_port != null)

    fun start() {
        // Expired events (NIP-40) are served until a sweep deletes them, as in a plain geode.
        expirationSweepSeconds.takeIf { it > 0 }?.let { secs ->
            listOf(inbox, dm, private).forEach { engine ->
                StoreMaintenance.every(secs.seconds, "deleting expired events", scope) { engine.store.deleteExpiredEvents() }
            }
        }
        health.start(scope)
        trustWorker.start(scope)
        paymentsWorker.start(scope)
        puller?.start(scope)
    }

    /**
     * What a stop must do before anything slow: the clean-stop mark and the puller's cursors. The
     * shutdown hook runs it before the web server's own stop, which waits on open sockets for
     * longer than Docker waits before it kills the process.
     */
    fun stopping() {
        health.stop()
        puller?.save()
    }

    override fun close() {
        // First: a stop that runs out of time afterwards still counts as clean.
        stopping()
        transfer.close()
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

/** The server's own key, in `[personal].data_dir`. */
internal const val RELAY_KEY_FILE = "relay.key"

/** [ReadGrants]' file, in `[personal].data_dir`. */
internal const val GRANTS_FILE = "read-grants"

/** Reader connections per personal store unless `[database].readers` is set. */
internal const val PERSONAL_READERS = 2

/** Page cache per connection of a personal store, in KiB, unless `[database].cache_size_kib` is set. */
internal const val PERSONAL_CACHE_KIB = 8 * 1024

/**
 * The NIP-86 allow lists, which a personal relay doesn't offer. Its policy already says who may
 * write (the owner, plus the web of trust on the inbox), and an allow list is ANDed with it, so it
 * could only narrow that: one allowed pubkey would block the owner and every gift wrap. Kind lists go
 * too: the web of trust is the only filter, and `allowkind`, the only undo of `disallowkind`, starts
 * an allow list. Bans stay, so spam still comes out.
 */
internal val NOT_OFFERED =
    setOf(
        Nip86Method.ALLOW_PUBKEY,
        Nip86Method.UNALLOW_PUBKEY,
        Nip86Method.LIST_ALLOWED_PUBKEYS,
        Nip86Method.ALLOW_EVENT,
        Nip86Method.UNALLOW_EVENT,
        Nip86Method.LIST_ALLOWED_EVENTS,
        Nip86Method.ALLOW_KIND,
        Nip86Method.LIST_ALLOWED_KINDS,
        Nip86Method.DISALLOW_KIND,
        Nip86Method.LIST_DISALLOWED_KINDS,
    )

/**
 * A personal server's `[database]` pragmas. The owner's DMs and private notes have no copy
 * elsewhere, so a power cut or a host crash must not cost the file: `synchronous` is at least
 * NORMAL here, whatever a plain relay's default is. Unless the operator sets one, the page cache is
 * [PERSONAL_CACHE_KIB] per connection.
 */
internal fun StaticConfig.DatabaseSection.personalPragmas(): List<String> =
    copy(synchronous = synchronous.takeUnless { it.trim().equals("OFF", ignoreCase = true) } ?: "NORMAL")
        .extraPragmas(cache_size_kib ?: PERSONAL_CACHE_KIB)
