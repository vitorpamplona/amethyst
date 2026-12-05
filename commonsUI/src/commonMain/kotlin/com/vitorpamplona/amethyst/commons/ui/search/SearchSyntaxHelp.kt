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
package com.vitorpamplona.amethyst.commons.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.search_help_dates_description
import com.vitorpamplona.amethyst.commons.resources.search_help_dates_example
import com.vitorpamplona.amethyst.commons.resources.search_help_direct_description
import com.vitorpamplona.amethyst.commons.resources.search_help_direct_example
import com.vitorpamplona.amethyst.commons.resources.search_help_direct_title
import com.vitorpamplona.amethyst.commons.resources.search_help_filters_title
import com.vitorpamplona.amethyst.commons.resources.search_help_from_description
import com.vitorpamplona.amethyst.commons.resources.search_help_from_example
import com.vitorpamplona.amethyst.commons.resources.search_help_intro
import com.vitorpamplona.amethyst.commons.resources.search_help_kind_description
import com.vitorpamplona.amethyst.commons.resources.search_help_kind_example
import com.vitorpamplona.amethyst.commons.resources.search_help_network_description
import com.vitorpamplona.amethyst.commons.resources.search_help_network_example
import com.vitorpamplona.amethyst.commons.resources.search_help_relays_note
import com.vitorpamplona.amethyst.commons.resources.search_help_scopes_description
import com.vitorpamplona.amethyst.commons.resources.search_help_scopes_example
import com.vitorpamplona.amethyst.commons.resources.search_help_tags_description
import com.vitorpamplona.amethyst.commons.resources.search_help_tags_example
import com.vitorpamplona.amethyst.commons.resources.search_help_title
import com.vitorpamplona.amethyst.commons.resources.search_help_to_description
import com.vitorpamplona.amethyst.commons.resources.search_help_to_example
import com.vitorpamplona.amethyst.commons.resources.search_help_words_description
import com.vitorpamplona.amethyst.commons.resources.search_help_words_example
import com.vitorpamplona.amethyst.commons.resources.search_help_words_title
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.stringRes

/** A touch-friendly help button; large screens also name it with a hover tooltip. */
@Composable
fun SearchSyntaxHelpButton(modifier: Modifier = Modifier) {
    var showHelp by rememberSaveable { mutableStateOf(false) }
    val label = stringRes(Res.string.search_help_title)

    HoverTooltip(label) {
        IconButton(onClick = { showHelp = true }, modifier = modifier) {
            Icon(
                symbol = MaterialSymbols.Info,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showHelp) {
        SearchSyntaxHelpDialog(onDismiss = { showHelp = false })
    }
}

@Composable
private fun SearchSyntaxHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.search_help_title)) },
        text = {
            SelectionContainer {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = stringRes(Res.string.search_help_intro),
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    SearchHelpGroup(stringRes(Res.string.search_help_words_title)) {
                        SearchHelpExample(
                            syntax = stringRes(Res.string.search_help_words_example),
                            description = stringRes(Res.string.search_help_words_description),
                        )
                    }

                    SearchHelpGroup(stringRes(Res.string.search_help_filters_title)) {
                        SearchHelpExample(
                            syntax = stringRes(Res.string.search_help_from_example),
                            description = stringRes(Res.string.search_help_from_description),
                        )
                        SearchHelpExample(
                            syntax = stringRes(Res.string.search_help_to_example),
                            description = stringRes(Res.string.search_help_to_description),
                        )
                        SearchHelpExample(
                            syntax = stringRes(Res.string.search_help_kind_example),
                            description = stringRes(Res.string.search_help_kind_description),
                        )
                        SearchHelpExample(
                            syntax = stringRes(Res.string.search_help_dates_example),
                            description = stringRes(Res.string.search_help_dates_description),
                        )
                        SearchHelpExample(
                            syntax = stringRes(Res.string.search_help_tags_example),
                            description = stringRes(Res.string.search_help_tags_description),
                        )
                        SearchHelpExample(
                            syntax = stringRes(Res.string.search_help_network_example),
                            description = stringRes(Res.string.search_help_network_description),
                        )
                        SearchHelpExample(
                            syntax = stringRes(Res.string.search_help_scopes_example),
                            description = stringRes(Res.string.search_help_scopes_description),
                        )
                    }

                    SearchHelpGroup(stringRes(Res.string.search_help_direct_title)) {
                        SearchHelpExample(
                            syntax = stringRes(Res.string.search_help_direct_example),
                            description = stringRes(Res.string.search_help_direct_description),
                        )
                    }

                    Text(
                        text = stringRes(Res.string.search_help_relays_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.close))
            }
        },
    )
}

@Composable
private fun SearchHelpGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        content()
    }
}

@Composable
private fun SearchHelpExample(
    syntax: String,
    description: String,
) {
    Column {
        Text(
            text = syntax,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}
