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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.ui.components.GenericLoadable
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.types.EditState
import com.vitorpamplona.amethyst.commons.ui.note.types.ReplyRenderType
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlin.concurrent.Volatile
import kotlin.reflect.KClass

/**
 * What a feed row hands the card of its note's kind: the arguments `RenderNoteRow` takes. A data
 * class, so a recomposition that rebuilds it with the same values lets the card skip.
 */
@Stable
data class NoteRowArgs(
    val baseNote: Note,
    val backgroundColor: MutableState<Color>,
    val makeItShort: Boolean,
    val canPreview: Boolean,
    val quotesLeft: Int,
    val unPackReply: ReplyRenderType,
    val editState: State<GenericLoadable<EditState>>,
    val accountViewModel: AccountViewModel,
    val nav: INav,
    val isBoostedNote: Boolean,
    val mediaBleed: Dp,
    val boostedHeaderShown: Boolean,
)

/** The feed card a feature draws for the event classes it registered it for. */
typealias NoteKindRenderer = @Composable (NoteRowArgs) -> Unit

/**
 * The note cards features add to the feed: `RenderNoteRow` asks here before its own `when`, so a
 * kind whose card lives in a feature module needs no branch in the core. Keyed by the event's
 * exact class, the one `EventFactory` builds.
 *
 * `NoteComposeKindCoverageTest` counts a class registered here through [AmethystUiFeature.noteCards]
 * (`noteCard<Foo>`) as covered.
 */
object NoteKindRenderers {
    @Volatile
    private var byClass: Map<KClass<out Event>, NoteKindRenderer> = emptyMap()

    fun register(
        kind: KClass<out Event>,
        renderer: NoteKindRenderer,
    ) {
        byClass = byClass + (kind to renderer)
    }

    fun find(event: Event): NoteKindRenderer? = byClass[event::class]

    val kinds: Set<KClass<out Event>> get() = byClass.keys
}

/** Registers [renderer] as the feed card of the events of class [T]. */
inline fun <reified T : Event> NoteKindRenderers.noteCard(noinline renderer: NoteKindRenderer) = register(T::class, renderer)
