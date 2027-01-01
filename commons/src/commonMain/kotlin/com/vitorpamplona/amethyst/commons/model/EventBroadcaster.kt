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
package com.vitorpamplona.amethyst.commons.model

import androidx.collection.LruCache
import com.vitorpamplona.amethyst.commons.defaults.DefaultNIP65RelaySet
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.filter
import com.vitorpamplona.amethyst.commons.model.rooms.isInRoom
import com.vitorpamplona.amethyst.commons.notices.NoteActionNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.taggedAs
import com.vitorpamplona.amethyst.commons.relays.dialableFromOthers
import com.vitorpamplona.amethyst.commons.util.ShareSite
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchFirst
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isLocalHost
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.Entity
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEmbed
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip60Cashu.wallet.CashuWalletEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.Log

/**
 * The pubkeys an `a`-tagging event addresses, read straight from the coordinates
 * (`kind:pubkey:dTag`) rather than from whatever the local cache happens to hold.
 *
 * This is what lets [EventBroadcaster] route to an addressed author's inbox relays when the
 * addressable itself was never cached on this device - a NIP-52 RSVP being the motivating case,
 * since its `a` tag is the only thing tying it to the appointment's host.
 *
 * Unparseable coordinates are dropped; the result is deduplicated because an event may address
 * several addressables by the same author (a calendar listing its own appointments).
 */
fun addressedAuthors(event: AddressHintProvider): Set<HexKey> = event.linkedAddressIds().mapNotNullTo(mutableSetOf()) { Address.parse(it)?.pubKeyHex }

/**
 * The sign-and-publish choke point for an [Account]: computes the relay set an
 * event should be broadcast to (NIP-65 outbox model, relay hints, channel home
 * relays, broadcast lists, DM inboxes) and owns every publish path - automatic,
 * outbox-only, everywhere, private-relay-list, anonymous, and rebroadcast.
 *
 * Feature orchestration on [Account] (and the Account*Actions classes) should
 * funnel every publish through this class instead of calling the relay client
 * directly.
 */
class EventBroadcaster(
    private val account: Account,
) {
    /** Where each event goes: the routing policy, shared with amy (see [BroadcastRelayPlanner]). */
    val planner = BroadcastRelayPlanner(account.cache, AccountBroadcastRelaySource(account))

    fun computeRelayListToBroadcast(event: Event): Set<NormalizedRelayUrl> = planner.computeRelayListToBroadcast(event)

    fun computeRelayListToBroadcast(note: Note): Set<NormalizedRelayUrl> = planner.computeRelayListToBroadcast(note)

    suspend fun broadcast(note: Note) {
        broadcastTarget(note)?.let { (event, relays) -> account.client.publish(event, relays) }
    }

    /**
     * What [broadcast] sends for [note] and where, or null when there is nothing to send, so a
     * caller can track the publish with progress instead.
     */
    suspend fun broadcastTarget(note: Note): Pair<Event, Set<NormalizedRelayUrl>>? {
        val noteEvent = note.event ?: return null
        val host = note.rumorHost
        return if (host != null) {
            // Rumors are rebroadcast as their delivering envelope: the
            // cached copy is content-stripped, so download it and send it.
            // A just-sent note has no relays until its self-wrap echoes
            // back — fall back to our own DM inbox relays. Bare seals
            // (kind 13) carry no p tag, so that filter is wrap-only.
            val relays =
                note.relays.ifEmpty {
                    account.dmRelays.flow.value
                        .toList()
                }
            val filter =
                if (host.kind == SealEvent.KIND) {
                    Filter(
                        kinds = listOf(host.kind),
                        ids = listOf(host.id),
                    )
                } else {
                    Filter(
                        kinds = listOf(host.kind),
                        tags = mapOf("p" to listOf(account.pubKey)),
                        ids = listOf(host.id),
                    )
                }
            account.client
                .taggedAs(SubPurpose.DIRECT_MESSAGES, "Rebroadcast")
                .fetchFirst(
                    filters = relays.associateWith { _ -> listOf(filter) },
                )?.let { downloadedEvent ->
                    downloadedEvent to computeRelayListToBroadcast(downloadedEvent)
                }
        } else if (noteEvent.sig.isEmpty()) {
            // Rumor with no known wrap: publishing it would disclose the
            // private content to relays even though they reject the
            // missing signature.
            null
        } else {
            noteEvent to computeRelayListToBroadcast(note)
        }
    }

    fun sendAutomatic(events: List<Event>) = events.forEach { sendAutomatic(it) }

    fun sendAutomatic(event: Event?) {
        if (event == null) return
        val relays = computeRelayListToBroadcast(event)
        refuseIfUnroutableGroupEvent(relays, event)
        account.cache.justConsumeMyOwnEvent(event)
        account.client.publish(event, relays)
    }

    /**
     * Throws [UserNoticeException] ([NoteActionNotice.GroupHostUnknown]) when [event], or the
     * [targets] it acts on, belongs to a NIP-29 group and [relays] is empty: no host relay is known,
     * so publishing would reach no one while the cache shows the action as done. Throws
     * [NoteActionNotice.GroupHostRefusesKind] when a host chosen is known to refuse [event]'s
     * kind (a repost to Buzz). Callers check before they consume the event, so a refused action
     * leaves nothing behind.
     */
    fun refuseIfUnroutableGroupEvent(
        relays: Set<NormalizedRelayUrl>,
        event: Event?,
        targets: List<Note> = emptyList(),
    ) {
        if (planner.isUnroutableGroupEvent(relays, event, targets)) {
            Log.e("EventBroadcaster") { "Refused a NIP-29 group event whose host relay is unknown" }
            throw UserNoticeException(NoteActionNotice.GroupHostUnknown)
        }
        if (event != null && planner.isRefusedByGroupHost(relays, event)) {
            Log.e("EventBroadcaster") { "Refused a NIP-29 group event of kind ${event.kind}: a host of the group refuses that kind" }
            throw UserNoticeException(NoteActionNotice.GroupHostRefusesKind(event.kind))
        }
    }

    fun sendMyPublicAndPrivateOutbox(event: Event?) {
        if (event == null) return
        account.cache.justConsumeMyOwnEvent(event)
        account.client.publish(event, planner.computeMyListRelays())
    }

    fun sendMyPublicAndPrivateOutbox(events: List<Event>) {
        // The cache first: the screen follows it, and publishing waits on nothing the screen needs.
        events.forEach {
            account.cache.justConsumeMyOwnEvent(it)
            account.client.publish(it, planner.computeMyListRelays())
        }
    }

    /**
     * Publishes a re-signed backup that replaces a lossy version from another app. It goes
     * where a normal save of that event goes; lists of the user's own relays (NIP-65, DM,
     * key package) and the wallet go everywhere, and also to every relay the restored list
     * names, since the lossy version may have removed them from the outbox set. Profiles and
     * nutzap info go everywhere too, like their normal saves.
     */
    fun sendRestoredVersion(event: Event) {
        when (event) {
            is AdvertisedRelayListEvent -> sendEverywhereAnd(event, event.relays().mapTo(mutableSetOf()) { it.relayUrl })

            is DmRelayListEvent -> sendEverywhereAnd(event, event.allRelays().toSet())

            is KeyPackageRelayListEvent -> sendEverywhereAnd(event, event.allRelays().toSet())

            is CashuWalletEvent -> sendLiterallyEverywhere(event)

            // Profiles and nutzap info are normally saved everywhere so others can find them;
            // the restore must reach the same relays or they keep serving the lossy version.
            is MetadataEvent -> sendLiterallyEverywhere(event)

            is NutzapInfoEvent -> sendEverywhereAnd(event, event.relays().toSet())

            else -> sendMyPublicAndPrivateOutbox(event)
        }
    }

    private fun sendEverywhereAnd(
        event: Event,
        extraRelays: Set<NormalizedRelayUrl>,
    ) {
        account.cache.justConsumeMyOwnEvent(event)
        account.client.publish(event, account.followPlusAllMineWithIndex.flow.value + account.client.availableRelaysFlow().value + extraRelays)
    }

    fun sendLiterallyEverywhere(
        event: Event,
        /** Relays somebody else asked for this event on; their local ones are left out unless they are ours too. */
        alsoTo: List<NormalizedRelayUrl> = emptyList(),
    ) {
        account.cache.justConsumeMyOwnEvent(event)
        val everywhere = planner.computeEverywhereRelays()
        account.client.publish(event, everywhere + alsoTo.dialableFromOthers(everywhere))
    }

    /**
     * Copies [note] to the share relay once the user has shared its web link, so the page the link
     * opens ([ShareSite.link]) can find it wherever it was posted. Private, relay-gated and
     * already-copied content is left out: see [ShareRelayPolicy].
     *
     * The share relay is usually outside the user's lists, so their Tor settings may route it
     * through Tor; while Tor is down the copy waits there, as the user's other untrusted relays do.
     */
    fun pushToShareRelay(note: Note) = pushToShareRelay(ShareRelayPolicy.eventsToPush(note, ::cachedProfile, ::isPublicRelay))

    /** Copies [user]'s profile and relay list to the share relay once their web link is shared. */
    fun pushToShareRelay(user: User) = pushToShareRelay(ShareRelayPolicy.eventsToPush(user, ::cachedProfile, ::isPublicRelay))

    /**
     * Events already copied to the share relay this session. The policy skips what the cache saw on
     * that relay, but the cache records a relay's OK only for events it keys by id, not for profiles
     * and relay lists, and records nothing while the copy waits (Tor down); this keeps a second share
     * from sending them again.
     */
    private val copiedToShareRelay = LruCache<HexKey, Unit>(1000)

    private fun pushToShareRelay(events: List<Event>) {
        val fresh = events.filter { copiedToShareRelay.put(it.id, Unit) == null }
        if (fresh.isEmpty()) return
        Log.d("EventBroadcaster") { "Copying ${fresh.size} shared events (kinds ${fresh.map { it.kind }}) to ${ShareSite.RELAYS.map { it.url }}" }
        fresh.forEach { account.client.publish(it, ShareSite.RELAYS) }
    }

    private fun cachedProfile(user: User) = account.cache.getAddressableNoteIfExists(Address(MetadataEvent.KIND, user.pubkeyHex, ""))

    /**
     * Whether a relay serves the public: not on this machine or network, not one of the user's local
     * or private storage relays, and (when its NIP-11 document is cached) not one that requires AUTH.
     */
    private fun isPublicRelay(relay: NormalizedRelayUrl): Boolean =
        !relay.isLocalHost() &&
            relay !in account.localRelayList.flow.value &&
            relay !in account.privateStorageRelayList.flow.value &&
            account.cache.appHost.nip11Cache
                .peek(relay)
                ?.limitation
                ?.auth_required != true

    suspend fun <T : Event> signAndSendPrivately(
        template: EventTemplate<T>,
        relayList: Set<NormalizedRelayUrl>,
    ) {
        val event = account.signer.sign(template)
        account.cache.justConsumeMyOwnEvent(event)
        account.client.publish(event, relayList)
    }

    /**
     * Sign [template] with an arbitrary [signer] (e.g. a per-geohash ephemeral
     * identity that is deliberately NOT this account's key) and publish to exactly
     * [relayList]. Used by geohash location chat, where authorship inside a cell
     * must not be linkable to the user's npub.
     */
    suspend fun <T : Event> signWithAndSendPrivately(
        template: EventTemplate<T>,
        signer: NostrSigner,
        relayList: Set<NormalizedRelayUrl>,
    ): T {
        refuseIfCitesPrivateNote(template.tags, template.content)
        // Not the account's signer, so its own check does not run.
        account.signer.refuseSecretKey(template)
        val event = signer.sign(template)
        account.cache.justConsumeMyOwnEvent(event)
        if (relayList.isNotEmpty()) account.client.publish(event, relayList)
        return event
    }

    /**
     * Throws [UserNoticeException] ([NoteActionNotice.CitesPrivateNote]) when an event with
     * [tags] and [content] would cite a note this device holds privately: by `e`/`E`/`q` or
     * `a`/`A` tag, or by a `nostr:` link in [content] that no tag repeats. Every public publish
     * path calls it before signing: a private note's id must never land on a public relay,
     * whichever composer or action forgot to check, and a refusal that says why beats a silent
     * leak. See [isPrivatelyHeld] for what counts.
     */
    fun refuseIfCitesPrivateNote(
        tags: Array<Array<String>>,
        content: String = "",
    ) {
        if (citesPrivateNote(tags, content)) {
            Log.e("EventBroadcaster") { "Refused a public event that cites a private note" }
            throw UserNoticeException(NoteActionNotice.CitesPrivateNote)
        }
    }

    /** The test of [refuseIfCitesPrivateNote], for paths that answer with a result instead of throwing. */
    fun citesPrivateNote(
        tags: Array<Array<String>>,
        content: String = "",
    ): Boolean =
        tags.any { tag ->
            tag.size > 1 &&
                when (tag[0]) {
                    "e", "E", "q" -> {
                        (tag[1].length == 64 && isPrivatelyHeld(account.cache.getNoteIfExists(tag[1]))) ||
                            (tag[0] == "q" && isPrivatelyHeld(account.cache.getAddressableNoteIfExists(tag[1])))
                    }

                    "a", "A" -> {
                        isPrivatelyHeld(account.cache.getAddressableNoteIfExists(tag[1]))
                    }

                    else -> {
                        false
                    }
                }
        } ||
            (content.contains("nostr:") && findNostrUris(content).any { citesPrivateNote(it) })

    private fun citesPrivateNote(entity: Entity): Boolean =
        when (entity) {
            is NNote -> isPrivatelyHeld(account.cache.getNoteIfExists(entity.hex))
            is NEvent -> isPrivatelyHeld(account.cache.getNoteIfExists(entity.hex))
            is NEmbed -> isPrivatelyHeld(account.cache.getNoteIfExists(entity.event.id))
            is NAddress -> isPrivatelyHeld(account.cache.getAddressableNoteIfExists(entity.address()))
            else -> false
        }

    /**
     * A private note ([Note.isKnownOnlyPrivately]), a room's message, or the gift wrap or seal
     * that delivered one: "Copy note ID" on a private note gives its wrap's `nevent`, and a public
     * event citing that wrap ties its author to the private conversation.
     */
    private fun isPrivatelyHeld(note: Note?): Boolean {
        if (note == null) return false
        val event = note.event
        return event is GiftWrapEvent || event is EphemeralGiftWrapEvent || event is SealEvent || note.isKnownOnlyPrivately() || note.isInRoom()
    }

    suspend fun <T : Event> signAndSendPrivatelyOrBroadcast(
        template: EventTemplate<T>,
        relayList: (T) -> List<NormalizedRelayUrl>?,
    ): T {
        refuseIfCitesPrivateNote(template.tags, template.content)
        val event = account.signer.sign(template)
        account.cache.justConsumeMyOwnEvent(event)
        val relays = relayList(event)
        val targets =
            if (!relays.isNullOrEmpty()) {
                relays.toSet()
            } else {
                computeRelayListToBroadcast(event)
            }
        account.chatDeliveryTracker.trackPublic(event.id, targets)
        account.client.publish(event, targets)
        return event
    }

    suspend fun <T : Event> signAndComputeBroadcast(
        template: EventTemplate<T>,
        broadcast: List<Event> = emptyList(),
        target: PostRelayTarget? = null,
    ): T {
        refuseIfCitesPrivateNote(template.tags, template.content)
        val event = account.signer.sign(template)
        account.cache.justConsumeMyOwnEvent(event)
        val note =
            if (event is AddressableEvent) {
                account.cache.getOrCreateAddressableNote(event.address())
            } else {
                account.cache.getOrCreateNote(event.id)
            }

        val planned = computeRelayListToBroadcast(note)
        val relayList = target?.routes(planned) ?: planned

        account.client.publish(event, relayList)

        broadcast.forEach { account.client.publish(it, relayList) }

        return event
    }

    /** Signs with [anonymousSigner] what [BroadcastRelayPlanner.anonymous] leaves of [template]. */
    suspend fun <T : Event> signAnonymouslyAndBroadcast(
        template: EventTemplate<T>,
        broadcast: List<Event> = emptyList(),
        anonymousSigner: NostrSigner = NostrSignerInternal(KeyPair()),
        target: PostRelayTarget? = null,
    ): T {
        refuseIfCitesPrivateNote(template.tags, template.content)
        // Not the account's signer, so its own check does not run.
        account.signer.refuseSecretKey(template)
        val event = anonymousSigner.sign(planner.anonymous(template))

        account.cache.justConsumeMyOwnEvent(event)
        val note =
            if (event is AddressableEvent) {
                account.cache.getOrCreateAddressableNote(event.address())
            } else {
                account.cache.getOrCreateNote(event.id)
            }

        // No list of ours names a stranger's outbox: with nobody addressed and no broadcast list, the
        // post goes where new accounts start. A group's stays with its host.
        val planned = computeRelayListToBroadcast(note).ifEmpty { if (event.isGroupScoped()) emptySet() else DefaultNIP65RelaySet }
        val relayList = target?.routes(planned) ?: planned

        account.client.publish(event, relayList)

        broadcast.forEach { account.client.publish(it, relayList) }

        return event
    }

    fun republishEventsTo(
        events: List<Event>,
        relays: Set<NormalizedRelayUrl>,
    ) {
        if (relays.isEmpty() || events.isEmpty()) return
        events.forEach { account.client.publish(it, relays) }
    }
}

/**
 * The account's relay choices, the ones [EventBroadcaster] routes with: the app's, and amy's
 * over its one-shot note cache, whose own [User] it passes as [userProfile] (the planner
 * recognises our events by that instance).
 */
class AccountBroadcastRelaySource(
    private val account: Account,
    private val userProfile: () -> User = { account.userProfile() },
) : BroadcastRelaySource {
    override fun userProfile() = userProfile.invoke()

    override fun notificationRelays() = account.notificationRelays.flow.value

    override fun broadcastRelays() = account.broadcastRelayList.flow.value

    override fun outboxRelays() = account.outboxRelays.flow.value

    override fun personalOutboxRelays() =
        account.nip65RelayList.outboxFlow.value +
            account.privateStorageRelayList.flow.value +
            account.localRelayList.flow.value

    override fun everywhereRelays() = account.followPlusAllMineWithIndex.flow.value + account.client.availableRelaysFlow().value

    override fun invokedSlashCommands(event: Event) = account.installedSlashCommands.invokedBy(event)

    override fun joinedGroupHosts(groupId: String) =
        account.relayGroupList.liveRelayGroupIds.value
            .filter { it.id == groupId }
            .mapTo(HashSet()) { it.relayUrl }
}
