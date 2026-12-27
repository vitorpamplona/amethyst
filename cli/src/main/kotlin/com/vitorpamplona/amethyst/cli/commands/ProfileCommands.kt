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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.ProfileActions
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.experimental.clink.pointers.ClinkPointerParser
import com.vitorpamplona.quartz.experimental.clink.pointers.NOffer
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip39ExtIdentities.ExternalIdentitiesEvent
import com.vitorpamplona.quartz.nip68Picture.PictureMeta

/**
 * `amy profile <show|edit>` — read and update the current user's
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
        |  profile show [USER] [--refresh]             fetch latest kind:0 metadata
        |               [--timeout SECS]                (USER: npub|nprofile|hex|name@domain;
        |                                                cache-first, --refresh forces a drain)
        |  profile edit [--name NAME]                  patch kind:0; unset flags keep prior values,
        |               [--display-name N]             blank values delete the field
        |               [--about TEXT]
        |               [--picture URL] [--banner URL]
        |               [--website URL] [--nip05 ID]
        |               [--lud16 X] [--lud06 X]
        |               [--pronouns P]
        |               [--picture-meta 'k=v …']       NIP-68 metadata of the picture/banner
        |               [--banner-meta 'k=v …']        (dim=WxH m=MIME x=SHA256 blurhash=…)
        |               [--twitter URL] [--mastodon URL] NIP-39 identity proofs, in kind:10011
        |               [--github URL]                 (blank removes the claim)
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
            "profile <show|edit> …",
            help = USAGE,
            routes =
                mapOf(
                    "show" to { rest -> show(dataDir, rest) },
                    "edit" to { rest -> edit(dataDir, rest) },
                ),
        )

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val refresh = args.bool("refresh")
        val timeoutSecs = args.longFlag("timeout", 8L, min = 0)
        val user = args.positionalOrNull(0)
        args.rejectUnknown()
        // Read-only: runs anonymously when there is no account (an explicit
        // USER is then required, since there is no "own" profile to default to).
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val pubKey =
                user?.let { ctx.requireUserHex(it) }
                    ?: ctx.identity.pubKeyHex
            val isSelf = pubKey == ctx.identity.pubKeyHex

            // Cache-first: serve from the local store unless --refresh is
            // set. The store is the source of truth (see cli/README.md);
            // every event drained from a relay has already been persisted
            // here, so an offline read just works after the first sync.
            val cached = if (!refresh) ctx.profileOf(pubKey) else null
            val event: MetadataEvent?
            val source: String
            val queried: List<NormalizedRelayUrl>
            if (cached != null) {
                event = cached
                source = "cache"
                queried = emptyList()
            } else {
                val relays = relaysForReadingProfile(ctx, isSelf)
                event = fetchLatestMetadata(ctx, pubKey, relays, timeoutSecs * 1000)
                source = "relays"
                queried = relays.toList()
            }

            if (event == null) {
                Output.emit(
                    mapOf(
                        "pubkey" to pubKey,
                        "npub" to NPub.create(pubKey),
                        "found" to false,
                        "source" to source,
                        "queried_relays" to queried.map { it.url },
                    ),
                )
                return 0
            }
            val metadata =
                try {
                    CliJson.parse(event.content)
                } catch (_: Exception) {
                    null
                }
            Output.emit(
                mapOf(
                    "pubkey" to pubKey,
                    "npub" to NPub.create(pubKey),
                    "found" to true,
                    "source" to source,
                    "event_id" to event.id,
                    "created_at" to event.createdAt,
                    "metadata" to (metadata ?: emptyMap<String, Any?>()),
                    "queried_relays" to queried.map { it.url },
                ),
            )
            return 0
        }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val twitter = args.flag("twitter")
        val mastodon = args.flag("mastodon")
        val github = args.flag("github")
        val picture = args.flag("picture")
        val banner = args.flag("banner")
        val pictureMeta = args.flag("picture-meta")
        val bannerMeta = args.flag("banner-meta")
        val fields =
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

        // A non-blank --clink-offer must be a real noffer; pass "" to clear the field.
        val clinkOffer = fields.clinkOffer
        if (!clinkOffer.isNullOrBlank() && ClinkPointerParser.parse(clinkOffer.trim()) !is NOffer) {
            return Output.error("bad_args", "--clink-offer is not a valid noffer pointer (pass \"\" to clear)")
        }

        val identitiesTouched = listOf(twitter, mastodon, github).any { it != null }
        if (fields.isEmpty() && !identitiesTouched) {
            return Output.error(
                "bad_args",
                "profile edit needs at least one of " +
                    "--name --display-name --about --picture --banner --website " +
                    "--nip05 --lud16 --lud06 --pronouns --twitter --mastodon --github --clink-offer",
            )
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val reads = ctx.outboxRelays().ifEmpty { ctx.bootstrapRelays() }
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutSecs * 1000)
            // Where the app's profile screen sends both events (sendLiterallyEverywhere).
            val targets = NoteSupport.planner(ctx, notes).computeEverywhereRelays()

            // The profile screen's two events, each built on the newest copy known (the store's or
            // what our outbox serves now) with ProfileActions, which UserMetadataState calls too.
            var metadata: MetadataEvent? = null
            var latestMetadata: MetadataEvent? = null
            if (!fields.isEmpty()) {
                latestMetadata = newest(ctx.latestReplaceable(me, MetadataEvent.KIND) as? MetadataEvent, fetchLatest<MetadataEvent>(ctx, me, MetadataEvent.KIND, reads, timeoutSecs * 1000))
                metadata = ctx.signer.sign(ProfileActions.metadata(latestMetadata, fields))
            }
            var identities: ExternalIdentitiesEvent? = null
            var latestIdentities: ExternalIdentitiesEvent? = null
            if (identitiesTouched) {
                latestIdentities =
                    newest(
                        ctx.latestReplaceable(me, ExternalIdentitiesEvent.KIND) as? ExternalIdentitiesEvent,
                        fetchLatest<ExternalIdentitiesEvent>(ctx, me, ExternalIdentitiesEvent.KIND, reads, timeoutSecs * 1000),
                    )
                identities = ctx.signer.sign(ProfileActions.identities(latestIdentities, twitter, mastodon, github))
            }

            val out = mutableMapOf<String, Any?>()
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

    private fun <T : Event> newest(vararg events: T?): T? = events.filterNotNull().maxByOrNull { it.createdAt }

    private suspend inline fun <reified T : Event> fetchLatest(
        ctx: Context,
        pubKey: HexKey,
        kind: Int,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): T? {
        if (relays.isEmpty()) return null
        val filter = Filter(kinds = listOf(kind), authors = listOf(pubKey), limit = 1)
        return ctx
            .drain(relays.associateWith { listOf(filter) }, timeoutMs)
            .mapNotNull { (_, ev) -> ev as? T }
            .filter { it.pubKey == pubKey }
            .maxByOrNull { it.createdAt }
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

    private suspend fun fetchLatestMetadata(
        ctx: Context,
        pubKey: HexKey,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): MetadataEvent? {
        if (relays.isEmpty()) return null
        val filter = Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(pubKey), limit = 1)
        val filterMap = relays.associateWith { listOf(filter) }
        val received = ctx.drain(filterMap, timeoutMs)
        return received
            .mapNotNull { (_, ev) -> ev as? MetadataEvent }
            .filter { it.pubKey == pubKey }
            .maxByOrNull { it.createdAt }
    }
}
