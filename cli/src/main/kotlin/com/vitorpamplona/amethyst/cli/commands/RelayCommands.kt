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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip82SoftwareApps.nextAppCatalogRelayList
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJob
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.catalogRelays.AppCatalogRelayListEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.catalogRelays.catalogRelays
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrlOrNull
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.toHttp
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip37Drafts.privateOutbox.PrivateOutboxRelayListEvent
import com.vitorpamplona.quartz.nip50Search.SearchRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BlockedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BroadcastRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.FavoriteRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.IndexerRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.ProxyRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.TrustedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.tags.relays
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayFacet
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.addFacet
import com.vitorpamplona.quartz.nip65RelayList.applyFacet
import com.vitorpamplona.quartz.nip65RelayList.setFacet
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import com.vitorpamplona.quartz.nip66RelayMonitor.reachability.RelayProber
import okhttp3.Request
import java.io.File

/**
 * `amy relay …` — manage every relay list this account maintains, mirroring
 * Amethyst's relay-settings screen. The structure is noun-first, matching the
 * rest of amy (`marmot group create`, `cashu mint ping`): one relay-list bucket
 * per noun, with `add`/`remove`/`set`/`clear` sub-verbs (a bare noun lists it).
 *
 * ```
 * relay outbox|inbox|nip65 …          NIP-65 kind:10002 (see below)
 * relay dm …                          kind:10050  NIP-17 DM inbox
 * relay key-package …                 kind:10051  MIP-00 KeyPackage relays
 * relay search …                      kind:10007  NIP-50 search relays
 * relay private …                     kind:10013  NIP-37 private outbox (encrypted)
 * relay blocked|trusted|proxy|        kind:10006/10089/10087/
 *       indexer|broadcast|feeds …          10086/10088/10012 (NIP-51, encrypted)
 * relay add|remove URL                fan-out to the transport lists (nip65+dm+key-package)
 * relay list                          overview of every bucket
 * relay publish-lists                 broadcast every configured list
 * relay info URL                      NIP-11 document fetch (stateless)
 * ```
 *
 * # NIP-65 read/write markers
 *
 * kind:10002 stores one entry per relay with a read/write marker. amy fronts it
 * with two facet-nouns — `outbox` (write) and `inbox` (read) — that edit the one
 * event while honouring the merge rules from the spec:
 *
 *  - `outbox add R` when R is already read-only  → R becomes **both**.
 *  - `inbox  add R` when R is already write-only  → R becomes **both**.
 *  - `outbox remove R` when R is **both**         → R stays as **read** (inbox).
 *  - `inbox  remove R` when R is **both**         → R stays as **write** (outbox).
 *  - removing the last remaining facet drops R from the list entirely.
 *
 * `relay nip65` shows the combined read/write view; `relay nip65 remove R` drops
 * R regardless of marker and `relay nip65 clear` wipes the whole event.
 *
 * Edits are local-first: they read the published list (best effort, [RelayListSync]), then build,
 * sign, and ingest the new list event into the local store but do not broadcast — `relay
 * publish-lists` or `--publish` push them.
 */
object RelayCommands {
    private const val SHORT_USAGE =
        "relay <outbox|inbox|nip65|dm|key-package|search|private|blocked|trusted|proxy|indexer|app-catalog|broadcast|feeds|local|add|remove|replace|list|defaults|refresh|publish-lists|auth|info|probe|checkup|move|gather> …"

    val USAGE: String =
        """
        |Relays: `relay NOUN [add|remove|set|clear|list] …` (bare NOUN lists it)
        |  NOUN = outbox|inbox|nip65 (kind:10002)  dm (10050)  key-package (10051)
        |         search (10007)  private (10013)  blocked|trusted|proxy|indexer|
        |         broadcast|feeds (NIP-51, encrypted)  app-catalog (10067)
        |  An edit first reads the published list from your relays, and stays on this machine until
        |  `publish-lists` or --publish. Every edit takes [--publish] [--timeout SECS].
        |  relay outbox add URL          add URL as a write relay (read-only → both)
        |  relay inbox add URL           add URL as a read relay (write-only → both)
        |  relay outbox remove URL       drop write (both → read; write-only → gone)
        |  relay blocked add URL         e.g. private lists: add/remove/set/clear
        |  relay nip65                   show the combined read/write list
        |  relay nip65 remove|clear      drop one relay regardless of marker / wipe the event
        |  relay add URL                 fan-out: nip65(both)+dm+key-package
        |  relay remove URL              fan-out remove from those three
        |  relay replace NOUN OLD NEW    NEW takes OLD's place in the list
        |  relay list                    print every configured relay bucket
        |  relay defaults [NOUN]         the relays the apps start a list with
        |  relay refresh [NOUN…] [--theirs]
        |                                read the published lists back and compare; --theirs drops an
        |                                 unpublished edit that conflicts with the published list
        |  relay publish-lists [NOUN…] [--relay URL,…] [--force]
        |                                broadcast the lists; refuses to overwrite a published list
        |                                 your edit was not made on, unless --force
        |  relay auth [list]             per-relay NIP-42 login exceptions of this account
        |  relay auth allow|deny|forget URL
        |  relay local [list|add|remove|set|clear] [URL…]
        |                                relays on this machine or network that keep a copy (a
        |                                 setting of this machine, never published)
        |  relay local sync              copy your notes, mentions and DMs to them
        |  relay gather [--from URL,…] [--since TS] [--until TS] [--kind K,…] [--negentropy]
        |               [--resume] [--timeout SECS]
        |                                copy your events to your outbox, mentions to your inbox and
        |                                 DMs to your DM relays, from your relays or --from
        |  relay move --to URL [--from URL] [--roles R,…] [--keep-old] [--timeout SECS]
        |                                check URL, copy what your lists hold there, verify, then put
        |                                 it in --from's place
        |  relay info URL                fetch + print a relay's NIP-11 info document (stateless)
        |  relay checkup [URL] [--roles R,…] [--timeout SECS] [--send-lists] [--remove-dead --yes] [--dry-run]
        |                                test every relay of every list for its job (reach, NIP-11,
        |                                 writes, holds your events, privacy, search) as the
        |                                 app's Relay Checkup does; --roles limits it (outbox,
        |                                 inbox, dm, key-package, private, indexer, search, …).
        |                                 URL tests that one relay for --roles, listed or not;
        |                                 --send-lists republishes your lists where they are old or
        |                                 missing; --remove-dead drops relays that never answered
        |                                 from your lists; --dry-run prints both plans only
        |  relay probe [--timeout SECS]  relay census: mass-connect every relay the store
        |    [--concurrency N]            knows and record live/dead + measured rtt-open
        |    [--file PATH]                into the reachability cache (NIP-66 kind:30166),
        |                                 so reachability-aware commands (graperank crawl/
        |                                 refresh) skip dead relays and wait once
        |                                 (--timeout: per wave, default 15s; --file: also
        |                                 probe candidate urls, one per line, each run
        |                                 through the relay url normalizer first)
        """.trimMargin()

    // ------------------------------------------------------------------
    // Flat buckets — a plain list of relay URLs, one Nostr replaceable kind.
    // ------------------------------------------------------------------

    private class Flat(
        /** Command noun (kebab-case) and its aliases. */
        val noun: String,
        /** Key used in the `relay list` overview JSON (snake_case). */
        val jsonKey: String,
        val kind: Int,
        val aliases: Set<String>,
        val read: suspend (Context, HexKey) -> List<NormalizedRelayUrl>,
        /** A first version of the list, dated [Long] (after any version stored). */
        val build: suspend (Context, List<NormalizedRelayUrl>, Long) -> Event,
        /** [read] for an edit of it: throws instead of leaving out relays the signer couldn't decrypt, which saving would drop. */
        val readToEdit: suspend (Context, HexKey) -> List<NormalizedRelayUrl> = read,
        /**
         * The next version of a stored list, as the apps build it: the account's list state keeps
         * public entries public and private ones private, dated after the version it holds.
         */
        val update: suspend (Account, List<NormalizedRelayUrl>) -> Event,
    ) {
        fun matches(token: String) = token == noun || token in aliases

        /**
         * The next version of this list, dated after the one stored. A stored version with entries
         * goes through the account ([update]); without one the apps' builder would date the new list
         * `now`, which ties an emptied version from the same second, so [build] dates it with
         * [Context.nextReplaceableCreatedAt].
         */
        suspend fun next(
            ctx: Context,
            relays: List<NormalizedRelayUrl>,
        ): Event {
            val stored = ctx.latestReplaceable(ctx.identity.pubKeyHex, kind)
            return if (stored != null && stored.tags.isNotEmpty()) update(ctx.account(), relays) else build(ctx, relays, ctx.nextReplaceableCreatedAt(kind))
        }
    }

    /**
     * The public and private relays of the held NIP-51 list of [kind]. Throws when the signer can't
     * decrypt it (a bunker that timed out or refused): the plain reads say "no private relays" then,
     * and an edit of that would publish the list without them.
     */
    private suspend fun privateRelaysToEdit(
        ctx: Context,
        pubKey: HexKey,
        kind: Int,
    ): List<NormalizedRelayUrl> {
        val held = ctx.latestReplaceable(pubKey, kind) as? PrivateTagArrayEvent ?: return emptyList()
        return (held.tags.relays() + held.decrypt(ctx.signer).relays()).distinct()
    }

    private val FLATS: List<Flat> =
        listOf(
            Flat(
                "dm",
                "dm",
                DmRelayListEvent.KIND,
                setOf("chat", "inbox-dm"),
                // allRelays(), not relays(): every Flat here is read for SELF,
                // and the filtered accessor drops local entries meant for
                // attacker-supplied lists — making a deliberately configured
                // local relay report as no configuration at all.
                read = { c, pk -> c.dmInboxOf(pk)?.allRelays().orEmpty() },
                build = { c, r, at -> DmRelayListEvent.create(r, c.signer, createdAt = at) },
                update = { a, r -> a.dmRelayList.saveRelayList(r) },
            ),
            Flat(
                "key-package",
                "key_package",
                KeyPackageRelayListEvent.KIND,
                setOf("keypackage", "key_package"),
                read = { c, pk -> c.keyPackageRelaysOf(pk)?.allRelays().orEmpty() },
                build = { c, r, at -> KeyPackageRelayListEvent.create(r, c.signer, createdAt = at) },
                update = { a, r -> a.keyPackageRelayList.saveRelayList(r) },
            ),
            Flat(
                "search",
                "search",
                SearchRelayListEvent.KIND,
                emptySet(),
                read = { c, pk -> (c.latestReplaceable(pk, SearchRelayListEvent.KIND) as? SearchRelayListEvent)?.relays(c.signer).orEmpty() },
                build = { c, r, at -> SearchRelayListEvent.create(r, c.signer, createdAt = at) },
                readToEdit = { c, pk -> privateRelaysToEdit(c, pk, SearchRelayListEvent.KIND) },
                update = { a, r -> a.searchRelayList.saveRelayList(r) },
            ),
            Flat(
                "private",
                "private",
                PrivateOutboxRelayListEvent.KIND,
                setOf("private-outbox", "private_outbox", "nip37"),
                read = { c, pk -> (c.latestReplaceable(pk, PrivateOutboxRelayListEvent.KIND) as? PrivateOutboxRelayListEvent)?.relays(c.signer).orEmpty() },
                build = { c, r, at -> PrivateOutboxRelayListEvent.create(r, c.signer, createdAt = at) },
                readToEdit = { c, pk -> privateRelaysToEdit(c, pk, PrivateOutboxRelayListEvent.KIND) },
                update = { a, r -> a.privateStorageRelayList.saveRelayList(r) },
            ),
            Flat(
                "blocked",
                "blocked",
                BlockedRelayListEvent.KIND,
                emptySet(),
                read = { c, pk -> (c.latestReplaceable(pk, BlockedRelayListEvent.KIND) as? BlockedRelayListEvent)?.relays(c.signer).orEmpty() },
                build = { c, r, at -> BlockedRelayListEvent.create(r, c.signer, createdAt = at) },
                readToEdit = { c, pk -> privateRelaysToEdit(c, pk, BlockedRelayListEvent.KIND) },
                update = { a, r -> a.blockedRelayList.saveRelayList(r) },
            ),
            Flat(
                "trusted",
                "trusted",
                TrustedRelayListEvent.KIND,
                emptySet(),
                read = { c, pk -> (c.latestReplaceable(pk, TrustedRelayListEvent.KIND) as? TrustedRelayListEvent)?.decryptRelays(c.signer).orEmpty() },
                build = { c, r, at -> TrustedRelayListEvent.create(r, c.signer, createdAt = at) },
                readToEdit = { c, pk -> privateRelaysToEdit(c, pk, TrustedRelayListEvent.KIND) },
                update = { a, r -> a.trustedRelayList.saveRelayList(r) },
            ),
            Flat(
                "proxy",
                "proxy",
                ProxyRelayListEvent.KIND,
                emptySet(),
                read = { c, pk -> (c.latestReplaceable(pk, ProxyRelayListEvent.KIND) as? ProxyRelayListEvent)?.decryptRelays(c.signer).orEmpty() },
                build = { c, r, at -> ProxyRelayListEvent.create(r, c.signer, createdAt = at) },
                readToEdit = { c, pk -> privateRelaysToEdit(c, pk, ProxyRelayListEvent.KIND) },
                update = { a, r -> a.proxyRelayList.saveRelayList(r) },
            ),
            Flat(
                "indexer",
                "indexer",
                IndexerRelayListEvent.KIND,
                emptySet(),
                read = { c, pk -> (c.latestReplaceable(pk, IndexerRelayListEvent.KIND) as? IndexerRelayListEvent)?.decryptRelays(c.signer).orEmpty() },
                build = { c, r, at -> IndexerRelayListEvent.create(r, c.signer, createdAt = at) },
                readToEdit = { c, pk -> privateRelaysToEdit(c, pk, IndexerRelayListEvent.KIND) },
                update = { a, r -> a.indexerRelayList.saveRelayList(r) },
            ),
            Flat(
                "app-catalog",
                "app_catalog",
                AppCatalogRelayListEvent.KIND,
                setOf("app_catalog", "catalog"),
                read = { c, pk ->
                    (c.latestReplaceable(pk, AppCatalogRelayListEvent.KIND) as? AppCatalogRelayListEvent)
                        ?.let { it.publicRelays() + it.privateRelays(c.signer).orEmpty() }
                        ?.map { it.relayUrl }
                        ?.distinct()
                        .orEmpty()
                },
                // Keeps the markers and the privacy of the relays that stay, as the app does.
                build = { c, r, _ ->
                    nextAppCatalogRelayList(c.latestReplaceable(c.identity.pubKeyHex, AppCatalogRelayListEvent.KIND) as? AppCatalogRelayListEvent, r, c.signer)
                },
                readToEdit = { c, pk ->
                    (c.latestReplaceable(pk, AppCatalogRelayListEvent.KIND) as? AppCatalogRelayListEvent)
                        ?.let { it.publicRelays() + it.decrypt(c.signer).catalogRelays() }
                        ?.map { it.relayUrl }
                        ?.distinct()
                        .orEmpty()
                },
                update = { a, r -> a.appCatalogRelayList.saveRelayList(r) },
            ),
            Flat(
                "broadcast",
                "broadcast",
                BroadcastRelayListEvent.KIND,
                emptySet(),
                read = { c, pk -> (c.latestReplaceable(pk, BroadcastRelayListEvent.KIND) as? BroadcastRelayListEvent)?.decryptRelays(c.signer).orEmpty() },
                build = { c, r, at -> BroadcastRelayListEvent.create(r, c.signer, createdAt = at) },
                readToEdit = { c, pk -> privateRelaysToEdit(c, pk, BroadcastRelayListEvent.KIND) },
                update = { a, r -> a.broadcastRelayList.saveRelayList(r) },
            ),
            Flat(
                "feeds",
                "feeds",
                FavoriteRelayListEvent.KIND,
                setOf("favorites", "relay_feeds"),
                read = { c, pk -> (c.latestReplaceable(pk, FavoriteRelayListEvent.KIND) as? FavoriteRelayListEvent)?.decryptRelays(c.signer).orEmpty() },
                build = { c, r, at -> FavoriteRelayListEvent.create(r, c.signer, createdAt = at) },
                readToEdit = { c, pk -> privateRelaysToEdit(c, pk, FavoriteRelayListEvent.KIND) },
                update = { a, r -> a.favoriteRelayList.saveRelayList(r) },
            ),
        )

    private fun flatFor(token: String): Flat? = FLATS.firstOrNull { it.matches(token) }

    /** The relays of the flat bucket [noun] (`dm`, `indexer`, …) as the local store holds them, decrypted. */
    internal suspend fun flatRelays(
        ctx: Context,
        self: HexKey,
        noun: String,
    ): List<NormalizedRelayUrl> = flatFor(noun)?.read?.invoke(ctx, self).orEmpty()

    /** The two facet-nouns that edit the read/write markers of kind:10002. */
    private enum class Facet(
        val noun: String,
        val rw: AdvertisedRelayFacet,
    ) {
        OUTBOX("outbox", AdvertisedRelayFacet.WRITE),
        INBOX("inbox", AdvertisedRelayFacet.READ),
    }

    // ------------------------------------------------------------------
    // Dispatch
    // ------------------------------------------------------------------

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        if (tail.isEmpty()) return Output.error("bad_args", SHORT_USAGE)
        val head = tail[0]
        if (head == "--help" || head == "-h" || head == "help") {
            System.err.println(USAGE)
            return 0
        }
        val rest = tail.drop(1).toTypedArray()
        return when (head) {
            "list" -> {
                listAll(dataDir, rest)
            }

            "refresh" -> {
                refresh(dataDir, rest)
            }

            "publish-lists" -> {
                publishLists(dataDir, rest)
            }

            "replace" -> {
                replace(dataDir, rest)
            }

            "defaults" -> {
                defaults(rest)
            }

            "auth" -> {
                RelayAuthCommands.dispatch(dataDir, rest)
            }

            "local" -> {
                RelayCopyCommands.local(dataDir, rest)
            }

            "gather" -> {
                RelayCopyCommands.gather(dataDir, rest)
            }

            "move" -> {
                RelayCopyCommands.move(dataDir, rest)
            }

            // `info` is also intercepted in Main before account resolution
            // (it needs no account); routed here too for when one exists.
            "info" -> {
                info(rest)
            }

            "checkup" -> {
                RelayCheckupCommand.run(dataDir, rest)
            }

            "probe" -> {
                probe(dataDir, rest)
            }

            "add" -> {
                fanOut(dataDir, Args(rest), add = true)
            }

            "remove", "rm" -> {
                fanOut(dataDir, Args(rest), add = false)
            }

            "outbox" -> {
                facetVerb(dataDir, Facet.OUTBOX, rest)
            }

            "inbox" -> {
                facetVerb(dataDir, Facet.INBOX, rest)
            }

            "nip65" -> {
                nip65Verb(dataDir, rest)
            }

            else -> {
                val flat = flatFor(head) ?: return Output.error("bad_args", "unknown relay noun: $head ($SHORT_USAGE)")
                flatVerb(dataDir, flat, rest)
            }
        }
    }

    // ------------------------------------------------------------------
    // relay info URL — stateless NIP-11 fetch
    // ------------------------------------------------------------------

    fun info(rest: Array<String>): Int {
        val args = Args(rest)
        args.rejectUnknown()
        val raw = args.positional(0, "relay-url")
        val normalized =
            raw.normalizeRelayUrlOrNull()
                ?: return Output.invalidRelayUrl(raw)
        val httpUrl = normalized.toHttp()

        val request =
            Request
                .Builder()
                .url(httpUrl)
                .header("Accept", Nip11RelayInformation.CONTENT_TYPE)
                .get()
                .build()

        return try {
            LocalOnly.httpClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Output.error("http_error", "relay returned HTTP ${response.code} for $httpUrl")
                }
                val body = response.body.string()
                val relayInfo = Nip11RelayInformation.fromJson(body)
                Output.emit(
                    mapOf(
                        "relay" to normalized.url,
                        "url" to httpUrl,
                        "info" to CliJson.parse(relayInfo.toJson()),
                    ),
                )
                0
            }
        } catch (e: Exception) {
            Output.error("http_error", "could not fetch NIP-11 from $httpUrl: ${e.message}")
        }
    }

    // ------------------------------------------------------------------
    // relay probe — the relay census (feeds the NIP-66 reachability cache)
    // ------------------------------------------------------------------

    /**
     * `amy relay probe [--timeout SECS] [--concurrency N]` —
     * the relay census. Mass-connects the ENTIRE relay universe the local store knows
     * (every relay advertised in any stored kind:10002, deduped per host, plus
     * everything already in the reachability cache) in parallel waves with a no-op
     * REQ, so the "is this relay alive, and how slow?" wait is paid once, up front,
     * concurrently — then records per-relay verdicts with real measured `rtt-open`
     * into the NIP-66 reachability cache (kind:30166).
     *
     * Every reachability-aware command reads that cache to skip the dead set without
     * dialing it: `graperank crawl` also pre-connects the live set in one storm,
     * separating "working but slow" (kept; the crawler's patient park path waits for
     * them) from "not working" (skipped entirely). Typical flow the first time:
     * `graperank crawl --max-hops 2` (cheap, saves the relay lists) → `relay probe`
     * → full `graperank crawl`. (`graperank probe` is kept as an alias.)
     */
    suspend fun probe(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        // Per probe WAVE, not per relay or total — a wave's stragglers are cut off
        // together when it elapses.
        val timeoutMs = args.timeoutMs(15)
        // Relays dialed at once; --relay-concurrency accepted as the alias the
        // graperank verbs spell it with.
        val waveSize = args.intFlag("concurrency", args.intFlag("relay-concurrency", Context.defaultPreconnectCap))
        // Optional external candidate list: one raw url per line, run through the
        // same RelayUrlNormalizer the app uses, so a probe doubles as a census of
        // how a corpus of relay hints normalizes (rejects are counted, not dialed).
        val fromFile = args.flag("file")
        args.rejectUnknown()

        var fileRaw = 0
        var fileRejected = 0
        var fileOnion = 0
        val fileRelays = HashSet<NormalizedRelayUrl>()
        if (fromFile != null) {
            val candidates = File(fromFile)
            if (!candidates.canRead()) return Output.error("bad_args", "cannot read --file $fromFile")
            candidates.forEachLine { line ->
                if (line.isBlank()) return@forEachLine
                fileRaw++
                val normalized = line.normalizeRelayUrlOrNull()
                if (normalized == null) {
                    fileRejected++
                } else if (RelayUrlNormalizer.isOnion(normalized.url)) {
                    fileOnion++
                } else {
                    fileRelays.add(normalized)
                }
            }
            System.err.println(
                "[relay-probe] $fromFile: $fileRaw urls → ${fileRelays.size} unique clearnet relays " +
                    "($fileRejected rejected by the normalizer, $fileOnion onion skipped)",
            )
        }

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val cached = ctx.reachability.snapshot()
            val universe = RelayProber.knownRelayUniverse(ctx.store) + cached.live + cached.dead + fileRelays
            if (universe.isEmpty()) {
                Output.emit(
                    linkedMapOf<String, Any?>(
                        "probed" to 0,
                        "note" to "no relays known locally — run `amy graperank crawl` first to gather kind:10002 relay lists",
                    ),
                )
                return 0
            }

            System.err.println(
                "[relay-probe] probing ${universe.size} relays in waves of $waveSize " +
                    "(${timeoutMs / 1000}s per wave; open-files limit ${Context.maxFileDescriptors})",
            )
            val result =
                RelayProber(ctx.client) { System.err.println(it) }
                    .probe(universe, timeoutMs, waveSize)

            ctx.reachability.recordProbed(result.reachableRttMs(), result.deadRelays())

            val rtts =
                result.reachable
                    .map { it.rttOpenMs }
                    .filter { it >= 0 }
                    .sorted()

            fun pct(p: Int): Long? = if (rtts.isEmpty()) null else rtts[(rtts.size - 1) * p / 100]
            val slowest =
                result.reachable
                    .filter { it.rttOpenMs >= 0 }
                    .sortedByDescending { it.rttOpenMs }
                    .take(10)
                    .map { mapOf("relay" to it.relay.url, "rtt_open_ms" to it.rttOpenMs) }
            val authWalled = result.reachable.count { it.error?.startsWith("closed:") == true }

            Output.emit(
                linkedMapOf<String, Any?>(
                    "probed" to result.verdicts.size,
                    "file_urls" to (if (fromFile != null) fileRaw else null),
                    "file_normalized" to (if (fromFile != null) fileRelays.size else null),
                    "file_rejected" to (if (fromFile != null) fileRejected else null),
                    "file_onion_skipped" to (if (fromFile != null) fileOnion else null),
                    "reachable" to result.reachable.size,
                    "dead" to result.dead.size,
                    "closed_by_policy" to authWalled,
                    "elapsed_ms" to result.elapsedMs,
                    "rtt_open_p50_ms" to pct(50),
                    "rtt_open_p90_ms" to pct(90),
                    "rtt_open_p99_ms" to pct(99),
                    "slowest" to slowest,
                ),
            )
        }
        return 0
    }

    // ------------------------------------------------------------------
    // Flat-bucket verbs
    // ------------------------------------------------------------------

    private suspend fun flatVerb(
        dataDir: DataDir,
        flat: Flat,
        rest: Array<String>,
    ): Int {
        val verb = rest.getOrNull(0) ?: "list"
        if (verb !in VERBS) return Output.error("bad_args", "relay ${flat.noun} $verb ($VERB_LIST)")
        val args = Args(rest.drop(1).toTypedArray())
        if (verb == "list") {
            args.rejectUnknown()
            args.rejectExtraPositionals(0)
            return Context.open(dataDir).use { ctx ->
                Output.emit(mapOf("noun" to flat.noun, "kind" to flat.kind, "relays" to flat.read(ctx, ctx.identity.pubKeyHex).map { it.url }))
                0
            }
        }

        val flags = EditFlags(args)
        val report = linkedMapOf<String, Any?>("noun" to flat.noun, "kind" to flat.kind)
        when (verb) {
            "add" -> {
                val url = urlArg(args) ?: return Output.invalidRelayUrl(args.positional(0, "url"))
                return edit(dataDir, listOf(flat.own), flags) { ctx ->
                    val existing = flat.readToEdit(ctx, ctx.identity.pubKeyHex)
                    // Report what the STORE did, not what we decided to try.
                    // These used to report the decision, so a rejected write
                    // printed `added: yes` and the caller only found out much
                    // later, when a publish silently fell back to defaults.
                    val added = existing.none { it.url == url.url } && saveFlat(ctx, flat, existing + url) != null
                    report + mapOf("url" to url.url, "added" to added)
                }
            }

            "remove", "rm" -> {
                val url = urlArg(args) ?: return Output.invalidRelayUrl(args.positional(0, "url"))
                return edit(dataDir, listOf(flat.own), flags) { ctx ->
                    val existing = flat.readToEdit(ctx, ctx.identity.pubKeyHex)
                    val removed = existing.any { it.url == url.url } && saveFlat(ctx, flat, existing.filterNot { it.url == url.url }) != null
                    report + mapOf("url" to url.url, "removed" to removed)
                }
            }

            else -> {
                val relays =
                    if (verb == "clear") {
                        args.rejectExtraPositionals(0)
                        emptyList()
                    } else {
                        val parsed = parseUrls(args.positional) ?: return badUrlIn(args.positional)
                        if (parsed.isEmpty()) return Output.error("bad_args", "set needs at least one URL; use `relay ${flat.noun} clear` to empty it")
                        parsed
                    }
                return edit(dataDir, listOf(flat.own), flags) { ctx ->
                    val signed = saveFlat(ctx, flat, relays) ?: throw CliFailure("not_stored", "the new ${flat.noun} list could not be stored on this machine")
                    report + mapOf("event_id" to signed.id, "relays" to relays.map { it.url })
                }
            }
        }
    }

    /** What every edit verb takes: how long to look for the published list first, and whether to publish after. */
    private class EditFlags(
        args: Args,
    ) {
        val timeoutMs = args.timeoutMs(REFRESH_SECS)
        val publish = args.bool("publish")

        init {
            args.rejectUnknown()
        }
    }

    /**
     * One edit of [lists]: reads the published versions first (best effort, so the first list of an
     * account can be written with no relay up), makes the change with [change], then reports it, or
     * publishes it too with `--publish`.
     */
    private suspend fun edit(
        dataDir: DataDir,
        lists: List<OwnRelayList>,
        flags: EditFlags,
        change: suspend (Context) -> Map<String, Any?>,
    ): Int =
        Context.open(dataDir).use { ctx ->
            val sync = RelayListSync(ctx)
            val found = sync.refreshForEdit(lists, flags.timeoutMs)
            val report = change(ctx)
            if (flags.publish) {
                return publishOwn(ctx, lists, emptySet(), force = false, found) { report + ("refreshed" to found.answered) + it }
            }
            Output.emit(report + mapOf("refreshed" to found.answered, "unpublished" to lists.any { sync.isDraft(it.kind) }))
            0
        }

    /** Signs and stores the next version of [flat], unpublished; null when the store refused it. */
    private suspend fun saveFlat(
        ctx: Context,
        flat: Flat,
        relays: List<NormalizedRelayUrl>,
    ): Event? {
        val previous = ctx.latestReplaceable(ctx.identity.pubKeyHex, flat.kind)
        val next = flat.next(ctx, relays)
        if (!ctx.verifyAndStore(next)) return null
        RelayListSync(ctx).edited(previous, next)
        return next
    }

    private val Flat.own: OwnRelayList
        get() =
            OwnRelayList(
                key = jsonKey,
                kind = kind,
                relays = { c -> read(c, c.identity.pubKeyHex).map { it.url } },
                capture = { c ->
                    val held = readToEdit(c, c.identity.pubKeyHex)
                    val redo: suspend (Context) -> Unit = { saveFlat(it, this, held) }
                    redo
                },
            )

    private val NIP65_LIST =
        OwnRelayList(
            key = "nip65",
            kind = AdvertisedRelayListEvent.KIND,
            relays = { c -> readNip65(c, c.identity.pubKeyHex).map { it.relayUrl.url } },
            capture = { c ->
                val held = readNip65(c, c.identity.pubKeyHex)
                val redo: suspend (Context) -> Unit = { mutateNip65(it, it.identity.pubKeyHex) { held } }
                redo
            },
        )

    private val OWN_LISTS: List<OwnRelayList> by lazy { listOf(NIP65_LIST) + FLATS.map { it.own } }

    /** The lists [nouns] name, or every one; `outbox` and `inbox` are the NIP-65 list. */
    private fun ownLists(nouns: List<String>): List<OwnRelayList> =
        if (nouns.isEmpty()) {
            OWN_LISTS
        } else {
            nouns
                .map { noun ->
                    if (noun == "nip65" || Facet.entries.any { it.noun == noun }) {
                        NIP65_LIST
                    } else {
                        flatFor(noun)?.own ?: throw IllegalArgumentException("unknown relay noun: $noun")
                    }
                }.distinctBy { it.kind }
        }

    // ------------------------------------------------------------------
    // NIP-65 facet verbs (outbox / inbox)
    // ------------------------------------------------------------------

    private suspend fun facetVerb(
        dataDir: DataDir,
        facet: Facet,
        rest: Array<String>,
    ): Int {
        val verb = rest.getOrNull(0) ?: "list"
        if (verb !in VERBS) return Output.error("bad_args", "relay ${facet.noun} $verb ($VERB_LIST)")
        val args = Args(rest.drop(1).toTypedArray())
        val report = linkedMapOf<String, Any?>("noun" to facet.noun, "kind" to AdvertisedRelayListEvent.KIND)
        if (verb == "list") {
            args.rejectUnknown()
            args.rejectExtraPositionals(0)
            return Context.open(dataDir).use { ctx ->
                Output.emit(report + ("relays" to facetUrls(ctx, ctx.identity.pubKeyHex, facet)))
                0
            }
        }

        val flags = EditFlags(args)
        if (verb == "set" || verb == "clear") {
            val relays =
                if (verb == "clear") {
                    args.rejectExtraPositionals(0)
                    emptyList()
                } else {
                    val parsed = parseUrls(args.positional) ?: return badUrlIn(args.positional)
                    if (parsed.isEmpty()) return Output.error("bad_args", "set needs at least one URL; use `relay ${facet.noun} clear` to empty it")
                    parsed
                }
            return edit(dataDir, listOf(NIP65_LIST), flags) { ctx ->
                val self = ctx.identity.pubKeyHex
                mutateNip65(ctx, self) { it.setFacet(relays, facet.rw) }
                report + ("relays" to facetUrls(ctx, self, facet))
            }
        }
        val present = verb == "add"
        val url = urlArg(args) ?: return Output.invalidRelayUrl(args.positional(0, "url"))
        return edit(dataDir, listOf(NIP65_LIST), flags) { ctx ->
            val self = ctx.identity.pubKeyHex
            val changed = mutateNip65(ctx, self) { it.applyFacet(url, facet.rw, present) }
            report +
                mapOf(
                    "url" to url.url,
                    (if (present) "added" else "removed") to changed,
                    "marker" to markerLabel(readNip65(ctx, self), url),
                )
        }
    }

    /** `relay nip65 …` — combined read/write view; edits limited to remove/clear. */
    private suspend fun nip65Verb(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val verb = rest.getOrNull(0) ?: "list"
        val args = Args(rest.drop(1).toTypedArray())
        when (verb) {
            "list" -> {
                args.rejectUnknown()
                args.rejectExtraPositionals(0)
                return Context.open(dataDir).use { ctx ->
                    val nip65 = ctx.relaysOf(ctx.identity.pubKeyHex)
                    Output.emit(
                        mapOf(
                            "noun" to "nip65",
                            "kind" to AdvertisedRelayListEvent.KIND,
                            // Unfiltered: this is OUR list, and reporting it
                            // through the attacker-input filter would hide a
                            // local relay the operator deliberately configured.
                            "read" to (nip65?.allReadRelaysNorm()?.map { it.url } ?: emptyList<String>()),
                            "write" to (nip65?.allWriteRelaysNorm()?.map { it.url } ?: emptyList<String>()),
                            "relays" to (nip65?.relaysNorm()?.map { it.url } ?: emptyList<String>()),
                        ),
                    )
                    0
                }
            }

            "remove", "rm" -> {
                val flags = EditFlags(args)
                val url = urlArg(args) ?: return Output.invalidRelayUrl(args.positional(0, "url"))
                return edit(dataDir, listOf(NIP65_LIST), flags) { ctx ->
                    val removed = mutateNip65(ctx, ctx.identity.pubKeyHex) { infos -> infos.filterNot { it.relayUrl.url == url.url } }
                    mapOf("noun" to "nip65", "kind" to AdvertisedRelayListEvent.KIND, "url" to url.url, "removed" to removed)
                }
            }

            "clear" -> {
                val flags = EditFlags(args)
                args.rejectExtraPositionals(0)
                return edit(dataDir, listOf(NIP65_LIST), flags) { ctx ->
                    mutateNip65(ctx, ctx.identity.pubKeyHex) { emptyList() }
                    mapOf("noun" to "nip65", "kind" to AdvertisedRelayListEvent.KIND, "relays" to emptyList<String>())
                }
            }

            "add", "set" -> {
                return Output.error(
                    "bad_args",
                    "nip65 carries read/write markers — use `relay outbox $verb` (write) or `relay inbox $verb` (read)",
                )
            }

            else -> {
                return Output.error("bad_args", "relay nip65 $verb (list|remove|clear)")
            }
        }
    }

    // ------------------------------------------------------------------
    // relay add/remove URL — fan-out to the transport lists
    // ------------------------------------------------------------------

    private suspend fun fanOut(
        dataDir: DataDir,
        args: Args,
        add: Boolean,
    ): Int {
        val flags = EditFlags(args)
        val url = urlArg(args) ?: return Output.invalidRelayUrl(args.positional(0, "url"))
        val flats = listOf("dm", "key-package").map { flatFor(it)!! }
        return edit(dataDir, listOf(NIP65_LIST) + flats.map { it.own }, flags) { ctx ->
            val self = ctx.identity.pubKeyHex
            val changed = linkedMapOf<String, Boolean>()

            // nip65 as read+write (both).
            changed["nip65"] =
                if (add) {
                    mutateNip65(ctx, self) { it.addFacet(url, AdvertisedRelayFacet.WRITE).addFacet(url, AdvertisedRelayFacet.READ) }
                } else {
                    mutateNip65(ctx, self) { infos -> infos.filterNot { it.relayUrl.url == url.url } }
                }

            for (flat in flats) {
                val existing = flat.readToEdit(ctx, self)
                val listed = existing.any { it.url == url.url }
                changed[flat.jsonKey] =
                    if (add) {
                        !listed && saveFlat(ctx, flat, existing + url) != null
                    } else {
                        listed && saveFlat(ctx, flat, existing.filterNot { it.url == url.url }) != null
                    }
            }

            val hit = changed.filterValues { it }.keys.toList()
            val miss = changed.filterValues { !it }.keys.toList()
            if (add) {
                mapOf("url" to url.url, "added_to" to hit, "already_present" to miss)
            } else {
                mapOf("url" to url.url, "removed_from" to hit, "not_present" to miss)
            }
        }
    }

    /** `relay replace NOUN OLD NEW`: NEW takes OLD's place in the list, in one edit. */
    private suspend fun replace(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val flags = EditFlags(args)
        val noun = args.positional(0, "noun")
        val list = ownLists(listOf(noun)).single()
        val old = parseUrl(args.positional(1, "old-url")) ?: return Output.invalidRelayUrl(args.positional(1, "old-url"))
        val new = parseUrl(args.positional(2, "new-url")) ?: return Output.invalidRelayUrl(args.positional(2, "new-url"))
        args.rejectExtraPositionals(3)
        return edit(dataDir, listOf(list), flags) { ctx ->
            val replaced = replaceIn(ctx, noun, old, new)
            if (!replaced) throw CliFailure("not_found", "${old.url} is not in your $noun list")
            mapOf("noun" to noun, "kind" to list.kind, "old" to old.url, "new" to new.url, "replaced" to true, "relays" to list.relays(ctx))
        }
    }

    private suspend fun replaceIn(
        ctx: Context,
        noun: String,
        old: NormalizedRelayUrl,
        new: NormalizedRelayUrl,
    ): Boolean {
        val self = ctx.identity.pubKeyHex

        fun swap(relays: List<NormalizedRelayUrl>) = relays.map { if (it == old) new else it }.distinct()
        val facet = Facet.entries.firstOrNull { it.noun == noun }
        val flat = flatFor(noun)
        return when {
            facet != null -> {
                val held = facetRelays(ctx, self, facet)
                old in held && mutateNip65(ctx, self) { it.setFacet(swap(held), facet.rw) }
            }

            flat != null -> {
                val held = flat.readToEdit(ctx, self)
                old in held && saveFlat(ctx, flat, swap(held)) != null
            }

            else -> {
                val held = readNip65(ctx, self)
                held.any { it.relayUrl == old } && mutateNip65(ctx, self) { infos -> infos.map { if (it.relayUrl == old) AdvertisedRelayInfo(new, it.type) else it }.distinctBy { it.relayUrl } }
            }
        }
    }

    /** `relay defaults [NOUN]`: what the apps put in a list the user never made ([RelayJob.defaults]). */
    private fun defaults(rest: Array<String>): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val noun = args.positional.firstOrNull()
        if (noun == null) {
            Output.emit(JOB_NOUNS.mapKeys { it.key.replace('-', '_') }.mapValues { (_, job) -> job.defaults.map { it.url } })
            return 0
        }
        val job = JOB_NOUNS[flatFor(noun)?.noun ?: noun] ?: return Output.error("bad_args", "unknown relay noun: $noun (${JOB_NOUNS.keys.joinToString("|")})")
        Output.emit(mapOf("noun" to noun, "relays" to job.defaults.map { it.url }))
        return 0
    }

    private val JOB_NOUNS: Map<String, RelayJob> =
        linkedMapOf(
            "outbox" to RelayJob.OUTBOX,
            "inbox" to RelayJob.INBOX,
            "dm" to RelayJob.DM_INBOX,
            "key-package" to RelayJob.KEY_PACKAGE,
            "search" to RelayJob.SEARCH,
            "indexer" to RelayJob.INDEXER,
            "app-catalog" to RelayJob.APP_CATALOG,
            "grasp" to RelayJob.GRASP,
        )

    // ------------------------------------------------------------------
    // relay list / refresh / publish-lists
    // ------------------------------------------------------------------

    private suspend fun listAll(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            val self = ctx.identity.pubKeyHex
            val nip65 = ctx.relaysOf(self)
            val out = linkedMapOf<String, Any?>()
            out["outbox"] = nip65?.allWriteRelaysNorm()?.map { it.url } ?: emptyList<String>()
            out["inbox"] = nip65?.allReadRelaysNorm()?.map { it.url } ?: emptyList<String>()
            out["nip65"] = nip65?.relaysNorm()?.map { it.url } ?: emptyList<String>()
            for (flat in FLATS) {
                out[flat.jsonKey] = flat.read(ctx, self).map { it.url }
            }
            out["grasp"] = ctx.graspRelays().map { it.url }
            out["local"] = relaysIn(ctx, RelayRole.LOCAL).map { it.url }
            val drafts = RelayListSync(ctx)
            out["unpublished"] = OWN_LISTS.filter { drafts.isDraft(it.kind) }.map { it.key }
            Output.emit(out)
            return 0
        }
    }

    /** `relay refresh [NOUN…] [--theirs]`: reads the published lists back, and says how the held ones compare. */
    private suspend fun refresh(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(REFRESH_SECS)
        val theirs = args.bool("theirs")
        args.rejectUnknown()
        val lists = ownLists(args.positional)
        Context.open(dataDir).use { ctx ->
            val sync = RelayListSync(ctx)
            val found = sync.refresh(lists, timeoutMs)
            if (!found.answered) return Output.error("no_relays", "no relay answered; the lists on this machine are unchanged")
            val taken = if (theirs) sync.takePublished(lists, found) else emptySet()
            val self = ctx.identity.pubKeyHex
            Output.emit(
                mapOf(
                    "lists" to
                        lists.associate { list ->
                            val held = ctx.latestReplaceable(self, list.kind)
                            val published = found.published[list.kind]
                            list.key to
                                mapOf(
                                    "kind" to list.kind,
                                    "status" to
                                        when {
                                            held == null -> "missing"
                                            list.key in found.unmerged && list.key !in taken -> "conflict"
                                            sync.isDraft(list.kind) -> "unpublished"
                                            held.id == published?.id -> "published"
                                            else -> "not_on_relays"
                                        },
                                    "event_id" to held?.id,
                                    "created_at" to held?.createdAt,
                                    "published_id" to published?.id,
                                    "relays" to list.relays(ctx),
                                )
                        },
                    "replaced" to found.replaced,
                    "taken" to taken.toList(),
                ),
            )
            return 0
        }
    }

    private suspend fun publishLists(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(REFRESH_SECS)
        val force = args.bool("force")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val lists = ownLists(args.positional)
        Context.open(dataDir).use { ctx ->
            val found = RelayListSync(ctx).refresh(lists, timeoutMs, also = relays)
            return publishOwn(ctx, lists, relays, force, found, refuseReplaced = true) { it }
        }
    }

    /**
     * Sends the held version of each of [lists], unless a relay holds one it was not made on
     * ([RelayListSync]) and [force] is off. A relay newly in the outbox gets the account's other
     * lists and its profile too, as in the apps.
     */
    private suspend fun publishOwn(
        ctx: Context,
        lists: List<OwnRelayList>,
        relays: Set<NormalizedRelayUrl>,
        force: Boolean,
        found: RelayListSync.Refreshed,
        refuseReplaced: Boolean = false,
        report: (Map<String, Any?>) -> Map<String, Any?>,
    ): Int {
        val self = ctx.identity.pubKeyHex
        val sync = RelayListSync(ctx)
        if (lists.all { ctx.latestReplaceable(self, it.kind) == null }) {
            return Output.error(
                "no_relays",
                "no relay lists in the local store; run `amy relay add` first or `amy create` to bootstrap defaults",
            )
        }
        if (!force) {
            if (!found.answered) {
                return Output.error("no_relays", "no relay answered, so what is published could not be compared with your edits; nothing was sent (--force sends them unseen)")
            }
            if (refuseReplaced && found.replaced.isNotEmpty()) {
                return Output.error(
                    "newer_list",
                    "newer lists were published elsewhere and are now the ones held here; your unpublished edits, listed under \"replaced\", were dropped: make them again on the new lists",
                    extra = mapOf("replaced" to found.replaced),
                )
            }
            if (found.unmerged.isNotEmpty()) {
                return Output.error(
                    "unmerged_list",
                    "the relays hold lists yours were not made on: ${found.unmerged.joinToString()}. `relay refresh --theirs` takes the published ones, --force overwrites them",
                    extra = mapOf("lists" to found.unmerged.toList()),
                )
            }
        }
        if (force) found.redo.values.forEach { it(ctx) }

        val events = lists.associate { it.key to ctx.latestReplaceable(self, it.kind) }
        val own = if (relays.isEmpty()) ctx.anyRelays() else emptySet()
        val eventIds = linkedMapOf<String, String?>()
        val results = linkedMapOf<String, Map<String, Any?>>()
        val failed = mutableListOf<String>()
        val acks = mutableListOf<Pair<String, Map<NormalizedRelayUrl, PublishResult>>>()
        val sends = events.mapNotNull { (key, event) -> event?.let { key to (it to relays.ifEmpty { own + sync.lookupTargets(it, found.published[it.kind]) }) } }
        val sent = sends.map { it.first }.zip(ctx.publishAll(sends.map { it.second })).toMap()
        for ((key, event) in events) {
            eventIds[key] = event?.id
            val ack = sent[key].orEmpty()
            results[key] = RawEventSupport.ackFields(ack)
            if (event == null) continue
            acks += event.id to ack
            if (ack.any { it.value.accepted }) sync.settled(event.kind) else failed += key
        }
        if (failed.size == acks.size) acks.firstOrNull()?.let { (id, ack) -> RawEventSupport.publishGuard(ack, id)?.let { return it } }

        val sentTo = if (relays.isEmpty()) sendSettingsToNewOutboxes(ctx, events["nip65"], found.published[AdvertisedRelayListEvent.KIND]) else emptySet()
        Output.emit(report(mapOf("event_ids" to eventIds, "results" to results, "failed" to failed, "settings_sent_to" to sentTo.map { it.url })))
        return if (failed.isEmpty()) 0 else 1
    }

    /** The write relays [now] has that [before] lacked get the account's profile, follows and lists. */
    private suspend fun sendSettingsToNewOutboxes(
        ctx: Context,
        now: Event?,
        before: Event?,
    ): Set<NormalizedRelayUrl> {
        // With no published list to compare with, this is the account's first: nothing moved.
        if (now !is AdvertisedRelayListEvent || before !is AdvertisedRelayListEvent) return emptySet()
        val added = now.allWriteRelaysNorm().orEmpty().toSet() - before.allWriteRelaysNorm().orEmpty().toSet()
        if (added.isEmpty()) return emptySet()
        val settings = ctx.account().accountSettingsEvents().filter { it.id != now.id && it.kind !in OWN_LISTS.map { l -> l.kind } }
        return ctx
            .publishAll(settings.map { it to added })
            .flatMapTo(LinkedHashSet()) { acks -> acks.filterValues { it.accepted }.keys }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private val VERBS = setOf("add", "remove", "rm", "set", "clear", "list")
    private const val VERB_LIST = "add|remove|set|clear|list"

    /** How long an edit waits for the relays that may hold a newer list. */
    private const val REFRESH_SECS = 5L

    private fun parseUrl(raw: String): NormalizedRelayUrl? = raw.normalizeRelayUrlOrNull()

    /** The single relay-URL argument every add/remove verb takes, or null if it doesn't parse. */
    private fun urlArg(args: Args): NormalizedRelayUrl? {
        args.rejectExtraPositionals(1)
        return parseUrl(args.positional(0, "url"))
    }

    /** Normalize + dedupe (order-preserving) a list of raw URLs, or null on any bad one. */
    private fun parseUrls(raws: List<String>): List<NormalizedRelayUrl>? {
        val out = mutableListOf<NormalizedRelayUrl>()
        for (raw in raws) out.add(raw.normalizeRelayUrlOrNull() ?: return null)
        return out.distinctBy { it.url }
    }

    /** Error exit naming the first URL in [raws] that made [parseUrls] fail. */
    private fun badUrlIn(raws: List<String>): Int = Output.invalidRelayUrl(raws.first { parseUrl(it) == null })

    private suspend fun readNip65(
        ctx: Context,
        self: HexKey,
    ): List<AdvertisedRelayInfo> = ctx.relaysOf(self)?.relays().orEmpty()

    /** Read, transform, and (only if it changed) re-sign + store the kind:10002. Returns whether it changed. */
    private suspend fun mutateNip65(
        ctx: Context,
        self: HexKey,
        transform: (List<AdvertisedRelayInfo>) -> List<AdvertisedRelayInfo>,
    ): Boolean {
        val before = readNip65(ctx, self)
        val after = transform(before)
        if (infoKey(before) == infoKey(after)) return false
        val previous = ctx.latestReplaceable(self, AdvertisedRelayListEvent.KIND)
        val next = ctx.account().nip65RelayList.saveRelayList(after)
        if (!ctx.verifyAndStore(next)) return false
        RelayListSync(ctx).edited(previous, next)
        return true
    }

    private fun infoKey(list: List<AdvertisedRelayInfo>) = list.map { it.relayUrl.url to it.type }

    private suspend fun facetUrls(
        ctx: Context,
        self: HexKey,
        facet: Facet,
    ): List<String> = facetRelays(ctx, self, facet).map { it.url }

    private suspend fun facetRelays(
        ctx: Context,
        self: HexKey,
        facet: Facet,
    ): List<NormalizedRelayUrl> {
        val nip65 = ctx.relaysOf(self)
        return (if (facet == Facet.OUTBOX) nip65?.allWriteRelaysNorm() else nip65?.allReadRelaysNorm()).orEmpty()
    }

    // ------------------------------------------------------------------
    // The relay tools' edits (checkup, move): lists by RelayRole
    // ------------------------------------------------------------------

    /** The relays of [role] as this machine holds them; the local ones are a setting, not an event. */
    internal suspend fun relaysIn(
        ctx: Context,
        role: RelayRole,
    ): List<NormalizedRelayUrl> {
        val self = ctx.identity.pubKeyHex
        return when (role) {
            RelayRole.OUTBOX -> {
                facetRelays(ctx, self, Facet.OUTBOX)
            }

            RelayRole.INBOX -> {
                facetRelays(ctx, self, Facet.INBOX)
            }

            RelayRole.LOCAL -> {
                ctx.localRelays()
            }

            else -> {
                ROLE_NOUNS[role]?.let { flatRelays(ctx, self, it) }.orEmpty()
            }
        }.distinct()
    }

    /**
     * Makes each of [edits] on its list as published now, then publishes it, refusing where
     * `publish-lists` would. An edit says what to change rather than what the list becomes: the
     * caller decided it on the list this machine held, and the published one may be newer.
     * Returns the roles saved.
     */
    internal suspend fun saveAndPublish(
        ctx: Context,
        edits: Map<RelayRole, RelayListEdit>,
    ): Set<RelayRole> {
        val self = ctx.identity.pubKeyHex
        val sync = RelayListSync(ctx)
        val byList =
            edits.keys
                .mapNotNull { role ->
                    when (role) {
                        RelayRole.OUTBOX, RelayRole.INBOX -> NIP65_LIST
                        else -> ROLE_NOUNS[role]?.let { flatFor(it)?.own }
                    }?.let { it to role }
                }.groupBy({ it.first.kind }, { it.second })
        val lists = (listOf(NIP65_LIST) + FLATS.map { it.own }).filter { it.kind in byList }
        if (lists.isEmpty()) return emptySet()

        val found = sync.refreshForEdit(lists, REFRESH_SECS * 1000)
        if (!found.answered) return emptySet()
        // Read before the edits: a relay leaving a list must hear that it did.
        val before = ctx.anyRelays()
        val held = lists.associate { it.kind to ctx.latestReplaceable(self, it.kind) }

        val edited =
            lists.filter { list ->
                if (list.key in found.unmerged || list.key in found.replaced) return@filter false
                val roles = byList.getValue(list.kind)
                try {
                    if (list.kind == AdvertisedRelayListEvent.KIND) {
                        // One kind 10002 holds both directions: one publish, so the second never undoes the first.
                        val outbox = edits[RelayRole.OUTBOX]?.invoke(facetRelays(ctx, self, Facet.OUTBOX))
                        val inbox = edits[RelayRole.INBOX]?.invoke(facetRelays(ctx, self, Facet.INBOX))
                        mutateNip65(ctx, self) { infos ->
                            var next = infos
                            outbox?.let { next = next.setFacet(it, AdvertisedRelayFacet.WRITE) }
                            inbox?.let { next = next.setFacet(it, AdvertisedRelayFacet.READ) }
                            next
                        }
                        true
                    } else {
                        val flat = FLATS.first { it.kind == list.kind }
                        val relays = flat.readToEdit(ctx, self)
                        val next = edits.getValue(roles.single())(relays)
                        next == relays || saveFlat(ctx, flat, next) != null
                    }
                } catch (e: SignerExceptions) {
                    System.err.println("[relay] the ${list.key} list was left as it is: ${e.message ?: e::class.simpleName}")
                    false
                }
            }

        val own = before + ctx.anyRelays()
        val sends = edited.mapNotNull { list -> ctx.latestReplaceable(self, list.kind)?.let { list to (it to own + sync.lookupTargets(it, held[list.kind])) } }
        val acks = ctx.publishAll(sends.map { it.second })
        val published = sends.map { it.first }.filterIndexed { i, _ -> acks[i].any { it.value.accepted } }
        published.forEach { sync.settled(it.kind) }
        return published.flatMapTo(LinkedHashSet()) { byList.getValue(it.kind) }
    }

    /** The flat bucket each role reads; outbox and inbox come from the NIP-65. */
    internal val ROLE_NOUNS =
        mapOf(
            RelayRole.DM_INBOX to "dm",
            RelayRole.KEY_PACKAGE to "key-package",
            RelayRole.PRIVATE_HOME to "private",
            RelayRole.INDEXER to "indexer",
            RelayRole.SEARCH to "search",
            RelayRole.BROADCAST to "broadcast",
            RelayRole.PROXY to "proxy",
            RelayRole.FAVORITE to "feeds",
            RelayRole.TRUSTED to "trusted",
        )

    private fun markerLabel(
        infos: List<AdvertisedRelayInfo>,
        url: NormalizedRelayUrl,
    ): String =
        when (infos.firstOrNull { it.relayUrl.url == url.url }?.type) {
            AdvertisedRelayType.BOTH -> "both"
            AdvertisedRelayType.READ -> "read"
            AdvertisedRelayType.WRITE -> "write"
            null -> "none"
        }
}
