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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheFindProof
import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheProof
import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheTemplates
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.relayClient.geocaches.GeocacheListingKinds
import com.vitorpamplona.amethyst.commons.relayClient.geocaches.makeGeocachesFilter
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nipCCGeocaching.comment.declaredGeocacheLogType
import com.vitorpamplona.quartz.nipCCGeocaching.firstToFind.FirstToFindResolver
import com.vitorpamplona.quartz.nipCCGeocaching.foundLog.GeocacheFoundLogEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.CacheSize
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.CacheType
import com.vitorpamplona.quartz.nipCCGeocaching.listing.tags.TypeModifier
import com.vitorpamplona.quartz.nipCCGeocaching.verification.GeocacheVerificationValidator

/**
 * `amy geocache …` — geocaches (kind 37516), their logs and finds, built by commons'
 * [GeocacheTemplates] and [GeocacheFindProof] (the app's composers, log sheet and owner menu) and
 * listed with the Geocaches screen's own filters. Hunts are in [GeocacheHuntCommands].
 */
object GeocacheCommands {
    val USAGE: String =
        """
        |amy geocache — geocaching (NIP-CC, kind 37516 listings)
        |
        |  geocache list [SCOPE] [--limit N] [--timeout SECS]   caches, newest first
        |      [--archived]                                     (archived ones are left out otherwise)
        |  geocache show CACHE [--reveal]                       one cache with its finds and logs;
        |                                                       --reveal prints the hint in plain words
        |
        |  geocache create --name N --geohash G                 publish a cache (8 or more characters of
        |                                                       geohash lead a finder to the spot)
        |  geocache edit CACHE                                  change only the flags given
        |      [--name N] [--description TEXT] [--geohash G] [--difficulty 1-5] [--terrain 1-5]
        |      [--size micro|small|regular|large|other] [--type traditional|multi|mystery]
        |      [--modifiers first-to-find,art] [--hint TEXT] [--mission TEXT] [--image URL,URL]
        |      [--verification-key PUBKEY|new] [--log-relay URL,URL]
        |  geocache found CACHE [MESSAGE] [--key NSEC]          log a find (kind 7516); --key is the
        |      [--answer TEXT] [--image URL,URL]                code printed in the box, proving you were there
        |  geocache log CACHE dnf|note|maintenance MESSAGE      a log comment on a cache
        |  geocache archive|unarchive CACHE                     the owner archives it, or brings it back
        |  geocache lock-ftf CACHE                              the owner locks in the first finder
        |
        |  geocache hunt …                                      routes through caches (see `geocache hunt --help`)
        |
        |CACHE is an naddr1… or 37516:<pubkey>:<d>. SCOPE is one of --mine, --following (the
        |default), --global, --author USER, --hashtag T or --geohash G. --verification-key new makes
        |the key to print in the box and shows it once. --relay URL[,URL] overrides the targets.
        """.trimMargin()

    private const val VERBS = "geocache <list|show|create|edit|found|log|archive|unarchive|lock-ftf|hunt>"
    const val BAD_CACHE = "CACHE is an naddr1… or 37516:<pubkey>:<d>"

    private enum class OwnerVerb { ARCHIVE, UNARCHIVE, LOCK_FTF }

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "geocache",
            tail,
            VERBS,
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "create" to { rest -> create(dataDir, rest) },
                "edit" to { rest -> edit(dataDir, rest) },
                "found" to { rest -> found(dataDir, rest) },
                "log" to { rest -> log(dataDir, rest) },
                "archive" to { rest -> owner(dataDir, rest, OwnerVerb.ARCHIVE) },
                "unarchive" to { rest -> owner(dataDir, rest, OwnerVerb.UNARCHIVE) },
                "lock-ftf" to { rest -> owner(dataDir, rest, OwnerVerb.LOCK_FTF) },
                "hunt" to { rest -> GeocacheHuntCommands.dispatch(dataDir, rest) },
            ),
            help = USAGE,
        )

    // ---- reading

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val scope = ListScope.parse(args)
        val archived = args.bool("archived")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val found = scope.load(ctx, { makeGeocachesFilter(it, null) })
            val rows =
                found
                    .addressables(GeocacheListingKinds) { note ->
                        val listing = note.event as? GeocacheListingEvent
                        listing != null && listing.isWellFormed() && (archived || !listing.isArchived())
                    }.sortedWith(compareByDescending<Note> { it.createdAt() ?: 0L }.thenBy { it.idHex })
                    .take(scope.limit)
                    .mapNotNull { it.event as? GeocacheListingEvent }
            Output.emit(found.fields() + mapOf("count" to rows.size, "geocaches" to rows.map { row(it) }))
            0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val cacheArg = args.positional(0, "cache")
        val reveal = args.bool("reveal")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return withListing(dataDir, args, cacheArg, read = true) { ctx, listing, _ ->
            val address = listing.address().toValue()
            val logRelays = listing.logRelays().toSet() + ActionSupport.inboxesOf(ctx, args, listOf(listing.pubKey))
            val findFilter = Filter(kinds = listOf(GeocacheFoundLogEvent.KIND), tags = mapOf("a" to listOf(address)))
            val commentFilter = Filter(kinds = listOf(CommentEvent.KIND), tags = mapOf("A" to listOf(address)))
            ctx.drain((RawEventSupport.queryTargets(ctx, args) + logRelays).associateWith { listOf(findFilter, commentFilter) })
            val finds = ctx.store.query<GeocacheFoundLogEvent>(findFilter)
            val comments = ctx.store.query<CommentEvent>(commentFilter)
            val logs = finds.map { findRow(it, listing) } + comments.map { commentRow(it) }
            Output.emit(
                row(listing) +
                    mapOf(
                        "hint" to if (reveal) listing.hintRevealed() else listing.hintHidden(),
                        "hint_revealed" to reveal,
                        "first_finder" to FirstToFindResolver.winnerPubKey(listing, finds),
                        "first_finder_locked" to FirstToFindResolver.isLockedIn(listing),
                        "finds" to finds.size,
                        "verified_finds" to FirstToFindResolver.verifiedLogs(listing, finds).size,
                        "logs" to logs.sortedByDescending { it["created_at"] as Long },
                    ),
            )
            0
        }
    }

    private fun findRow(
        find: GeocacheFoundLogEvent,
        listing: GeocacheListingEvent,
    ): Map<String, Any?> =
        mapOf(
            "event_id" to find.id,
            "type" to "found",
            "author" to find.pubKey,
            "content" to find.content,
            "verified" to GeocacheVerificationValidator.isValid(find, listing),
            "images" to find.images(),
            "created_at" to find.createdAt,
        )

    private fun commentRow(comment: CommentEvent): Map<String, Any?> =
        mapOf(
            "event_id" to comment.id,
            "type" to (
                comment.tags
                    .declaredGeocacheLogType()
                    ?.name
                    ?.lowercase() ?: "note"
            ),
            "author" to comment.pubKey,
            "content" to comment.content,
            "created_at" to comment.createdAt,
        )

    /** A cache as every verb here prints it: its hint only when asked, since it is a spoiler. */
    fun row(listing: GeocacheListingEvent): Map<String, Any?> =
        mapOf(
            "id" to listing.id,
            "address" to listing.address().toValue(),
            "naddr" to ActionSupport.naddr(listing),
            "owner" to listing.pubKey,
            "name" to listing.cacheName(),
            "description" to listing.content,
            "geohash" to listing.location(),
            "difficulty" to listing.difficulty(),
            "terrain" to listing.terrain(),
            "size" to listing.cacheSizeCode(),
            "type" to listing.cacheTypeCode(),
            "modifiers" to listing.typeModifierCodes(),
            "archived" to listing.isArchived(),
            "has_hint" to (listing.hintOnWire() != null),
            "mission" to listing.mission(),
            "verification_key" to listing.verificationKey(),
            "images" to listing.images(),
            "log_relays" to listing.logRelays().map { it.url },
            "created_at" to listing.createdAt,
        )

    // ---- the owner

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val flags = ListingFlags.read(args)
        val typed = flags.applyTo(GeocacheTemplates.Listing(name = "", description = "", geohash = ""))
        GeocacheTemplates.problem(typed)?.let { return Output.error("bad_args", problemText(it)) }
        val only = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ActionSupport.sendLikeTheApp(ctx, GeocacheTemplates.listing(typed), only, typed.logRelays.toSet()) { fields(it) + flags.newKeyFields() }
        }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val cacheArg = args.positional(0, "cache")
        val flags = ListingFlags.read(args)
        require(!flags.isEmpty()) { "nothing to change: pass at least one of --name, --description, --geohash, …" }
        val only = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return withListing(dataDir, args, cacheArg, ownerOnly = true) { ctx, listing, _ ->
            val edited = flags.applyTo(GeocacheTemplates.detailsOf(listing))
            GeocacheTemplates.problem(edited)?.let { return@withListing Output.error("bad_args", problemText(it)) }
            ActionSupport.sendLikeTheApp(ctx, GeocacheTemplates.listing(edited, listing), only, edited.logRelays.toSet()) { fields(it) + flags.newKeyFields() }
        }
    }

    private suspend fun owner(
        dataDir: DataDir,
        rest: Array<String>,
        verb: OwnerVerb,
    ): Int {
        val args = Args(rest)
        val cacheArg = args.positional(0, "cache")
        val only = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return withListing(dataDir, args, cacheArg, ownerOnly = true) { ctx, listing, _ ->
            val template =
                when (verb) {
                    OwnerVerb.LOCK_FTF -> {
                        val finds =
                            ActionSupport.collect<GeocacheFoundLogEvent>(
                                ctx,
                                args,
                                Filter(kinds = listOf(GeocacheFoundLogEvent.KIND), tags = mapOf("a" to listOf(listing.address().toValue()))),
                                listing.logRelays().toSet() + ActionSupport.inboxesOf(ctx, args, listOf(listing.pubKey)),
                            )
                        GeocacheTemplates.lockFirstToFind(listing, finds)
                            ?: return@withListing Output.error("no_change", "not a first-to-find cache, already locked in, or no verified finder yet")
                    }

                    OwnerVerb.ARCHIVE -> {
                        GeocacheTemplates.archive(listing) ?: return@withListing Output.error("no_change", "already archived")
                    }

                    OwnerVerb.UNARCHIVE -> {
                        GeocacheTemplates.unarchive(listing) ?: return@withListing Output.error("no_change", "not archived")
                    }
                }
            ActionSupport.sendLikeTheApp(ctx, template, only, listing.logRelays().toSet()) { fields(it) }
        }
    }

    // ---- finders

    private suspend fun found(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val cacheArg = args.positional(0, "cache")
        val message = args.positionalOrNull(1).orEmpty()
        val answer = args.flag("answer").orEmpty()
        // "-" reads it from stdin, out of the shell's history.
        val key = args.flag("key")?.let { if (it == "-") readlnOrNull()?.trim().orEmpty() else it }
        require(key == null || GeocacheFindProof.parseKey(key) != null) { "--key is not a key: it is the nsec1… or hex code printed in the box" }
        val images = args.flag("image")?.let(::urls).orEmpty()
        val only = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return withListing(dataDir, args, cacheArg) { ctx, listing, naddrRelays ->
            if (listing.isArchived()) return@withListing Output.error("archived", "this cache is archived")
            val proof = key?.let { GeocacheFindProof.prove(it, listing, ctx.identity.pubKeyHex) }
            when (proof) {
                GeocacheProof.WrongCache -> return@withListing Output.error("wrong_key", if (listing.requiresVerification()) "that key is not this cache's" else "this cache has no verification key: log the find without --key")
                GeocacheProof.NotAKey -> return@withListing Output.error("bad_args", "--key is not a usable key")
                else -> Unit
            }
            val verification = (proof as? GeocacheProof.Verified)?.event
            val template = GeocacheTemplates.found(listing, message, answer, verification, images)
            ActionSupport.sendLikeTheApp(ctx, template, only, listing.logRelays().toSet() + naddrRelays, listOf(listing)) {
                mapOf("kind" to it.kind, "cache" to listing.address().toValue(), "verified" to (verification != null))
            }
        }
    }

    private suspend fun log(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val cacheArg = args.positional(0, "cache")
        val type = GeocacheTemplates.parseLogType(args.positional(1, "type")) ?: return Output.error("bad_args", "type is dnf, note or maintenance")
        val message = args.positional(2, "message").trim()
        if (message.isEmpty()) return Output.error("bad_args", "an empty log")
        val only = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(3)
        return withListing(dataDir, args, cacheArg) { ctx, listing, naddrRelays ->
            ActionSupport.sendLikeTheApp(ctx, GeocacheTemplates.log(type, message, listing), only, listing.logRelays().toSet() + naddrRelays, listOf(listing)) {
                mapOf("kind" to it.kind, "cache" to listing.address().toValue(), "type" to type.name.lowercase())
            }
        }
    }

    // ---- shared

    private fun fields(event: Event): Map<String, Any?> =
        mapOf(
            "kind" to event.kind,
            "cache" to (event as AddressableEvent).address().toValue(),
            "naddr" to ActionSupport.naddr(event),
            "archived" to (event as? GeocacheListingEvent)?.isArchived(),
        )

    /** Loads the cache [cacheArg] names; every flag must have been checked before. */
    private suspend fun withListing(
        dataDir: DataDir,
        args: Args,
        cacheArg: String,
        read: Boolean = false,
        ownerOnly: Boolean = false,
        block: suspend (Context, GeocacheListingEvent, Set<NormalizedRelayUrl>) -> Int,
    ): Int {
        val ref = ActionSupport.address(cacheArg) ?: return Output.error("bad_args", BAD_CACHE)
        // The old kind is still out there to be read, found and logged; a new version of one would
        // land at another address.
        val kinds = if (ownerOnly) listOf(GeocacheListingEvent.KIND) else GeocacheListingKinds
        if (ref.address.kind !in kinds) return Output.error("bad_args", "not a geocache (kind ${GeocacheListingEvent.KIND})")
        val opened = if (read) Context.openOrAnonymous(dataDir) else Context.open(dataDir)
        return opened.use { ctx ->
            ctx.prepare()
            if (ownerOnly && ref.address.pubKeyHex != ctx.identity.pubKeyHex) return@use Output.error("bad_args", "only the cache's owner can change it")
            val listing = ActionSupport.load(ctx, ref, args) as? GeocacheListingEvent ?: return@use Output.error("not_found", "no geocache at ${ref.address.toValue()}")
            block(ctx, listing, ref.relays)
        }
    }

    private fun problemText(problem: GeocacheTemplates.Problem): String =
        when (problem) {
            GeocacheTemplates.Problem.NO_NAME -> "--name is required"
            GeocacheTemplates.Problem.LOCATION_TOO_COARSE -> "--geohash is required, and must be precise enough to find the cache"
            GeocacheTemplates.Problem.NOT_A_GEOHASH -> "--geohash is not a geohash"
            GeocacheTemplates.Problem.RATING_OUT_OF_RANGE -> "--difficulty and --terrain go from 1 to 5"
        }

    private fun urls(raw: String): List<String> = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** What `create` and `edit` can set; null is "not given", blank is "take it out". */
    private class ListingFlags(
        val name: String?,
        val description: String?,
        val geohash: String?,
        val difficulty: Int?,
        val terrain: Int?,
        val size: CacheSize?,
        val type: CacheType?,
        val modifiers: List<TypeModifier>?,
        val hint: String?,
        val mission: String?,
        val images: List<String>?,
        val verificationKey: HexKey?,
        val clearVerificationKey: Boolean,
        val logRelays: List<NormalizedRelayUrl>?,
        /** The private half of a key made here: it is in no event, so it is printed once, for the box. */
        private val newKeyNsec: String?,
    ) {
        fun isEmpty() = !clearVerificationKey && listOf(name, description, geohash, difficulty, terrain, size, type, modifiers, hint, mission, images, verificationKey, logRelays).all { it == null }

        fun newKeyFields(): Map<String, Any?> = if (newKeyNsec == null) emptyMap() else mapOf("verification_secret" to newKeyNsec)

        fun applyTo(details: GeocacheTemplates.Listing) =
            details.copy(
                name = name ?: details.name,
                description = description ?: details.description,
                geohash = geohash ?: details.geohash,
                difficulty = difficulty ?: details.difficulty,
                terrain = terrain ?: details.terrain,
                size = size ?: details.size,
                type = type ?: details.type,
                modifiers = modifiers ?: details.modifiers,
                hint = hint ?: details.hint,
                mission = mission ?: details.mission,
                images = images ?: details.images,
                verificationKey = if (clearVerificationKey) null else verificationKey ?: details.verificationKey,
                logRelays = logRelays ?: details.logRelays,
            )

        companion object {
            fun read(args: Args): ListingFlags {
                val key = args.flag("verification-key")?.trim()
                val made = if (key == "new") KeyPair() else null
                return ListingFlags(
                    name = args.flag("name"),
                    description = args.flag("description"),
                    geohash = args.flag("geohash")?.trim()?.lowercase(),
                    difficulty = rating(args, "difficulty"),
                    terrain = rating(args, "terrain"),
                    size = args.flag("size")?.let { CacheSize.fromCode(it.trim().lowercase()) ?: throw IllegalArgumentException("--size is ${CacheSize.entries.joinToString("|") { s -> s.code }}") },
                    type = args.flag("type")?.let { CacheType.fromCode(it.trim().lowercase()) ?: throw IllegalArgumentException("--type is ${CacheType.entries.joinToString("|") { t -> t.code }}") },
                    modifiers =
                        args.flag("modifiers")?.let { raw ->
                            urls(raw).map { TypeModifier.fromCode(it.lowercase()) ?: throw IllegalArgumentException("--modifiers takes ${TypeModifier.entries.joinToString(",") { m -> m.code }}") }
                        },
                    hint = args.flag("hint"),
                    mission = args.flag("mission"),
                    images = args.flag("image")?.let(::urls),
                    verificationKey =
                        when {
                            made != null -> made.pubKey.toHexKey()
                            key.isNullOrEmpty() -> null
                            else -> pubKeyOf(key)
                        },
                    clearVerificationKey = key != null && key.isEmpty(),
                    logRelays =
                        args.flag("log-relay")?.let { raw ->
                            urls(raw).map { RelayUrlNormalizer.normalizeOrNull(it) ?: throw IllegalArgumentException("--log-relay: not a relay url: $it") }
                        },
                    newKeyNsec = made?.privKey?.toNsec(),
                )
            }

            private fun rating(
                args: Args,
                name: String,
            ): Int? = args.flag(name)?.let { it.trim().toIntOrNull() ?: throw IllegalArgumentException("--$name goes from 1 to 5") }

            private fun pubKeyOf(raw: String): HexKey {
                require(!raw.startsWith("nsec")) { "--verification-key is the public half: never publish the one printed in the box" }
                return decodePublicKeyAsHexOrNull(raw)?.takeIf { it.length == 64 } ?: throw IllegalArgumentException("--verification-key is an npub, a hex public key, or `new`")
            }
        }
    }
}
