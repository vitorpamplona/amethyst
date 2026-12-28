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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.actions.ProfileActions
import com.vitorpamplona.amethyst.commons.model.nip01UserMetadata.IdentityProofs
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.FoundProfile
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.NamedUser
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileExtras
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLookup
import com.vitorpamplona.quartz.experimental.clink.pointers.ClinkPointerParser
import com.vitorpamplona.quartz.experimental.clink.pointers.NOffer
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip38UserStatus.UserStatusEvent
import com.vitorpamplona.quartz.nip39ExtIdentities.ExternalIdentitiesEvent
import com.vitorpamplona.quartz.nip39ExtIdentities.IdentityClaimTag
import com.vitorpamplona.quartz.nip39ExtIdentities.identityClaims
import com.vitorpamplona.quartz.nip68Picture.PictureMeta
import java.io.File

/**
 * `amy profile <show|identities|edit>` — read and update the current user's
 * NIP-01 kind:0 metadata event.
 *
 * `show` accepts an optional user identifier (npub/nprofile/64-hex/NIP-05); when
 * omitted, it reports the current account's profile. `edit` only mutates the
 * caller's own profile and patches whichever fields are supplied — unset flags
 * leave the existing values untouched, blank values delete the field (mirroring
 * [MetadataEvent.updateFromPast]). It is the app's profile screen: [ProfileActions] builds the
 * kind:0 and the NIP-39 kind:10011 identities from the newest copies, and both go everywhere.
 */
object ProfileCommands {
    val USAGE: String =
        """
        |Profile (NIP-01 kind:0):
        |  profile show [USER… | -] [--refresh]        latest kind:0 metadata, yours without a USER
        |               [--full] [--relay URL[,URL…]]   (npub|nprofile|hex|name@domain|'~/petname')
        |               [--timeout SECS]                Cache-first; otherwise asks the relays of the
        |                                                code or nostr.json, theirs, and --relay.
        |                                                --full adds nprofile, write_relays,
        |                                                nip05_verified and follow_count. Several
        |                                                USERs, or - for stdin, give one result each.
        |                                                No answer from any relay is
        |                                                no_relay_served (exit 1).
        |               [--check-nip05]                 Shows the NIP-39 identities and the status too;
        |                                                --check-nip05 asks the domain about the address
        |  profile identities [USER] [--refresh]       the accounts elsewhere the user claims (kind:10011,
        |               [--timeout SECS]                else the kind:0 `i` tags) and their proof links
        |  profile edit [--name NAME]                  patch kind:0; unset flags keep prior values,
        |               [--display-name N]             blank values delete the field
        |               [--about TEXT]
        |               [--picture URL|FILE]            a local FILE is uploaded to --server (default:
        |               [--banner URL|FILE]             your first Blossom server) and described
        |               [--server URL]                 without its camera metadata unless --keep-metadata
        |               [--keep-metadata]
        |               [--website URL] [--nip05 ID]
        |               [--lud16 X] [--lud06 X]
        |               [--pronouns P]
        |               [--picture-meta 'k=v …']       NIP-68 metadata of the picture/banner
        |               [--banner-meta 'k=v …']        (dim=WxH m=MIME x=SHA256 blurhash=…)
        |               [--twitter URL] [--mastodon URL] NIP-39 identity proofs, in kind:10011
        |               [--github URL] [--bluesky URL] (blank removes the claim)
        |               [--discord URL --discord-username NAME]
        |               [--clink-offer NOFFER]
        |               [--timeout SECS]
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "profile",
            tail,
            "profile <show|identities|edit> …",
            help = USAGE,
            routes =
                mapOf(
                    "show" to { rest -> show(dataDir, rest) },
                    "identities" to { rest -> identities(dataDir, rest) },
                    "edit" to { rest -> edit(dataDir, rest) },
                ),
        )

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val refresh = args.bool("refresh")
        val full = args.bool("full")
        val checkNip05 = args.bool("check-nip05")
        val timeoutMs = args.timeoutMs(8)
        val named = RawEventSupport.relayFlag(args)
        val users = args.positional
        args.rejectUnknown()
        // Read-only: runs anonymously when there is no account (an explicit
        // USER is then required, since there is no "own" profile to default to).
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()

            suspend fun showOne(user: NamedUser): Int {
                // Cache-first: the store is the source of truth (see cli/README.md), so an offline
                // read just works after the first sync, unless --refresh or --relay asks for more.
                val outcomes = RelayOutcomes()
                val access = NoteSupport.access(ctx, outcomes::record)
                val (found, extras) =
                    if (full) {
                        ProfileLookup.findWithExtras(access, user, ctx.nip05Client, timeoutMs, named, refresh)
                    } else {
                        ProfileLookup.find(access, user, timeoutMs, named, refresh) to null
                    }
                val more = found.event?.let { beside(ctx, it, found, timeoutMs, checkNip05) }.orEmpty()
                return emitWithRelayErrors(fields(user.pubKey, found, extras) + more, outcomes.asked, outcomes.errors, served = found.event != null)
            }
            if (users.isNotEmpty()) return forEachInput(InputReader.lines(users, "user")) { showOne(ctx.requireUser(it)) }
            if (ctx.anonymous) throw BadArgs("missing user: without an account there is no profile of your own to show")
            return showOne(NamedUser(ctx.identity.pubKeyHex))
        }
    }

    private fun fields(
        pubKey: HexKey,
        found: FoundProfile,
        extras: ProfileExtras?,
    ): Map<String, Any?> {
        val event = found.event
        val head =
            mapOf(
                "pubkey" to pubKey,
                "npub" to NPub.create(pubKey),
                "found" to (event != null),
                "source" to if (found.fromStore) "cache" else "relays",
            )
        val profile =
            if (event == null) {
                emptyMap()
            } else {
                mapOf(
                    "event_id" to event.id,
                    "created_at" to event.createdAt,
                    "metadata" to (CliJson.parseOrNull(event.content) ?: emptyMap<String, Any?>()),
                )
            }
        val more =
            extras?.let {
                mapOf(
                    "nprofile" to it.nprofile(pubKey),
                    "write_relays" to it.writeRelays.map { relay -> relay.url },
                    "nip05_verified" to it.nip05Verified,
                    "follow_count" to it.followCount,
                )
            }
        return head + profile + more.orEmpty() + mapOf("queried_relays" to found.asked.map { it.url })
    }

    /**
     * What `show` tells beside the kind:0 [event]: the identities and the status, asked of the same
     * relays unless the profile came from the store, and with [checkNip05] what the domain says.
     */
    private suspend fun beside(
        ctx: Context,
        event: MetadataEvent,
        found: FoundProfile,
        timeoutMs: Long,
        checkNip05: Boolean,
    ): Map<String, Any?> {
        val pubKey = event.pubKey
        if (!found.fromStore) ctx.drain(found.asked.associateWith { listOf(identitiesFilter(pubKey), statusFilter(pubKey)) }, timeoutMs)
        val known =
            mapOf(
                "identities" to identityFields(stored(ctx, pubKey)),
                "user_status" to StatusCommands.fields(statusOf(ctx, pubKey)),
            )
        if (!checkNip05) return known
        val claimed =
            event
                .contactMetaData()
                ?.nip05
                ?.trim()
                ?.ifBlank { null }
        return known + Nip05Commands.check(ctx.nip05Client, claimed, pubKey)
    }

    private suspend fun identities(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val refresh = args.bool("refresh")
        val timeoutMs = args.timeoutMs(8)
        val user = args.positionalOrNull(0)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (user == null && ctx.anonymous) return@use Output.error("bad_args", "profile identities USER (there is no account to default to)")
            val pubKey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val cached = stored(ctx, pubKey)
            val profile = if (refresh || cached.identities == null) refreshProfile(ctx, pubKey, timeoutMs) else cached
            Output.emit(
                mapOf(
                    "pubkey" to pubKey,
                    "npub" to NPub.create(pubKey),
                    "kind" to (profile.identities ?: profile.metadata)?.kind,
                    "event_id" to (profile.identities ?: profile.metadata)?.id,
                    "identities" to identityFields(profile),
                ),
            )
            0
        }
    }

    /** What the relays and the store hold of a user's profile. */
    class Loaded(
        val metadata: MetadataEvent?,
        val identities: ExternalIdentitiesEvent?,
    ) {
        /** Kind:10011's claims, else the kind:0 `i` tags older clients wrote (the app's rule). */
        fun claims(): List<IdentityClaimTag> = identities?.identityClaims() ?: metadata?.identityClaims() ?: emptyList()
    }

    private fun identityFields(profile: Loaded) =
        profile.claims().map {
            mapOf("platform" to it.platform(), "identity" to it.identity, "proof_url" to it.toProofUrl())
        }

    private suspend fun stored(
        ctx: Context,
        pubKey: HexKey,
    ) = Loaded(
        metadata = ctx.latestReplaceable(pubKey, MetadataEvent.KIND) as? MetadataEvent,
        identities = ctx.latestReplaceable(pubKey, ExternalIdentitiesEvent.KIND) as? ExternalIdentitiesEvent,
    )

    private suspend fun statusOf(
        ctx: Context,
        pubKey: HexKey,
    ): UserStatusEvent? = ctx.store.query<UserStatusEvent>(statusFilter(pubKey)).maxByOrNull { it.createdAt }

    private fun identitiesFilter(pubKey: HexKey) = Filter(kinds = listOf(ExternalIdentitiesEvent.KIND), authors = listOf(pubKey), limit = 1)

    private fun statusFilter(pubKey: HexKey) = Filter(kinds = listOf(UserStatusEvent.KIND), authors = listOf(pubKey), tags = mapOf("d" to listOf(UserStatusEvent.GENERAL)), limit = 1)

    /** Reads [pubKey]'s kind:0, identities and status from the relays, and returns the newest known. */
    suspend fun refreshProfile(
        ctx: Context,
        pubKey: HexKey,
        timeoutMs: Long,
    ): Loaded {
        val relays = relaysForReadingProfile(ctx, pubKey == ctx.identity.pubKeyHex)
        val filters =
            listOf(
                Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(pubKey), limit = 1),
                identitiesFilter(pubKey),
                statusFilter(pubKey),
            )
        ctx.drain(relays.associateWith { filters }, timeoutMs)
        return stored(ctx, pubKey)
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val twitter = args.flag("twitter")
        val mastodon = args.flag("mastodon")
        val github = args.flag("github")
        val bluesky = args.flag("bluesky")
        val discord = args.flag("discord")
        val discordUsername = args.flag("discord-username")
        val picture = args.flag("picture")
        val banner = args.flag("banner")
        val server = args.flag("server")
        val keepMetadata = args.bool("keep-metadata")
        val pictureMeta = args.flag("picture-meta")
        val bannerMeta = args.flag("banner-meta")
        var fields =
            try {
                ProfileActions.Fields(
                    name = args.flag("name"),
                    displayName = args.flag("display-name"),
                    picture = picture,
                    banner = banner,
                    website = args.flag("website"),
                    pronouns = args.flag("pronouns"),
                    about = args.flag("about"),
                    nip05 = args.flag("nip05"),
                    lnAddress = args.flag("lud16"),
                    lnURL = args.flag("lud06"),
                    clinkOffer = args.flag("clink-offer"),
                    pictureMeta = pictureMeta?.let { imageMeta("picture", picture, it) },
                    bannerMeta = bannerMeta?.let { imageMeta("banner", banner, it) },
                )
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_args", e.message ?: "bad image metadata")
            }
        val timeoutSecs = args.longFlag("timeout", 8L, min = 0)
        args.rejectUnknown()
        val pictureFile = localImage("picture", picture, pictureMeta)
        val bannerFile = localImage("banner", banner, bannerMeta)
        if (server != null && pictureFile == null && bannerFile == null) return Output.error("bad_args", "--server goes with a local --picture or --banner FILE")
        if (keepMetadata && pictureFile == null && bannerFile == null) return Output.error("bad_args", "--keep-metadata goes with a local --picture or --banner FILE")

        // A non-blank --clink-offer must be a real noffer; pass "" to clear the field.
        val clinkOffer = fields.clinkOffer
        if (!clinkOffer.isNullOrBlank() && ClinkPointerParser.parse(clinkOffer.trim()) !is NOffer) {
            return Output.error("bad_args", "--clink-offer is not a valid noffer pointer (pass \"\" to clear)")
        }

        val identitiesTouched = listOf(twitter, mastodon, github, bluesky, discord, discordUsername).any { it != null }
        if (fields.isEmpty() && !identitiesTouched) {
            return Output.error(
                "bad_args",
                "profile edit needs at least one of " +
                    "--name --display-name --about --picture --banner --website " +
                    "--nip05 --lud16 --lud06 --pronouns --twitter --mastodon --github --bluesky --discord --clink-offer",
            )
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutSecs * 1000)
            // Where the app's profile screen sends both events (sendLiterallyEverywhere).
            val targets = NoteSupport.planner(ctx, notes).computeEverywhereRelays()

            // The profile screen's two events, each built on the newest copy our relays serve with
            // ProfileActions, which UserMetadataState calls too. Read before anything is sent.
            val identitiesRead = if (identitiesTouched) OwnLists.read<ExternalIdentitiesEvent>(ctx, ExternalIdentitiesEvent.KIND, timeoutSecs * 1000) else null
            if (identitiesRead?.unsafeToEdit == true) return identitiesRead.refuse("list of external identities (kind 10011)")
            val latestIdentities = identitiesRead?.latest
            val needsMetadata = !fields.isEmpty() || (identitiesTouched && latestIdentities == null)
            val metadataRead = if (needsMetadata) OwnLists.read<MetadataEvent>(ctx, MetadataEvent.KIND, timeoutSecs * 1000) else null
            if (metadataRead?.unsafeToEdit == true) return metadataRead.refuse("profile (kind 0)")
            val latestMetadata = metadataRead?.latest

            var identities: ExternalIdentitiesEvent? = null
            if (identitiesTouched) {
                val loaded = IdentityProofs.of(Loaded(latestMetadata, latestIdentities).claims())
                // Discord's link doesn't name its author: a new one of the pair keeps the other half.
                val edited =
                    IdentityProofs(
                        twitter = twitter,
                        mastodon = mastodon,
                        github = github,
                        bluesky = bluesky,
                        discordUsername = discordUsername ?: loaded.discordUsername.takeIf { !discord.isNullOrBlank() },
                        discord = discord ?: loaded.discord.takeIf { !discordUsername.isNullOrBlank() },
                    )
                val problems = edited.copy(discord = edited.discord ?: loaded.discord, discordUsername = edited.discordUsername ?: loaded.discordUsername.takeIf { discord == null }).problems(loaded)
                if (problems.isNotEmpty()) {
                    return Output.error("bad_args", "not a proof link amy can read: " + problems.joinToString { proofHint(it) } + "; nothing was changed")
                }
                val template =
                    ProfileActions.identities(
                        latest = latestIdentities,
                        twitter = edited.twitter,
                        mastodon = edited.mastodon,
                        github = edited.github,
                        bluesky = edited.bluesky,
                        discordUsername = edited.discordUsername,
                        discord = edited.discord,
                        legacyClaims = latestMetadata?.identityClaims() ?: emptyList(),
                    )
                identities = ctx.signer.sign(template)
            }

            var metadata: MetadataEvent? = null
            val uploads = mutableListOf<Map<String, Any?>>()
            if (!fields.isEmpty()) {
                val images = ProfileImageUpload(ctx, server, keepMetadata)
                pictureFile?.let { file -> fields = images.upload(file, "picture", uploads).let { fields.copy(picture = it.url, pictureMeta = it) } }
                bannerFile?.let { file -> fields = images.upload(file, "banner", uploads).let { fields.copy(banner = it.url, bannerMeta = it) } }
                metadata = ctx.signer.sign(ProfileActions.metadata(latestMetadata, fields))
            }

            val out = mutableMapOf<String, Any?>()
            if (uploads.isNotEmpty()) out["uploads"] = uploads
            metadata?.let {
                val ack = ctx.publish(it, targets)
                RawEventSupport.publishGuard(ack, it.id)?.let { code -> return code }
                out += mapOf("event_id" to it.id, "kind" to it.kind, "created_at" to it.createdAt, "based_on" to latestMetadata?.id, "metadata" to CliJson.parse(it.content))
                out += RawEventSupport.ackFields(ack)
            }
            identities?.let {
                val ack = ctx.publish(it, targets)
                RawEventSupport.publishGuard(ack, it.id)?.let { code -> return code }
                out["identities"] =
                    mapOf(
                        "event_id" to it.id,
                        "kind" to it.kind,
                        "based_on" to latestIdentities?.id,
                        "claims" to it.tags.filter { tag -> tag.firstOrNull() == "i" }.map { tag -> tag.toList() },
                    ) + RawEventSupport.ackFields(ack)
            }
            Output.emit(out)
            return 0
        }
    }

    /** `k=v …` after a `--picture-meta`/`--banner-meta`: the NIP-68 metadata of that image. */
    private fun imageMeta(
        which: String,
        url: String?,
        props: String,
    ): PictureMeta {
        require(!url.isNullOrBlank()) { "--$which-meta needs --$which URL" }
        return PictureMeta.parse(NotePostFlags.parseImeta("$url $props"))
    }

    /** [value] as a file to upload: a path, not a link. */
    private fun localImage(
        which: String,
        value: String?,
        meta: String?,
    ): File? {
        if (value.isNullOrBlank() || "://" in value) return null
        val file = File(value)
        require(file.isFile) { "--$which is neither a link nor a file: $value" }
        require(meta == null) { "--$which-meta goes with a link; an uploaded file is described by itself" }
        return file
    }

    private fun proofHint(field: IdentityProofs.Field) =
        when (field) {
            IdentityProofs.Field.TWITTER -> "--twitter (https://x.com/USER/status/ID)"
            IdentityProofs.Field.MASTODON -> "--mastodon (https://INSTANCE/@USER/ID)"
            IdentityProofs.Field.GITHUB -> "--github (https://gist.github.com/USER/ID)"
            IdentityProofs.Field.BLUESKY -> "--bluesky (https://bsky.app/profile/USER/post/ID)"
            IdentityProofs.Field.DISCORD_USERNAME -> "--discord-username (the author of the --discord message)"
            IdentityProofs.Field.DISCORD -> "--discord (https://discord.com/channels/SERVER/CHANNEL/MESSAGE)"
        }

    /**
     * For our own profile, our outbox relays are authoritative; for someone
     * else's profile, fall back to the bootstrap union so we still find a
     * kind:0 even when our relay set and theirs are disjoint.
     */
    private suspend fun relaysForReadingProfile(
        ctx: Context,
        isSelf: Boolean,
    ): Set<NormalizedRelayUrl> =
        if (isSelf) {
            ctx.outboxRelays().ifEmpty { ctx.bootstrapRelays() }
        } else {
            ctx.bootstrapRelays()
        }
}
