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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.kc_dev_app_id
import com.vitorpamplona.amethyst.commons.resources.kc_dev_asset_bundle_untitled
import com.vitorpamplona.amethyst.commons.resources.kc_dev_certificate
import com.vitorpamplona.amethyst.commons.resources.kc_dev_expired
import com.vitorpamplona.amethyst.commons.resources.kc_dev_expires
import com.vitorpamplona.amethyst.commons.resources.kc_dev_feed_authors
import com.vitorpamplona.amethyst.commons.resources.kc_dev_feed_subtitle
import com.vitorpamplona.amethyst.commons.resources.kc_dev_feed_untitled
import com.vitorpamplona.amethyst.commons.resources.kc_dev_files_count
import com.vitorpamplona.amethyst.commons.resources.kc_dev_identity_proof_subtitle
import com.vitorpamplona.amethyst.commons.resources.kc_dev_identity_proof_title
import com.vitorpamplona.amethyst.commons.resources.kc_dev_ipv4
import com.vitorpamplona.amethyst.commons.resources.kc_dev_ipv6
import com.vitorpamplona.amethyst.commons.resources.kc_dev_napplet_snapshot
import com.vitorpamplona.amethyst.commons.resources.kc_dev_nns_subtitle
import com.vitorpamplona.amethyst.commons.resources.kc_dev_permissions
import com.vitorpamplona.amethyst.commons.resources.kc_dev_reason
import com.vitorpamplona.amethyst.commons.resources.kc_dev_revoked
import com.vitorpamplona.amethyst.commons.resources.kc_dev_servers
import com.vitorpamplona.amethyst.commons.resources.kc_dev_site_snapshot
import com.vitorpamplona.amethyst.commons.resources.kc_dev_source
import com.vitorpamplona.amethyst.commons.resources.kind_card_private_pill
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.timeAbsoluteNoDot
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.kindName
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.toShortDisplay
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.experimental.nns.NNSEvent
import com.vitorpamplona.quartz.experimental.walletScrutiny.assetBundle.AssetBundleEvent
import com.vitorpamplona.quartz.experimental.zapstore.identityProof.IdentityProofEvent
import com.vitorpamplona.quartz.feedDefinition.FeedDefinitionEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip01Core.tags.references.HttpUrlFormatter
import com.vitorpamplona.quartz.nip5aStaticWebsites.SiteSnapshotEvent
import com.vitorpamplona.quartz.nip5dNapplets.snapshot.NappletSnapshotEvent
import com.vitorpamplona.quartz.nip78AppData.AppDataEvent

/*
 * Cards for the developer-tooling kinds: app-store proofs and asset bundles, nSite and nApplet
 * snapshots, feed definitions, NIP-78 app data and NNS records. Most of them carry their meaning
 * in tags and have empty or machine content, so the text fallback showed nothing useful. The
 * NIP-34 ones (CI, repository state, grasp lists) are the git feature's (GitDevKinds.kt).
 */

private const val MAX_SERVER_CHIPS = 4
private const val MAX_FILE_ROWS = 4

// ---------------------------------------------------------------------------------------------
// App stores and verifiers
// ---------------------------------------------------------------------------------------------

/** Kind 30509: Zapstore's proof that an APK signing certificate belongs to this Nostr key. */
@Composable
fun RenderIdentityProof(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? IdentityProofEvent ?: return
    val certificate = remember(event) { (event.certificateHash() ?: event.dTag()).toShortDisplay() }
    val revoked = remember(event) { event.isRevoked() }
    val reason = remember(event) { event.revocationReason() }
    val expiry = remember(event) { event.expiry() }
    val expired = rememberAtNow(event) { now -> event.isExpired(now) }

    KindCard(
        icon = MaterialSymbols.Security,
        title = stringRes(Res.string.kc_dev_identity_proof_title),
        subtitle = stringRes(Res.string.kc_dev_identity_proof_subtitle),
        tone = if (revoked || expired) KindTone.Negative else KindTone.Primary,
        status =
            when {
                revoked -> stringRes(Res.string.kc_dev_revoked)
                expired -> stringRes(Res.string.kc_dev_expired)
                else -> null
            },
    ) {
        KindCardField(stringRes(Res.string.kc_dev_certificate), certificate, monospace = true, maxLines = 1)
        if (revoked) {
            KindCardRichField(stringRes(Res.string.kc_dev_reason), baseNote, reason, backgroundColor, accountViewModel, nav)
        } else if (expiry != null && !expired) {
            KindCardField(stringRes(Res.string.kc_dev_expires), timeAbsoluteNoDot(expiry))
        }
    }
}

/** Kind 9401: WalletScrutiny registers the files of one release by hash, for build verifiers. */
@Composable
fun RenderAssetBundle(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? AssetBundleEvent ?: return
    val productId = remember(event) { event.productId() }
    val files = remember(event) { event.files() }
    val listing =
        remember(event) {
            files.take(MAX_FILE_ROWS).joinToString("\n") { file ->
                listOfNotNull(file.filename, file.hash.toShortDisplay()).joinToString("  ")
            }
        }

    KindCard(
        icon = MaterialSymbols.FolderZip,
        title = stringRes(Res.string.kc_dev_asset_bundle_untitled),
        subtitle = productId,
    ) {
        KindCardMeta(
            listOf(
                event.version(),
                event.platform(),
                if (files.isNotEmpty()) pluralStringRes(Res.plurals.kc_dev_files_count, files.size, files.size) else null,
            ),
        )
        KindCardProse(null, baseNote, event.note(), backgroundColor, accountViewModel, nav)
        KindCardCode(listing, maxLines = MAX_FILE_ROWS)
        KindCardMore(files.size - MAX_FILE_ROWS)
    }
}

// ---------------------------------------------------------------------------------------------
// NIP-5A / NIP-5D snapshots
// ---------------------------------------------------------------------------------------------

/** Kind 5128: one immutable version of an nSite, quoting the site it captures. */
@Composable
fun RenderSiteSnapshot(
    baseNote: Note,
    quotesLeft: Int,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? SiteSnapshotEvent ?: return
    val site = remember(event) { event.snapshotOf() }
    val name = remember(event) { event.title() ?: site?.dTag?.ifBlank { null } }

    KindCard(
        icon = MaterialSymbols.Language,
        title = stringRes(Res.string.kc_dev_site_snapshot),
        subtitle = name,
    ) {
        SnapshotFacts(baseNote, remember(event) { SnapshotInfo(event.description(), event.paths().size, event.source(), event.servers()) }, backgroundColor, accountViewModel, nav)
        site?.let { KindCardQuoteAddress(it, quotesLeft, backgroundColor, accountViewModel, nav) }
    }
}

/** Kind 5129: one immutable build of an nApplet. */
@Composable
fun RenderNappletSnapshot(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? NappletSnapshotEvent ?: return
    val requires = remember(event) { event.required() }
    val title = remember(event) { event.title() }

    KindCard(
        icon = MaterialSymbols.Extension,
        title = stringRes(Res.string.kc_dev_napplet_snapshot),
        subtitle = title,
    ) {
        SnapshotFacts(baseNote, remember(event) { SnapshotInfo(event.description(), if (event.isValid()) 1 else 0, event.source(), event.servers(), plainText = true) }, backgroundColor, accountViewModel, nav)
        KindCardSectionChips(stringRes(Res.string.kc_dev_permissions), requires)
    }
}

/**
 * What a site or napplet snapshot card shows, parsed once per event: a snapshot can carry thousands
 * of path tags, and the card only needs how many there are.
 */
private class SnapshotInfo(
    val description: String?,
    val fileCount: Int,
    val source: String?,
    serverUrls: List<String>,
    val plainText: Boolean = false,
) {
    val servers = serverUrls.map { HttpUrlFormatter.displayUrl(it) }
}

@Composable
private fun SnapshotFacts(
    baseNote: Note,
    info: SnapshotInfo,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (info.plainText) {
        info.description?.let { Text(it) }
    } else {
        KindCardProse(null, baseNote, info.description, backgroundColor, accountViewModel, nav)
    }
    KindCardMeta(listOf(if (info.fileCount > 0) pluralStringRes(Res.plurals.kc_dev_files_count, info.fileCount, info.fileCount) else null))
    KindCardField(stringRes(Res.string.kc_dev_source), info.source, maxLines = 1)
    KindCardSectionChips(stringRes(Res.string.kc_dev_servers), info.servers, MAX_SERVER_CHIPS)
}

// ---------------------------------------------------------------------------------------------
// Feeds, app data, NNS
// ---------------------------------------------------------------------------------------------

/** Kind 31890: a shared custom feed (title, emoji, its hashtags and authors). */
@Composable
fun RenderFeedDefinition(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? FeedDefinitionEvent ?: return
    val title = remember(event) { listOfNotNull(event.emoji(), event.title()).joinToString(" ").ifBlank { null } }
    val hashtags = remember(event) { event.hashtags().map { "#$it" } }
    val authors = remember(event) { event.taggedUserIds() }
    // KindCardText draws on the card's own background; this only satisfies its parameter.
    val textBackground = remember { mutableStateOf(Color.Transparent) }

    KindCard(
        icon = MaterialSymbols.AutoMirrored.Feed,
        title = title ?: stringRes(Res.string.kc_dev_feed_untitled),
        subtitle = if (title != null) stringRes(Res.string.kc_dev_feed_subtitle) else null,
    ) {
        // The content is the feed's machine config; KindCardText skips it when it is JSON.
        KindCardText(baseNote, event.feedConfigJson(), textBackground, accountViewModel, nav)
        KindCardChips(hashtags, max = 8)
        if (authors.isNotEmpty()) {
            KindCardSection(stringRes(Res.string.kc_dev_feed_authors))
            KindCardUsers(authors, accountViewModel, nav)
        }
    }
}

/**
 * Kind 78: NIP-78 app data. It is app-private, so the card names the app (`d`) and never shows the
 * content.
 */
@Composable
fun RenderAppData(baseNote: Note) {
    val event = baseNote.event as? AppDataEvent ?: return
    val appId = remember(event) { event.dTag() }

    KindCard(
        icon = MaterialSymbols.Settings,
        title = kindName(event.kind),
        tone = KindTone.Neutral,
        status = stringRes(Res.string.kind_card_private_pill),
    ) {
        KindCardField(stringRes(Res.string.kc_dev_app_id), appId, monospace = true, maxLines = 1)
    }
}

/** Kind 30053: an NNS name record pointing a name at an IP address. */
@Composable
fun RenderNNS(baseNote: Note) {
    val event = baseNote.event as? NNSEvent ?: return
    val name = remember(event) { event.dTag() }

    KindCard(
        icon = MaterialSymbols.Dns,
        title = stringRes(Res.string.kc_dev_nns_subtitle),
        subtitle = name,
    ) {
        KindCardField(stringRes(Res.string.kc_dev_ipv4), event.ip4(), monospace = true, maxLines = 1)
        KindCardField(stringRes(Res.string.kc_dev_ipv6), event.ip6(), monospace = true, maxLines = 1)
        KindCardMeta(listOf(event.version()))
    }
}

// ---------------------------------------------------------------------------------------------
// Small helpers
// ---------------------------------------------------------------------------------------------
