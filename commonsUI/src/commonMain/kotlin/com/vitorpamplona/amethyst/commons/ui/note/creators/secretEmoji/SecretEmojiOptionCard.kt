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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.composer_option_secret_emoji
import com.vitorpamplona.amethyst.commons.resources.secret_emoji_maker_explainer
import com.vitorpamplona.amethyst.commons.resources.secret_emoji_summary
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The secret emoji option's card: a hidden message encoded into an emoji, added to the text.
 * Its summary says what the message will hide behind once both are typed.
 */
@Composable
fun SecretEmojiOptionCard(
    onAdd: (String) -> Unit,
    onRemove: () -> Unit,
) {
    var secretMessage by remember { mutableStateOf("") }
    var publicPrefix by remember { mutableStateOf("") }

    ComposerOptionCard(
        icon = MaterialSymbols.Assistant,
        title = stringRes(Res.string.composer_option_secret_emoji),
        summary = if (secretMessage.isNotBlank() && publicPrefix.isNotBlank()) stringRes(Res.string.secret_emoji_summary, publicPrefix) else null,
        info = stringRes(Res.string.secret_emoji_maker_explainer),
        onRemove = onRemove,
    ) {
        SecretEmojiRequest(
            secretMessage = secretMessage,
            onSecretMessageChange = { secretMessage = it },
            publicPrefix = publicPrefix,
            onPublicPrefixChange = { publicPrefix = it },
            onSuccess = onAdd,
        )
    }
}
