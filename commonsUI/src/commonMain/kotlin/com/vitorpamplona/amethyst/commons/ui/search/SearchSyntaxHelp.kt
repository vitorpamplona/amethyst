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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.search_help_dates_description
import com.vitorpamplona.amethyst.commons.resources.search_help_direct_description
import com.vitorpamplona.amethyst.commons.resources.search_help_direct_title
import com.vitorpamplona.amethyst.commons.resources.search_help_filters_title
import com.vitorpamplona.amethyst.commons.resources.search_help_from_description
import com.vitorpamplona.amethyst.commons.resources.search_help_intro
import com.vitorpamplona.amethyst.commons.resources.search_help_kind_description
import com.vitorpamplona.amethyst.commons.resources.search_help_network_description
import com.vitorpamplona.amethyst.commons.resources.search_help_relays_note
import com.vitorpamplona.amethyst.commons.resources.search_help_scopes_description
import com.vitorpamplona.amethyst.commons.resources.search_help_tags_description
import com.vitorpamplona.amethyst.commons.resources.search_help_title
import com.vitorpamplona.amethyst.commons.resources.search_help_to_description
import com.vitorpamplona.amethyst.commons.resources.search_help_words_description
import com.vitorpamplona.amethyst.commons.resources.search_help_words_title
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The syntax lines the help dialog shows. They are what the reader types, so they stay out of the
 * string catalog: a translated `OR` or `kind:` would teach syntax the parser does not accept.
 */
internal object SearchSyntaxExamples {
    const val WORDS = "\"exact phrase\"\nbitcoin OR nostr\n-spam"
    const val FROM = "from:npub1… text"
    const val TO = "to:npub1…  to:note1…  to:naddr1…"
    const val KIND = "kind:note  kind:article  kind:picture  kind:video\nkind:git  kind:reply  kind:media  kind:1"
    const val DATES = "since:2026-01-01  until:2026-12-31"
    const val TAGS = "#nostr  label:review/app  group:room-id"
    const val NETWORK = "lang:en  domain:example.com"
    const val SCOPES = "site:example.com  isbn:…  geo:…  isan:…  doi:…\npodcast:guid:…  podcast:item:guid:…  podcast:publisher:…"
    const val DIRECT = "npub1…  nprofile1…  note1…  nevent1…  naddr1…\nnostr:npub1…  d/name  id/name"
}

/** The search syntax reference, opened from the empty search screen and from the filters sheet. */
@Composable
fun SearchSyntaxHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.search_help_title)) },
        text = {
            SelectionContainer {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).keyboardVerticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = stringRes(Res.string.search_help_intro),
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    SearchHelpGroup(stringRes(Res.string.search_help_words_title)) {
                        SearchHelpExample(
                            syntax = SearchSyntaxExamples.WORDS,
                            description = stringRes(Res.string.search_help_words_description),
                        )
                    }

                    SearchHelpGroup(stringRes(Res.string.search_help_filters_title)) {
                        SearchHelpExample(
                            syntax = SearchSyntaxExamples.FROM,
                            description = stringRes(Res.string.search_help_from_description),
                        )
                        SearchHelpExample(
                            syntax = SearchSyntaxExamples.TO,
                            description = stringRes(Res.string.search_help_to_description),
                        )
                        SearchHelpExample(
                            syntax = SearchSyntaxExamples.KIND,
                            description = stringRes(Res.string.search_help_kind_description),
                        )
                        SearchHelpExample(
                            syntax = SearchSyntaxExamples.DATES,
                            description = stringRes(Res.string.search_help_dates_description),
                        )
                        SearchHelpExample(
                            syntax = SearchSyntaxExamples.TAGS,
                            description = stringRes(Res.string.search_help_tags_description),
                        )
                        SearchHelpExample(
                            syntax = SearchSyntaxExamples.NETWORK,
                            description = stringRes(Res.string.search_help_network_description),
                        )
                        SearchHelpExample(
                            syntax = SearchSyntaxExamples.SCOPES,
                            description = stringRes(Res.string.search_help_scopes_description),
                        )
                    }

                    SearchHelpGroup(stringRes(Res.string.search_help_direct_title)) {
                        SearchHelpExample(
                            syntax = SearchSyntaxExamples.DIRECT,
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
