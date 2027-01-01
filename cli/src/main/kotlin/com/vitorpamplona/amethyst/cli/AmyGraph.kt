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

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.vitorpamplona.amethyst.cli.secrets.AmyPqSeedStore
import com.vitorpamplona.amethyst.cli.stores.AmyMarmotStores
import com.vitorpamplona.amethyst.cli.stores.FileCashuKeysetCounterStore
import com.vitorpamplona.amethyst.cli.stores.MarmotStoreMigration
import com.vitorpamplona.amethyst.commons.account.AccountCacheState
import com.vitorpamplona.amethyst.commons.account.AccountSessionHooks
import com.vitorpamplona.amethyst.commons.account.AccountStoreFactory
import com.vitorpamplona.amethyst.commons.account.StoreAccountSessionStore
import com.vitorpamplona.amethyst.commons.cashu.CashuKeysetCounterStore
import com.vitorpamplona.amethyst.commons.connectedApps.DataStoreNostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.DataStoreNip46ClientStore
import com.vitorpamplona.amethyst.commons.graph.PlatformFactories
import com.vitorpamplona.amethyst.commons.keystorage.PrivateKeyVault
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.marmot.devices.BlossomHistoryBlobs
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotHistoryBlobs
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.model.preferences.SecretEncryption
import com.vitorpamplona.amethyst.commons.relayClient.RelayDialParking
import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.Nip11CachedRetriever
import com.vitorpamplona.amethyst.commons.service.UsageCounter
import com.vitorpamplona.amethyst.commons.service.georelay.GeoRelay
import com.vitorpamplona.amethyst.commons.service.georelay.GeoRelayCsvLoader
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.http.SendOnceMintTransport
import com.vitorpamplona.amethyst.commons.service.lnurl.OkHttpLnurlTransport
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.amethyst.commons.tor.TorRelayState
import com.vitorpamplona.cordn.client.CordnBlobCipher
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqSeedStore
import com.vitorpamplona.quartz.marmot.mip03GroupMessages.GroupEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip03Timestamp.OtsResolver
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.OkHttpEsploraTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okio.Path
import okio.Path.Companion.toOkioPath
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.Volatile

/**
 * What amy makes for the shared [AppGraph][com.vitorpamplona.amethyst.commons.graph.AppGraph], or
 * declines: the same graph Android, the desktop and iOS build, over amy's own sockets and files.
 *
 * Everything lives under the account's `app/` directory ([DataDir.appDir]): the graph's DataStores,
 * the account's settings records and encrypted secrets (under its own `secret.key`, never the
 * desktop app's), each account's per-account stores and the relay health file. The at-rest files
 * amy already had (identity, Cashu counters, the post-quantum seed) stay where they are and in the
 * format they had; the graph reads them through [AmyIdentityVault], [FileCashuKeysetCounterStore]
 * and [AmyPqSeedStore].
 *
 * Declined, each for a reason: Tor (amy dials directly), NIP-55 signer apps, NIP-5F (amy's
 * `local-signer` verbs drive it themselves), the PoW queue, notifications, geolocation, Cordn's
 * file cipher (amy's `cordn` verbs keep their own). Marmot runs on the apps' encrypted stores
 * ([AmyMarmotStores]), but publishes only when a verb asks.
 */
class AmyPlatformFactories(
    private val ctx: Context,
    override val scope: CoroutineScope,
) : PlatformFactories {
    private val appDir: Path = ctx.dataDir.appDir.toOkioPath()

    // DataStore refuses a second live store on a file: one set per directory for the process,
    // which runs one command per Context but may build several (the JVM tests run amy in-process).
    private val stores = Stores.forDir(ctx.dataDir).also { it.identity = ctx.identity }

    private val appStores get() = stores.appStores

    /** amy's key for the account's encrypted Marmot stores ([AmyMarmotStores], [MarmotStoreMigration]). */
    val marmotEncryption: SecretEncryption get() = stores.encryption

    override val isDebug = false
    override val appVersion = AMY_VERSION
    override val filesDir: Path get() = appDir
    override val sharedSettingsStore get() = appStores.sharedSettings()

    /** The run's own pool: one set of sockets, AUTH answers and diagnostics for the verbs and the account. */
    override fun baseRelayClient(): INostrClient = ctx.client

    // One command dials each relay once: nothing to hold back.
    override val dialParking: RelayDialParking? = null

    // Bulk syncs (Web of Trust) are amy's own `wot` verbs.
    override val sideClientBuilder: (() -> INostrClient)? = null
    override val torRelayState: TorRelayState? = null
    override val nip11Cache by lazy { Nip11CachedRetriever { _ -> ctx.okhttp } }
    override val nip05Client get() = ctx.nip05Client

    override fun nip95Directory() = appDir / "nip95"

    override val usageCounter = UsageCounter.None
    override val lnurlTransport = OkHttpLnurlTransport { _ -> ctx.okhttp }
    override val esploraTransport = OkHttpEsploraTransport { _ -> ctx.okhttp }

    override fun customBitcoinExplorerUrl(): String? = null

    override fun usesTorForMoney(url: String) = false

    override val geoRelayDirectoryLoader: suspend () -> List<GeoRelay> = { GeoRelayCsvLoader { _ -> ctx.okhttp }.fetch() }

    private val cashuCounters get() = stores.cashuCounters

    override val sessionHooks: AccountSessionHooks =
        object : AccountSessionHooks {
            override fun cashuCountersFor(npub: String): CashuKeysetCounterStore = cashuCounters
        }

    override val sessionStore get() = stores.sessionStore

    override suspend fun saveAccountSettings(settings: AccountSettings) = sessionStore.saveAccountSettings(settings)

    private val noLocation = MutableStateFlow<LocationResult>(LocationResult.LackPermission)

    override fun geolocation(): StateFlow<LocationResult> = noLocation

    override val cashuMintTransport = SendOnceMintTransport { _ -> ctx.okhttp }

    override fun externalSigner(
        pubKey: HexKey,
        packageName: String,
    ): NostrSigner? = null

    override val cordnBlobCipher: (() -> CordnBlobCipher)? = null

    /**
     * A run is one verb: Marmot restores when a verb first reads it (`Context.marmot`, or the
     * first Marmot event a drain brings), and no NWC backup watcher or Concord sweep runs.
     */
    override val eagerAccountBackgroundWork: Boolean = false

    override fun otsResolver(): OtsResolver = EmptyOtsResolverBuilder.build()

    override val encryptionKeyCache = EncryptionKeyCache()

    override fun marmotNotifier(): MarmotGroupNotifier = MarmotGroupNotifier.None

    // `amy bunker`'s --perms/--interactive gate answers; nothing does outside that verb.
    override val nip46Consent: Nip46ConsentPrompter get() = ctx.nip46Consent

    override fun geohashIdentityStore(pubKey: HexKey) = sessionStore.geohashIdentityStore(pubKey)

    // The apps' Marmot stores, under amy's key, publishing only on command (see AmyMarmotStores).
    override val accountStores: AccountStoreFactory by lazy {
        AmyMarmotStores(ctx.dataDir, stores.encryption, ctx.marmotLock) { event ->
            ctx.commitBarrier?.let { if (event.kind == GroupEvent.KIND) CommitBarrier.await(it) }
        }
    }

    override fun powQueue(): PoWPublishQueue? = null

    override fun meterSigner(signer: NostrSigner): NostrSigner = signer

    override val signerPermissionStore get() = stores.signerPermissionStore
    override val nip46ClientStore get() = stores.nip46ClientStore
    override val remoteSignerMetadata = CLIENT_METADATA

    override fun clientTagOverride(): Boolean? = ctx.clientTagLocal

    override val localSignerPort = null

    // Long device-group histories and ratchet trees by reference, through the account's Blossom
    // servers (kind 10063) on amy's sockets, so AMY_LOCAL_ONLY keeps them on loopback too.
    override val marmotHistoryBlobs: ((Account) -> MarmotHistoryBlobs?)? = { account -> BlossomHistoryBlobs({ ctx.accountBlossomServers() }, account.signer) { ctx.okhttp } }

    // The account's post-quantum identity, for an account that holds its key; `AMY_MARMOT_PQ=off`
    // plays a client without it.
    override val marmotPqSeedStore: AccountPqSeedStore? by lazy {
        if (System.getenv("AMY_MARMOT_PQ") != "off" && ctx.dataDir.loadIdentityFileOrNull()?.secret != null) AmyPqSeedStore(ctx.dataDir) else null
    }

    // `AMY_MARMOT_CIPHERSUITES` overrides the account's post-quantum setting for a run.
    override val marmotCiphersuites: List<Int>? = Context.parseCiphersuites(System.getenv(Context.CIPHERSUITES_ENV))

    override fun canDownloadLargeFiles() = true

    override fun onAccountCreated(account: Account) {}

    /** The stores under one `app/` directory, opened once per process. */
    private class Stores(
        dataDir: DataDir,
    ) {
        private val appDir = dataDir.appDir.toOkioPath()

        /** The identity of the latest Context on this directory: the key the session store reads. */
        @Volatile
        var identity: Identity? = null

        // The session store's own writes (roster, secrets) outlive any one Context's scope.
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val appStores = AppPreferenceStores(rootFilesDir = { appDir })

        val cashuCounters by lazy { FileCashuKeysetCounterStore.forFile(dataDir.cashuFile) }

        /** amy's key for the account's encrypted settings and its Marmot stores, beside them. */
        val encryption by lazy { SecretEncryption(File(dataDir.appDir, "secret.key")) }

        val sessionStore by lazy {
            StoreAccountSessionStore(
                rootFilesDir = { appDir },
                appStores = appStores,
                keyVault = AmyIdentityVault { identity },
                scope = scope,
                cashuCounters = { cashuCounters },
                encryption = encryption,
            )
        }

        val signerPermissionStore by lazy { DataStoreNostrSignerPermissionStore(appStores) }
        val nip46ClientStore by lazy { DataStoreNip46ClientStore(appStores.getDataStore(DataStoreNip46ClientStore.FILE_NAME)) }

        companion object {
            private val byDir = ConcurrentHashMap<String, Stores>()

            fun forDir(dataDir: DataDir): Stores = byDir.computeIfAbsent(dataDir.appDir.absolutePath) { Stores(dataDir) }
        }
    }

    companion object {
        /** What amy names itself: the NIP-46 client metadata and the account's `appVersion`. */
        const val AMY_VERSION = "amy"

        /**
         * The NIP-42 settings the account at [dataDir] saved, read without building it; null when it
         * saved none. Reads through the stores the account itself opens: a file takes only one.
         */
        suspend fun savedRelayAuth(
            dataDir: DataDir,
            identity: Identity,
        ): SavedRelayAuth? {
            val settings = Stores.forDir(dataDir).sessionStore.savedRelayAuth(identity.npub) ?: return null
            return SavedRelayAuth(
                policy = settings.policy,
                decisions = AccountCacheState.savedRelayAuthDecisions(File(dataDir.appDir, "accounts/${identity.pubKeyHex}").toOkioPath()),
            )
        }

        const val MARMOT_PLATFORM = AmyMarmotStores.PLATFORM

        /** How amy introduces itself to a NIP-46 signer it logs in through. */
        val CLIENT_METADATA = BunkerClientMetadata(name = "amy", url = "https://github.com/vitorpamplona/amethyst")

        /** The shared settings under [dataDir], the file the account's stores use: for a verb that needs one of them and no account. */
        fun sharedSettings(dataDir: DataDir): DataStore<Preferences> = Stores.forDir(dataDir).appStores.sharedSettings()
    }
}

/**
 * The account key, read where amy keeps it ([Identity], loaded from `identity.json` and the
 * secret store): the session store asks here and amy's files stay as they are. Saving and
 * deleting are amy's `login`/`logoff`, so both are no-ops here.
 */
class AmyIdentityVault(
    private val identity: () -> Identity?,
) : PrivateKeyVault {
    override suspend fun get(npub: String): String? = identity()?.let { id -> id.privKeyHex?.takeIf { npub == id.npub } }

    override suspend fun save(
        npub: String,
        privKeyHex: String,
    ) {}

    override suspend fun delete(npub: String) {}
}
