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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.relayClient.nsites.NSITE_PAGE_LIMIT
import com.vitorpamplona.amethyst.commons.service.upload.BlossomSaveException
import com.vitorpamplona.amethyst.commons.service.upload.SiteBlobServers
import com.vitorpamplona.amethyst.commons.service.upload.StaticSiteDownloader
import com.vitorpamplona.amethyst.commons.service.upload.UnsafeSitePathException
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.RootSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.SiteAggregateHash
import com.vitorpamplona.quartz.nip5aStaticWebsites.SiteSnapshotEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.siteAggregateHash
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * `amy nsite …`: NIP-5A static websites over Nostr + Blossom, **verified** against the signed manifest.
 *
 * The manifest (`RootSiteEvent` kind 15128, `NamedSiteEvent` kind 35128 with `--d`, or the
 * immutable `SiteSnapshotEvent` kind 5128) pins each path to a sha256. `fetch`, `serve` and `download`
 * read it from relays, then take a path's blob from the first Blossom server whose copy hashes to the
 * pin: a server that substitutes or corrupts it is skipped.
 *
 * For NIP-5D napplets (kinds 5129/15129/35129, with artifact-hash + capability verification) use
 * `amy napplet`.
 *
 * Thin assembly only: resolution + verification live in quartz (`StaticSiteResolver`), transfers and
 * trees in commons (`BlossomClient`, `StaticSitePublisher`, `StaticSiteDownloader`), finding the
 * site and its servers in [SiteLocator] and [StaticSiteManifests].
 */
object NsiteCommands {
    private val KINDS = StaticSiteManifests.Kinds(RootSiteEvent.KIND, NamedSiteEvent.KIND, SiteSnapshotEvent.KIND)

    val USAGE: String =
        """
        |Static websites (NIP-5A kind:15128/35128, snapshots kind:5128). SITE: npub|nprofile|hex|name@domain|
        |alias, with --d ID (or --identifier) for a kind:35128 named site, else the kind:15128 root one; or
        |the naddr, nevent or note of a manifest; or a gateway URL (https://npub1….nsite.lol); or, in its
        |place, --snapshot EVENT-ID for a pinned version. Without --relay the author's write relays are
        |asked too, and their kind:10063 servers after the manifest's. Only --server can name a Blossom
        |server on this machine or its network. A file may have 1 GiB.
        |  nsite fetch SITE [--d ID] [--path P]        resolve one path over Nostr + Blossom and
        |        [--server URL[,URL]] [--relay URL[,URL]]  VERIFY it against the manifest's sha256 pin
        |        [--out FILE] [--timeout SECS]          (--path defaults to /)
        |        [--max-inline-bytes N]
        |  nsite show SITE [--d ID]                     the manifest: every path with its sha256, the
        |        [--relay URL[,URL]] [--timeout SECS]    servers, title, icon and aggregate hash
        |  nsite download SITE DIR [--d ID]            save the whole site into DIR, which must not
        |        [--server URL[,URL]] [--relay URL[,URL]]  exist: every file verified, all or nothing
        |        [--timeout SECS]
        |  nsite publish DIR [--server URL[,URL]]      upload a directory to every server (default:
        |        [--d ID | --root] [--relay URL[,URL]]   your kind:10063 list) and broadcast its NIP-5A
        |        [--title T] [--description D]           manifest (kind:15128 root, or 35128 named with
        |        [--source URL] [--icon URL]             --d: 1-13 of a-z, 0-9 and -, not ending in -),
        |        [--tag NAME=VALUE] [--outbox]           with the x aggregate hash. --dry-run shows
        |        [--dry-run] [--include-hidden]          what would go where; .env, .git/… stop it unless
        |                                                --include-hidden; --outbox adds your write relays
        |                                                to --relay
        |  nsite unpublish [--d ID] [--delete-blobs]   delete your site's manifest, and with
        |        --yes [--relay …]                       --delete-blobs the files no other site, napplet or
        |                                                snapshot of yours uses, once a relay took the
        |                                                deletion; refused when a relay did not answer
        |  nsite snapshot [--d ID] [--relay …]         pin your site's current version (kind:5128)
        |  nsite serve SITE [--d ID] [--port N]        fetch the manifest and serve it over a local
        |        [--server URL[,URL]] [--relay URL[,URL]]  HTTP server (sha256-verified per request)
        |        [--timeout SECS]                        so you can open it in a browser
        |  nsite list [AUTHOR] [--paths]               enumerate an author's sites (default: yours): the
        |        [--relay URL[,URL]] [--timeout SECS]    root and every named one, latest per identifier
        |  nsite browse [--follows|--global]           sites of the people you follow, or everyone's
        |        [--limit N] [--relay URL[,URL]]
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "nsite",
            tail,
            "nsite <fetch|show|download|publish|unpublish|snapshot|serve|list|browse> …",
            help = USAGE,
            routes =
                mapOf(
                    "fetch" to { rest -> fetch(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
                    "download" to { rest -> download(dataDir, rest) },
                    "publish" to { rest -> publish(dataDir, rest) },
                    "unpublish" to { rest -> StaticSiteActions.unpublish(dataDir, rest, "nsite", KINDS, { event -> site(event)?.paths.orEmpty().map { it.hash } }, { site(it)?.servers.orEmpty() }) },
                    "snapshot" to { rest -> snapshot(dataDir, rest) },
                    "serve" to { rest -> serve(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "browse" to { rest -> StaticSiteActions.browse(dataDir, rest, KINDS, NSITE_PAGE_LIMIT, "nsites") { ctx, event -> site(event)?.let { describe(ctx, it, false) } } },
                ),
        )

    /** `amy nsite list [AUTHOR]`: the root (kind 15128) and every named site (kind 35128), latest per identifier. */
    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val author = args.positionalOrNull(0)
        val paths = args.bool("paths")
        val options = StaticSiteManifests.Options(args, relaysFrom = 1)
        args.rejectUnknown()

        val open = if (author == null) Context.open(dataDir) else Context.openOrAnonymous(dataDir)
        open.use { ctx ->
            ctx.prepare()
            val site = author?.let { SiteLocator.site(ctx, it, null, KINDS) } ?: SiteRef(ctx.identity.pubKeyHex, null)
            val authorHex = site.pubKey ?: return Output.error("bad_args", "nsite list takes an author, not one manifest")
            val items = StaticSiteManifests.all(ctx, site, KINDS, options).mapNotNull { event -> site(event)?.let { describe(ctx, it, paths) } }
            Output.emit(mapOf("pubkey" to authorHex, "count" to items.size, "nsites" to items))
            return 0
        }
    }

    private suspend fun describe(
        ctx: Context,
        site: Site,
        withFiles: Boolean,
    ): Map<String, Any?> =
        mapOf(
            "kind" to site.event.kind,
            "d" to site.identifier,
            "title" to site.title,
            "description" to site.description,
            "paths" to site.paths.size,
            "servers" to site.servers,
            "source" to site.source,
            "icon" to site.icon,
            "aggregate_sha256" to SiteAggregateHash.compute(site.paths),
            "event_id" to site.event.id,
            "naddr" to StaticSiteManifests.naddr(ctx, site.event, KINDS),
            "created_at" to site.event.createdAt,
        ) + if (withFiles) mapOf("files" to site.paths.map { mapOf("path" to it.path, "sha256" to it.hash) }) else emptyMap()

    /** `amy nsite show SITE [--d ID]`: one manifest in full. */
    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        withSite(dataDir, rest, "nsite show SITE [--d ID] | --snapshot EVENT-ID") { ctx, site, _, _ ->
            Output.emit(mapOf("pubkey" to site.event.pubKey) + describe(ctx, site, true))
            0
        }

    /**
     * `amy nsite serve SITE [--d ID] [--port N]`: fetch the manifest and serve it over a local
     * HTTP server (sha256-verified per request) so you can open it in a browser.
     */
    private suspend fun serve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        var port = 0
        return withSite(dataDir, rest, "nsite serve SITE [--d ID] [--port N] [--server S] [--relay R]", { port = it.intFlag("port", 8080, min = 0) }) { ctx, site, servers, options ->
            StaticSiteServe.serve(site.paths, servers(), port, ctx.siteBlossom(options.servers))
        }
    }

    /**
     * `amy nsite publish DIR [--server …] [--d ID] [--relay …] [--title …]`: upload a static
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
            "nsite publish DIR [--server URL[,URL]] [--d ID | --root] [--relay R] [--title T] [--description D] [--source URL] [--icon URL] [--tag NAME=VALUE] [--outbox] [--dry-run] [--include-hidden]",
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

    private suspend fun snapshot(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        StaticSiteActions.snapshot(dataDir, rest, KINDS) { event ->
            when (event) {
                is NamedSiteEvent -> SiteSnapshotEvent.snapshotOf(event)
                is RootSiteEvent -> SiteSnapshotEvent.snapshotOf(event)
                else -> null
            }
        }

    private suspend fun fetch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        var requestPath = "/"
        var outFile: String? = null
        var maxInlineBytes = 0L
        return withSite(dataDir, rest, "nsite fetch SITE [--d ID] [--path P] | --snapshot EVENT-ID", {
            requestPath = it.flag("path", "/")!!
            outFile = it.flag("out")
            maxInlineBytes = it.longFlag("max-inline-bytes", 65_536L)
        }) { ctx, site, servers, options ->
            StaticSiteFetch.resolveAndEmit(
                requestPath = requestPath,
                paths = site.paths,
                servers = servers(),
                manifestFields =
                    mapOf(
                        "kind" to site.event.kind,
                        "manifest_event_id" to site.event.id,
                        "d" to site.identifier,
                    ),
                outFile = outFile,
                maxInlineBytes = maxInlineBytes,
                blossom = ctx.siteBlossom(options.servers),
            )
        }
    }

    /**
     * `amy nsite download SITE DIR`: every file of the manifest into a new directory, each one
     * verified ([StaticSiteDownloader], which judges the paths before it asks for anything).
     */
    private suspend fun download(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "nsite download SITE DIR [--d ID] [--server S] [--relay R]"
        val named = StaticSiteManifests.Named(args, usage)
        val dir = args.positionalOrNull(named.words) ?: throw BadArgs(usage)
        val options = StaticSiteManifests.Options(args)
        args.rejectUnknown()
        val target = File(dir)
        if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) return Output.error("exists", "$dir already exists; name a new directory")

        return onSite(dataDir, named, options) { ctx, site, servers, _ ->
            if (site.paths.isEmpty()) return@onSite Output.error("invalid_manifest", "the manifest lists no files", mapOf("manifest_event_id" to site.event.id))
            val files =
                try {
                    StaticSiteDownloader(ctx.siteBlossom(options.servers)).download(site.paths, servers(), target)
                } catch (e: UnsafeSitePathException) {
                    return@onSite Output.error("invalid_manifest", e.message, mapOf("path" to e.path, "manifest_event_id" to site.event.id))
                } catch (e: StaticSiteDownloader.UnresolvableFileException) {
                    if (e.servers.isEmpty()) return@onSite StaticSiteFetch.noServers()
                    return@onSite Output.error("unresolvable", e.message, mapOf("path" to e.path, "sha256" to e.sha256, "servers" to e.servers))
                } catch (e: BlossomSaveException) {
                    return@onSite writeFailed(dir, e.cause ?: e)
                } catch (e: FileAlreadyExistsException) {
                    return@onSite Output.error("exists", "$dir already exists; name a new directory")
                }
            Output.emit(
                mapOf(
                    "dir" to dir,
                    "kind" to site.event.kind,
                    "manifest_event_id" to site.event.id,
                    "pubkey" to site.event.pubKey,
                    "d" to site.identifier,
                    "count" to files.size,
                    "size_bytes" to files.sumOf { it.size },
                    "files" to files.map { mapOf("path" to it.path, "sha256" to it.sha256, "size_bytes" to it.size, "server" to it.server) },
                ),
            )
            0
        }
    }

    /** Reads the flags ([own] takes the verb's), finds the one site they name and runs [block] on it. */
    private suspend fun withSite(
        dataDir: DataDir,
        rest: Array<String>,
        usage: String,
        own: (Args) -> Unit = {},
        block: suspend (Context, Site, servers: () -> SiteBlobServers, StaticSiteManifests.Options) -> Int,
    ): Int {
        val args = Args(rest)
        val named = StaticSiteManifests.Named(args, usage)
        val options = StaticSiteManifests.Options(args, relaysFrom = named.words)
        own(args)
        args.rejectUnknown()
        return onSite(dataDir, named, options, block)
    }

    private suspend fun onSite(
        dataDir: DataDir,
        named: StaticSiteManifests.Named,
        options: StaticSiteManifests.Options,
        block: suspend (Context, Site, servers: () -> SiteBlobServers, StaticSiteManifests.Options) -> Int,
    ): Int =
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val ref = named.resolve(ctx, KINDS)
            val found = StaticSiteManifests.find(ctx, ref, KINDS, options)
            val site = found?.event?.let(::site) ?: return StaticSiteManifests.notFound(ref, KINDS, "static-website manifest")
            block(ctx, site, { SiteLocator.serversFor(ctx, site.event.pubKey, site.servers, options.servers, found.relays) }, options)
        }

    private fun site(event: Event): Site? =
        when (event) {
            is NamedSiteEvent -> Site(event, event.identifier(), event.paths(), event.servers(), event.title(), event.description(), event.source(), event.icon())
            is RootSiteEvent -> Site(event, null, event.paths(), event.servers(), event.title(), event.description(), event.source(), event.icon())
            is SiteSnapshotEvent -> Site(event, event.snapshotOf()?.dTag?.ifEmpty { null }, event.paths(), event.servers(), event.title(), event.description(), event.source(), event.icon())
            else -> null
        }

    /** Flattened view of the three manifest event types, so the verbs don't branch on them. */
    private class Site(
        val event: Event,
        val identifier: String?,
        val paths: List<PathTag>,
        val servers: List<String>,
        val title: String?,
        val description: String?,
        val source: String?,
        val icon: String?,
    )
}
