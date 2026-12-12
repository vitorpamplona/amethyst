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
package com.vitorpamplona.amethyst.commons.ui.features

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlin.concurrent.Volatile
import kotlin.reflect.KClass

/** A composable a feature draws for one note outside its feed row: what [KindSlot] holds. */
typealias NoteSlotRenderer = @Composable (baseNote: Note, accountViewModel: AccountViewModel, nav: INav) -> Unit

/** One place a feature can draw the notes of the event classes it registered, keyed by class. */
class KindSlot {
    @Volatile
    private var byClass: Map<KClass<out Event>, NoteSlotRenderer> = emptyMap()

    fun register(
        kind: KClass<out Event>,
        renderer: NoteSlotRenderer,
    ) {
        byClass = byClass + (kind to renderer)
    }

    fun find(event: Event): NoteSlotRenderer? = byClass[event::class]

    val kinds: Set<KClass<out Event>> get() = byClass.keys
}

/**
 * The places outside the feed row ([NoteKindRenderers]) where a feature module draws its kinds,
 * filled by [AmethystUiFeature.kindSlots] when the feature is installed:
 *
 * - [threadHeader]: the thread view's header above the master note, whose body is then its plain
 *   text instead of its feed card (`ThreadFeedView`, `hasThreadHeader`);
 * - [threadPage]: the master note's own page in place of its feed card;
 * - [discoverCard]: the Discover grid's thumbnail (`ChannelCardCompose`).
 */
object FeatureKindSlots {
    val threadHeader = KindSlot()
    val threadPage = KindSlot()
    val discoverCard = KindSlot()
}

/** Registers [renderer] as the thread view's header of the events of class [T]. */
inline fun <reified T : Event> FeatureKindSlots.threadHeader(noinline renderer: NoteSlotRenderer) = threadHeader.register(T::class, renderer)

/** Registers [renderer] as the thread view's page of the events of class [T], in place of their feed card. */
inline fun <reified T : Event> FeatureKindSlots.threadPage(noinline renderer: NoteSlotRenderer) = threadPage.register(T::class, renderer)

/** Registers [renderer] as the Discover grid's thumbnail of the events of class [T]. */
inline fun <reified T : Event> FeatureKindSlots.discoverCard(noinline renderer: NoteSlotRenderer) = discoverCard.register(T::class, renderer)
