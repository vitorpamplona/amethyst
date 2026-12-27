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
package com.vitorpamplona.amethyst.commons.nip23LongContent.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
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
import com.vitorpamplona.amethyst.commons.resources.add_a_tag
import com.vitorpamplona.amethyst.commons.resources.metadata_panel_banner_url
import com.vitorpamplona.amethyst.commons.resources.metadata_panel_remove_tag
import com.vitorpamplona.amethyst.commons.resources.metadata_panel_slug
import com.vitorpamplona.amethyst.commons.resources.metadata_panel_slug_description
import com.vitorpamplona.amethyst.commons.resources.metadata_panel_summary
import com.vitorpamplona.amethyst.commons.resources.metadata_panel_title
import com.vitorpamplona.amethyst.commons.resources.tags_label
import com.vitorpamplona.amethyst.commons.resources.url_slug_placeholder
import com.vitorpamplona.amethyst.commons.ui.components.ChipsInputField
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.stringRes

private const val TITLE_MAX = 256
private const val SUMMARY_MAX = 1024

/**
 * Form fields for article metadata: title, summary, banner, tags, slug, in the form kit's look
 * (a short label above each field, its counter or helper below).
 */
@Composable
fun MetadataPanel(
    title: String,
    onTitleChange: (String) -> Unit,
    summary: String,
    onSummaryChange: (String) -> Unit,
    bannerUrl: String,
    onBannerUrlChange: (String) -> Unit,
    tags: List<String>,
    onTagsChange: (List<String>) -> Unit,
    slug: String,
    onSlugChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var tagInput by remember { mutableStateOf("") }

    fun commitTags() {
        val added =
            tagInput
                .split(',', ' ', '\n')
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() && it !in tags }
                .distinct()
        if (added.isNotEmpty()) onTagsChange(tags + added)
        tagInput = ""
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
    ) {
        LabeledField(Res.string.metadata_panel_title, counter = "${title.length}/$TITLE_MAX") {
            FormProseField(
                value = title,
                onValueChange = onTitleChange,
                maxLength = TITLE_MAX,
                minLines = 1,
                maxLines = 1,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            )
        }

        LabeledField(Res.string.metadata_panel_summary, counter = "${summary.length}/$SUMMARY_MAX") {
            FormProseField(
                value = summary,
                onValueChange = onSummaryChange,
                maxLength = SUMMARY_MAX,
                minLines = 2,
                maxLines = 4,
            )
        }

        LabeledField(Res.string.metadata_panel_banner_url) {
            FormTextField(
                value = bannerUrl,
                onValueChange = onBannerUrlChange,
                placeholder = "https://",
                leadingIcon = MaterialSymbols.Image,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
        }

        LabeledField(Res.string.tags_label) {
            ChipsInputField(
                items = tags,
                draft = tagInput,
                onDraftChange = { tagInput = it },
                onCommit = { commitTags() },
                onRemove = { onTagsChange(tags - it) },
                removeDescription = { stringRes(Res.string.metadata_panel_remove_tag, it) },
                placeholder = stringRes(Res.string.add_a_tag),
                leadingIcon = MaterialSymbols.Tag,
            )
        }

        LabeledField(Res.string.metadata_panel_slug, helper = stringRes(Res.string.metadata_panel_slug_description)) {
            FormTextField(
                value = slug,
                onValueChange = onSlugChange,
                placeholder = stringRes(Res.string.url_slug_placeholder),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri),
            )
        }
    }
}
