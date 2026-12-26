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
package com.vitorpamplona.amethyst.commons.model.trustedAssertions

import com.vitorpamplona.amethyst.commons.defaults.DEFAULT_TRUST_OBSERVER
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.NoteState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip85TrustedAssertions.TrustProviderListDecryptionCache
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.wot.network.ResolvedProvider
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.TrustProviderListEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.serviceProviderSet
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ProviderTypes
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import com.vitorpamplona.amethyst.commons.model.nip85TrustedAssertions.TrustProviderListState as ITrustProviderListState

class TrustProviderListState(
    val signer: NostrSigner,
    val cache: LocalCache,
    val decryptionCache: TrustProviderListDecryptionCache,
    val scope: CoroutineScope,
    val settings: AccountSettings,
    /** How long a list that is neither loaded nor backed up stays unknown before it reads as "none". */
    private val listWaitMs: Long = LIST_WAIT_MS,
    /** The account whose kind 10040 stands in for the user's while they have none. */
    val houseObserver: HexKey = DEFAULT_TRUST_OBSERVER,
) : ITrustProviderListState {
    // Creates a long-term reference for this note so that the GC doesn't collect the note it self
    val trustProviderListNote = cache.getOrCreateAddressableNote(getTrustProviderListAddress())

    fun getTrustProviderListAddress() = TrustProviderListEvent.createAddress(signer.pubKey)

    fun getTrustProviderListFlow(): StateFlow<NoteState> = trustProviderListNote.flow().metadata.stateFlow

    fun getTrustProviderList(): TrustProviderListEvent? = trustProviderListNote.event as? TrustProviderListEvent

    /**
     * The house observer's kind 10040 ([houseObserver]), which stands in for the user's
     * own while they have none. Kept referenced so the cache keeps it; the account fetches it.
     */
    val houseListNote = cache.getOrCreateAddressableNote(TrustProviderListEvent.createAddress(houseObserver))

    fun getHouseList(): TrustProviderListEvent? = houseListNote.event as? TrustProviderListEvent

    /** Whether the user has a kind 10040 of their own (read, or backed up), even an empty one. */
    fun hasOwnList(): Boolean = getTrustProviderList() != null || settings.backupTrustProviderList != null

    private fun ownList(note: Note): TrustProviderListEvent? = note.event as? TrustProviderListEvent ?: settings.backupTrustProviderList

    /** The user's note and the house observer's, whenever either changes. */
    private val listNotes: Flow<Pair<Note, Note>> =
        combine(getTrustProviderListFlow(), houseListNote.flow().metadata.stateFlow) { own, house -> own.note to house.note }

    /**
     * A new kind 10040 in which the user-score entries name [providerKey] on [relay]. See
     * [withScoreProvider] (the free function), which this applies to the current list.
     */
    suspend fun withScoreProvider(
        providerKey: HexKey,
        relay: NormalizedRelayUrl,
        isPrivate: Boolean,
    ): TrustProviderListEvent = withScoreProvider(getTrustProviderList() ?: settings.backupTrustProviderList, providerKey, relay, isPrivate, signer)

    /** A new kind 10040 with [rows] in it. See [withProviderRows] (the free function). */
    suspend fun withProviderRows(
        rows: List<TrustProviderRow>,
        isPrivate: Boolean,
    ): TrustProviderListEvent = withProviderRows(getTrustProviderList() ?: settings.backupTrustProviderList, rows, isPrivate, signer)

    /**
     * A new kind 10040 without the score provider's rows, or null when there is nothing to remove.
     * A user on the house view ([usesHouseDefault]) gets an empty list of their own: it is how they
     * turn Web of Trust off, as any 10040 of theirs replaces the house one, on every device.
     */
    suspend fun withoutScoreProvider(): TrustProviderListEvent? {
        val own = getTrustProviderList() ?: settings.backupTrustProviderList
        if (own == null) return if (getHouseList() != null) signer.sign(TimeUtils.now(), TrustProviderListEvent.KIND, emptyArray(), "") else null
        return withoutScoreProvider(own, signer)
    }

    /**
     * The providers in use: the user's list (or its backup), else the public rows of the house
     * observer's (its private part, if any, is not for us to read).
     */
    suspend fun trustProviderListWithBackup(
        note: Note,
        house: Note = houseListNote,
    ): Set<ServiceProviderTag> {
        val own = ownList(note) ?: return (house.event as? TrustProviderListEvent)?.tags?.serviceProviderSet() ?: emptySet()
        return decryptionCache.serviceProviderSet(own)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val liveTrustProviderList: StateFlow<Set<ServiceProviderTag>> =
        listNotes
            .transformLatest { (own, house) ->
                emit(trustProviderListWithBackup(own, house))
            }.onStart {
                emit(trustProviderListWithBackup(trustProviderListNote))
            }.flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                emptySet(),
            )

    /**
     * The relays the user's providers publish on. The user named them in their own list, so they
     * count among the user's relays: with default privacy settings that means clearnet, not Tor
     * (a provider's first download moves tens of MB through it).
     */
    val liveRelays: StateFlow<Set<NormalizedRelayUrl>> =
        liveTrustProviderList
            .map { providers -> providers.mapTo(HashSet()) { it.relayUrl } }
            .stateIn(scope, SharingStarted.Eagerly, liveTrustProviderList.value.mapTo(HashSet()) { it.relayUrl })

    /**
     * True while the providers in use are the house observer's ([houseObserver]): the
     * user has no kind 10040 of their own. The house view is the same for everyone, so screens
     * that invite the user to set up their own keep inviting them while this holds.
     */
    val usesHouseDefault: StateFlow<Boolean> =
        listNotes
            .map { (own, house) -> ownList(own) == null && house.event is TrustProviderListEvent }
            .stateIn(scope, SharingStarted.Eagerly, !hasOwnList() && getHouseList() != null)

    /**
     * The wait for the user's own list ([listWaitMs]) is over. Declared before the flow below, which
     * starts collecting during construction: an initializer after it could reset a true to false.
     */
    @Volatile
    private var waitedForOwnList = false

    /**
     * The list once it is known for sure: read (or its backup), with its private part decrypted.
     * Null until then, and while the private part cannot be decrypted (a signer that is not
     * available), so "not known yet" never reads as "no providers".
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val resolvedTrustProviderList: StateFlow<Set<ServiceProviderTag>?> =
        listNotes
            // The note flows are StateFlows, so their current notes arrive first; no onStart, whose
            // retries would hold off a newer 10040 until the next pause ended.
            .transformLatest { (own, house) -> emitResolved(own, house) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * Emits [note]'s providers once known. When the private part cannot be decrypted yet (an
     * external signer that refuses in the background), tries again with a growing pause, so a
     * process woken by a push still resolves once the user opens the app.
     */
    private suspend fun FlowCollector<Set<ServiceProviderTag>?>.emitResolved(
        note: Note,
        house: Note,
    ) {
        if (ownList(note) == null) {
            // Neither the list nor its backup (a transient login keeps no settings): it hasn't come
            // from the relays yet, or the user has none. Read as "none" at once, it made
            // TrustNetworkState delete the network on disk, which a second later, when the list
            // arrived, was downloaded and verified again (157k cards). It stays unknown for a while
            // instead; a list that arrives meanwhile restarts this (transformLatest) and resolves at once.
            // Once only: a house list arriving later restarts this too, and need not wait again.
            if (!waitedForOwnList) {
                delay(listWaitMs)
                waitedForOwnList = true
            }
            // The user has none: the house observer's list stands in. Until it arrives (offline,
            // its relays slow) the answer stays unknown, which keeps the house network on disk.
            val houseList = house.event as? TrustProviderListEvent ?: return
            emit(houseList.tags.serviceProviderSet())
            return
        }
        var pauseMs = 15_000L
        while (true) {
            val resolved = resolvedProviders(note)
            emit(resolved)
            if (resolved != null) return
            delay(pauseMs)
            pauseMs = (pauseMs * 2).coerceAtMost(10 * 60_000L)
        }
    }

    private suspend fun resolvedProviders(note: Note): Set<ServiceProviderTag>? {
        val event = ownList(note) ?: return emptySet()
        return event.knownProviders { decryptionCache.cachedPrivateLists.privateTags(it) }
    }

    /** The rank provider once the list is known for sure (see [resolvedTrustProviderList]). */
    val resolvedRankProvider: StateFlow<ResolvedProvider?> =
        resolvedTrustProviderList
            .map { providers -> providers?.rankChoice() }
            .stateIn(scope, SharingStarted.Eagerly, null)

    @OptIn(ExperimentalCoroutinesApi::class)
    override val liveUserRankProvider: StateFlow<ServiceProviderTag?> =
        liveTrustProviderList
            .map {
                it.firstOrNull { it.service == ProviderTypes.rank }
            }.onStart {
                emit(
                    liveTrustProviderList.value.firstOrNull {
                        it.service == ProviderTypes.rank
                    },
                )
            }.flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                null,
            )

    /**
     * The rank provider the user chose: [liveUserRankProvider], but null on the house view. For what
     * ranks through the user's own key rather than the provider's cards: the front page asks the
     * search relay for `observer:<user>`, which ranks nothing for someone who never signed up.
     */
    val liveOwnRankProvider: StateFlow<ServiceProviderTag?> =
        combine(liveUserRankProvider, usesHouseDefault) { rank, house -> rank.takeUnless { house } }
            .stateIn(scope, SharingStarted.Eagerly, liveUserRankProvider.value.takeUnless { usesHouseDefault.value })

    @OptIn(ExperimentalCoroutinesApi::class)
    override val liveUserFollowerCount: StateFlow<ServiceProviderTag?> =
        liveTrustProviderList
            .map { tagList ->
                tagList.firstOrNull { it.service == ProviderTypes.followerCount }
            }.onStart {
                emit(
                    liveTrustProviderList.value.firstOrNull { it.service == ProviderTypes.followerCount },
                )
            }.flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                null,
            )

    init {
        settings.backupTrustProviderList?.let { event ->
            Log.d("AccountRegisterObservers", "Loading saved ephemeral chat list")
            @OptIn(DelicateCoroutinesApi::class)
            scope.launch(Dispatchers.IO) {
                LocalCache.justConsumeMyOwnEvent(event)
            }
        }

        scope.launch(Dispatchers.IO) {
            Log.d("AccountRegisterObservers", "TrustProviderList Collector Start")
            getTrustProviderListFlow().collect { noteState ->
                Log.d("AccountRegisterObservers") { "TrustProviderList List for ${signer.pubKey}" }
                (noteState.note.event as? TrustProviderListEvent)?.let {
                    settings.updateTrustProviderListTo(it)
                }
            }
        }
    }

    companion object {
        /** Relays answer for the user's own list in a second or two; Tor and slow relays take longer. */
        const val LIST_WAIT_MS = 30_000L
    }
}
