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
package com.vitorpamplona.amethyst.commons.graph

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.vitorpamplona.amethyst.commons.account.AccountSessionHooks
import com.vitorpamplona.amethyst.commons.account.AccountSessionStore
import com.vitorpamplona.amethyst.commons.account.AccountStoreFactory
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46ClientStore
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.localSigner.LocalSignerPort
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.GeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotHistoryBlobs
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.relayClient.RelayDialParking
import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.Nip11CachedRetriever
import com.vitorpamplona.amethyst.commons.service.AppForeground
import com.vitorpamplona.amethyst.commons.service.UsageCounter
import com.vitorpamplona.amethyst.commons.service.georelay.GeoRelay
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.amethyst.commons.tor.SignerRelayRouting
import com.vitorpamplona.amethyst.commons.tor.TorRelayState
import com.vitorpamplona.cordn.client.CordnBlobCipher
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqSeedStore
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip03Timestamp.OtsResolver
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.EsploraHttpTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import okio.Path

/**
 * What a front end hands [AppGraph]: the pieces only the platform can make (its sockets, HTTP
 * routes, key storage, files, dialogs, notifications) and its answer for every piece it goes without.
 *
 * Nothing here has a default, on purpose. A node a new feature adds to the graph becomes a new member
 * here, and then Android, the desktop, iOS and amy each fail to compile until they provide it or
 * decline it out loud (`null`, `None`, `{ it }`, a comment saying why). The three hand-wired graphs
 * this replaced each missed pieces the others had (iOS ran without zap-receipt validation, without
 * NIP-11 and with no Cashu counters for new accounts; the desktop without the NIP-29 stores), and
 * nobody noticed until a review read them side by side.
 *
 * Members are read when the graph builds the node that needs them: the relay nodes in [AppGraph]'s
 * constructor, the account nodes on first use of [AppGraph.accountsCache]. So a member may read a
 * field of the platform's own module that is set up after the graph, as long as it is set by then.
 */
interface PlatformFactories {
    // ---------------------------------------------------------------- process

    /** The app-wide IO scope every long-lived node runs in. */
    val scope: CoroutineScope

    val isDebug: Boolean

    /** The running app's version name, handed to every account. */
    val appVersion: String

    /** The app's private files: `accounts/` and `relay_health.json` go here. */
    val filesDir: Path

    /** The device-global settings store (the NIP-29 deletion and admin caches, per-account local state). */
    val sharedSettingsStore: DataStore<Preferences>

    // ---------------------------------------------------------------- relays

    /**
     * The platform's relay pool over its own sockets (Tor routing, DNS, frame decoder). The graph
     * wraps it in the app's blocked-relay and local-relay layers (`buildAppRelayClient`).
     */
    fun baseRelayClient(): INostrClient

    /** What holds [baseRelayClient] back from relays that keep failing, forgiven when the user sends an order again. Null: nothing does. */
    val dialParking: RelayDialParking?

    /**
     * Whether [url] may be dialed now: false while its route isn't up (it goes through Tor, and Tor
     * hasn't connected). True everywhere on a front end that runs no Tor.
     */
    fun canDialRelay(url: NormalizedRelayUrl): Boolean = true

    /**
     * A throwaway pool for each bulk sync (Web of Trust, local relay), on the same sockets but never
     * filed into the cache. Null turns both syncs off.
     */
    val sideClientBuilder: (() -> INostrClient)?

    /**
     * Which relays go through Tor, for the money, signer and relay routes and the latency monitor's
     * comparisons. Null: this front end runs no Tor, and every relay is direct.
     */
    val torRelayState: TorRelayState?

    /** Hears which relays a sign-in with a remote signer talks through, while it runs. */
    val signerRelayRouting: SignerRelayRouting get() = torRelayState ?: SignerRelayRouting.None

    /** The relays' NIP-11 documents, each fetched over the relay's own route. */
    val nip11Cache: Nip11CachedRetriever

    /** NIP-05 lookups over the platform's NIP-05 route. */
    val nip05Client: Nip05Client

    // ---------------------------------------------------------------- the cache's shell

    /** Where NIP-95 blobs spill from memory. Read on the first NIP-95 event. */
    fun nip95Directory(): Path?

    /** The resource-usage ledger's counter; [UsageCounter.None] where nothing reads it. */
    val usageCounter: UsageCounter

    /** LNURL over the money route: NIP-57 Appendix F checks every zap receipt through it. */
    val lnurlTransport: LnurlHttpTransport

    /** The block explorer's HTTP, over the money route, for on-chain zaps and the on-chain wallet. */
    val esploraTransport: EsploraHttpTransport

    /** The user's own block explorer (OpenTimestamps settings), or null for the default. */
    fun customBitcoinExplorerUrl(): String?

    /** Whether a request to [url] goes through Tor as a money operation (picks the default explorer). */
    fun usesTorForMoney(url: String): Boolean

    /**
     * Fetches the live georelays directory over the relay-directory route. Null keeps the geohash
     * chats on the built-in directory.
     */
    val geoRelayDirectoryLoader: (suspend () -> List<GeoRelay>)?

    // ---------------------------------------------------------------- accounts

    /** The saved logins: the roster, the current one and each one's settings. */
    val sessionStore: AccountSessionStore

    /** Persists one account's settings (where [sessionStore] keeps them). */
    suspend fun saveAccountSettings(settings: AccountSettings)

    /** What the platform does around a login, a switch and a removal. */
    val sessionHooks: AccountSessionHooks

    /** The device's location as geohashes; a flow that never leaves `LackPermission` declines it. */
    fun geolocation(): StateFlow<LocationResult>

    /** Cashu mints over the money route. */
    val cashuMintTransport: MintHttpTransport

    /** The signer of an account kept in a signer app (Android's NIP-55); null for none here. */
    fun externalSigner(
        pubKey: HexKey,
        packageName: String,
    ): NostrSigner?

    /** Encrypts the Cordn group files; null keeps Cordn's state in memory only. */
    val cordnBlobCipher: (() -> CordnBlobCipher)?

    /** OpenTimestamps calendars and explorer, Tor-aware. */
    fun otsResolver(): OtsResolver

    /** App-wide media decryption keys. */
    val encryptionKeyCache: EncryptionKeyCache

    /** Announces Marmot Welcomes and group messages; [MarmotGroupNotifier.None] where nothing shows them. */
    fun marmotNotifier(): MarmotGroupNotifier

    /** The NIP-46 bunker's consent dialogs; [Nip46ConsentPrompter.Unanswered] where none can be shown. */
    val nip46Consent: Nip46ConsentPrompter

    /** One account's geohash-chat identity store. */
    fun geohashIdentityStore(pubKey: HexKey): GeohashIdentityStore

    /** Opens each account's at-rest stores (Marmot, device groups) in its directory. */
    val accountStores: AccountStoreFactory

    /** The proof-of-work queue posts mine in; null where posts are never mined. */
    fun powQueue(): PoWPublishQueue?

    /** Wraps every account signer for the resource ledger; `it` unchanged for none. */
    fun meterSigner(signer: NostrSigner): NostrSigner

    /** The Connected Apps signer permissions (NIP-46 bunker and napplets). */
    val signerPermissionStore: NostrSignerPermissionStore

    /** The connected NIP-46 clients' names and relays. */
    val nip46ClientStore: Nip46ClientStore

    /** Who this app says it is to a NIP-46 remote signer. */
    val remoteSignerMetadata: BunkerClientMetadata

    /** This device's own client-tag switch, over the account's synced one; null (the apps) follows the account's. */
    fun clientTagOverride(): Boolean? = null

    /** The computer's NIP-5F socket; null where there is none. */
    val localSignerPort: LocalSignerPort?

    /** Blossom for Marmot device-group histories, per account; null for none. */
    val marmotHistoryBlobs: ((Account) -> MarmotHistoryBlobs?)?

    /** The account's post-quantum Marmot seed in secure storage; null keeps that identity off. */
    val marmotPqSeedStore: AccountPqSeedStore?

    /** MLS ciphersuites forced on every account (a test's variable); null lets each account choose. */
    val marmotCiphersuites: List<Int>?

    /** False on a metered network: background Web of Trust downloads wait. */
    fun canDownloadLargeFiles(): Boolean

    /** True where the platform can't tell whether the network is metered: the user is then asked first. */
    fun asksBeforeLargeDownloads(): Boolean = false

    /** Anything else the front end does with each account it builds. */
    fun onAccountCreated(account: Account)

    /**
     * Whether each account starts its background work as it is built ([Account.eagerBackgroundWork]):
     * the Marmot and cordn restores, the NWC backup watcher, the Concord Direct Invite sweep. The
     * apps do; a one-shot front end whose verbs use little of it (amy) says false, and Marmot then
     * restores on first use.
     */
    val eagerAccountBackgroundWork: Boolean get() = true

    /** Whether the app is in front (each platform's shim); cordn's online and typing follow it. */
    val appForeground: AppForeground get() = AppForeground.ALWAYS
}
