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
package com.vitorpamplona.amethyst.commons.ui.note.creators.secretEmoji

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.emojicoder.EmojiCoder
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.secret_add_to_text
import com.vitorpamplona.amethyst.commons.resources.secret_note_to_receiver_placeholder
import com.vitorpamplona.amethyst.commons.resources.secret_visible_text
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerActionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerButton
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.unicodeEmoji.ui.EmojiFontFamily
import com.vitorpamplona.amethyst.commons.unicodeEmoji.ui.EmojiPicker

private val PrefixStyle by lazy { TextStyle(fontFamily = EmojiFontFamily, fontSize = 22.sp, lineHeight = 26.sp) }

/**
 * The secret emoji option's tiles: the hidden message, the emoji it hides behind (picked from the
 * emoji picker, since Desktop has no emoji keyboard to type one), and the button that encodes the
 * two and hands the result to [onSuccess].
 */
@Composable
fun SecretEmojiRequest(
    secretMessage: String,
    onSecretMessageChange: (String) -> Unit,
    publicPrefix: String,
    onPublicPrefixChange: (String) -> Unit,
    onSuccess: (String) -> Unit,
) {
    ComposerTextTile(
        value = secretMessage,
        onValueChange = onSecretMessageChange,
        placeholder = stringRes(Res.string.secret_note_to_receiver_placeholder),
        leadingIcon = MaterialSymbols.Lock,
    )

    var picking by remember { mutableStateOf(false) }
    Box {
        ComposerActionTile(
            label = stringRes(Res.string.secret_visible_text),
            icon = MaterialSymbols.Visibility,
            onClick = { picking = true },
            trailing =
                if (publicPrefix.isNotEmpty()) {
                    { Text(publicPrefix, style = PrefixStyle) }
                } else {
                    null
                },
        )
        RoundedDropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
            // Unicode only: a custom emoji is a :shortcode: with an image tag, not a character
            // the hidden message can ride on.
            EmojiPicker(
                emojiPacks = null,
                onPickUnicode = {
                    onPublicPrefixChange(it)
                    picking = false
                },
                onPickCustom = {},
                onClose = { picking = false },
            )
        }
    }

    ComposerButton(
        text = stringRes(Res.string.secret_add_to_text),
        icon = MaterialSymbols.Add,
        onClick = { onSuccess(EmojiCoder.encode(publicPrefix, secretMessage)) },
    )
}
