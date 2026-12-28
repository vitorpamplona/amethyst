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
import com.vitorpamplona.amethyst.commons.service.upload.StaticSitePublisher
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip5aStaticWebsites.SiteAggregateHash
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.nip5dNapplets.NappletManifest
import com.vitorpamplona.quartz.nip5dNapplets.tags.IconTag
import com.vitorpamplona.quartz.nip5dNapplets.tags.ServerOrigin
import com.vitorpamplona.quartz.nip5dNapplets.tags.SourceTag
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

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

    /** The tags the flow writes itself, from the files, the servers and `--d`. */
    private val OWNED_TAGS = setOf("d", "path", "x", "server")

    /** What fits a gateway's host label beside the author's key (NIP-5A). */
    private val GATEWAY_IDENTIFIER = Regex("[a-z0-9-]{0,12}[a-z0-9]")
    private const val NADDR_RELAYS = 3
    private const val MAX_HIDDEN_LISTED = 50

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
        val args = Args(rest, booleanFlags = setOf("root"))
        val dirArg = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val source = File(dirArg)
        if (!source.exists()) return Output.error("bad_args", "no such file or directory: $dirArg")

        val namedServers = BlossomArgs.servers(args)
        val identifier = args.flagOf("d", "identifier")
        val root = args.bool("root")
        val dryRun = args.bool("dry-run")
        val includeHidden = if (napplet) false else args.bool("include-hidden")
        val toOutbox = args.bool("outbox")
        val extraTags = args.flagAll("tag").map(::parseTag)
        val requires = args.listFlag("requires")
        val title = args.flag("title")
        val description = args.flag("description")
        val sourceUrl = args.flag("source")
        val icon = args.flag("icon")
        val optional = if (napplet) args.listFlag("optional") else emptyList()
        val iconMime = if (napplet) args.flag("icon-mime") else null
        val archetypes = if (napplet) args.listFlag("archetypes") else emptyList()
        val intents = if (napplet) args.listFlag("intents").map { it.split(' ').filter(String::isNotBlank) } else emptyList()
        val extraRelays = RawEventSupport.targetRelays(args, from = 1, schemeRequired = true)
        args.rejectUnknown()
        if (root && identifier != null) return Output.error("bad_args", "--root and --d are two sites: give one")
        extraTags.firstOrNull { it[0] in OWNED_TAGS }?.let {
            return Output.error("bad_args", "--tag can't set '${it[0]}': the manifest's own files, servers and identifier make that tag")
        }

        if (napplet) {
            val files = if (source.isDirectory) source.walkTopDown().filter { it.isFile }.toList() else listOf(source)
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
            namedServers.firstOrNull { !ServerOrigin.isValid(it) }?.let {
                return Output.error("bad_args", "--server takes Blossom origins (https://host[:port]), not '$it'")
            }
            // Dry-build the manifest with a placeholder artifact and refuse what quartz would call
            // invalid, before uploading anything: amy must never publish a napplet it then rejects.
            val draft = buildEvent(Manifest(identifier, listOf(PathTag(NappletManifest.INDEX_PATH, "00".repeat(32))), namedServers, requires, title, description, sourceUrl, icon, optional, iconMime, archetypes, intents))
            val draftEvent = EventFactory.create<Event>("00".repeat(32), "00".repeat(32), draft.createdAt, draft.kind, draft.tags, draft.content, "")
            if ((draftEvent as? NappletManifest)?.isValid() != true) return Output.error("bad_args", "these flags do not make a valid NIP-5D manifest")
        }

        val what = if (napplet) "napplet" else "site"
        if (!root && identifier == null) Output.warn("neither --d nor --root: this replaces your root $what (--root says you mean it)")
        if (!napplet && identifier != null && !GATEWAY_IDENTIFIER.matches(identifier)) {
            return Output.error("bad_args", "--d '$identifier' is not a valid site name: NIP-5A takes 1 to 13 of a-z, 0-9 and -, not ending in -")
        }

        val plan =
            try {
                withContext(Dispatchers.IO) { StaticSitePublisher.plan(source) }
            } catch (e: IOException) {
                return Output.error("bad_args", "could not read $dirArg: ${e.message}")
            }
        if (!includeHidden && plan.hidden.isNotEmpty() && !dryRun) return hiddenFiles(plan)

        // A dry run signs nothing, so it needs no account and never wakes a bunker.
        val open = if (dryRun) Context.openOrAnonymous(dataDir) else Context.open(dataDir)
        open.use { ctx ->
            if (dryRun) ctx.client.connect() else ctx.prepare()

            val servers =
                namedServers.ifEmpty {
                    ctx.accountBlossomServers().map { it.trimEnd('/') }.filter { if (napplet) ServerOrigin.isValid(it) else BlossomArgs.isUrl(it) }
                }
            if (servers.isEmpty()) return Output.error("no_servers", "no --server given and no Blossom server in your kind:10063 list (see `amy blossom servers add`)")

            val outbox = if (toOutbox || extraRelays.isEmpty()) ctx.outboxRelays() else emptySet()
            val relays = (extraRelays + outbox).ifEmpty { ctx.bootstrapRelays() }

            fun manifestOf(
                paths: List<PathTag>,
                holding: List<String>,
            ): EventTemplate<out Event> {
                val template = buildEvent(Manifest(identifier, paths, holding, requires, title, description, sourceUrl, icon, optional, iconMime, archetypes, intents))
                return if (extraTags.isEmpty()) template else EventTemplate(template.createdAt, template.kind, template.tags + extraTags, template.content)
            }

            if (dryRun) {
                val template = manifestOf(plan.files.map { PathTag(it.path, it.sha256) }, servers)
                Output.emit(
                    mapOf(
                        "dry_run" to true,
                        "kind" to template.kind,
                        "d" to identifier,
                        "title" to title,
                        "servers" to servers,
                        (if (napplet) "artifact_sha256" else "aggregate_sha256") to (if (napplet) plan.files.single().sha256 else SiteAggregateHash.compute(plan.files.map { PathTag(it.path, it.sha256) })),
                        "relays" to relays.map { it.url },
                        "count" to plan.files.size,
                        "size_bytes" to plan.files.sumOf { it.size },
                        "files" to plan.files.map { mapOf("path" to it.path, "sha256" to it.sha256, "size_bytes" to it.size, "type" to it.mimeType) },
                        "hidden_files" to plan.hidden.map { it.path },
                    ),
                )
                return if (includeHidden || plan.hidden.isEmpty()) 0 else hiddenFiles(plan)
            }

            val result =
                try {
                    StaticSitePublisher(ctx.blossom).upload(plan, servers, ctx.signer)
                } catch (e: StaticSitePublisher.FileRefusedException) {
                    val refusals = e.deliveries.map { mapOf("server" to it.server, "status" to it.status, "error" to it.error?.message).filterValues { v -> v != null } }
                    return Output.error("upload_failed", e.message, mapOf("path" to e.path, "servers" to refusals))
                } catch (e: IOException) {
                    return Output.error("upload_failed", e.message ?: "upload failed")
                }
            result.servers.filter { it.failed > 0 }.forEach {
                Output.warn("${it.server} took ${it.stored} of ${it.stored + it.failed} files: ${it.error}")
            }

            val signed = ctx.signer.sign(manifestOf(result.pathTags, result.holding))
            val ack = ctx.publish(signed, relays)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }

            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "d" to identifier,
                    "npub" to NPub.create(signed.pubKey),
                    "naddr" to NAddress.createOrNull(signed.kind, signed.pubKey, identifier.orEmpty(), relays.take(NADDR_RELAYS)),
                    "title" to title,
                    "icon" to icon,
                    "servers" to result.holding,
                    "server_results" to
                        result.servers.map {
                            mapOf("server" to it.server, "stored" to it.stored, "failed" to it.failed, "status" to it.status, "error" to it.error).filterValues { v -> v != null }
                        },
                    "requires" to requires,
                    (if (napplet) "artifact_sha256" else "aggregate_sha256") to (if (napplet) result.pathTags.single().hash else SiteAggregateHash.compute(result.pathTags)),
                    "files" to
                        result.uploaded.map {
                            mapOf("path" to it.path, "sha256" to it.sha256, "size_bytes" to it.size, "url" to it.url, "servers" to it.servers)
                        },
                    "event" to CliJson.parse(signed.toJson()),
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    private fun hiddenFiles(plan: StaticSitePublisher.Plan): Int {
        val paths = plan.hidden.map { it.path }
        return Output.error(
            "hidden_files",
            "${paths.size} hidden file(s) would become public, starting with ${paths.first()}: remove them, or pass --include-hidden",
            mapOf("hidden_files" to paths.take(MAX_HIDDEN_LISTED)),
        )
    }
}
