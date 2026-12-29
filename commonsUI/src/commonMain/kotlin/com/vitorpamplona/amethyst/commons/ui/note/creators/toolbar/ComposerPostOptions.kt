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
package com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add_location
import com.vitorpamplona.amethyst.commons.resources.composer_option_expiration
import com.vitorpamplona.amethyst.commons.resources.composer_option_invoice
import com.vitorpamplona.amethyst.commons.resources.composer_option_secret_emoji
import com.vitorpamplona.amethyst.commons.resources.composer_option_zap_split
import com.vitorpamplona.amethyst.commons.resources.composer_options_section_extras
import com.vitorpamplona.amethyst.commons.resources.composer_options_section_reach
import com.vitorpamplona.amethyst.commons.resources.composer_options_section_zaps
import com.vitorpamplona.amethyst.commons.resources.content_warning
import com.vitorpamplona.amethyst.commons.resources.zapraiser
import com.vitorpamplona.amethyst.commons.ui.note.creators.contentWarning.ContentWarningOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.expiration.ExpirationOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.invoice.InvoiceOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionsSection
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.LocalComposerInlineRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerOptionIconTint
import com.vitorpamplona.amethyst.commons.ui.note.creators.location.LocationOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.secretEmoji.SecretEmojiOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.zapraiser.ZapRaiserOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.zapsplits.ZapSplitIcon
import com.vitorpamplona.amethyst.commons.ui.note.creators.zapsplits.ZapSplitOptionCard
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

// The options every public composer shares, in two places: as tiles in the options sheet
// (ComposerOptionsSheet) that turn them on, and as cards under the text (ComposerOptionCard)
// where they are set up and turned off. A composer adds its own options to either through the
// extra slots, so its sheet and cards stay one list in one order.

/** How many of the shared options are on: the badge on the toolbar's options button. */
fun IComposerPostOptions.activePostOptionCount(): Int =
    listOf(
        wantsForwardZapTo,
        wantsZapRaiser && canAddZapRaiser && hasLnAddress(),
        wantsToMarkAsSensitive,
        wantsExpirationDate,
        wantsToAddGeoHash,
        wantsSecretEmoji,
        wantsInvoice && canAddInvoice && hasLnAddress(),
    ).count { it }

/**
 * The shared options as the options sheet's sections: Zaps (split, zapraiser, invoice), Reach and
 * visibility (content warning, expiration, location) and Extras (secret emoji). [zapExtras],
 * [reachExtras] and [extras] append a composer's own tiles to each section; an empty Extras
 * section is left out.
 */
@Composable
fun ComposerPostOptionSheetSections(
    vm: IComposerPostOptions,
    zapExtras: @Composable FlowRowScope.() -> Unit = {},
    reachExtras: @Composable FlowRowScope.() -> Unit = {},
    extras: @Composable FlowRowScope.() -> Unit = {},
) {
    ComposerOptionsSection(stringRes(Res.string.composer_options_section_zaps)) {
        ComposerOptionTile(
            label = stringRes(Res.string.composer_option_zap_split),
            icon = {
                ZapSplitIcon(
                    modifier = Modifier.size(if (LocalComposerInlineRow.current != null) 22.dp else 18.dp),
                    tint = composerOptionIconTint(vm.wantsForwardZapTo),
                )
            },
            active = vm.wantsForwardZapTo,
            onToggle = { vm.wantsForwardZapTo = !vm.wantsForwardZapTo },
        )
        if (vm.canAddZapRaiser && vm.hasLnAddress()) {
            ComposerOptionTile(
                label = stringRes(Res.string.zapraiser),
                icon = MaterialSymbols.Bolt,
                active = vm.wantsZapRaiser,
                onToggle = { vm.wantsZapRaiser = !vm.wantsZapRaiser },
            )
        }
        if (vm.canAddInvoice && vm.hasLnAddress()) {
            ComposerOptionTile(
                label = stringRes(Res.string.composer_option_invoice),
                icon = MaterialSymbols.CurrencyBitcoin,
                active = vm.wantsInvoice,
                onToggle = { vm.wantsInvoice = !vm.wantsInvoice },
            )
        }
        zapExtras()
    }

    ComposerOptionsSection(stringRes(Res.string.composer_options_section_reach)) {
        ComposerOptionTile(
            label = stringRes(Res.string.content_warning),
            icon = MaterialSymbols.VisibilityOff,
            active = vm.wantsToMarkAsSensitive,
            onToggle = { vm.toggleMarkAsSensitive() },
        )
        ComposerOptionTile(
            label = stringRes(Res.string.composer_option_expiration),
            icon = MaterialSymbols.Timer,
            active = vm.wantsExpirationDate,
            onToggle = { vm.toggleExpirationDate() },
        )
        ComposerOptionTile(
            label = stringRes(Res.string.add_location),
            icon = MaterialSymbols.LocationOn,
            active = vm.wantsToAddGeoHash,
            onToggle = { vm.wantsToAddGeoHash = !vm.wantsToAddGeoHash },
        )
        reachExtras()
    }

    ComposerOptionsSection(stringRes(Res.string.composer_options_section_extras)) {
        ComposerOptionTile(
            label = stringRes(Res.string.composer_option_secret_emoji),
            icon = MaterialSymbols.Assistant,
            active = vm.wantsSecretEmoji,
            onToggle = { vm.wantsSecretEmoji = !vm.wantsSecretEmoji },
        )
        extras()
    }
}

/**
 * The cards of the shared options that are on, under a composer's text, lined up with it from
 * [startPadding]. [locationExtra] adds a composer's own tiles to the location card (the
 * location-exclusive switch); [before] and [after] put a composer's own cards around these.
 */
@Composable
fun ComposerPostOptionCards(
    vm: IComposerPostOptions,
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
    startPadding: Dp = ComposerToolsStartPadding,
    locationExtra: (@Composable () -> Unit)? = null,
    before: @Composable () -> Unit = {},
    after: @Composable () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(start = startPadding, end = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        before()

        if (vm.wantsToMarkAsSensitive) {
            ContentWarningOptionCard(
                description = vm.contentWarningDescription,
                onDescriptionChange = { vm.contentWarningDescription = it },
                onRemove = { vm.toggleMarkAsSensitive() },
            )
        }

        if (vm.wantsExpirationDate) {
            ExpirationOptionCard(vm, onRemove = { vm.toggleExpirationDate() })
        }

        if (vm.wantsToAddGeoHash) {
            LocationOptionCard(vm, onRemove = { vm.wantsToAddGeoHash = false }, extra = locationExtra ?: {})
        }

        if (vm.wantsForwardZapTo) {
            ZapSplitOptionCard(vm, accountViewModel, onRemove = { vm.wantsForwardZapTo = false })
        }

        if (vm.wantsZapRaiser && vm.canAddZapRaiser && vm.hasLnAddress()) {
            ZapRaiserOptionCard(vm, onRemove = { vm.wantsZapRaiser = false })
        }

        if (vm.wantsInvoice && vm.canAddInvoice) {
            vm.lnAddress()?.let { lud16 ->
                InvoiceOptionCard(
                    lud16 = lud16,
                    accountViewModel = accountViewModel,
                    onAdd = {
                        vm.insertAtCursor(it)
                        vm.wantsInvoice = false
                    },
                    onRemove = { vm.wantsInvoice = false },
                )
            }
        }

        if (vm.wantsSecretEmoji) {
            SecretEmojiOptionCard(
                onAdd = {
                    vm.insertAtCursor(it)
                    vm.wantsSecretEmoji = false
                },
                onRemove = { vm.wantsSecretEmoji = false },
            )
        }

        after()
    }
}
