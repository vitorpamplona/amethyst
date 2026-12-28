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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.hunt

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.geocaches.hunt.NewGeocacheHuntViewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.geocache_hunt_banner
import com.vitorpamplona.amethyst.commons.resources.geocache_hunt_description
import com.vitorpamplona.amethyst.commons.resources.geocache_hunt_move_down
import com.vitorpamplona.amethyst.commons.resources.geocache_hunt_move_up
import com.vitorpamplona.amethyst.commons.resources.geocache_hunt_needs_caches
import com.vitorpamplona.amethyst.commons.resources.geocache_hunt_pick_caches
import com.vitorpamplona.amethyst.commons.resources.geocache_hunt_remove
import com.vitorpamplona.amethyst.commons.resources.geocache_hunt_title
import com.vitorpamplona.amethyst.commons.resources.geocache_new_publish
import com.vitorpamplona.amethyst.commons.resources.geocache_unnamed
import com.vitorpamplona.amethyst.commons.resources.route_edit_geocache_hunt
import com.vitorpamplona.amethyst.commons.resources.route_new_geocache_hunt
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenPadding
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileShape
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerTileColor
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import kotlinx.coroutines.launch

/**
 * The hunt composer.
 *
 * Caches are reordered with explicit up/down buttons rather than drag handles: the order is the
 * hunt's content, so it needs to be adjustable precisely and reversibly, and a drag that
 * half-lands is worse than two taps.
 *
 * Caches are added from the hub — "Add to a hunt" on a cache's detail screen — rather than
 * through a picker here, because the moment someone wants a cache in a hunt is the moment they
 * are looking at the cache.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewGeocacheHuntScreen(
    nav: INav,
    accountViewModel: AccountViewModel,
    seedCache: String? = null,
    editKind: Int? = null,
    editPubKeyHex: String? = null,
    editDTag: String? = null,
) {
    val model: NewGeocacheHuntViewModel = rememberViewModel { NewGeocacheHuntViewModel() }
    val scope = rememberCoroutineScope()

    remember(editKind, editPubKeyHex, editDTag, seedCache) {
        model.init(accountViewModel.account)
        if (editKind != null && editPubKeyHex != null && editDTag != null) {
            model.loadForEdit(editKind, editPubKeyHex, editDTag)
        }
        // Arrived from a cache's "Add to a hunt": start the itinerary with it.
        seedCache?.let { Address.parse(it) }?.let { model.addCache(it) }
        true
    }

    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = if (model.isEditing) Res.string.save else Res.string.geocache_new_publish,
                titleRes = if (model.isEditing) Res.string.route_edit_geocache_hunt else Res.string.route_new_geocache_hunt,
                isActive = { model.isValid() && !model.isPublishing.value },
                onCancel = { nav.popBack() },
                onPost = { scope.launch { if (model.publish()) nav.popBack() } },
            )
        },
    ) { pad ->
        Surface(
            modifier =
                Modifier
                    .padding(pad)
                    .consumeWindowInsets(pad)
                    .imePaddingSafe(),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .keyboardVerticalScroll(rememberScrollState())
                        .padding(FormScreenPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val titleLabel = stringRes(Res.string.geocache_hunt_title)
                ComposerOptionCard(icon = MaterialSymbols.Edit, title = titleLabel) {
                    ComposerTextTile(
                        value = model.title.value,
                        onValueChange = { model.title.value = it },
                        placeholder = titleLabel,
                    )
                }

                val descriptionLabel = stringRes(Res.string.geocache_hunt_description)
                ComposerOptionCard(icon = MaterialSymbols.Description, title = descriptionLabel) {
                    ComposerTextTile(
                        value = model.description.value,
                        onValueChange = { model.description.value = it },
                        placeholder = descriptionLabel,
                        minLines = 3,
                        maxLines = 8,
                    )
                }

                ComposerOptionCard(icon = MaterialSymbols.Image, title = stringRes(Res.string.geocache_hunt_banner)) {
                    ComposerTextTile(
                        value = model.bannerUrl.value,
                        onValueChange = { model.bannerUrl.value = it },
                        placeholder = "https://",
                        prose = false,
                        leadingIcon = MaterialSymbols.Image,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri),
                    )
                }

                ComposerOptionCard(
                    icon = MaterialSymbols.Flag,
                    title = stringRes(Res.string.geocache_hunt_pick_caches),
                    summary = if (model.caches.isEmpty()) stringRes(Res.string.geocache_hunt_needs_caches) else null,
                ) {
                    model.caches.forEachIndexed { index, address ->
                        CacheStopRow(
                            index = index,
                            address = address,
                            model = model,
                            accountViewModel = accountViewModel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CacheStopRow(
    index: Int,
    address: Address,
    model: NewGeocacheHuntViewModel,
    accountViewModel: AccountViewModel,
) {
    LoadAddressableNote(address) { cacheNote ->
        // Same reason as the hunt screen's stops: a cache added by naddr has no event
        // in the cache yet, so this has to ask the relays and watch rather than read.
        val listing = cacheNote?.let { observeNoteEvent<GeocacheListingEvent>(it, accountViewModel).value }

        Row(
            Modifier
                .fillMaxWidth()
                .clip(ComposerTileShape)
                .background(composerTileColor())
                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // The stop's number in the same tonal badge the section cards use for icons.
            Box(
                modifier =
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            Text(
                text =
                    listing?.cacheName()?.trim()?.ifBlank { null }
                        ?: stringRes(Res.string.geocache_unnamed),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 12.dp),
            )

            IconButton(onClick = { model.move(index, index - 1) }, enabled = index > 0) {
                Icon(
                    symbol = MaterialSymbols.ArrowUpward,
                    contentDescription = stringRes(Res.string.geocache_hunt_move_up),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            IconButton(
                onClick = { model.move(index, index + 1) },
                enabled = index < model.caches.size - 1,
            ) {
                Icon(
                    symbol = MaterialSymbols.ArrowDownward,
                    contentDescription = stringRes(Res.string.geocache_hunt_move_down),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            IconButton(onClick = { model.removeCache(address) }) {
                Icon(
                    symbol = MaterialSymbols.Close,
                    contentDescription = stringRes(Res.string.geocache_hunt_remove),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
