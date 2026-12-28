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
import com.vitorpamplona.amethyst.commons.service.upload.BlossomSaveException
import com.vitorpamplona.amethyst.commons.service.upload.StaticSiteDownloader
import com.vitorpamplona.amethyst.commons.service.upload.UnsafeSitePathException
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.RootSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.siteAggregateHash
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * `amy nsite`: NIP-5A static websites over Nostr + Blossom, **verified** against the signed manifest.
 *
 * The manifest (`RootSiteEvent` kind 15128, or `NamedSiteEvent` kind 35128 with `--d`) pins each path
 * to a sha256. `fetch`, `serve` and `download` read it from relays, then take a path's blob from the
 * first Blossom server whose copy hashes to the pin: a server that substitutes or corrupts it is skipped.
 *
 * For NIP-5D napplets (kinds 5129/15129/35129, with aggregate-hash + capability
 * verification) use `amy napplet`.
 *
 * Thin assembly only: resolution + verification live in quartz (`StaticSiteResolver`), transfers and
 * trees in commons (`BlossomClient`, `StaticSitePublisher`, `StaticSiteDownloader`), and finding the
 * site and its servers in [SiteLocator].
 */
object NsiteCommands {
    val USAGE: String =
        """
        |Static websites (NIP-5A kind:15128/35128). SITE: npub|nprofile|hex|name@domain|alias, with --d ID
        |(or --identifier) for a kind:35128 named site, else the kind:15128 root one; or the naddr,
        |nevent or note of a manifest; or a gateway URL (https://npub1….nsite.lol). Without --relay the
        |author's write relays are asked too, and their kind:10063 servers after the manifest's.
        |Only --server can name a Blossom server on this machine or its network. A file may have 1 GiB.
        |  nsite fetch SITE [--d ID] [--path P]        resolve one path over Nostr + Blossom and
        |        [--server URL[,URL]] [--relay URL[,URL]]  VERIFY it against the manifest's sha256 pin
        |        [--out FILE] [--timeout SECS]          (--path defaults to /)
        |        [--max-inline-bytes N]
        |  nsite download SITE DIR [--d ID]            save the whole site into DIR, which must not
        |        [--server URL[,URL]] [--relay URL[,URL]]  exist: every file verified, all or nothing
        |        [--timeout SECS]
        |  nsite publish DIR [--server URL[,URL]]      upload a directory to every server (default:
        |        [--d ID | --root] [--relay URL[,URL]]   your kind:10063 list) and broadcast its NIP-5A
        |        [--title T] [--description D]           manifest (kind:15128 root, or 35128 named with
        |        [--source URL] [--icon URL]             --d), with the x aggregate hash. --dry-run shows
        |        [--tag NAME=VALUE] [--outbox]           what would go where; .env, .git/… stop it unless
        |        [--dry-run] [--include-hidden]          --include-hidden; --outbox adds your write relays
        |                                                to --relay
        |  nsite serve SITE [--d ID] [--port N]        fetch the manifest and serve it over a local
        |        [--server URL[,URL]] [--relay URL[,URL]]  HTTP server (sha256-verified per request)
        |        [--timeout SECS]                        so you can open it in a browser
        |  nsite list AUTHOR [--relay URL[,URL]]       enumerate an author's sites: the root and
        |        [--timeout SECS]                        every named one, latest per identifier
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "nsite",
            tail,
            "nsite <fetch|download|publish|serve|list> …",
            help = USAGE,
            routes =
                mapOf(
                    "fetch" to { rest -> fetch(dataDir, rest) },
                    "download" to { rest -> download(dataDir, rest) },
                    "publish" to { rest -> publish(dataDir, rest) },
                    "serve" to { rest -> serve(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                ),
        )

    /**
     * `amy nsite list <author> [--relay R] [--timeout S]` — enumerate an author's static websites:
     * the root (kind 15128) and every named one (kind 35128), latest per identifier.
     */
    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val author = args.positionalOrNull(0) ?: return Output.error("bad_args", "nsite list <author> [--relay R] [--timeout S]")
        val extraRelays = RawEventSupport.targetRelays(args, from = 1)
        val timeoutSecs = args.longFlag("timeout", 8L, min = 0)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val site = SiteLocator.site(ctx, author, null)
            val authorHex = site.pubKey ?: return Output.error("bad_args", "nsite list takes an author, not one manifest")
            val relays = SiteLocator.relaysFor(ctx, site, extraRelays, timeoutSecs * 1000)
            val filter = Filter(kinds = listOf(RootSiteEvent.KIND, NamedSiteEvent.KIND), authors = listOf(authorHex))
            val items =
                ctx
                    .drain(relays.associateWith { listOf(filter) }, timeoutSecs * 1000)
                    .map { (_, ev) -> ev }
                    .filter { it.pubKey == authorHex && (it is RootSiteEvent || it is NamedSiteEvent) }
                    .groupBy { it.kind to (it as? NamedSiteEvent)?.identifier() }
                    .mapNotNull { (_, dupes) -> dupes.maxByOrNull { it.createdAt } }
                    .sortedByDescending { it.createdAt }
                    .map { ev -> describe(ev) }
            Output.emit(mapOf("pubkey" to authorHex, "count" to items.size, "nsites" to items))
            return 0
        }
    }

    private fun describe(ev: Event): Map<String, Any?> =
        when (ev) {
            is NamedSiteEvent -> {
                mapOf(
                    "kind" to ev.kind,
                    "d" to ev.identifier(),
                    "title" to ev.title(),
                    "description" to ev.description(),
                    "paths" to ev.paths().size,
                    "servers" to ev.servers(),
                    "event_id" to ev.id,
                    "created_at" to ev.createdAt,
                )
            }

            is RootSiteEvent -> {
                mapOf(
                    "kind" to ev.kind,
                    "d" to null,
                    "title" to ev.title(),
                    "description" to ev.description(),
                    "paths" to ev.paths().size,
                    "servers" to ev.servers(),
                    "event_id" to ev.id,
                    "created_at" to ev.createdAt,
                )
            }

            else -> {
                mapOf("kind" to ev.kind, "event_id" to ev.id)
            }
        }

    /**
     * `amy nsite serve <author> [--d ID] [--port N]` — fetch the manifest and serve it over a local
     * HTTP server (sha256-verified per request) so you can open it in a browser.
     */
    private suspend fun serve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val author = args.positionalOrNull(0) ?: return Output.error("bad_args", "nsite serve <author> [--d ID] [--port N] [--server S] [--relay R]")
        val identifier = args.flagOf("d", "identifier")
        val port = args.intFlag("port", 8080, min = 0)
        val extraServers = BlossomArgs.servers(args)
        val extraRelays = RawEventSupport.targetRelays(args, from = 1)
        val timeoutSecs = args.longFlag("timeout", 8L, min = 0)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val site = SiteLocator.site(ctx, author, identifier)
            val relays = SiteLocator.relaysFor(ctx, site, extraRelays, timeoutSecs * 1000)
            val manifest = fetchManifest(ctx, site, relays, timeoutSecs * 1000) ?: return notFound(site)
            return StaticSiteServe.serve(manifest.paths, SiteLocator.serversFor(ctx, manifest.pubKey, manifest.servers, extraServers, relays), port, ctx.siteBlossom(extraServers))
        }
    }

    /**
     * `amy nsite publish <dir> --server <blossom> [--d ID] [--relay …] [--title …]` — upload a static
     * site directory to Blossom and broadcast its NIP-5A manifest (kind 15128 root, or 35128 named
     * with `--d`). Includes the `x` aggregate hash so the manifest is self-verifying.
     */
    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        StaticSitePublish.run(
            dataDir,
            rest,
            "nsite publish <dir> [--server <blossom-url>] [--d ID | --root] [--relay R] [--title T] [--description D] [--source URL] [--icon URL]",
        ) { m ->
            if (m.identifier != null) {
                NamedSiteEvent.build(m.identifier, m.paths, m.servers, m.title, m.description, m.source, m.icon) {
                    siteAggregateHash(m.paths)
                }
            } else {
                RootSiteEvent.build(m.paths, m.servers, m.title, m.description, m.source, m.icon) {
                    siteAggregateHash(m.paths)
                }
            }
        }

    private suspend fun fetch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val author = args.positionalOrNull(0) ?: return Output.error("bad_args", "nsite fetch <author> [--d ID] [--path P]")
        val identifier = args.flagOf("d", "identifier")
        val requestPath = args.flag("path", "/")!!
        val outFile = args.flag("out")
        val timeoutSecs = args.longFlag("timeout", 8L, min = 0)
        val maxInlineBytes = args.longFlag("max-inline-bytes", 65_536L)
        val extraServers = BlossomArgs.servers(args)
        val extraRelays = RawEventSupport.targetRelays(args, from = 1)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val site = SiteLocator.site(ctx, author, identifier)
            val relays = SiteLocator.relaysFor(ctx, site, extraRelays, timeoutSecs * 1000)
            val manifest = fetchManifest(ctx, site, relays, timeoutSecs * 1000) ?: return notFound(site)

            return StaticSiteFetch.resolveAndEmit(
                requestPath = requestPath,
                paths = manifest.paths,
                servers = SiteLocator.serversFor(ctx, manifest.pubKey, manifest.servers, extraServers, relays),
                manifestFields =
                    mapOf(
                        "kind" to manifest.kind,
                        "manifest_event_id" to manifest.id,
                        "d" to manifest.identifier,
                    ),
                outFile = outFile,
                maxInlineBytes = maxInlineBytes,
                blossom = ctx.siteBlossom(extraServers),
            )
        }
    }

    /**
     * `amy nsite download <site> <dir>`: every file of the manifest into a new directory, each one
     * verified ([StaticSiteDownloader], which judges the paths before it asks for anything).
     */
    private suspend fun download(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val (author, dir) = args.firstPositionals(2, "nsite download <site> <dir> [--d ID] [--server S] [--relay R]")
        val identifier = args.flagOf("d", "identifier")
        val timeoutSecs = args.longFlag("timeout", 8L, min = 0)
        val extraServers = BlossomArgs.servers(args)
        val extraRelays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val target = File(dir)
        if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) return Output.error("exists", "$dir already exists; name a new directory")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val site = SiteLocator.site(ctx, author, identifier)
            val relays = SiteLocator.relaysFor(ctx, site, extraRelays, timeoutSecs * 1000)
            val manifest = fetchManifest(ctx, site, relays, timeoutSecs * 1000) ?: return notFound(site)
            if (manifest.paths.isEmpty()) return Output.error("invalid_manifest", "the manifest lists no files", mapOf("manifest_event_id" to manifest.id))
            val servers = SiteLocator.serversFor(ctx, manifest.pubKey, manifest.servers, extraServers, relays)
            val files =
                try {
                    StaticSiteDownloader(ctx.siteBlossom(extraServers)).download(manifest.paths, servers, target)
                } catch (e: UnsafeSitePathException) {
                    return Output.error("invalid_manifest", e.message, mapOf("path" to e.path, "manifest_event_id" to manifest.id))
                } catch (e: StaticSiteDownloader.UnresolvableFileException) {
                    if (e.servers.isEmpty()) return StaticSiteFetch.noServers()
                    return Output.error("unresolvable", e.message, mapOf("path" to e.path, "sha256" to e.sha256, "servers" to e.servers))
                } catch (e: BlossomSaveException) {
                    return writeFailed(dir, e.cause ?: e)
                } catch (e: FileAlreadyExistsException) {
                    return Output.error("exists", "$dir already exists; name a new directory")
                }
            Output.emit(
                mapOf(
                    "dir" to dir,
                    "kind" to manifest.kind,
                    "manifest_event_id" to manifest.id,
                    "pubkey" to manifest.pubKey,
                    "d" to manifest.identifier,
                    "count" to files.size,
                    "size_bytes" to files.sumOf { it.size },
                    "files" to files.map { mapOf("path" to it.path, "sha256" to it.sha256, "size_bytes" to it.size, "server" to it.server) },
                ),
            )
            return 0
        }
    }

    private fun notFound(site: SiteRef): Int =
        Output.error(
            "not_found",
            if (site.eventId != null) "no static-website manifest with this id" else "no static-website manifest for this author",
            mapOf(
                "pubkey" to site.pubKey,
                "kind" to (if (site.identifier != null) NamedSiteEvent.KIND else RootSiteEvent.KIND).takeIf { site.eventId == null },
                "d" to site.identifier,
                "event_id" to site.eventId,
            ),
        )

    /**
     * The latest manifest of [site] on [relays]: the one with its event id, else its author's
     * [NamedSiteEvent] (kind 35128) with that identifier, else their root [RootSiteEvent] (kind 15128).
     */
    private suspend fun fetchManifest(
        ctx: Context,
        site: SiteRef,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): SiteManifest? {
        if (relays.isEmpty()) return null
        val identifier = site.identifier
        val authors = site.pubKey?.let { listOf(it) }
        val filter =
            when {
                site.eventId != null -> Filter(ids = listOf(site.eventId), limit = 1)
                identifier != null -> Filter(kinds = listOf(NamedSiteEvent.KIND), authors = authors, tags = mapOf("d" to listOf(identifier)), limit = 1)
                else -> Filter(kinds = listOf(RootSiteEvent.KIND), authors = authors, limit = 1)
            }
        // What a relay sent is not what was asked for until it is checked.
        return ctx
            .drain(relays.associateWith { listOf(filter) }, timeoutMs)
            .map { (_, ev) -> ev }
            .filter { site.pubKey == null || it.pubKey == site.pubKey }
            .filter { site.target?.matches(it) ?: (site.eventId == null) }
            .mapNotNull(::toManifest)
            .filter { site.eventId != null || it.identifier == identifier }
            .maxByOrNull { it.createdAt }
    }

    private fun toManifest(event: Event): SiteManifest? =
        when (event) {
            is NamedSiteEvent -> SiteManifest(event, event.identifier(), event.paths(), event.servers())
            is RootSiteEvent -> SiteManifest(event, null, event.paths(), event.servers())
            else -> null
        }

    /**
     * Flattened view of either manifest event type (`RootSiteEvent` /
     * `NamedSiteEvent`) so the rest of the command doesn't branch on Root vs Named.
     */
    private class SiteManifest(
        event: Event,
        val identifier: String?,
        val paths: List<PathTag>,
        val servers: List<String>,
    ) {
        val kind = event.kind
        val id = event.id
        val pubKey = event.pubKey
        val createdAt = event.createdAt
    }
}
