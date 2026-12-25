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
package com.vitorpamplona.amethyst.commons.mediaServers.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add
import com.vitorpamplona.amethyst.commons.resources.add_a_nip96_server
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ButtonBorder
import com.vitorpamplona.amethyst.commons.ui.theme.StdEndPadding
import com.vitorpamplona.quartz.nip01Core.tags.references.HttpUrlFormatter
import org.jetbrains.compose.resources.StringResource

/**
 * The "add a server" bar under a media server list: a server icon, [label] as the instruction in
 * the placeholder, and Add inside the field (also the keyboard's Done key).
 */
@Composable
fun MediaServerEditField(
    label: StringResource = Res.string.add_a_nip96_server,
    modifier: Modifier = Modifier,
    onAddServer: (String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    val validUrl by
        remember {
            derivedStateOf {
                url.isNotBlank() && HttpUrlFormatter.isValidUrl(url)
            }
        }

    fun submit() {
        if (validUrl && url != "/") {
            onAddServer(HttpUrlFormatter.normalize(url))
            url = ""
        }
    }

    FormTextField(
        value = url,
        onValueChange = { url = it },
        modifier = modifier,
        placeholder = stringRes(label),
        leadingIcon = MaterialSymbols.Storage,
        keyboardOptions =
            KeyboardOptions(
                autoCorrectEnabled = false,
                capitalization = KeyboardCapitalization.None,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        trailingIcon = {
            Button(
                onClick = { submit() },
                shape = ButtonBorder,
                enabled = validUrl,
                modifier = StdEndPadding,
            ) {
                Text(text = stringRes(id = Res.string.add))
            }
        },
    )
}
