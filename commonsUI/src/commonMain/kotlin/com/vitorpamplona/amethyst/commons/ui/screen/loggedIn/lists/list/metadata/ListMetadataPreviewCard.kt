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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.lists.list.metadata

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.form_preview_untitled
import com.vitorpamplona.amethyst.commons.ui.components.visual.ExplainButton
import com.vitorpamplona.amethyst.commons.ui.components.visual.FormPreviewCard
import com.vitorpamplona.amethyst.commons.ui.components.visual.FormPreviewTile
import com.vitorpamplona.amethyst.commons.ui.components.visual.PrivateCountChip
import com.vitorpamplona.amethyst.commons.ui.components.visual.ReadAccess
import com.vitorpamplona.amethyst.commons.ui.components.visual.ReadAccessChip
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.stringRes
import org.jetbrains.compose.resources.StringResource

/**
 * The list as others will see it: its picture, name and description, marked Public, and for a
 * list that is already saved, its members as "people 12 · lock Private +3". It replaces the grey
 * "list metadata can be seen by anyone on Nostr" line over each list form; that sentence now sits
 * behind the (i).
 */
@Composable
fun ListMetadataPreviewCard(
    name: String,
    picture: String,
    description: String,
    symbol: MaterialSymbol,
    explainerTitle: StringResource,
    explainer: StringResource,
    modifier: Modifier = Modifier,
    publicMembers: Int? = null,
    privateMembers: Int? = null,
    memberSymbol: MaterialSymbol = symbol,
) {
    FormPreviewCard(
        title = name,
        placeholder = stringRes(Res.string.form_preview_untitled),
        description = description,
        modifier = modifier,
        leading = {
            FormPreviewTile(
                symbol = symbol,
                image =
                    picture.ifBlank { null }?.let { url ->
                        {
                            AsyncImage(
                                model = url,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    },
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ReadAccessChip(ReadAccess.PUBLIC)
            if (publicMembers != null) {
                TonedPill(symbol = memberSymbol, label = "$publicMembers", tone = VisualTone.NEUTRAL)
            }
            if (privateMembers != null && privateMembers > 0) {
                PrivateCountChip(privateMembers)
            }
            Spacer(Modifier.weight(1f))
            ExplainButton(title = stringRes(explainerTitle), text = stringRes(explainer))
        }
    }
}
