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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.cordnGroup

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cordn_info_icon
import com.vitorpamplona.amethyst.commons.resources.cordn_info_icon_placeholder
import com.vitorpamplona.amethyst.commons.resources.cordn_info_picture
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.CordnGroupDraft

/**
 * A group's picture (`image_url`) and its emoji icon, in Staircase's order: the picture first,
 * the icon shown when there is none. The same two fields at creation and in the edit dialog.
 *
 * The picture is shown only through the app's image loader, so the picture setting and network
 * gate apply. The icon is capped so a pasted paragraph cannot become the group's avatar.
 */
@Composable
fun CordnGroupLookFields(
    picture: String,
    onPicture: (String) -> Unit,
    icon: String,
    onIcon: (String) -> Unit,
) {
    val pictureOk = CordnGroupDraft.pictureOk(picture)
    LabeledField(Res.string.cordn_info_picture, isError = !pictureOk) {
        FormTextField(
            value = picture,
            onValueChange = onPicture,
            isError = !pictureOk,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
    }
    LabeledField(Res.string.cordn_info_icon) {
        FormTextField(
            value = icon,
            onValueChange = { if (it.length <= CordnGroupDraft.MAX_ICON_CHARS) onIcon(it) },
            placeholder = stringRes(Res.string.cordn_info_icon_placeholder),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
    }
}
