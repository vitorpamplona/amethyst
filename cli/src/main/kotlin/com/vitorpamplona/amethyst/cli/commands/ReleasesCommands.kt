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
import com.vitorpamplona.amethyst.commons.appupdate.AndroidRelease
import com.vitorpamplona.amethyst.commons.appupdate.AndroidReleaseEvents
import com.vitorpamplona.amethyst.commons.appupdate.DesktopRelease
import com.vitorpamplona.amethyst.commons.appupdate.FlatpakRelease
import com.vitorpamplona.amethyst.commons.appupdate.ReleaseBundles
import com.vitorpamplona.amethyst.commons.appupdate.ReleaseFilesException
import com.vitorpamplona.amethyst.commons.appupdate.SignedRelease
import com.vitorpamplona.amethyst.commons.appupdate.ZapstoreConfig
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayReadFailure
import com.vitorpamplona.amethyst.commons.relayClient.softwareapps.ZAPSTORE_APP_RELAY
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.nodes.Tag
import org.yaml.snakeyaml.representer.Representer
import org.yaml.snakeyaml.resolver.Resolver
import java.io.File
import java.util.regex.Pattern

/**
 * `amy releases publish` — announce a release on Nostr (NIP-82), signed with Amethyst's key:
 * the desktop files for the desktop app's updater, the APKs for Zapstore as zsp
 * (https://github.com/zapstore/zsp) did, and the Flatpak bundles for Orchard
 * (https://github.com/Letdown2491/orchard). Run after the GitHub Release assets exist
 * (RELEASE_OPS.md § Nostr releases).
 *
 * Thin assembly: file naming, APK and bundle checks, event shapes and Blossom mirroring
 * are commons' `appupdate` ([ReleaseBundles]); this reads the flags and `zapstore.yaml`, and
 * publishes.
 */
object ReleasesCommands {
    val USAGE: String =
        """
        |Releases (NIP-82: the desktop app's updater, Zapstore and Orchard):
        |  releases apps [SCOPE] [--limit N]             apps published on Nostr, newest first. SCOPE:
        |                                                --global (default), --mine, --following,
        |                                                --author USER or --hashtag T
        |  releases list APP [--limit N]                 an app's releases, highest version first; only
        |                                                those its publisher, or someone it credits,
        |                                                signed. APP: naddr1… or 32267:pubkey:id
        |  releases latest APP [--version V]             the current release, its notes and files
        |  releases download APP [--version V]           the file for this machine, or the one --asset
        |    [--asset ID|FILENAME|PLATFORM]              names; refused when its SHA-256 is not the
        |    [--out FILE|DIR] [--force]                  signed one. --force replaces an existing file
        |  releases publish DIR --version X.Y.Z          sign and publish the release of every app
        |        [--only desktop|android|flatpak]        whose files are in DIR: one kind:3063 asset
        |        [--notes-file F] [--listing]            per file and the kind:30063 release naming
        |        [--zapstore-yaml F] [--blossom URL]     them (--listing adds the kind:32267 app).
        |        [--android-flavor googleplay|fdroid]    Desktop: the amethyst-desktop-* files, under
        |        [--android-abis A[,A]|all]              com.vitorpamplona.amethyst.desktop. Android:
        |        [--url-base URL] [--relay URL[,URL]]    the APKs of one flavor (googleplay) and ABI
        |        [--dry-run] [--any-key]                 list (arm64-v8a), checked with apksig and
        |                                                tagged as zsp does (version_code, SDKs,
        |                                                apk_certificate_hash, supported_nip from
        |                                                --zapstore-yaml, default ./zapstore.yaml).
        |                                                --blossom mirrors the APKs (and the listing's
        |                                                icon and screenshots) there, as zsp does with
        |                                                https://cdn.zapstore.dev. Flatpak: the
        |                                                linux-*.flatpak bundles, header-checked, under
        |                                                com.vitorpamplona.amethyst.Amethyst, for
        |                                                Orchard 0.2+. URLs default to the GitHub
        |                                                Release of vX.Y.Z; relays to the signer's
        |                                                NIP-65 write relays plus the one each store
        |                                                reads (--relay replaces both).
        |                                                --dry-run signs and prints, uploading
        |                                                nothing. Refuses a key other than Amethyst's
        |                                                unless --any-key.
        |        [--new-listing]                         --listing updates the published app event:
        |                                                co-publishers, zap splits and older platforms
        |                                                stay, and nothing is sent when nothing changes.
        |                                                It is read from the relays first; when none is
        |                                                found and some relay didn't answer, publishing
        |                                                needs --new-listing (this app has none yet).
        |        [--min-checked-sdk N]                   check the APK signatures from Android SDK N up,
        |                                                for one that declares no min SDK.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "releases",
            tail,
            "releases <apps|list|latest|download|publish>",
            mapOf(
                "apps" to { ReleaseReadCommands.apps(dataDir, it) },
                "list" to { ReleaseReadCommands.list(dataDir, it) },
                "latest" to { ReleaseReadCommands.latest(dataDir, it) },
                "download" to { ReleaseReadCommands.download(dataDir, it) },
                "publish" to { publish(dataDir, it) },
            ),
            USAGE,
        )

    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val dir = File(args.positional(0, "DIR"))
        val version = args.requireFlag("version").removePrefix("v")
        val only = args.flag("only")
        val notesFile = args.flag("notes-file")?.let(::File)
        val withListing = args.bool("listing")
        val yaml = File(args.flag("zapstore-yaml") ?: "zapstore.yaml")
        val blossom = BlossomArgs.server(args, "blossom")?.trimEnd('/')
        val flavorName = args.flag("android-flavor") ?: AndroidRelease.Flavor.GOOGLE_PLAY.fileTag
        val abisFlag = args.listFlag("android-abis").ifEmpty { listOf("arm64-v8a") }
        val urlBase = args.flag("url-base")
        val relayOverride =
            RawEventSupport.relayFlag(args).map { it.url }.ifEmpty { null }
        val dryRun = args.bool("dry-run")
        val anyKey = args.bool("any-key")
        val newListing = args.bool("new-listing")
        val minCheckedSdk = args.intFlagOrNull("min-checked-sdk", min = 1)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        if (!dir.isDirectory) return Output.error("bad_args", "not a directory: $dir")
        if (only != null && only !in APPS) return Output.error("bad_args", "--only takes ${APPS.joinToString(", ")}")
        val flavor = AndroidRelease.Flavor.parse(flavorName) ?: return Output.error("bad_args", "--android-flavor takes googleplay or fdroid")
        val abis = if (abisFlag == listOf("all")) AndroidRelease.ABIS else abisFlag
        abis.firstOrNull { it !in AndroidRelease.ABIS }?.let { return Output.error("bad_args", "unknown ABI $it (expected ${AndroidRelease.ABIS.joinToString(",")})") }
        if (notesFile != null && !notesFile.isFile) return Output.error("bad_args", "no notes file at $notesFile")
        val notes = notesFile?.readText() ?: ""

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signer = ctx.signer
            if (signer.pubKey != DesktopRelease.PUBLISHER && !anyKey) {
                return Output.error("wrong_key", "releases must be signed by ${DesktopRelease.PUBLISHER}; this account is ${signer.pubKey} (pass --any-key to sign anyway)")
            }

            // The signer's outbox plus the relays each app's reader needs; --relay replaces both.
            // Looked up once, fresh (a stored list may be stale), and only when an app has files
            // to sign, so a wrong DIR fails at once. Write relays as readers filter them
            // (dialableWriteRelays), so what is published is what they ask.
            var outbox: List<String>? = null

            suspend fun relaysFor(appRelays: List<String>): List<String> {
                relayOverride?.let { return it }
                val writeRelays =
                    outbox ?: run {
                        if (!ctx.refreshOwnRelayList()) throw OutboxUnavailable("no_relay_served", "no relay answered for the kind:10002 of ${signer.pubKey}; retry or pass --relay")
                        val found = ctx.relaysOf(signer.pubKey)?.dialableWriteRelays()?.map { it.url }
                        if (found.isNullOrEmpty()) throw OutboxUnavailable("no_relays", "no NIP-65 write relays (kind:10002) for ${signer.pubKey}; publish a relay list or pass --relay")
                        found.also { outbox = it }
                    }
                return (writeRelays + appRelays.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it)?.url }).distinct()
            }

            suspend fun publishedListing(
                appId: String,
                targets: List<String>,
            ): SoftwareApplicationEvent? = if (withListing) readListing(ctx, appId, targets, newListing) else null

            val releases = mutableListOf<SignedRelease>()
            try {
                if (only == null || only == "desktop") {
                    val assets = ReleaseBundles.desktopAssets(dir, version, urlBase)
                    if (assets.isNotEmpty()) {
                        val relays = relaysFor(DesktopRelease.RELAYS)
                        releases += ReleaseBundles.signDesktop(signer, version, notes, assets, relays, withListing, publishedListing(DesktopRelease.APP_ID, relays))
                    }
                }
                if (only == null || only == "android") {
                    val apks = ReleaseBundles.androidApks(dir, version, flavor, abis, urlBase, minCheckedSdk)
                    if (apks.isNotEmpty()) {
                        if (withListing && !yaml.isFile) return Output.error("bad_args", "--listing for the APK needs --zapstore-yaml (no $yaml)")
                        // Read before anything is uploaded to Blossom.
                        val config =
                            if (yaml.isFile) {
                                try {
                                    ZapstoreConfig.fromMap(readYaml(yaml))
                                } catch (e: YAMLException) {
                                    return Output.error("bad_args", "$yaml is not valid YAML: ${e.message}")
                                }
                            } else {
                                ZapstoreConfig()
                            }
                        if (withListing) config.repository?.let { AndroidReleaseEvents.repositoryOnNostr(it) }
                        val androidRelays = relaysFor(AndroidRelease.RELAYS)
                        val published = publishedListing(AndroidRelease.APP_ID, androidRelays)
                        val mirrored =
                            apks.map { (file, apk) ->
                                if (blossom == null) apk else apk.copy(urls = apk.urls + ReleaseBundles.mirrorToBlossom(file, AndroidRelease.APK_MIME_TYPE, blossom, signer, ctx.blossom, dryRun = dryRun, sha256 = apk.sha256))
                            }
                        val media =
                            if (withListing) {
                                ReleaseBundles.listingMedia(config, yaml.absoluteFile.parentFile, blossom, signer, ctx.blossom, dryRun)
                            } else {
                                null
                            }
                        releases += ReleaseBundles.signAndroid(signer, version, notes, mirrored, config.supportedNips, androidRelays, media, config, published)
                    }
                }
                if (only == null || only == "flatpak") {
                    val bundles = ReleaseBundles.flatpakBundles(dir, version, urlBase)
                    if (bundles.isNotEmpty()) {
                        val relays = relaysFor(FlatpakRelease.RELAYS)
                        releases += ReleaseBundles.signFlatpak(signer, version, notes, bundles, relays, withListing, publishedListing(FlatpakRelease.APP_ID, relays))
                    }
                }
            } catch (e: ReleaseFilesException) {
                return Output.error("bad_release_files", e.message ?: "bad release files")
            } catch (e: OutboxUnavailable) {
                return Output.error(e.code, e.message ?: e.code)
            } catch (e: ListingUnreadable) {
                return Output.error("listing_unreadable", e.message.orEmpty(), mapOf("app_id" to e.appId, "relay_errors" to e.failures))
            }
            if (releases.isEmpty()) return Output.error("bad_args", "no release files for $version in $dir")

            val published = mutableMapOf<String, MutableMap<String, List<String>>>()
            if (!dryRun) {
                for (release in releases) {
                    val relays = release.relays.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }.toSet()
                    val acks = published.getOrPut(release.appId) { mutableMapOf() }
                    for (event in release.events) {
                        val ack = ctx.publish(event, relays)
                        // A failure after other apps' events went out says which did, and which did not.
                        RawEventSupport
                            .publishGuard(
                                ack,
                                event.id,
                                extra =
                                    mapOf(
                                        "app_id" to release.appId,
                                        "published" to published.filterValues { it.isNotEmpty() },
                                        "not_published" to releases.filter { it.appId !in published.keys || it.appId == release.appId }.map { it.appId },
                                    ),
                            )?.let { return it }
                        acks[event.id] = ack.filterValues { it.accepted }.keys.map { it.url }
                    }
                }
            }

            Output.emit(
                mapOf(
                    "version" to version,
                    "dry_run" to dryRun,
                    "apps" to
                        releases.map { r ->
                            mapOf(
                                "app_id" to r.appId,
                                "release_id" to r.release.id,
                                "channel" to r.release.channel(),
                                "listing_id" to r.listing?.id,
                                "listing_unchanged" to r.listingUnchanged,
                                "assets" to r.files,
                                "relays" to r.relays,
                                "published_to" to published[r.appId],
                                "events" to if (dryRun) r.events.map { it.toJson() } else null,
                            )
                        },
                ),
            )
            return 0
        }
    }

    /**
     * [appId]'s listing as the relays hold it now, never the local copy: from where it is about to go,
     * the signer's own relays and Zapstore's. Null when there is none, which only a full set of answers
     * can say: a relay that is down may hold the one a new listing would replace.
     */
    private suspend fun readListing(
        ctx: Context,
        appId: String,
        targets: List<String>,
        newListing: Boolean,
    ): SoftwareApplicationEvent? {
        val outbox = ctx.relaysOf(ctx.signer.pubKey)?.dialableWriteRelays().orEmpty()
        val relays = targets.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }.toSet() + outbox + ZAPSTORE_APP_RELAY
        val filter = Filter(kinds = listOf(SoftwareApplicationEvent.KIND), authors = listOf(ctx.signer.pubKey), tags = mapOf("d" to listOf(appId)), limit = 1)
        val result = ctx.drainResult(relays.associateWith { listOf(filter) })
        val newest =
            result.events
                .map { it.second }
                .filterIsInstance<SoftwareApplicationEvent>()
                .filter { filter.match(it) }
                .maxByOrNull { it.createdAt }
        val failures = relays.mapNotNull { relay -> RelayReadFailure.of(result, relay)?.let { relay.url to "${it.reason.code}: ${it.message}" } }.toMap()
        if (newest == null && failures.isNotEmpty() && !newListing) throw ListingUnreadable(appId, failures)
        if (newest != null && failures.isNotEmpty()) Output.warn("$appId: updating the newest listing found; no answer from ${failures.keys.joinToString(", ")}")
        return newest
    }

    private class ListingUnreadable(
        val appId: String,
        val failures: Map<String, String>,
    ) : Exception("no listing of $appId found, and not every relay answered: publishing one now could replace it. Retry, or pass --new-listing if there is none")

    private val APPS = listOf("desktop", "android", "flatpak")

    /** The signer's outbox could not be found, so there is nowhere sure to publish. */
    private class OutboxUnavailable(
        val code: String,
        message: String,
    ) : Exception(message)

    @Suppress("UNCHECKED_CAST")
    private fun readYaml(file: File): Map<String, Any?> =
        yamlLoader().load<Any?>(file.readText()) as? Map<String, Any?>
            ?: throw YAMLException("the top level is not a mapping")

    /**
     * SnakeYAML's safe loader, minus its timestamp type: a date-like value (`2024-01-01`) stays the
     * text it was written as, which is what Jackson's YAML reader gave and what [ZapstoreConfig]
     * reads.
     */
    private fun yamlLoader(): Yaml {
        val loader = LoaderOptions()
        val dumper = DumperOptions()
        return Yaml(SafeConstructor(loader), Representer(dumper), dumper, loader, NoTimestampResolver())
    }

    private class NoTimestampResolver : Resolver() {
        override fun addImplicitResolver(
            tag: Tag,
            regexp: Pattern,
            first: String?,
            limit: Int,
        ) {
            if (tag != Tag.TIMESTAMP) super.addImplicitResolver(tag, regexp, first, limit)
        }
    }
}
