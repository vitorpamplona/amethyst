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
package com.vitorpamplona.amethyst.commons.account.ui.legal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.acceptance_of_terms_is_required
import com.vitorpamplona.amethyst.commons.resources.i_accept_the
import com.vitorpamplona.amethyst.commons.resources.terms_of_use
import com.vitorpamplona.amethyst.commons.ui.components.appendLink
import com.vitorpamplona.amethyst.commons.ui.stringRes

/** Where the terms of use and the privacy policy are published. */
const val TERMS_OF_USE_URL = "https://github.com/vitorpamplona/amethyst/blob/main/PRIVACY.md"

/**
 * The terms-of-use checkbox a first login must tick in the store builds (Google Play, the App
 * Store), whose user-generated-content rules ask for an agreement before sign-up.
 */
@Composable
fun StoreTermsGate(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showError: Boolean,
) {
    // One block, so the error hugs the row instead of taking a row of the form's spacing.
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        AcceptTerms(checked = checked, onCheckedChange = onCheckedChange, showError = showError)

        if (showError) {
            Text(
                text = stringRes(Res.string.acceptance_of_terms_is_required),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                // Under the text of the row, past its icon.
                modifier = Modifier.padding(start = 44.dp),
            )
        }
    }
}

/**
 * A row of the logged-off form in the look of its other toggle (`LoggedOffSwitchRow`): an icon,
 * the line with its link, and a checkbox at the end. The whole row ticks; the link inside the
 * line still opens the terms on its own.
 */
@Composable
private fun AcceptTerms(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showError: Boolean,
) {
    val uri = LocalUriHandler.current
    val primary = MaterialTheme.colorScheme.primary

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
                .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Icon(
            symbol = MaterialSymbols.Gavel,
            contentDescription = null,
            tint = if (showError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text =
                buildAnnotatedString {
                    append(stringRes(Res.string.i_accept_the))
                    appendLink(stringRes(Res.string.terms_of_use), primary) {
                        val _ =
                            runCatching {
                                uri.openUri(TERMS_OF_USE_URL)
                            }
                    }
                },
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        // Null: the row is the toggle, so the checkbox must not take the click for itself.
        Checkbox(checked = checked, onCheckedChange = null)
    }
}
