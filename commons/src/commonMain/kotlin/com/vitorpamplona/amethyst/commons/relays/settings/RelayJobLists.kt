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
package com.vitorpamplona.amethyst.commons.relays.settings

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip51Lists.relayLists.GenericRelayListCache
import com.vitorpamplona.amethyst.commons.model.nip65ListOf
import com.vitorpamplona.amethyst.commons.model.nip82SoftwareApps.DEFAULT_APP_CATALOG_RELAYS
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.tags.relaySet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** Relay lists by job. */
typealias RelaysByJob = Map<RelayJob, List<NormalizedRelayUrl>>

/** Jobs saved together: the outbox and the inbox are one NIP-65 event, every other list has its own. */
enum class RelayListUnit(
    val jobs: List<RelayJob>,
) {
    NIP65(listOf(RelayJob.OUTBOX, RelayJob.INBOX)),
    DM_INBOX(listOf(RelayJob.DM_INBOX)),
    KEY_PACKAGE(listOf(RelayJob.KEY_PACKAGE)),
    INDEXER(listOf(RelayJob.INDEXER)),
    SEARCH(listOf(RelayJob.SEARCH)),
    PRIVATE_HOME(listOf(RelayJob.PRIVATE_HOME)),
    LOCAL(listOf(RelayJob.LOCAL)),
    FAVORITE(listOf(RelayJob.FAVORITE)),
    BROADCAST(listOf(RelayJob.BROADCAST)),
    PROXY(listOf(RelayJob.PROXY)),
    TRUSTED(listOf(RelayJob.TRUSTED)),
    GRASP(listOf(RelayJob.GRASP)),
    APP_CATALOG(listOf(RelayJob.APP_CATALOG)),
    BLOCKED(listOf(RelayJob.BLOCKED)),
    ;

    companion object {
        fun of(job: RelayJob): RelayListUnit = entries.first { job in it.jobs }
    }
}

/** What [RelaySettingsEditor] reads and saves: the account's relay lists. */
interface RelayJobLists {
    /** The user's own list for [job], never the defaults the app falls back to. */
    fun current(job: RelayJob): List<NormalizedRelayUrl>

    /** False while [current] may lack private relays: the signer has not decrypted them, or failed to. */
    fun isReadable(job: RelayJob): Boolean = true

    /**
     * The user's own list for [job] with its private relays decrypted, asking the signer if need be.
     * Throws when the signer can't: a save must not guess what it is replacing.
     */
    suspend fun listed(job: RelayJob): List<NormalizedRelayUrl>

    /** Emits when the account's list for [job] changes; read it with [current]. */
    fun changes(job: RelayJob): Flow<*>

    /** The defaults the app uses for the jobs the user has no list for. */
    val assumedDefaults: Flow<Map<RelayJob, Set<NormalizedRelayUrl>>>

    /** Signs and publishes the lists of [unit]. Throws when it could not be saved. */
    suspend fun save(
        unit: RelayListUnit,
        relays: RelaysByJob,
    )
}

class AccountRelayJobLists(
    private val account: Account,
) : RelayJobLists {
    private fun flowOf(job: RelayJob): StateFlow<Set<NormalizedRelayUrl>> =
        when (job) {
            RelayJob.OUTBOX -> account.nip65RelayList.outboxFlowNoDefaults
            RelayJob.INBOX -> account.nip65RelayList.inboxFlowNoDefaults
            RelayJob.DM_INBOX -> account.dmRelayList.flow
            RelayJob.KEY_PACKAGE -> account.keyPackageRelayList.flow
            RelayJob.INDEXER -> account.indexerRelayList.flowNoDefaults
            RelayJob.SEARCH -> account.searchRelayList.flowNoDefaults
            RelayJob.PRIVATE_HOME -> account.privateStorageRelayList.flow
            RelayJob.LOCAL -> account.localRelayList.flow
            RelayJob.FAVORITE -> account.favoriteRelayList.flow
            RelayJob.BROADCAST -> account.broadcastRelayList.flow
            RelayJob.PROXY -> account.proxyRelayList.flow
            RelayJob.TRUSTED -> account.trustedRelayList.flow
            RelayJob.GRASP -> account.graspRelayList.flowNoDefaults
            RelayJob.APP_CATALOG -> account.appCatalogRelayList.flowNoDefaults
            RelayJob.BLOCKED -> account.blockedRelayList.flow
        }

    override fun current(job: RelayJob): List<NormalizedRelayUrl> =
        when (job) {
            // From the event itself: these two are saved together, and their flows don't change at the same instant.
            RelayJob.OUTBOX -> account.nip65RelayList.run { normalizeNIP65WriteRelayListNoDefaults(nip65ListNote) }.toList()

            RelayJob.INBOX -> account.nip65RelayList.run { normalizeNIP65ReadRelayListNoDefaults(nip65ListNote) }.toList()

            RelayJob.APP_CATALOG -> account.appCatalogRelayList.listedRelaysPrecached()

            // The event rather than the flow, which is a step behind while it decrypts a new version.
            else -> (privateList(job)?.precached() ?: flowOf(job).value).toList()
        }

    override fun isReadable(job: RelayJob): Boolean =
        when {
            // Will never be decrypted: the public part is all there is to show.
            !account.signer.isWriteable() -> true

            job == RelayJob.APP_CATALOG -> account.appCatalogRelayList.isDecrypted()

            else -> privateList(job)?.isDecrypted() ?: true
        }

    override suspend fun listed(job: RelayJob): List<NormalizedRelayUrl> = if (job == RelayJob.APP_CATALOG) account.appCatalogRelayList.listedRelays() else privateList(job)?.listed(account.signer) ?: current(job)

    /** The list of [job] when it can hold private relays. */
    private fun privateList(job: RelayJob): PrivateRelayList<*>? =
        when (job) {
            RelayJob.INDEXER -> account.indexerRelayList.run { PrivateRelayList(getIndexerRelayList(), decryptionCache) }
            RelayJob.SEARCH -> account.searchRelayList.run { PrivateRelayList(getSearchRelayList(), decryptionCache) }
            RelayJob.PRIVATE_HOME -> account.privateStorageRelayList.run { PrivateRelayList(getPrivateOutboxRelayList(), decryptionCache) }
            RelayJob.FAVORITE -> account.favoriteRelayList.run { PrivateRelayList(getFavoriteRelayList(), decryptionCache) }
            RelayJob.BROADCAST -> account.broadcastRelayList.run { PrivateRelayList(getBroadcastRelayList(), decryptionCache) }
            RelayJob.PROXY -> account.proxyRelayList.run { PrivateRelayList(getProxyRelayList(), decryptionCache) }
            RelayJob.TRUSTED -> account.trustedRelayList.run { PrivateRelayList(getTrustedRelayList(), decryptionCache) }
            RelayJob.BLOCKED -> account.blockedRelayList.run { PrivateRelayList(getBlockedRelayList(), decryptionCache) }
            RelayJob.APP_CATALOG, RelayJob.OUTBOX, RelayJob.INBOX, RelayJob.DM_INBOX, RelayJob.KEY_PACKAGE, RelayJob.LOCAL, RelayJob.GRASP -> null
        }

    private class PrivateRelayList<T : PrivateTagArrayEvent>(
        private val event: T?,
        private val cache: GenericRelayListCache<T>,
    ) {
        fun isDecrypted() = event == null || event.content.isBlank() || cache.cachedPrivateLists.cachedPrivateTags(event) != null

        /** What is known without asking the signer; null without an event. */
        fun precached(): Set<NormalizedRelayUrl>? = event?.let { cache.cachedRelays(it) }

        suspend fun listed(signer: NostrSigner): List<NormalizedRelayUrl> {
            if (event == null) return emptyList()
            if (event.content.isBlank()) return event.tags.relaySet().toList()
            // The cache answers null when the signer failed: ask once more, and give up if it fails again.
            val privateTags =
                cache.cachedPrivateLists.privateTags(event)
                    ?: event.privateTags(signer)
                    ?: throw SignerExceptions.UnauthorizedDecryptionException()
            return (event.tags + privateTags).relaySet().toList()
        }
    }

    // As lists: a set equals its reordering, and a new order is a change.
    override fun changes(job: RelayJob): Flow<*> = flowOf(job).map { it.toList() }

    override val assumedDefaults: Flow<Map<RelayJob, Set<NormalizedRelayUrl>>> =
        combine(
            account.nip65RelayList.assumedDefaultsFlow,
            account.indexerRelayList.assumedDefaultsFlow,
            account.searchRelayList.assumedDefaultsFlow,
            account.graspRelayList.assumedDefaultsFlow,
            account.appCatalogRelayList.flowNoDefaults,
        ) { nip65, indexer, search, grasp, _ ->
            mapOf(
                RelayJob.OUTBOX to nip65,
                RelayJob.INBOX to nip65,
                RelayJob.INDEXER to indexer,
                RelayJob.SEARCH to search,
                RelayJob.GRASP to grasp,
                RelayJob.APP_CATALOG to if (account.appCatalogRelayList.getList() == null) DEFAULT_APP_CATALOG_RELAYS else emptySet(),
            )
        }

    override suspend fun save(
        unit: RelayListUnit,
        relays: RelaysByJob,
    ) {
        fun of(job: RelayJob) = relays[job].orEmpty()

        when (unit) {
            RelayListUnit.NIP65 -> account.sendNip65RelayList(nip65ListOf(writes = of(RelayJob.OUTBOX).toSet(), reads = of(RelayJob.INBOX).toSet()))
            RelayListUnit.DM_INBOX -> account.saveDMRelayList(of(RelayJob.DM_INBOX))
            RelayListUnit.KEY_PACKAGE -> account.saveKeyPackageRelayList(of(RelayJob.KEY_PACKAGE))
            RelayListUnit.INDEXER -> account.saveIndexerRelayList(of(RelayJob.INDEXER))
            RelayListUnit.SEARCH -> account.saveSearchRelayList(of(RelayJob.SEARCH))
            RelayListUnit.PRIVATE_HOME -> account.savePrivateOutboxRelayList(of(RelayJob.PRIVATE_HOME))
            RelayListUnit.LOCAL -> account.saveLocalRelayList(of(RelayJob.LOCAL))
            RelayListUnit.FAVORITE -> account.saveFavoriteRelayList(of(RelayJob.FAVORITE))
            RelayListUnit.BROADCAST -> account.saveBroadcastRelayList(of(RelayJob.BROADCAST))
            RelayListUnit.PROXY -> account.saveProxyRelayList(of(RelayJob.PROXY))
            RelayListUnit.TRUSTED -> account.saveTrustedRelayList(of(RelayJob.TRUSTED))
            RelayListUnit.GRASP -> account.saveGraspRelayList(of(RelayJob.GRASP))
            RelayListUnit.APP_CATALOG -> account.saveAppCatalogRelayList(of(RelayJob.APP_CATALOG))
            RelayListUnit.BLOCKED -> account.saveBlockedRelayList(of(RelayJob.BLOCKED))
        }
    }
}
