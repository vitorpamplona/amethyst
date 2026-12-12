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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.hash_verification_failed
import com.vitorpamplona.amethyst.commons.resources.hash_verification_info_title
import com.vitorpamplona.amethyst.commons.resources.hash_verification_passed
import com.vitorpamplona.amethyst.commons.resources.original
import com.vitorpamplona.amethyst.commons.resources.webxdc_unverified
import com.vitorpamplona.amethyst.commons.ui.painterRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.hashVerifierMark
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText

/** What a file's hash says about it: the same bytes as posted, changed since, or no hash to check. */
enum class Integrity { VERIFIED, CHANGED, NO_HASH }

/**
 * One integrity mark for every attachment that carries a hash (media, webxdc apps, napplets,
 * torrents): the "original" seal when the bytes match the post, a red report when they changed,
 * a grey question shield when the post gives no hash. Tapping it says what it means.
 */
@Composable
fun IntegrityMark(
    integrity: Integrity,
    modifier: Modifier = hashVerifierMark,
    iconSize: Dp = 30.dp,
) {
    val text =
        when (integrity) {
            Integrity.VERIFIED -> stringRes(Res.string.hash_verification_passed)
            Integrity.CHANGED -> stringRes(Res.string.hash_verification_failed)
            Integrity.NO_HASH -> stringRes(Res.string.webxdc_unverified)
        }
    var open by remember { mutableStateOf(false) }

    if (open) {
        InformationDialog(
            title = stringRes(Res.string.hash_verification_info_title),
            textContent = text,
        ) {
            open = false
        }
    }

    HoverTooltip(text) {
        IconButton(modifier = modifier, onClick = { open = true }) {
            when (integrity) {
                Integrity.VERIFIED -> {
                    Icon(
                        painter = painterRes(Res.drawable.original, 1),
                        contentDescription = text,
                        modifier = Modifier.size(iconSize),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }

                Integrity.CHANGED -> {
                    Icon(
                        symbol = MaterialSymbols.Report,
                        contentDescription = text,
                        modifier = Modifier.size(iconSize),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }

                Integrity.NO_HASH -> {
                    Icon(
                        symbol = MaterialSymbols.GppMaybe,
                        contentDescription = text,
                        modifier = Modifier.size(iconSize),
                        tint = MaterialTheme.colorScheme.placeholderText,
                    )
                }
            }
        }
    }
}
