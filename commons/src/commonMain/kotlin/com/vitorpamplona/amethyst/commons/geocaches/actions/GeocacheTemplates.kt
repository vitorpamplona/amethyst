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
package com.vitorpamplona.amethyst.commons.geocaches.actions

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.builder
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.update
import com.vitorpamplona.quartz.nip01Core.tags.dTag.DTag
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip23LongContent.tags.ImageTag
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nipCCGeocaching.comment.GeocacheLogComment
import com.vitorpamplona.quartz.nipCCGeocaching.firstToFind.FirstToFindResolver
import com.vitorpamplona.quartz.nipCCGeocaching.foundLog.GeocacheFoundLogEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheGeohash
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingRevision
import com.vitorpamplona.quartz.nipCCGeocaching.listing.HintObfuscation
import com.vitorpamplona.quartz.nipCCGeocaching.listing.cacheImages
import com.vitorpamplona.quartz.nipCCGeocaching.listing.cacheLocation
import com.vitorpamplona.quartz.nipCCGeocaching.listing.cacheName
import com.vitorpamplona.quartz.nipCCGeocaching.listing.cacheSize
import com.vitorpamplona.quartz.nipCCGeocaching.listing.cacheType
import com.vitorpamplona.quartz.nipCCGeocaching.listing.difficulty
import com.vitorpamplona.quartz.nipCCGeocaching.listing.hint
import com.vitorpamplona.quartz.nipCCGeocaching.listing.logRelays
import com.vitorpamplona.quartz.nipCCGeocaching.listing.mission
import com.vitorpamplona.quartz.nipCCGeocaching.listing.rot13
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.CacheSize
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.CacheType
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.CacheTypeTag
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.HintTag
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.MissionTag
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.TypeModifier
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.TypeModifierTag
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.VerificationKeyTag
import com.vitorpamplona.quartz.nipCCGeocaching.listing.terrain
import com.vitorpamplona.quartz.nipCCGeocaching.listing.typeModifiers
import com.vitorpamplona.quartz.nipCCGeocaching.listing.verificationKey
import com.vitorpamplona.quartz.nipCCGeocaching.verification.GeocacheVerificationEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * The geocache log comments and owner revisions the app's cache screen and `amy geocache`
 * publish, with the caches and the found logs themselves. Pure: the caller signs and sends.
 * Hunts are in [GeocacheHuntTemplates].
 */
object GeocacheTemplates {
    /** A log comment that is not a find. */
    enum class LogType { DNF, NOTE, MAINTENANCE }

    /** [type] on [listing], with the cache's preferred log relay as the hint so readers elsewhere find the thread. */
    fun log(
        type: LogType,
        message: String,
        listing: GeocacheListingEvent,
    ): EventTemplate<CommentEvent> {
        val bundle = EventHintBundle(listing, listing.logRelays().firstOrNull())
        return when (type) {
            LogType.DNF -> GeocacheLogComment.didNotFind(message.trim(), bundle)
            LogType.NOTE -> GeocacheLogComment.note(message.trim(), bundle)
            LogType.MAINTENANCE -> GeocacheLogComment.needsMaintenance(message.trim(), bundle)
        }
    }

    /** `dnf`, `note` or `maintenance`, in any case. */
    fun parseLogType(raw: String): LogType? = LogType.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }

    /** The owner archives [listing]: a new revision tagged `archived`, not a delete. Null when it already is. */
    fun archive(listing: GeocacheListingEvent): EventTemplate<GeocacheListingEvent>? = if (listing.isArchived()) null else GeocacheListingRevision.archived(listing, supersede(listing))

    /** [listing] back in play: the revision without `archived`. Null when it is not archived. */
    fun unarchive(listing: GeocacheListingEvent): EventTemplate<GeocacheListingEvent>? {
        if (!listing.isArchived()) return null
        val archived = CacheTypeTag.assembleArchived()
        return listing.update(supersede(listing)) { remove(archived[0], archived[1]) }
    }

    /**
     * The owner locks in [listing]'s first finder from [finds]: the provisional winner by the
     * first-to-find rules. Null when it is no first-to-find cache, is already locked, or nobody found it.
     */
    fun lockFirstToFind(
        listing: GeocacheListingEvent,
        finds: List<GeocacheFoundLogEvent>,
    ): EventTemplate<GeocacheListingEvent>? {
        if (!listing.isFirstToFind() || FirstToFindResolver.isLockedIn(listing)) return null
        val winner = FirstToFindResolver.provisionalWinningLog(listing, finds)?.pubKey ?: return null
        return GeocacheListingRevision.withFirstToFindWinner(listing, winner, supersede(listing))
    }

    private fun supersede(listing: GeocacheListingEvent) = TimeUtils.nextCreatedAt(listing.createdAt, TimeUtils.now())

    /** A cache as its owner describes it. */
    data class Listing(
        val name: String,
        val description: String,
        /** At least [GeocacheGeohash.MIN_TAGGED] characters; every coarser cell is tagged too. */
        val geohash: String,
        val difficulty: Int = 1,
        val terrain: Int = 1,
        val size: CacheSize = CacheSize.REGULAR,
        val type: CacheType? = CacheType.TRADITIONAL,
        val modifiers: Collection<TypeModifier> = emptyList(),
        /** In plain words, whatever goes on the wire. */
        val hint: String = "",
        /** Write [hint] as ROT13, as the reference client does; else as typed. */
        val scrambleHint: Boolean = true,
        val mission: String = "",
        /** The public half of the key printed in the box, for finds that prove presence. */
        val verificationKey: HexKey? = null,
        val images: List<String> = emptyList(),
        /** Where finders should log. An edit adds these to the ones the listing names. */
        val logRelays: List<NormalizedRelayUrl> = emptyList(),
    )

    /** Why a [Listing] can't be published as typed. */
    enum class Problem { NO_NAME, LOCATION_TOO_COARSE, NOT_A_GEOHASH, RATING_OUT_OF_RANGE }

    fun problem(listing: Listing): Problem? =
        when {
            listing.name.isBlank() -> Problem.NO_NAME
            listing.geohash.trim().length < GeocacheGeohash.MIN_TAGGED -> Problem.LOCATION_TOO_COARSE
            !GeoHashTag.isGeohash(listing.geohash.trim()) -> Problem.NOT_A_GEOHASH
            listing.difficulty !in RATINGS || listing.terrain !in RATINGS -> Problem.RATING_OUT_OF_RANGE
            else -> null
        }

    private val RATINGS = 1..5

    /** [listing]'s fields as a [Listing], to edit: its hint in plain words, scrambled again only if it was. */
    fun detailsOf(listing: GeocacheListingEvent): Listing {
        val onWire = listing.hintOnWire()
        val hint = onWire?.let { HintObfuscation.revealed(it) }
        return Listing(
            name = listing.cacheName().orEmpty(),
            description = listing.content,
            geohash = listing.location().orEmpty(),
            difficulty = listing.difficulty() ?: 1,
            terrain = listing.terrain() ?: 1,
            size = listing.cacheSize() ?: CacheSize.REGULAR,
            type = listing.cacheType(),
            modifiers = listing.typeModifiers().values,
            hint = hint.orEmpty(),
            scrambleHint = onWire == null || hint != onWire,
            mission = listing.mission().orEmpty(),
            verificationKey = listing.verificationKey(),
            images = listing.images(),
            logRelays = listing.logRelays(),
        )
    }

    /**
     * A cache (kind 37516), new or, with [original], its next revision at the same address. A
     * revision starts from the original's tags: an archived cache stays archived, a locked-in first
     * finder stays, and so do the types and tags of clients that know more than this one.
     */
    @OptIn(ExperimentalUuidApi::class)
    fun listing(
        details: Listing,
        original: GeocacheListingEvent? = null,
        now: Long = TimeUtils.now(),
    ): EventTemplate<GeocacheListingEvent> =
        EventTemplate(
            createdAt = TimeUtils.nextCreatedAt(original?.createdAt, now),
            kind = GeocacheListingEvent.KIND,
            tags =
                (original?.tags ?: emptyArray()).builder {
                    val before = original?.let(::detailsOf)
                    val geohash = details.geohash.trim()
                    require(geohash.length >= GeocacheGeohash.MIN_TAGGED) { "a geocache needs a geohash of at least ${GeocacheGeohash.MIN_TAGGED} characters" }

                    if (original == null) addUnique(DTag.assemble(Uuid.random().toString()))
                    cacheName(details.name.trim())
                    if (geohash != before?.geohash) {
                        remove(GeoHashTag.TAG_NAME)
                        cacheLocation(geohash)
                    }
                    difficulty(details.difficulty)
                    terrain(details.terrain)
                    cacheSize(details.size)

                    if (details.type != before?.type) {
                        // Only the types this version knows: `archived` and other clients' codes share the tag.
                        CacheType.entries.forEach { remove(CacheTypeTag.TAG_NAME, it.code) }
                        details.type?.let { cacheType(it) }
                    }
                    if (details.modifiers.toSet() != before?.modifiers.orEmpty().toSet()) {
                        TypeModifier.entries.forEach { remove(TypeModifierTag.TAG_NAME, it.code) }
                        if (details.modifiers.isNotEmpty()) typeModifiers(details.modifiers)
                    }

                    val hint = details.hint.trim()
                    remove(HintTag.TAG_NAME)
                    if (hint.isNotEmpty()) hint(if (details.scrambleHint) rot13(hint) else hint)

                    val mission = details.mission.trim()
                    remove(MissionTag.TAG_NAME)
                    if (mission.isNotEmpty()) mission(mission)

                    remove(VerificationKeyTag.TAG_NAME)
                    details.verificationKey?.let { verificationKey(it) }

                    if (details.images != before?.images.orEmpty()) {
                        remove(ImageTag.TAG_NAME)
                        cacheImages(details.images)
                    }
                    logRelays(details.logRelays)
                },
            content = details.description.trim(),
        )

    /**
     * A find (kind 7516) of [listing]. The answer to its mission has no tag in NIP-CC, so it is
     * appended to the text every client renders. [verification] is what [GeocacheFindProof] made
     * from the code in the box. A non-null [contentWarning] marks it sensitive (NIP-36; blank for no
     * reason) and a non-null [expiration] asks relays to drop it at that unix time (NIP-40).
     */
    fun found(
        listing: GeocacheListingEvent,
        message: String,
        missionAnswer: String = "",
        verification: GeocacheVerificationEvent? = null,
        images: List<String> = emptyList(),
        contentWarning: String? = null,
        expiration: Long? = null,
    ): EventTemplate<GeocacheFoundLogEvent> =
        GeocacheFoundLogEvent.build(
            message = listOf(message.trim(), missionAnswer.trim()).filter { it.isNotEmpty() }.joinToString("\n\n"),
            cache = listing.address(),
            relayHint = listing.logRelays().firstOrNull(),
            verification = verification,
            images = images.ifEmpty { null },
        ) {
            contentWarning?.let { contentWarning(it) }
            expiration?.let { expiration(it) }
        }
}
