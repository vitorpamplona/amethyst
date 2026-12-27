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
import com.vitorpamplona.amethyst.commons.service.upload.StaticSitePublisher
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip5aStaticWebsites.SiteAggregateHash
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.nip5dNapplets.NappletManifest
import com.vitorpamplona.quartz.nip5dNapplets.tags.IconTag
import com.vitorpamplona.quartz.nip5dNapplets.tags.ServerOrigin
import com.vitorpamplona.quartz.nip5dNapplets.tags.SourceTag
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File

/**
 * Shared "ship a directory as a NIP-5A/5D manifest" flow for `amy nsite publish` and
 * `amy napplet publish`. Uploads the tree to Blossom (commons [StaticSitePublisher]), then lets the
 * caller turn the resulting `path → sha256` tags into the kind-specific manifest event ([buildEvent]),
 * which this signs with the account key and broadcasts. Thin assembly: the upload lives in commons,
 * the event shape in quartz, and the publish plumbing in [Context].
 */
object StaticSitePublish {
    /** A bare NAP domain name (`relay`, `theme`), as NIP-5D's R and O tags carry it. */
    private val NAP_DOMAIN = Regex("[a-z][a-z0-9-]*")

    /** NIP-5A's rule for a named site's `d`, which becomes part of a host name. */
    private val SITE_NAME = Regex("[a-z0-9-]{0,12}[a-z0-9]")

    /** Pieces resolved from the CLI args, handed to the kind-specific event builder. */
    class Manifest(
        val identifier: String?,
        val paths: List<PathTag>,
        val servers: List<String>,
        val requires: List<String>,
        val title: String?,
        val description: String?,
        val source: String?,
        val icon: String?,
        val optional: List<String> = emptyList(),
        val iconMime: String? = null,
        val archetypes: List<String> = emptyList(),
        val intents: List<List<String>> = emptyList(),
    )

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
        usage: String,
        napplet: Boolean = false,
        buildEvent: (Manifest) -> EventTemplate<out Event>,
    ): Int {
        val args = Args(rest)
        val dirArg = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val source = File(dirArg)
        if (!source.exists()) return Output.error("bad_args", "no such file or directory: $dirArg")

        val named = StaticSiteFetch.commaList(args.flag("server"))

        val identifierAlias = args.flag("identifier")
        val identifier = args.flag("d") ?: identifierAlias
        val requires = StaticSiteFetch.commaList(args.flag("requires"))
        val title = args.flag("title")
        val description = args.flag("description")
        val sourceUrl = args.flag("source")
        val icon = args.flag("icon")
        val optional = if (napplet) StaticSiteFetch.commaList(args.flag("optional")) else emptyList()
        val iconMime = if (napplet) args.flag("icon-mime") else null
        val archetypes = if (napplet) StaticSiteFetch.commaList(args.flag("archetypes")) else emptyList()
        val intents = if (napplet) StaticSiteFetch.commaList(args.flag("intents")).map { it.split(' ').filter(String::isNotBlank) } else emptyList()
        val extraRelays = StaticSiteManifests.relayFlag(args)
        val dryRun = args.bool("dry-run")
        val includeHidden = args.bool("include-hidden")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        if (!napplet && identifier != null && !SITE_NAME.matches(identifier)) {
            return Output.error("bad_args", "--d '$identifier' is not a valid site name: NIP-5A takes 1 to 13 of a-z, 0-9 and -, not ending in -")
        }

        val tree =
            try {
                StaticSitePublisher.tree(source, includeHidden)
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_args", e.message ?: "nothing to upload")
            }

        if (napplet) {
            val files = tree.files
            if (files.size != 1 || files.single().name != "index.html" ||
                (source.isDirectory && files.single().parentFile.canonicalFile != source.canonicalFile)
            ) {
                return Output.error("bad_args", "NIP-5D requires a single self-contained index.html; bundle assets inline before publishing")
            }
            if (description.isNullOrBlank()) return Output.error("bad_args", "NIP-5D requires a non-empty --description")
            if (icon != null && IconTag.parse(arrayOf(IconTag.TAG_NAME, icon, iconMime.orEmpty())) == null) {
                return Output.error("bad_args", "--icon takes the icon blob's lowercase sha256 with --icon-mime image/png|image/jpeg|image/webp")
            }
            if (sourceUrl != null && !SourceTag.isLocation(sourceUrl)) {
                return Output.error("bad_args", "--source must be an http(s), ssh or git URL, or user@host:path")
            }
            if (intents.any { it.isEmpty() }) return Output.error("bad_args", "each --intents entry names an intent, then its parameters")
            (requires + optional).firstOrNull { !NAP_DOMAIN.matches(it) }?.let {
                return Output.error("bad_args", "--requires/--optional take bare lowercase NAP domains (relay, theme), not '$it'")
            }
            if (identifier != null && identifier.isBlank()) return Output.error("bad_args", "--d needs a non-empty identifier; omit it for a root napplet")
            named.firstOrNull { !ServerOrigin.isValid(it) }?.let {
                return Output.error("bad_args", "--server takes Blossom origins (https://host[:port]), not '$it'")
            }
            // Dry-build the manifest with a placeholder artifact and refuse what quartz would call
            // invalid, before uploading anything: amy must never publish a napplet it then rejects.
            val draft = buildEvent(Manifest(identifier, listOf(PathTag(NappletManifest.INDEX_PATH, "00".repeat(32))), named, requires, title, description, sourceUrl, icon, optional, iconMime, archetypes, intents))
            val draftEvent = EventFactory.create<Event>("00".repeat(32), "00".repeat(32), draft.createdAt, draft.kind, draft.tags, draft.content, "")
            if ((draftEvent as? NappletManifest)?.isValid() != true) return Output.error("bad_args", "these flags do not make a valid NIP-5D manifest")
        }

        if (tree.skipped.isNotEmpty()) {
            System.err.println("[publish] left out, as hidden files are not part of a site (--include-hidden sends them): ${tree.skipped.joinToString()}")
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()

            // Without --server the account's own list, whose entries end in a slash that is no origin's.
            val servers = named.ifEmpty { ctx.accountBlossomServers().map { it.removeSuffix("/") }.filter { !napplet || ServerOrigin.isValid(it) } }
            if (servers.isEmpty()) return Output.error("no_servers", "no --server given and no Blossom server in your kind:10063 list (see `amy blossom servers add`)")

            if (dryRun) {
                val files = StaticSitePublisher.hashTree(tree)
                Output.emit(
                    mapOf(
                        "dry_run" to true,
                        "d" to identifier,
                        "title" to title,
                        "servers" to servers,
                        (if (napplet) "artifact_sha256" else "aggregate_sha256") to (if (napplet) files.single().sha256 else SiteAggregateHash.compute(files.map { PathTag(it.path, it.sha256) })),
                        "files" to files.map { mapOf("path" to it.path, "sha256" to it.sha256, "size_bytes" to it.size) },
                        "skipped" to tree.skipped,
                    ),
                )
                return 0
            }

            val result =
                try {
                    StaticSitePublisher(ctx.blossom).uploadTree(tree, servers.first(), ctx.signer)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return Output.error("upload_failed", e.message ?: "upload failed")
                }
            // The manifest names every server, so each must hold the files: the rest copy them from the first.
            val mirrors = servers.drop(1)
            val limiter = Semaphore(StaticSitePublisher.FILES_AT_ONCE)
            val failed =
                coroutineScope {
                    result.uploaded
                        .distinctBy { it.sha256 }
                        .map { file ->
                            async {
                                limiter
                                    .withPermit { BlossomUploadMirror.mirror(file.url ?: BlossomServerUrl.blob(servers.first(), file.sha256), file.sha256, file.size, null, mirrors, ctx.signer) { ctx.blossom } }
                                    .filter { it.error != null }
                                    .map { mapOf("server" to it.server, "path" to file.path, "error" to it.error) }
                            }
                        }.awaitAll()
                        .flatten()
                }

            val manifest = Manifest(identifier, result.pathTags, servers, requires, title, description, sourceUrl, icon, optional, iconMime, archetypes, intents)
            val signed = ctx.signer.sign(buildEvent(manifest))

            val relays =
                extraRelays
                    .ifEmpty { ctx.outboxRelays() }
                    .ifEmpty { ctx.bootstrapRelays() }

            val ack = ctx.publish(signed, relays)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }

            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "d" to identifier,
                    "title" to title,
                    "icon" to icon,
                    "servers" to servers,
                    "mirror_failed" to failed,
                    "naddr" to NAddress.createOrNull(signed.kind, signed.pubKey, identifier.orEmpty(), relays.take(2)),
                    "requires" to requires,
                    (if (napplet) "artifact_sha256" else "aggregate_sha256") to (if (napplet) result.pathTags.single().hash else SiteAggregateHash.compute(result.pathTags)),
                    "files" to
                        result.uploaded.map {
                            mapOf("path" to it.path, "sha256" to it.sha256, "size_bytes" to it.size, "url" to it.url)
                        },
                    "skipped" to tree.skipped,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }
}
