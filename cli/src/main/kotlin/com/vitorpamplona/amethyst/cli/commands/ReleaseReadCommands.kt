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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.relayClient.softwareapps.ZAPSTORE_APP_RELAY
import com.vitorpamplona.amethyst.commons.relayClient.softwareapps.makeSoftwareAppsFilter
import com.vitorpamplona.amethyst.commons.softwareapps.SoftwareAppTexts
import com.vitorpamplona.amethyst.commons.softwareapps.SoftwareAssetDownloads
import com.vitorpamplona.amethyst.commons.softwareapps.SoftwarePlatforms
import com.vitorpamplona.amethyst.commons.softwareapps.SoftwareReleases
import com.vitorpamplona.amethyst.commons.util.devicePlatformIds
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.SoftwareAssetEvent
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip51Lists.releaseArtifactSet.ReleaseArtifactSetEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * `amy releases apps|list|latest|download`: the apps people publish on Nostr (NIP-82), read as the
 * Apps screens read them. [SoftwareReleases] decides which releases are an app's own (a stranger's
 * release naming the app is left out) and which is current; [SoftwareAssetDownloads] picks the file
 * for this machine. A download is kept only when its SHA-256 is the one the asset was signed with.
 */
object ReleaseReadCommands {
    suspend fun apps(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val scope = ListScope.parse(args, default = ListScope.Kind.GLOBAL, places = false)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val catalogs = scope.relays.ifEmpty { catalogRelays(ctx) }
            val found = scope.load(ctx) { makeSoftwareAppsFilter(it, null, catalogRelays = catalogs) }
            val rows =
                found
                    .addressables(listOf(SoftwareApplicationEvent.KIND))
                    .mapNotNull { it.event as? SoftwareApplicationEvent }
                    .sortedWith(compareByDescending<SoftwareApplicationEvent> { it.createdAt }.thenBy { it.id })
                    .take(scope.limit)
            Output.emit(found.fields() + mapOf("count" to rows.size, "apps" to rows.map(::appRow)))
            0
        }
    }

    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val appRef = args.positional(0, "APP")
        val limit = args.intFlag("limit", 50)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        require(limit > 0) { "--limit must be > 0" }
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val app = app(ctx, args, appRef, relays)
            val releases = releases(ctx, args, app, relays)
            val latest = SoftwareReleases.latest(releases)
            Output.emit(
                mapOf(
                    "app" to appRow(app),
                    "latest_version" to latest?.version(),
                    "count" to releases.size.coerceAtMost(limit),
                    "releases" to releases.take(limit).map { releaseRow(it) + mapOf("latest" to (it === latest)) },
                ),
            )
            0
        }
    }

    suspend fun latest(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val appRef = args.positional(0, "APP")
        val version = args.flag("version")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val app = app(ctx, args, appRef, relays)
            val release = pick(releases(ctx, args, app, relays), version)
            val assets = assets(ctx, args, release, relays)
            val groups = SoftwareAssetDownloads.group(assets, devicePlatformIds())
            Output.emit(
                mapOf(
                    "app" to appRow(app),
                    "release" to releaseRow(release) + mapOf("notes" to release.releaseNotes()),
                    "for_this_device" to groups.forThisDevice?.id,
                    "assets" to assets.map(::assetRow),
                    "missing_assets" to release.assets().map { it.eventId } - assets.mapTo(HashSet()) { it.id },
                ),
            )
            0
        }
    }

    suspend fun download(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val appRef = args.positional(0, "APP")
        val version = args.flag("version")
        val wanted = args.flag("asset")
        val out = args.flag("out")?.let(::File)
        val overwrite = args.bool("force")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        if (out != null && out.isFile && !overwrite) return Output.error("exists", "$out exists; pass --force to replace it")
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val app = app(ctx, args, appRef, relays)
            val release = pick(releases(ctx, args, app, relays), version)
            val assets = assets(ctx, args, release, relays)
            val asset =
                if (wanted == null) {
                    SoftwareAssetDownloads.group(assets, devicePlatformIds()).forThisDevice
                        ?: return@use Output.error("not_found", "no file of ${release.version()} runs on this machine; name one with --asset: ${names(assets)}")
                } else {
                    val matching = assets.filter { it.id == wanted || it.filename() == wanted || wanted in it.platforms() }
                    matching.singleOrNull()
                        ?: return@use Output.error(if (matching.isEmpty()) "not_found" else "ambiguous", "--asset $wanted names ${matching.size} files of ${release.version()}; there are: ${names(assets)}")
                }
            val url = SoftwareAssetDownloads.url(asset) ?: return@use Output.error("no_url", "the asset ${asset.id} has no download link")
            val hash = asset.hash()?.lowercase() ?: return@use Output.error("no_hash", "the asset ${asset.id} is not signed with a hash, so the file can't be checked")

            // The file name is the publisher's: only its last part is used.
            val name =
                asset
                    .filename()
                    ?.substringAfterLast('/')
                    ?.substringAfterLast('\\')
                    ?.takeIf { it.isNotBlank() && it != "." && it != ".." }
            val fallback = "${app.appId().replace('/', '_')}-${release.version()?.replace('/', '_')}" + SoftwareAssetDownloads.extension(asset)?.let { ".$it" }.orEmpty()
            val target = if (out == null || out.isDirectory) File(out ?: File("."), name ?: fallback) else out
            if (target.exists() && !overwrite) return@use Output.error("exists", "$target exists; pass --force to replace it")

            // A name of its own: a `.part` beside it can be another program's.
            val part =
                try {
                    File.createTempFile("amy-", ".part", target.absoluteFile.parentFile)
                } catch (e: IOException) {
                    return@use Output.error("download_failed", "could not write to ${target.absoluteFile.parentFile}: ${e.message}")
                }
            try {
                val got = fetchTo(ctx, url, part, asset.sizeInBytes()?.toLong())
                if (got.sha256 != hash) {
                    return@use Output.error("hash_mismatch", "the file at $url is not the signed one: expected $hash, got ${got.sha256}", extra = mapOf("url" to url))
                }
                if (target.exists() && !target.delete()) throw IOException("could not replace $target")
                if (!part.renameTo(target)) throw IOException("could not write $target")
                Output.emit(
                    mapOf(
                        "app" to app.appId(),
                        "version" to release.version(),
                        "asset" to assetRow(asset),
                        "url" to url,
                        "sha256" to got.sha256,
                        "size_bytes" to got.size,
                        "saved_to" to target.path,
                    ),
                )
                0
            } catch (e: IOException) {
                Output.error("download_failed", "$url: ${e.message}")
            } finally {
                if (part.exists() && !part.delete()) System.err.println("[amy] could not delete $part")
            }
        }
    }

    private class Fetched(
        val sha256: String,
        val size: Long,
    )

    /** Downloads [url] into [file], stopping past [signedSize]: the hash is only known to be wrong at the end, and a server could fill the disk first. */
    private suspend fun fetchTo(
        ctx: Context,
        url: String,
        file: File,
        signedSize: Long?,
    ): Fetched =
        withContext(Dispatchers.IO) {
            val request =
                try {
                    Request.Builder().url(url).build()
                } catch (e: IllegalArgumentException) {
                    throw IOException("not a web address", e)
                }
            ctx.okhttp.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val digest = MessageDigest.getInstance("SHA-256")
                var size = 0L
                response.body.byteStream().use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (signedSize != null && size + read > signedSize) throw IOException("the server sent more than the signed $signedSize bytes, so it is not the signed file")
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            size += read
                        }
                    }
                }
                Fetched(digest.digest().toHexKey(), size)
            }
        }

    private fun names(assets: List<SoftwareAssetEvent>) = assets.joinToString { it.filename() ?: it.platforms().firstOrNull() ?: it.id }.ifEmpty { "none" }

    /** Zapstore's relay, unless `AMY_BOOTSTRAP_RELAYS` replaces the stock relays. */
    private suspend fun catalogRelays(ctx: Context): Set<NormalizedRelayUrl> = if (System.getenv(Context.BOOTSTRAP_ENV).isNullOrBlank()) setOf(ZAPSTORE_APP_RELAY) else ctx.bootstrapRelays()

    private suspend fun app(
        ctx: Context,
        args: Args,
        ref: String,
        relays: Set<NormalizedRelayUrl>,
    ): SoftwareApplicationEvent {
        val address = ActionSupport.address(ref)?.address
        require(address != null && address.kind == SoftwareApplicationEvent.KIND) { "APP is an app's naddr1… or ${SoftwareApplicationEvent.KIND}:pubkey:id; got $ref" }
        val filter = Filter(kinds = listOf(address.kind), authors = listOf(address.pubKeyHex), tags = mapOf("d" to listOf(address.dTag)), limit = 1)
        return ActionSupport.collect<SoftwareApplicationEvent>(ctx, args, filter, relays + writeRelays(ctx, address.pubKeyHex) + catalogRelays(ctx)).maxByOrNull { it.createdAt }
            ?: throw CliFailure("not_found", "no app $ref")
    }

    private suspend fun writeRelays(
        ctx: Context,
        pubKey: String,
    ): Set<NormalizedRelayUrl> =
        ctx
            .relaysOf(pubKey)
            ?.allWriteRelaysNorm()
            .orEmpty()
            .toSet()

    /** [app]'s own releases, newest version first. */
    private suspend fun releases(
        ctx: Context,
        args: Args,
        app: SoftwareApplicationEvent,
        relays: Set<NormalizedRelayUrl>,
    ): List<ReleaseArtifactSetEvent> {
        val matcher = SoftwareReleases.ReleaseMatcher(app)
        val found =
            ActionSupport
                .collect<ReleaseArtifactSetEvent>(ctx, args, SoftwareReleases.filter(app), relays + writeRelays(ctx, app.pubKey) + catalogRelays(ctx))
                .filter { matcher.matches(it) }
                .groupBy { it.address() }
                .map { (_, versions) -> versions.maxBy { it.createdAt } }
        return SoftwareReleases.sorted(found)
    }

    private fun pick(
        releases: List<ReleaseArtifactSetEvent>,
        version: String?,
    ): ReleaseArtifactSetEvent {
        if (version == null) return SoftwareReleases.latest(releases) ?: throw CliFailure("not_found", "the app has no releases")
        val plain = version.removePrefix("v")
        return releases.firstOrNull { it.version()?.removePrefix("v") == plain } ?: throw CliFailure("not_found", "no release $version; there are: ${releases.mapNotNull { it.version() }.joinToString().ifEmpty { "none" }}")
    }

    private suspend fun assets(
        ctx: Context,
        args: Args,
        release: ReleaseArtifactSetEvent,
        relays: Set<NormalizedRelayUrl>,
    ): List<SoftwareAssetEvent> {
        val ids = release.assets()
        if (ids.isEmpty()) return emptyList()
        val hints = ids.mapNotNullTo(HashSet()) { it.relay }
        val found =
            ActionSupport
                .collect<SoftwareAssetEvent>(ctx, args, Filter(ids = ids.map { it.eventId }), relays + hints + writeRelays(ctx, release.pubKey) + catalogRelays(ctx))
                .associateBy { it.id }
        return ids.mapNotNull { found[it.eventId] }.distinctBy { it.id }
    }

    private fun appRow(app: SoftwareApplicationEvent): Map<String, Any?> =
        mapOf(
            "app_id" to app.appId(),
            "address" to app.addressTag(),
            "naddr" to ActionSupport.naddr(app),
            "publisher" to app.pubKey,
            "name" to app.name(),
            "summary" to app.summary(),
            "website" to SoftwareAppTexts.website(app),
            "repository" to app.repository(),
            "license" to app.license(),
            "platforms" to app.platforms(),
            "topics" to app.topics(),
            "updated_at" to app.createdAt,
        )

    private fun releaseRow(release: ReleaseArtifactSetEvent): Map<String, Any?> =
        mapOf(
            "version" to release.version(),
            "channel" to (release.channel() ?: "main"),
            "event_id" to release.id,
            "naddr" to ActionSupport.naddr(release),
            "signer" to release.pubKey,
            "platforms" to release.platforms(),
            "asset_ids" to release.assets().map { it.eventId },
            "commit" to release.commit(),
            "created_at" to release.createdAt,
        )

    private fun assetRow(asset: SoftwareAssetEvent): Map<String, Any?> =
        mapOf(
            "event_id" to asset.id,
            "filename" to asset.filename(),
            "os" to SoftwarePlatforms.osesOf(asset).map { it.name.lowercase() },
            "platforms" to asset.platforms(),
            "mime_type" to asset.mimeType(),
            "variant" to asset.variant(),
            "version" to asset.version(),
            "size_bytes" to asset.sizeInBytes(),
            "sha256" to asset.hash(),
            "url" to SoftwareAssetDownloads.url(asset),
        )
}
