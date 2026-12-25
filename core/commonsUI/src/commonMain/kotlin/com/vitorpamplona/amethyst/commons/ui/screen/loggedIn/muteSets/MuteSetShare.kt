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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.muteSets

import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.copied_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_copy_link
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_share_in_a_note
import com.vitorpamplona.amethyst.commons.resources.quick_action_share
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuItemModifier
import com.vitorpamplona.amethyst.commons.ui.components.rememberShortNotice
import com.vitorpamplona.amethyst.commons.ui.components.rememberTextSharer
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.coroutines.launch

/**
 * What every share action hands out for a mute set: its `nostr:naddr1…`, with the relay the set
 * was seen on as the hint.
 *
 * Not `shareNoteLink`, which every other note's Share uses: for a kind with no site of its own that
 * shares a web page link that cannot show the set, and, once shared, copies the set to the share
 * relay, which is public.
 */
fun muteSetShareText(note: AddressableNote): String = note.toNostrUri()

/**
 * The three ways to pass a set on: the share sheet, the clipboard, and the composer. The detail
 * screen and the editor each draw [MuteSetShareButton] in the top bar and [MuteSetShareMenuItems]
 * in their overflow menu.
 */
@Immutable
class MuteSetShareActions(
    val share: () -> Unit,
    val copyLink: () -> Unit,
    val shareInNote: () -> Unit,
)

/**
 * The share actions for the set in [note], titled [title] where the share sheet shows one. Each
 * action reads the link when it runs, so it carries the relay hint the note has by then. Share in
 * a note only opens the composer: it posts nothing by itself. The screens offer them only while
 * the set is loaded.
 */
@Composable
fun rememberMuteSetShareActions(
    note: AddressableNote,
    title: String,
    nav: INav,
): MuteSetShareActions {
    val sharer = rememberTextSharer()
    val clipboard = LocalClipboard.current
    val notice = rememberShortNotice()
    val scope = rememberCoroutineScope()
    val chooserTitle = stringRes(Res.string.quick_action_share)

    return remember(note, title, chooserTitle, sharer, clipboard, notice, scope, nav) {
        MuteSetShareActions(
            share = { sharer.share(muteSetShareText(note), title, chooserTitle) },
            copyLink = {
                scope.launch {
                    clipboard.setText(muteSetShareText(note))
                    notice.show(loadStringRes(Res.string.copied_to_clipboard))
                }
            },
            shareInNote = { nav.nav(Route.NewShortNote(message = muteSetShareText(note))) },
        )
    }
}

/** The top bar's Share icon: the platform's share sheet. */
@Composable
fun MuteSetShareButton(actions: MuteSetShareActions) {
    IconButton(onClick = actions.share) {
        Icon(symbol = MaterialSymbols.Share, contentDescription = stringRes(Res.string.quick_action_share), modifier = Modifier.size(22.dp))
    }
}

/** "Copy link" and "Share in a note", for an overflow menu; [close] closes it first. */
@Composable
fun MuteSetShareMenuItems(
    actions: MuteSetShareActions,
    close: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringRes(Res.string.hidden_words_lists_copy_link)) },
        onClick = {
            close()
            actions.copyLink()
        },
        modifier = RoundedMenuItemModifier,
    )
    DropdownMenuItem(
        text = { Text(stringRes(Res.string.hidden_words_lists_share_in_a_note)) },
        onClick = {
            close()
            actions.shareInNote()
        },
        modifier = RoundedMenuItemModifier,
    )
}
