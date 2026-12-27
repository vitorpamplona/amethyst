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
import com.vitorpamplona.amethyst.commons.llamagarden.LlamaGardenDefaults
import com.vitorpamplona.amethyst.commons.llamagarden.LlamaGardenListingState
import com.vitorpamplona.amethyst.commons.llamagarden.LlamaGardenTemplates
import com.vitorpamplona.amethyst.commons.llamagarden.TorrentSubmissionForm
import com.vitorpamplona.quartz.llamagarden.curation.LlamaGardenCuration
import com.vitorpamplona.quartz.llamagarden.modelRequest.ModelRequestEvent
import com.vitorpamplona.quartz.llamagarden.modelRequest.tags.RequestTypeTag
import com.vitorpamplona.quartz.llamagarden.torrent.ModelTorrentEvent
import com.vitorpamplona.quartz.llamagarden.torrent.tags.FileClassTag
import com.vitorpamplona.quartz.llamagarden.torrent.tags.HfMatchTag
import com.vitorpamplona.quartz.llamagarden.torrent.tags.ModelKindTag
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent

/** `amy llamagarden …`: llama.garden's model torrents, with the events of commons' [LlamaGardenTemplates]. */
object LlamaGardenCommands {
    private val REQUEST_TYPES = listOf(RequestTypeTag.ALL, RequestTypeTag.BASE, RequestTypeTag.QUANT)
    private val FILE_CLASSES = listOf(FileClassTag.BASE, FileClassTag.FINE_TUNE, FileClassTag.QUANT)
    private val MODEL_KINDS = listOf(ModelKindTag.BASE, ModelKindTag.FINE_TUNE)
    private val HF_MATCHES = listOf(HfMatchTag.YES, HfMatchTag.NO, HfMatchTag.UNKNOWN)

    val USAGE: String =
        """
        |llama.garden (AI model torrents, kinds 30099/30102/30103):
        |  llamagarden list [--limit N] [--all]        the model torrents in the catalog (--all: also the
        |        [--search TEXT]                         ones waiting for a curator, and the rejected)
        |  llamagarden requests [--limit N]            the models people asked for
        |  llamagarden request-model NAME              ask for a model (replaces your earlier request)
        |        [--link URL,…] [--vram GB]
        |        [--type ${REQUEST_TYPES.joinToString("|")}]
        |  llamagarden add-torrent TORRENT-URL         list an uploaded .torrent; it shows once a curator
        |        --name NAME [--size-gb N] [--lab L]     approves it
        |        [--hf URL] [--hf-match yes|no|unknown]
        |        [--class base|fine-tune|quant]
        |        [--model-kind base|fine-tune]
        |        [--quant TYPE] [--tool NAME]
        |  llamagarden request-seeders LISTING         say that a torrent has no seeders
        |  llamagarden approve|reject LISTING          a curator's verdict on a listing
        |All take [--relay URL[,URL…]]. Requests and listings are mined to ${LlamaGardenDefaults.POW_BITS} bits, as the site's are.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "llamagarden",
            tail,
            "llamagarden <list|requests|request-model|add-torrent|request-seeders|approve|reject> …",
            help = USAGE,
            routes =
                mapOf(
                    "list" to { rest -> list(dataDir, rest) },
                    "requests" to { rest -> requests(dataDir, rest) },
                    "request-model" to { rest -> requestModel(dataDir, rest) },
                    "add-torrent" to { rest -> addTorrent(dataDir, rest) },
                    "request-seeders" to { rest -> onListing(dataDir, rest, null) },
                    "approve" to { rest -> onListing(dataDir, rest, true) },
                    "reject" to { rest -> onListing(dataDir, rest, false) },
                ),
        )

    /** The site writes "fine tune"; a flag is easier without the space. */
    private fun choice(
        args: Args,
        name: String,
        allowed: List<String>,
        default: String,
    ): String {
        val raw = args.flag(name) ?: return default
        return requireNotNull(allowed.firstOrNull { it == raw.lowercase().replace('-', ' ') }) { "--$name expects ${allowed.joinToString("|") { it.replace(' ', '-') }}, got '$raw'" }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val limit = args.wholeInt("limit", 1) ?: 100
        val everything = args.bool("all")
        val search = args.flag("search")?.trim()?.lowercase()
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val curators = LlamaGardenDefaults.CURATORS.toList()
            val torrents = Filter(kinds = listOf(ModelTorrentEvent.KIND), limit = LISTINGS_READ)
            val labels = Filter(kinds = listOf(LabelEvent.KIND), authors = curators, tags = mapOf("L" to listOf(LlamaGardenCuration.NAMESPACE)))
            ctx.drain(RawEventSupport.queryTargets(ctx, args).associateWith { listOf(torrents, labels) })
            val verdicts = ctx.store.query<Event>(labels).filterIsInstance<LabelEvent>()
            val listings =
                ctx.store
                    .query<Event>(torrents)
                    .filterIsInstance<ModelTorrentEvent>()
                    .filter { it.title() != null }
                    .map { it to LlamaGardenListingState.of(it, verdicts) }
                    .filter { (listing, state) -> (everything || state.inCatalog) && (search == null || listing.indexableContent().lowercase().contains(search)) }
                    .sortedByDescending { (listing, _) -> listing.createdAt }
                    .take(limit)
            Output.emit(mapOf("count" to listings.size, "listings" to listings.map { (listing, state) -> describe(listing) + mapOf("state" to state.name.lowercase()) }))
            0
        }
    }

    private suspend fun requests(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val limit = args.wholeInt("limit", 1) ?: 100
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val filter = Filter(kinds = listOf(ModelRequestEvent.KIND), limit = limit)
            val requests = ActionSupport.collect<Event>(ctx, args, filter).filterIsInstance<ModelRequestEvent>().sortedByDescending { it.createdAt }
            Output.emit(
                mapOf(
                    "count" to requests.size,
                    "requests" to
                        requests.map {
                            mapOf("event_id" to it.id, "pubkey" to it.pubKey, "name" to it.name(), "type" to it.requestType(), "vram_gb" to it.vramGb(), "links" to it.links(), "created_at" to it.createdAt)
                        },
                ),
            )
            0
        }
    }

    private suspend fun requestModel(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val name = args.positional(0, "name").trim()
        require(name.isNotEmpty()) { "NAME is empty" }
        val links = args.commaListOrNull("link").orEmpty()
        val type = choice(args, "type", REQUEST_TYPES, RequestTypeTag.ALL)
        val vram = args.wholeInt("vram", 1)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            sendMined(ctx, LlamaGardenTemplates.modelRequest(ctx.identity.pubKeyHex, name, links, type, vram), relays) { mapOf("name" to name, "type" to type) }
        }
    }

    private suspend fun addTorrent(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val form =
            TorrentSubmissionForm(
                torrentUrl = args.positional(0, "torrent-url"),
                name = args.requireFlag("name"),
                sizeGb = args.decimal("size-gb")?.toString().orEmpty(),
                torrentTool = args.flag("tool").orEmpty(),
                huggingFaceUrl = args.flag("hf").orEmpty(),
                lab = args.flag("lab").orEmpty(),
                fileClass = choice(args, "class", FILE_CLASSES, FileClassTag.NOT_SAID),
                modelKind = choice(args, "model-kind", MODEL_KINDS, ModelKindTag.NOT_SAID),
                quantType = args.flag("quant").orEmpty(),
                hfMatch = choice(args, "hf-match", HF_MATCHES, HfMatchTag.YES),
            )
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        require(form.isPublishable) { "a listing needs a --name and an http(s) URL of the .torrent file" }
        require(form.isQuant || (form.quantType.isEmpty() && form.modelKind == ModelKindTag.NOT_SAID)) { "--quant and --model-kind go with --class quant" }
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            sendMined(ctx, form.template(ctx.identity.pubKeyHex), relays) { mapOf("name" to form.name.trim(), "state" to "pending") }
        }
    }

    /** [approve]: a verdict; null: a request for seeders. */
    private suspend fun onListing(
        dataDir: DataDir,
        rest: Array<String>,
        approve: Boolean?,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "listing")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val listing = ActionSupport.event(ctx, args, ref) as? ModelTorrentEvent ?: return@use Output.error("not_found", "no llama.garden listing $ref")
            val bundle = ActionSupport.hinted(ctx, listing)
            val fields = mapOf("listing" to listing.id, "name" to listing.title())
            if (approve == null) return@use sendMined(ctx, LlamaGardenTemplates.seederRequest(bundle, ctx.identity.pubKeyHex), relays) { fields }
            if (!LlamaGardenDefaults.isCurator(ctx.identity.pubKeyHex)) System.err.println("[llamagarden] this account is not one of the site's curators, so the catalog ignores its verdict")
            ActionSupport.broadcastLikeTheApp(ctx, LlamaGardenTemplates.verdict(bundle, approve), relays, { fields + mapOf("verdict" to if (approve) "approve" else "reject") })
        }
    }

    /** Mines [template] as the site does, signs it and sends it as [ActionSupport.broadcastLikeTheApp] does. */
    private suspend fun sendMined(
        ctx: Context,
        template: EventTemplate<out Event>,
        relays: Set<NormalizedRelayUrl>,
        fields: () -> Map<String, Any?>,
    ): Int {
        val signer = NotePostFlags.powSigner(ctx.signer, NotePostFlags.Pow(LlamaGardenDefaults.POW_BITS, null), template.kind)
        val signed: Event = signer.sign(template)
        val targets = ActionSupport.relaysLikeTheApp(ctx, signed) + relays
        if (targets.isEmpty()) return RawEventSupport.noRelays()
        return RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind) + fields())
    }

    private fun describe(listing: ModelTorrentEvent): Map<String, Any?> =
        mapOf(
            "event_id" to listing.id,
            "address" to listing.address().toValue(),
            "pubkey" to listing.pubKey,
            "name" to listing.title(),
            "lab" to listing.lab(),
            "class" to listing.fileClass(),
            "model_kind" to listing.effectiveModelKind(),
            "quant" to listing.quantType(),
            "size" to listing.totalSize(),
            "info_hash" to listing.infoHash(),
            "magnet" to listing.magnetLink(),
            "torrent_urls" to listing.torrentFileUrls(),
            "hugging_face" to listing.huggingFaceUrl(),
            "created_at" to listing.createdAt,
        )

    /** The catalog is a few hundred listings, and the filter for approved ones runs here. */
    private const val LISTINGS_READ = 1_000
}
