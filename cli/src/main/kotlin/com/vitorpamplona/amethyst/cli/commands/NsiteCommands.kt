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
import com.vitorpamplona.amethyst.commons.relayClient.nsites.NSITE_PAGE_LIMIT
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.RootSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.SiteAggregateHash
import com.vitorpamplona.quartz.nip5aStaticWebsites.SiteSnapshotEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.siteAggregateHash
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag

/**
 * `amy nsite …`: NIP-5A static websites over Nostr + Blossom, **verified** against the signed manifest.
 *
 * The manifest (`RootSiteEvent` kind 15128, `NamedSiteEvent` kind 35128 with `--d`, or the
 * immutable `SiteSnapshotEvent` kind 5128) pins each path to a sha256. A file is downloaded from the
 * manifest's Blossom servers, then its author's, and the first copy whose recomputed sha256 matches
 * the pin is taken: an untrusted server that substitutes or corrupts the blob is skipped.
 *
 * For NIP-5D napplets (kinds 5129/15129/35129, with artifact-hash + capability verification) use
 * `amy napplet`.
 *
 * Thin-assembly only: resolution + verification live in quartz (`StaticSiteResolver`),
 * the byte fetch in commons (`BlossomClient.download`), shared via [StaticSiteFetch]; finding a
 * manifest is [StaticSiteManifests].
 */
object NsiteCommands {
    private val KINDS = StaticSiteManifests.Kinds(RootSiteEvent.KIND, NamedSiteEvent.KIND, SiteSnapshotEvent.KIND)

    val USAGE: String =
        """
        |Static websites (NIP-5A kind:15128/35128, snapshots kind:5128). AUTHOR is a user, or the naddr1/nevent1 of one site:
        |  nsite fetch AUTHOR [--d ID] [--path P]      resolve one path over Nostr + Blossom and
        |        [--server URL[,URL]] [--relay URL[,URL]]  VERIFY it against the manifest's sha256 pin
        |        [--out FILE] [--timeout SECS]          (--d selects a kind:35128 named site, else the
        |        [--max-inline-bytes N]                 kind:15128 root site; --path defaults to /;
        |  nsite fetch --snapshot EVENT-ID …            --identifier is an alias for --d; --snapshot
        |                                                names a pinned version)
        |  nsite show AUTHOR [--d ID]                   the manifest: every path with its sha256, the
        |        [--snapshot EVENT-ID] [--relay …]       servers, title, icon and aggregate hash
        |  nsite publish DIR [--server URL[,URL]]      upload a directory to Blossom (default: your
        |        [--d ID] [--relay URL[,URL]]            kind:10063 servers) and broadcast its NIP-5A
        |        [--title T] [--description D]           manifest (kind:15128 root, or 35128 named with
        |        [--source URL] [--icon URL]             --d: 1-13 of a-z, 0-9 and -, not ending in -);
        |        [--dry-run]                             includes the x aggregate hash so it is
        |                                                self-verifying. --dry-run hashes and sends nothing.
        |        [--include-hidden]                      Dot-files (.env, .git; not .well-known) are left
        |                                                out and listed in `skipped` unless --include-hidden
        |  nsite unpublish [--d ID] [--delete-blobs]   delete your site's manifest, and with
        |        --yes [--relay …]                       --delete-blobs the files no other site, napplet or snapshot
        |                                                of yours uses, once a relay took the deletion;
        |                                                refused when a relay did not answer
        |  nsite snapshot [--d ID] [--relay …]         pin your site's current version (kind:5128)
        |  nsite serve AUTHOR [--d ID] [--port N]      fetch the manifest and serve it over a local
        |        [--snapshot EVENT-ID] [--server …]      HTTP server (sha256-verified per request)
        |        [--relay …] [--timeout SECS]            so you can open it in a browser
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
            "nsite <fetch|show|publish|unpublish|snapshot|serve|list|browse> …",
            help = USAGE,
            routes =
                mapOf(
                    "fetch" to { rest -> fetch(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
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
        val options = StaticSiteManifests.Options(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        val open = if (author == null) Context.open(dataDir) else Context.openOrAnonymous(dataDir)
        open.use { ctx ->
            ctx.prepare()
            val authorHex = author?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val items = StaticSiteManifests.all(ctx, authorHex, KINDS, options).mapNotNull { event -> site(event)?.let { describe(ctx, it, paths) } }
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

    /** `amy nsite show AUTHOR [--d ID]`: one manifest in full. */
    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        withSite(dataDir, rest, "nsite show AUTHOR [--d ID] | --snapshot EVENT-ID") { ctx, site, _ ->
            Output.emit(mapOf("pubkey" to site.event.pubKey) + describe(ctx, site, true))
            0
        }

    /**
     * `amy nsite serve AUTHOR [--d ID] [--port N]`: fetch the manifest and serve it over a local
     * HTTP server (sha256-verified per request) so you can open it in a browser.
     */
    private suspend fun serve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        var port = 0
        return withSite(dataDir, rest, "nsite serve AUTHOR [--d ID] [--port N] [--server S] [--relay R]", { port = it.intFlag("port", 8080) }) { ctx, site, options ->
            StaticSiteServe.serve(site.paths, StaticSiteManifests.servers(ctx, site.event.pubKey, site.servers, options), port, ctx.blossom)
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
            "nsite publish DIR [--server URL[,URL]] [--d ID] [--relay R] [--title T] [--description D] [--source URL] [--icon URL] [--dry-run] [--include-hidden]",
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
        return withSite(dataDir, rest, "nsite fetch AUTHOR [--d ID] [--path P] | --snapshot EVENT-ID", {
            requestPath = it.flag("path", "/")!!
            outFile = it.flag("out")
            maxInlineBytes = it.longFlag("max-inline-bytes", 65_536L)
        }) { ctx, site, options ->
            StaticSiteFetch.resolveAndEmit(
                requestPath = requestPath,
                paths = site.paths,
                servers = StaticSiteManifests.servers(ctx, site.event.pubKey, site.servers, options),
                manifestFields =
                    mapOf(
                        "kind" to site.event.kind,
                        "manifest_event_id" to site.event.id,
                        "d" to site.identifier,
                    ),
                outFile = outFile,
                maxInlineBytes = maxInlineBytes,
                blossom = ctx.blossom,
            )
        }
    }

    /** Reads the flags ([own] takes the verb's), finds the one site they name and runs [block] on it. */
    private suspend fun withSite(
        dataDir: DataDir,
        rest: Array<String>,
        usage: String,
        own: (Args) -> Unit = {},
        block: suspend (Context, Site, StaticSiteManifests.Options) -> Int,
    ): Int {
        val args = Args(rest)
        val target = StaticSiteManifests.target(args, KINDS, usage)
        val options = StaticSiteManifests.Options(args)
        own(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val site =
                StaticSiteManifests.find(ctx, target, KINDS, options)?.let(::site)
                    ?: return Output.error(
                        "not_found",
                        "no static-website manifest found",
                        mapOf(
                            "pubkey" to target.author?.let { ctx.requireUserHex(it) },
                            "event_id" to target.eventId,
                            "d" to target.identifier,
                        ),
                    )
            return block(ctx, site, options)
        }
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
