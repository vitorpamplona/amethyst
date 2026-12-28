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
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.softwareapps.SoftwareAppMatch
import com.vitorpamplona.amethyst.commons.softwareapps.SoftwareCatalogQuery
import com.vitorpamplona.amethyst.commons.softwareapps.SoftwareRelease
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress

/**
 * `amy software <apps|releases>` — NIP-82 app catalogs, read-only (nak's `software`). Finding the
 * relays, the app behind a bare id and the releases that count is commons' [SoftwareCatalogQuery];
 * publishing Amethyst's own releases is `amy releases publish`.
 */
object SoftwareCommands {
    val USAGE: String =
        """
        |Software (NIP-82 apps and their downloads):
        |  software apps [USER|wss://RELAY]             apps someone published (default: you), or the
        |        [--author USER] [--limit N]            ones on a relay (--author narrows it), newest
        |        [--relay URL[,URL…]] [--timeout S]     first. --relay looks there too
        |  software releases NADDR|APP-ID…|-            an app's releases, highest version first, with
        |        [--limit N] [--relay URL[,URL…]]       their files (url, sha256, platforms). Only those
        |        [--timeout S]                          signed by the app's publisher or someone it names.
        |                                               A bare app id several people publish is an error
        |                                               (ambiguous_app) that lists them
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "software",
            tail,
            "software <apps|releases>",
            mapOf(
                "apps" to { rest -> apps(dataDir, rest) },
                "releases" to { rest -> releases(dataDir, rest) },
            ),
            USAGE,
        )

    private suspend fun apps(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positionalOrNull(0)?.trim()
        val authorFlag = args.flag("author")
        val extra = RawEventSupport.relayFlag(args)
        val limit = args.intFlag("limit", 50, min = 1)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        val onRelay = target?.takeIf { it.startsWith("wss://", ignoreCase = true) || it.startsWith("ws://", ignoreCase = true) }?.let { RelayUrlNormalizer.normalizeOrNull(it) ?: throw BadArgs("not a relay url: $it") }
        if (onRelay == null && target != null && authorFlag != null) throw BadArgs("give the author once: '$target' or --author $authorFlag")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val who = authorFlag ?: target.takeIf { onRelay == null }
            if (who == null && onRelay == null && ctx.anonymous) throw BadArgs("whose apps? give a USER or a relay url (there is no account here)")
            val author = who?.let { UserHints.resolve(ctx, it) } ?: if (onRelay == null) UserHints(ctx.identity.pubKeyHex, emptySet()) else null
            val answers = RelayAnswers()
            val query = SoftwareCatalogQuery(NoteSupport.access(ctx, answers::heard, skipSilent = true), timeoutMs, extra)
            val relays = if (onRelay != null) setOf(onRelay) + extra else query.relaysOf(author!!.pubKey) + author.relays
            val found = query.apps(relays, author?.pubKey, limit)
            if (found.isEmpty()) answers.failure()?.let { return it }
            Output.emit(mapOf("author" to author?.pubKey, "relays" to relays.map { it.url }, "count" to found.size, "apps" to found.map { appJson(it, relays) }) + answers.warnings())
            return 0
        }
    }

    private suspend fun releases(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val extra = RawEventSupport.relayFlag(args)
        val limit = args.intFlag("limit", 20, min = 1)
        val timeoutMs = args.timeoutMs(8)
        val targets = InputReader.lines(args, "naddr or app id")
        args.rejectUnknown()
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            return forEachInput(targets) { target ->
                val answers = RelayAnswers()
                val query = SoftwareCatalogQuery(NoteSupport.access(ctx, answers::heard, skipSilent = true), timeoutMs, extra)
                checkTarget(target)
                when (val match = query.resolveApp(target)) {
                    is SoftwareAppMatch.NotFound -> {
                        answers.failure() ?: Output.error("not_found", "no app found for ${target.trim()}")
                    }

                    is SoftwareAppMatch.Ambiguous -> {
                        Output.error("ambiguous_app", "${match.apps.size} people publish an app called ${target.trim()}; give the naddr of one", mapOf("candidates" to match.apps.map { appJson(it, emptySet()) }))
                    }

                    is SoftwareAppMatch.Found -> {
                        val found = query.releases(match.app, match.relays, limit)
                        Output.emit(mapOf("app" to appJson(match.app, match.relays), "count" to found.size, "releases" to found.map(::releaseJson)) + answers.warnings())
                        0
                    }
                }
            }
        }
    }

    /** An address of something that isn't an app would only read as "not found". */
    private fun checkTarget(target: String) {
        val code = target.trim().removePrefix("nostr:")
        if (!code.startsWith("naddr1", ignoreCase = true)) return
        val address = NAddress.parse(code) ?: throw BadArgs("not a valid naddr: ${target.trim()}")
        if (address.kind != SoftwareApplicationEvent.KIND) throw BadArgs("not an app (kind ${SoftwareApplicationEvent.KIND}): ${target.trim()} is a kind ${address.kind}")
    }

    private fun appJson(
        app: SoftwareApplicationEvent,
        relays: Set<NormalizedRelayUrl>,
    ) = mapOf(
        "app_id" to app.appId(),
        "naddr" to NAddress.createOrNull(app.kind, app.pubKey, app.appId(), relays.take(2).toList()),
        "pubkey" to app.pubKey,
        "name" to app.name(),
        "summary" to app.summary(),
        "url" to app.url(),
        "repository" to (app.repository() ?: app.gitRepository()?.toTag()),
        "license" to app.license(),
        "platforms" to app.platforms(),
        "event_id" to app.id,
        "created_at" to app.createdAt,
    )

    private fun releaseJson(release: SoftwareRelease) =
        mapOf(
            "version" to release.event.version(),
            "channel" to release.event.channel(),
            "notes" to release.event.content,
            "event_id" to release.event.id,
            "pubkey" to release.event.pubKey,
            "created_at" to release.event.createdAt,
            "assets" to
                release.assets.map {
                    mapOf(
                        "event_id" to it.id,
                        "filename" to it.filename(),
                        "urls" to it.urls(),
                        "sha256" to it.hash(),
                        "size_bytes" to it.sizeInBytes(),
                        "mime_type" to it.mimeType(),
                        "platforms" to it.platforms(),
                        "version" to it.version(),
                        "version_code" to it.versionCode(),
                        "variant" to it.variant(),
                    )
                },
            "missing_assets" to release.missingAssets,
        )
}
