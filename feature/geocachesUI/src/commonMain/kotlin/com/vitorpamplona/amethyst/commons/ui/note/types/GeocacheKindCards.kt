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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.vitorpamplona.amethyst.commons.geocaches.resources.kc_list_geocache_hunt
import com.vitorpamplona.amethyst.commons.geocaches.resources.kc_misc_geocache_verification_subtitle
import com.vitorpamplona.amethyst.commons.geocaches.resources.kc_misc_geocache_verification_title
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.GeocacheHuntRow
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nipCCGeocaching.curation.GeocacheCurationListEvent
import com.vitorpamplona.quartz.nipCCGeocaching.verification.GeocacheVerificationEvent
import com.vitorpamplona.amethyst.commons.geocaches.resources.Res as GeocachesRes

// ---------------------------------------------------------------------------------------------
// NIP-CC geocache verification (kind 7517)
// ---------------------------------------------------------------------------------------------

/** A geocache's proof of presence: who it was issued to and the cache it was issued at. */
@Composable
fun RenderGeocacheVerification(
    baseNote: Note,
    quotesLeft: Int,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? GeocacheVerificationEvent ?: return
    val finderCache = remember(event) { event.finderCache() }

    KindCard(
        icon = MaterialSymbols.LocationOn,
        title = stringRes(GeocachesRes.string.kc_misc_geocache_verification_title),
        subtitle = stringRes(GeocachesRes.string.kc_misc_geocache_verification_subtitle),
        tone = KindTone.Positive,
    ) {
        if (finderCache != null) {
            KindCardUsers(listOf(finderCache.finderPubKey), accountViewModel, nav)
            KindCardQuoteAddress(finderCache.cache, quotesLeft, backgroundColor, accountViewModel, nav)
        }
    }
}

/** NIP-CC kind 37517: a geocache hunt, drawn as the same row the Hunts tab uses, with progress. */
@Composable
fun RenderGeocacheCurationList(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? GeocacheCurationListEvent ?: return

    KindCard(
        icon = MaterialSymbols.Hiking,
        title = stringRes(GeocachesRes.string.kc_list_geocache_hunt),
    ) {
        GeocacheHuntRow(baseNote, event, accountViewModel, nav)
    }
}
