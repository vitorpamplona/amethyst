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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.claudecode.ApprovalCard
import com.vitorpamplona.amethyst.commons.claudecode.notes
import com.vitorpamplona.amethyst.commons.claudecode.people
import com.vitorpamplona.amethyst.commons.model.navigation.routeFor
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeFor
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.NoteCompose
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import org.jetbrains.compose.resources.decodeToImageBitmap

/** At most this many faces under a card; the rest are named in its words. */
private const val MAX_FACES = 8

/** At most this many notes drawn under a card. */
private const val MAX_NOTES = 2

/**
 * What a call would do, for the user to judge: the card's words ([approvalCardAnnotated]), each name
 * a link to the person's profile and each note to the note; the faces of the people it names; and
 * the notes it acts on, drawn as the feed draws them. A note only private messages name is left to
 * the words: drawing it would ask relays for a private id.
 */
@Composable
fun ApprovalCardBody(
    card: ApprovalCard,
    accountViewModel: AccountViewModel,
    nav: INav,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    val account = accountViewModel.account
    val text = approvalCardAnnotated(card, onPerson = { nav.nav(routeFor(it)) }, onNote = { note -> routeFor(note, account)?.let { nav.nav(it) } })
    val people = remember(card) { card.people().take(MAX_FACES) }
    val notes = remember(card) { card.notes().filter { !it.isKnownOnlyPrivately() }.take(MAX_NOTES) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, style = style)
        if (people.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                people.forEach { user -> key(user.pubkeyHex) { UserPicture(user = user, size = 28.dp, accountViewModel = accountViewModel, nav = nav) } }
            }
        }
        notes.forEach { note -> key(note.idHex) { NoteCompose(baseNote = note, makeItShort = true, quotesLeft = 0, accountViewModel = accountViewModel, nav = nav) } }
        ApprovalCardPictures(card)
    }
}

/**
 * The pictures [card] would publish: the user approves what they saw. Drawn pixel for pixel around
 * their middle, where a label's picture has its label, so it shows at the size it has on screen;
 * scaled down to the card's width, a label in its 720-pixel crop was too small to read.
 */
@Composable
fun ApprovalCardPictures(card: ApprovalCard) {
    val pictures = remember(card) { card.pictures.mapNotNull { bytes -> runCatching { bytes.decodeToImageBitmap() }.getOrNull() } }
    pictures.forEach { picture ->
        Image(
            picture,
            contentDescription = null,
            contentScale = ContentScale.None,
            alignment = Alignment.Center,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(PICTURE_HEIGHT)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
        )
    }
}

private val PICTURE_HEIGHT = 140.dp
