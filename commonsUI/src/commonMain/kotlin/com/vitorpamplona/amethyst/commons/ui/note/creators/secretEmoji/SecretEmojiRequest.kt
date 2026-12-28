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

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.emojicoder.EmojiCoder
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.secret_add_to_text
import com.vitorpamplona.amethyst.commons.resources.secret_note_to_receiver_placeholder
import com.vitorpamplona.amethyst.commons.resources.secret_visible_text
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerButton
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The secret emoji option's tiles: the hidden message, the visible text it hides behind (an
 * emoji), and the button that encodes the two and hands the result to [onSuccess].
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
    ComposerTextTile(
        value = publicPrefix,
        onValueChange = onPublicPrefixChange,
        placeholder = stringRes(Res.string.secret_visible_text),
        leadingIcon = MaterialSymbols.Visibility,
        // An emoji, not a sentence: nothing to capitalise or spell-check.
        prose = false,
        keyboardOptions = KeyboardOptions.Default,
    )
    ComposerButton(
        text = stringRes(Res.string.secret_add_to_text),
        icon = MaterialSymbols.Add,
        onClick = { onSuccess(EmojiCoder.encode(publicPrefix, secretMessage)) },
    )
}
