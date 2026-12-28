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
import com.vitorpamplona.amethyst.commons.relayClient.napplets.NAPPLET_PAGE_LIMIT
import com.vitorpamplona.amethyst.commons.service.upload.SiteBlobServers
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip5dNapplets.NappletManifest
import com.vitorpamplona.quartz.nip5dNapplets.named.NamedNappletEvent
import com.vitorpamplona.quartz.nip5dNapplets.root.RootNappletEvent
import com.vitorpamplona.quartz.nip5dNapplets.snapshot.NappletSnapshotEvent
import com.vitorpamplona.quartz.nip5dNapplets.tags.NappletIcon
import com.vitorpamplona.quartz.nip5dNapplets.tags.NappletIntent

/** NIP-5D manifest publication and signature/hash-verified artifact retrieval. */
object NappletCommands {
    private val KINDS = StaticSiteManifests.Kinds(RootNappletEvent.KIND, NamedNappletEvent.KIND, NappletSnapshotEvent.KIND)

    val USAGE: String =
        """
        |Napplets (NIP-5D kind:5129/15129/35129). AUTHOR: npub|nprofile|hex|name@domain|alias; or the naddr,
        |nevent or note of one napplet, or --snapshot EVENT-ID in its place. Relays, servers and sizes as in
        |`nsite`: only --server can name a Blossom server on this machine or its network.
        |  napplet fetch AUTHOR [--d ID] [--path P]    like `nsite fetch`, plus NIP-5D verification:
        |        [--server URL[,URL]] [--relay URL[,URL]]  verify the single `x` artifact hash and
        |        [--out FILE] [--timeout SECS]          report required R and optional O domains
        |        [--max-inline-bytes N]                 (--d selects a kind:35129 named napplet, else
        |  napplet fetch --snapshot EVENT-ID            the kind:15129 root; --snapshot pins a kind:5129
        |        [--path P] …                            immutable snapshot; --identifier aliases --d)
        |  napplet show AUTHOR [--d ID]                 the manifest: artifact hash, icon, source, the
        |        [--snapshot EVENT-ID] [--relay …]       domains, archetypes and intents it declares
        |  napplet publish DIR [--server URL[,URL]]    upload one self-contained index.html to every server
        |        [--requires identity,relay,…]           (default: your kind:10063 list) and
        |        [--d ID | --root] [--relay URL[,URL]]   broadcast its NIP-5D manifest (kind:15129
        |        [--title T] --description D             root, or 35129 named with --d); adds the x
        |        [--source URL] [--icon HASH --icon-mime MIME]             artifact hash and the R/O
        |        [--optional theme,…] [--archetypes feed,…]              capability tags the shell gates on
        |        [--intents "napplet:feed/edit filters relays"]
        |        [--dry-run] [--tag NAME=VALUE] [--outbox]  as in `nsite publish`
        |  napplet unpublish [--d ID] [--delete-blobs] delete your napplet's manifest, and with
        |        --yes [--relay …]                       --delete-blobs its file unless another site,
        |                                                napplet or snapshot of yours uses it
        |  napplet snapshot [--d ID] [--relay …]       pin your napplet's current version (kind:5129)
        |  napplet serve AUTHOR [--d ID] [--port N]    fetch + artifact-verify the manifest and serve
        |        [--snapshot EVENT-ID] [--server …]      its static content over local HTTP (the
        |        [--relay …] [--timeout SECS]            window.napplet.* runtime needs the app host)
        |  napplet list [AUTHOR] [--relay URL[,URL]]   enumerate an author's napplets (default: yours):
        |        [--timeout SECS]                        the root and every named one, latest per identifier
        |  napplet browse [--follows|--global]         napplets of the people you follow, or everyone's
        |        [--limit N] [--relay URL[,URL]]
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "napplet",
            tail,
            "napplet <fetch|show|publish|unpublish|snapshot|serve|list|browse> …",
            help = USAGE,
            routes =
                mapOf(
                    "fetch" to { rest -> fetch(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
                    "publish" to { rest -> publish(dataDir, rest) },
                    "unpublish" to { rest -> StaticSiteActions.unpublish(dataDir, rest, "napplet", KINDS, { event -> listOfNotNull((event as? NappletManifest)?.artifact()) }, { (it as? NappletManifest)?.servers().orEmpty() }) },
                    "snapshot" to { rest -> snapshot(dataDir, rest) },
                    "serve" to { rest -> serve(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "browse" to { rest -> StaticSiteActions.browse(dataDir, rest, KINDS, NAPPLET_PAGE_LIMIT, "napplets", ::describe) },
                ),
        )

    /** `amy napplet list [AUTHOR]`: the root (kind 15129) and every named napplet (kind 35129), latest per identifier. */
    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val author = args.positionalOrNull(0)
        val options = StaticSiteManifests.Options(args, relaysFrom = 1)
        args.rejectUnknown()

        val open = if (author == null) Context.open(dataDir) else Context.openOrAnonymous(dataDir)
        open.use { ctx ->
            ctx.prepare()
            val site = author?.let { SiteLocator.author(ctx, it) } ?: SiteRef(ctx.identity.pubKeyHex, null)
            val authorHex = site.pubKey
            val items = StaticSiteManifests.all(ctx, site, KINDS, options).mapNotNull { describe(ctx, it) }
            Output.emit(mapOf("pubkey" to authorHex, "count" to items.size, "napplets" to items))
            return 0
        }
    }

    /** One manifest's fields, or null for one that breaks NIP-5D's MUSTs. */
    private suspend fun describe(
        ctx: Context,
        event: Event,
    ): Map<String, Any?>? {
        val m = (event as? NappletManifest)?.takeIf { it.isValid() } ?: return null
        return mapOf(
            "kind" to event.kind,
            "d" to identifier(event),
            "title" to m.title(),
            "description" to m.description(),
            "paths" to 1,
            "servers" to m.servers(),
            "requires" to m.required(),
            "optional" to m.optional(),
            "archetypes" to m.archetypes(),
            "intents" to m.intents().map { mapOf("intent" to it.intent, "params" to it.params) },
            "icon" to m.icon()?.let { mapOf("sha256" to it.hash, "type" to it.mimeType) },
            "source" to m.source(),
            "artifact_sha256" to m.artifact(),
            "event_id" to event.id,
            "naddr" to StaticSiteManifests.naddr(ctx, event, KINDS),
            "created_at" to event.createdAt,
        )
    }

    private fun identifier(event: Event): String? =
        when (event) {
            is NamedNappletEvent -> event.identifier()
            is NappletSnapshotEvent -> event.parent()?.dTag?.ifEmpty { null }
            else -> null
        }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        withNapplet(dataDir, rest, "napplet show AUTHOR [--d ID] | --snapshot EVENT-ID") { ctx, event, _, _, _ ->
            Output.emit(mapOf("pubkey" to event.pubKey) + describe(ctx, event).orEmpty())
            0
        }

    /**
     * `amy napplet serve AUTHOR [--d ID] [--port N]`: fetch + artifact-verify the manifest and
     * serve its static content over a local HTTP server. NOTE: the napplet's window.napplet.* runtime
     * needs the Amethyst host; this serves the files only, for inspecting that they load/route.
     */
    private suspend fun serve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        var port = 0
        return withNapplet(dataDir, rest, "napplet serve AUTHOR [--d ID] [--port N] [--server S] [--relay R]", { port = it.intFlag("port", 8080, min = 0) }) { ctx, _, manifest, servers, options ->
            StaticSiteServe.serve(listOfNotNull(manifest.artifactFile()), servers(), port, ctx.siteBlossom(options.servers))
        }
    }

    /**
     * `amy napplet publish DIR [--server …] [--requires identity,relay,…] [--d ID] [--relay …]`:
     * upload one self-contained index.html to Blossom and broadcast its NIP-5D manifest (kind 15129 root, or
     * 35129 named with `--d`). The builder adds the `x` artifact hash and the R/O capability
     * tags the shell gates on.
     */
    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        StaticSitePublish.run(
            dataDir,
            rest,
            "napplet publish DIR --description D [--server URL[,URL]] [--requires identity,relay,…] [--d ID | --root] [--relay R] [--title T] [--icon HASH --icon-mime MIME] [--tag NAME=VALUE] [--outbox] [--dry-run]",
            napplet = true,
        ) { m ->
            // StaticSitePublish.run has already checked the single index.html, description, icon and source.
            val artifact = m.paths.single().hash
            val description = requireNotNull(m.description)
            val icon = m.icon?.let { NappletIcon(it, requireNotNull(m.iconMime)) }
            val intents = m.intents.map { NappletIntent(it.first(), it.drop(1)) }
            if (m.identifier != null) {
                NamedNappletEvent.build(m.identifier, artifact, description, m.servers, m.requires, m.optional, m.archetypes, intents, icon, m.title, m.source)
            } else {
                RootNappletEvent.build(artifact, description, m.servers, m.requires, m.optional, m.archetypes, intents, icon, m.title, m.source)
            }
        }

    private suspend fun snapshot(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        StaticSiteActions.snapshot(dataDir, rest, KINDS) { event ->
            val m = (event as? NappletManifest)?.takeIf { it.isValid() } ?: return@snapshot null
            val address = (event as? NamedNappletEvent)?.address() ?: (event as? RootNappletEvent)?.address()
            NappletSnapshotEvent.build(
                artifactHash = requireNotNull(m.artifact()),
                description = m.description(),
                servers = m.servers(),
                required = m.required(),
                optional = m.optional(),
                archetypes = m.archetypes(),
                intents = m.intents(),
                icon = m.icon(),
                title = m.title(),
                source = m.source(),
                parent = address,
            )
        }

    private suspend fun fetch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        var requestPath = "/"
        var outFile: String? = null
        var maxInlineBytes = 0L
        return withNapplet(dataDir, rest, "napplet fetch AUTHOR [--d ID] | --snapshot EVENT-ID [--path P]", {
            requestPath = it.flag("path", "/")!!
            outFile = it.flag("out")
            maxInlineBytes = it.longFlag("max-inline-bytes", 65_536L)
        }) { ctx, event, manifest, servers, options ->
            StaticSiteFetch.resolveAndEmit(
                requestPath = requestPath,
                paths = listOfNotNull(manifest.artifactFile()),
                servers = servers(),
                manifestFields =
                    mapOf(
                        "kind" to event.kind,
                        "manifest_event_id" to event.id,
                        "d" to identifier(event),
                        "requires" to manifest.required(),
                        "optional" to manifest.optional(),
                        "artifact_sha256" to manifest.artifact(),
                    ),
                outFile = outFile,
                maxInlineBytes = maxInlineBytes,
                blossom = ctx.siteBlossom(options.servers),
            )
        }
    }

    /** Reads the flags ([own] takes the verb's), finds the one valid napplet they name and runs [block] on it. */
    private suspend fun withNapplet(
        dataDir: DataDir,
        rest: Array<String>,
        usage: String,
        own: (Args) -> Unit = {},
        block: suspend (Context, Event, NappletManifest, servers: () -> SiteBlobServers, StaticSiteManifests.Options) -> Int,
    ): Int {
        val args = Args(rest)
        val named = StaticSiteManifests.Named(args, usage)
        val options = StaticSiteManifests.Options(args, relaysFrom = named.words)
        own(args)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val ref = named.resolve(ctx, KINDS)
            val found = StaticSiteManifests.find(ctx, ref, KINDS, options) ?: return StaticSiteManifests.notFound(ref, KINDS, "napplet manifest")
            val event = found.event
            val manifest =
                (event as? NappletManifest)?.takeIf { it.isValid() }
                    ?: return Output.error("invalid_manifest", "Invalid current NIP-5D manifest")
            return block(ctx, event, manifest, { SiteLocator.serversFor(ctx, event.pubKey, manifest.servers(), options.servers, found.relays) }, options)
        }
    }
}
