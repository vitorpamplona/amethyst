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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts.authoring

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.podcast_edit_show
import com.vitorpamplona.amethyst.commons.resources.podcast_publishing_banner
import com.vitorpamplona.amethyst.commons.resources.podcast_section_about
import com.vitorpamplona.amethyst.commons.resources.podcast_section_links
import com.vitorpamplona.amethyst.commons.resources.podcast_show_author_label
import com.vitorpamplona.amethyst.commons.resources.podcast_show_categories_label
import com.vitorpamplona.amethyst.commons.resources.podcast_show_categories_placeholder
import com.vitorpamplona.amethyst.commons.resources.podcast_show_complete
import com.vitorpamplona.amethyst.commons.resources.podcast_show_copyright_label
import com.vitorpamplona.amethyst.commons.resources.podcast_show_cover_cta
import com.vitorpamplona.amethyst.commons.resources.podcast_show_cover_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_show_description_label
import com.vitorpamplona.amethyst.commons.resources.podcast_show_email_label
import com.vitorpamplona.amethyst.commons.resources.podcast_show_explicit
import com.vitorpamplona.amethyst.commons.resources.podcast_show_funding_label
import com.vitorpamplona.amethyst.commons.resources.podcast_show_funding_placeholder
import com.vitorpamplona.amethyst.commons.resources.podcast_show_language_label
import com.vitorpamplona.amethyst.commons.resources.podcast_show_language_placeholder
import com.vitorpamplona.amethyst.commons.resources.podcast_show_locked
import com.vitorpamplona.amethyst.commons.resources.podcast_show_title_label
import com.vitorpamplona.amethyst.commons.resources.podcast_show_title_placeholder
import com.vitorpamplona.amethyst.commons.resources.podcast_show_type_episodic
import com.vitorpamplona.amethyst.commons.resources.podcast_show_type_episodic_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_show_type_label
import com.vitorpamplona.amethyst.commons.resources.podcast_show_type_serial
import com.vitorpamplona.amethyst.commons.resources.podcast_show_type_serial_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_show_website_label
import com.vitorpamplona.amethyst.commons.resources.settings
import com.vitorpamplona.amethyst.commons.service.upload.ui.StrippingFailureDialog
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.GallerySelectSingle
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormRadioRow
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.SavingTopBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music.CoverImagePicker
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music.UploadInProgressBanner
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.compose.resources.StringResource

/**
 * Editor for the creator's Podcasting-2.0 show metadata (`kind:30078`, `d="podcast-metadata"`).
 * There is one show per account, so this is always create-or-edit of the same event. The cover on
 * top, then About (title, description, author, categories, language, copyright), Links (website,
 * email, funding), the show type as radio rows, the explicit / complete / locked switches in one
 * card, and the value-for-value split.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditPodcastShowScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val vm: EditPodcastShowViewModel = rememberViewModel { EditPodcastShowViewModel() }

    LaunchedEffect(accountViewModel) { vm.init(accountViewModel) }

    StrippingFailureDialog(vm.strippingFailureConfirmation)

    var wantsToPickCover by remember { mutableStateOf(false) }
    if (wantsToPickCover) {
        GallerySelectSingle(
            onImageUri = { picked ->
                wantsToPickCover = false
                vm.setPickedCover(if (picked != null) persistentListOf(picked) else persistentListOf())
            },
        )
    }

    val isBusy = vm.isSending.value
    LaunchedEffect(vm) { vm.completionEvents.collect { nav.popBack() } }

    Scaffold(
        topBar = {
            SavingTopBar(
                titleRes = Res.string.podcast_edit_show,
                onCancel = { nav.popBack() },
                isActive = { vm.isValid() && !isBusy },
                onPost = {
                    if (!vm.isValid() || isBusy) return@SavingTopBar
                    vm.saveAndPublish(accountViewModel)
                },
            )
        },
    ) { pad ->
        Surface(
            modifier =
                Modifier
                    .padding(pad)
                    .consumeWindowInsets(pad)
                    .imePaddingSafe(),
        ) {
            FormScreenColumn {
                if (isBusy) UploadInProgressBanner(Res.string.podcast_publishing_banner)

                CoverImagePicker(
                    cover = vm.coverMedia.value,
                    existingUrl = vm.coverUrl.value,
                    onPick = { wantsToPickCover = true },
                    onDelete = { vm.clearPickedCover() },
                    accountViewModel = accountViewModel,
                    enabled = !isBusy,
                    ctaRes = Res.string.podcast_show_cover_cta,
                    hintRes = Res.string.podcast_show_cover_hint,
                )

                FormSection(Res.string.podcast_section_about) {
                    LabeledField(Res.string.podcast_show_title_label) {
                        FormProseField(
                            value = vm.title.value,
                            onValueChange = { vm.title.value = it },
                            placeholder = stringRes(Res.string.podcast_show_title_placeholder),
                            minLines = 1,
                            maxLines = 1,
                            isError = vm.title.value.isBlank(),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                        )
                    }

                    LabeledField(Res.string.podcast_show_description_label) {
                        FormProseField(
                            value = vm.description.value,
                            onValueChange = { vm.description.value = it },
                            minLines = 4,
                        )
                    }

                    Field(vm.author, Res.string.podcast_show_author_label, MaterialSymbols.Person, capitalization = KeyboardCapitalization.Words)
                    Field(vm.categories, Res.string.podcast_show_categories_label, MaterialSymbols.Tag, Res.string.podcast_show_categories_placeholder)
                    Field(vm.language, Res.string.podcast_show_language_label, MaterialSymbols.Translate, Res.string.podcast_show_language_placeholder, capitalization = KeyboardCapitalization.None)
                    Field(vm.copyright, Res.string.podcast_show_copyright_label, null)
                }

                FormSection(Res.string.podcast_section_links) {
                    Field(vm.website, Res.string.podcast_show_website_label, MaterialSymbols.Public, placeholder = null, keyboardType = KeyboardType.Uri)
                    Field(vm.email, Res.string.podcast_show_email_label, MaterialSymbols.Mail, placeholder = null, keyboardType = KeyboardType.Email)
                    Field(vm.funding, Res.string.podcast_show_funding_label, MaterialSymbols.Bolt, Res.string.podcast_show_funding_placeholder, keyboardType = KeyboardType.Uri)
                }

                FormSection(Res.string.podcast_show_type_label) {
                    // Episodic vs serial; a blank type reads as episodic, the spec's default.
                    val serial = vm.type.value == "serial"
                    FormCard {
                        Column(Modifier.selectableGroup()) {
                            FormRadioRow(
                                title = stringRes(Res.string.podcast_show_type_episodic),
                                subtitle = stringRes(Res.string.podcast_show_type_episodic_hint),
                                selected = vm.type.value == "episodic" || vm.type.value.isBlank(),
                                onClick = { vm.type.value = "episodic" },
                            )
                            FormDivider()
                            FormRadioRow(
                                title = stringRes(Res.string.podcast_show_type_serial),
                                subtitle = stringRes(Res.string.podcast_show_type_serial_hint),
                                selected = serial,
                                onClick = { vm.type.value = "serial" },
                            )
                        }
                    }
                }

                FormSection(Res.string.settings) {
                    FormCard {
                        FormSwitchRow(
                            title = stringRes(Res.string.podcast_show_explicit),
                            checked = vm.explicit.value,
                            onCheckedChange = { vm.explicit.value = it },
                            icon = MaterialSymbols.Warning,
                        )
                        FormDivider(FormDividerIconIndent)
                        FormSwitchRow(
                            title = stringRes(Res.string.podcast_show_complete),
                            checked = vm.complete.value,
                            onCheckedChange = { vm.complete.value = it },
                            icon = MaterialSymbols.DoneAll,
                        )
                        FormDivider(FormDividerIconIndent)
                        FormSwitchRow(
                            title = stringRes(Res.string.podcast_show_locked),
                            checked = vm.locked.value,
                            onCheckedChange = { vm.locked.value = it },
                            icon = MaterialSymbols.Lock,
                        )
                    }
                }

                V4VSplitEditor(vm.splitEditor, accountViewModel)
            }
        }
    }
}

@Composable
private fun Field(
    state: MutableState<String>,
    labelRes: StringResource,
    icon: MaterialSymbol?,
    placeholder: StringResource? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    LabeledField(labelRes) {
        FormTextField(
            value = state.value,
            onValueChange = { state.value = it },
            placeholder = placeholder?.let { stringRes(it) },
            leadingIcon = icon,
            keyboardOptions =
                KeyboardOptions(
                    capitalization = if (keyboardType == KeyboardType.Text) capitalization else KeyboardCapitalization.None,
                    keyboardType = keyboardType,
                    imeAction = ImeAction.Next,
                ),
        )
    }
}
