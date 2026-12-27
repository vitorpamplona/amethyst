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
package com.vitorpamplona.amethyst.commons.ui.actions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.nip01UserMetadata.IdentityProofs
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.about_me
import com.vitorpamplona.amethyst.commons.resources.attestation_invalid
import com.vitorpamplona.amethyst.commons.resources.bluesky
import com.vitorpamplona.amethyst.commons.resources.bluesky_proof_url_template
import com.vitorpamplona.amethyst.commons.resources.clink_offer_label
import com.vitorpamplona.amethyst.commons.resources.collapse
import com.vitorpamplona.amethyst.commons.resources.copy_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.discord
import com.vitorpamplona.amethyst.commons.resources.discord_proof_url_template
import com.vitorpamplona.amethyst.commons.resources.discord_username
import com.vitorpamplona.amethyst.commons.resources.display_name
import com.vitorpamplona.amethyst.commons.resources.expand
import com.vitorpamplona.amethyst.commons.resources.github
import com.vitorpamplona.amethyst.commons.resources.github_proof_url_template
import com.vitorpamplona.amethyst.commons.resources.lightning_address
import com.vitorpamplona.amethyst.commons.resources.lnurl
import com.vitorpamplona.amethyst.commons.resources.mastodon
import com.vitorpamplona.amethyst.commons.resources.mastodon_proof_url_template
import com.vitorpamplona.amethyst.commons.resources.new_user_metadata_banner_hint
import com.vitorpamplona.amethyst.commons.resources.new_user_metadata_lightning_address_hint
import com.vitorpamplona.amethyst.commons.resources.new_user_metadata_nip05_hint
import com.vitorpamplona.amethyst.commons.resources.new_user_metadata_picture_hint
import com.vitorpamplona.amethyst.commons.resources.new_user_metadata_pronouns_hint
import com.vitorpamplona.amethyst.commons.resources.new_user_metadata_section_links
import com.vitorpamplona.amethyst.commons.resources.new_user_metadata_section_payments
import com.vitorpamplona.amethyst.commons.resources.new_user_metadata_website_hint
import com.vitorpamplona.amethyst.commons.resources.nip_05
import com.vitorpamplona.amethyst.commons.resources.pictures
import com.vitorpamplona.amethyst.commons.resources.profile
import com.vitorpamplona.amethyst.commons.resources.profile_banner
import com.vitorpamplona.amethyst.commons.resources.profile_image
import com.vitorpamplona.amethyst.commons.resources.pronouns
import com.vitorpamplona.amethyst.commons.resources.social_proof
import com.vitorpamplona.amethyst.commons.resources.social_proof_instructions
import com.vitorpamplona.amethyst.commons.resources.twitter
import com.vitorpamplona.amethyst.commons.resources.twitter_proof_url_template
import com.vitorpamplona.amethyst.commons.resources.username
import com.vitorpamplona.amethyst.commons.resources.website
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SelectSingleFromGallery
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.SavingTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.ImageCropShape
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

private val UrlKeyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)
private val AddressKeyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
private val CodeKeyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next)

/**
 * Edits the user's kind-0 profile. The fields are grouped the way people think about a profile:
 * who you are (names, pronouns, bio), your pictures, where you are on the web, how to pay you,
 * and a folded Social proof section for linking outside accounts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewUserMetadataScreen(
    nav: INav,
    accountViewModel: AccountViewModel,
) {
    val postViewModel: NewUserMetadataViewModel = rememberViewModel { NewUserMetadataViewModel() }
    postViewModel.init(accountViewModel)

    val socialExpanded = rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(postViewModel, accountViewModel) {
        postViewModel.load()

        // Auto-expand social proofs if any have data
        if (postViewModel.hasIdentities()) {
            socialExpanded.value = true
        }
    }

    Scaffold(
        topBar = {
            SavingTopBar(
                titleRes = Res.string.profile,
                isActive = { postViewModel.identityProblems.isEmpty() },
                onCancel = {
                    nav.popBack()
                },
                onPost = {
                    if (!postViewModel.refusesSecretKey()) {
                        accountViewModel.launchSigner {
                            postViewModel.create()
                        }
                        nav.popBack()
                    }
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
                FormSection {
                    IdentityFields(postViewModel)
                }

                FormSection(Res.string.pictures) {
                    PictureFields(postViewModel, accountViewModel)
                }

                FormSection(Res.string.new_user_metadata_section_links) {
                    LinkFields(postViewModel)
                }

                FormSection(Res.string.new_user_metadata_section_payments) {
                    PaymentFields(postViewModel)
                }

                ExpandableFormSection(
                    title = stringRes(Res.string.social_proof),
                    subtitle = stringRes(Res.string.social_proof_instructions),
                    expanded = socialExpanded,
                ) {
                    SocialProofFields(postViewModel)
                }
            }
        }
    }
}

@Composable
private fun IdentityFields(postViewModel: NewUserMetadataViewModel) {
    LabeledField(Res.string.username) {
        FormTextField(
            value = postViewModel.name.value,
            onValueChange = { postViewModel.name.value = it },
            prefix = "@",
            keyboardOptions = CodeKeyboard,
        )
    }

    LabeledField(Res.string.display_name) {
        FormTextField(
            value = postViewModel.displayName.value,
            onValueChange = { postViewModel.displayName.value = it },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        )
    }

    LabeledField(Res.string.pronouns) {
        FormTextField(
            value = postViewModel.pronouns.value,
            onValueChange = { postViewModel.pronouns.value = it },
            placeholder = stringRes(Res.string.new_user_metadata_pronouns_hint),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Next),
        )
    }

    LabeledField(Res.string.about_me) {
        FormProseField(
            value = postViewModel.about.value,
            onValueChange = { postViewModel.about.value = it },
            minLines = 3,
            maxLines = 10,
        )
    }
}

@Composable
private fun PictureFields(
    postViewModel: NewUserMetadataViewModel,
    accountViewModel: AccountViewModel,
) {
    LabeledField(Res.string.profile_image) {
        FormTextField(
            value = postViewModel.picture.value,
            onValueChange = { postViewModel.picture.value = it },
            placeholder = stringRes(Res.string.new_user_metadata_picture_hint),
            keyboardOptions = UrlKeyboard,
            leadingContent = {
                SelectSingleFromGallery(
                    isUploading = postViewModel.isUploadingImageForPicture,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 5.dp),
                    crop = ImageCropShape.Avatar,
                    uploader = accountViewModel.mediaUploader,
                ) {
                    postViewModel.uploadForPicture(it, accountViewModel.mediaUploader, onError = accountViewModel.toastManager::toast)
                }
            },
        )
    }

    LabeledField(Res.string.profile_banner) {
        FormTextField(
            value = postViewModel.banner.value,
            onValueChange = { postViewModel.banner.value = it },
            placeholder = stringRes(Res.string.new_user_metadata_banner_hint),
            keyboardOptions = UrlKeyboard,
            leadingContent = {
                SelectSingleFromGallery(
                    isUploading = postViewModel.isUploadingImageForBanner,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 5.dp),
                    crop = ImageCropShape.Banner,
                    uploader = accountViewModel.mediaUploader,
                ) {
                    postViewModel.uploadForBanner(it, accountViewModel.mediaUploader, onError = accountViewModel.toastManager::toast)
                }
            },
        )
    }
}

@Composable
private fun LinkFields(postViewModel: NewUserMetadataViewModel) {
    LabeledField(Res.string.nip_05) {
        FormTextField(
            value = postViewModel.nip05.value,
            onValueChange = { postViewModel.nip05.value = it },
            placeholder = stringRes(Res.string.new_user_metadata_nip05_hint),
            leadingIcon = MaterialSymbols.AlternateEmail,
            keyboardOptions = AddressKeyboard,
        )
    }

    LabeledField(Res.string.website) {
        FormTextField(
            value = postViewModel.website.value,
            onValueChange = { postViewModel.website.value = it },
            placeholder = stringRes(Res.string.new_user_metadata_website_hint),
            leadingIcon = MaterialSymbols.Language,
            keyboardOptions = UrlKeyboard,
        )
    }
}

@Composable
private fun PaymentFields(postViewModel: NewUserMetadataViewModel) {
    LabeledField(Res.string.lightning_address) {
        FormTextField(
            value = postViewModel.lnAddress.value,
            onValueChange = { postViewModel.lnAddress.value = it },
            placeholder = stringRes(Res.string.new_user_metadata_lightning_address_hint),
            leadingIcon = MaterialSymbols.Bolt,
            keyboardOptions = AddressKeyboard,
        )
    }

    LabeledField(Res.string.lnurl) {
        FormTextField(
            value = postViewModel.lnURL.value,
            onValueChange = { postViewModel.lnURL.value = it },
            placeholder = "LNURL1\u2026",
            keyboardOptions = CodeKeyboard,
        )
    }

    LabeledField(Res.string.clink_offer_label) {
        FormTextField(
            value = postViewModel.clinkOffer.value,
            onValueChange = { postViewModel.clinkOffer.value = it },
            placeholder = "noffer1\u2026",
            keyboardOptions = CodeKeyboard,
        )
    }
}

@Composable
private fun SocialProofFields(postViewModel: NewUserMetadataViewModel) {
    IdentityProofText(postViewModel.identityProofText())

    ProofField(Res.string.twitter, Res.string.twitter_proof_url_template, IdentityProofs.Field.TWITTER, postViewModel.twitter, postViewModel)
    ProofField(Res.string.mastodon, Res.string.mastodon_proof_url_template, IdentityProofs.Field.MASTODON, postViewModel.mastodon, postViewModel)
    ProofField(Res.string.github, Res.string.github_proof_url_template, IdentityProofs.Field.GITHUB, postViewModel.github, postViewModel)
    ProofField(Res.string.bluesky, Res.string.bluesky_proof_url_template, IdentityProofs.Field.BLUESKY, postViewModel.bluesky, postViewModel)
    ProofField(Res.string.discord_username, null, IdentityProofs.Field.DISCORD_USERNAME, postViewModel.discordUsername, postViewModel, keyboard = CodeKeyboard)
    ProofField(Res.string.discord, Res.string.discord_proof_url_template, IdentityProofs.Field.DISCORD, postViewModel.discord, postViewModel)
}

/** One social account's proof link, red with "Invalid" under it while it doesn't validate. */
@Composable
private fun ProofField(
    label: StringResource,
    placeholder: StringResource?,
    field: IdentityProofs.Field,
    state: MutableState<String>,
    postViewModel: NewUserMetadataViewModel,
    keyboard: KeyboardOptions = UrlKeyboard,
) {
    val isInvalid = field in postViewModel.identityProblems
    LabeledField(
        label = label,
        helper = if (isInvalid) stringRes(Res.string.attestation_invalid) else null,
        isError = isInvalid,
    ) {
        FormTextField(
            value = state.value,
            onValueChange = { state.value = it },
            placeholder = placeholder?.let { stringRes(it) },
            isError = isInvalid,
            keyboardOptions = keyboard,
        )
    }
}

/** What each account has to post for its proof to count, ready to copy. */
@Composable
private fun IdentityProofText(proof: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    FormTextField(
        value = proof,
        onValueChange = {},
        readOnly = true,
        singleLine = false,
        maxLines = 4,
        textStyle = MaterialTheme.typography.bodySmall,
        trailingIcon = {
            IconButton(onClick = { scope.launch { clipboard.setText(proof) } }) {
                Icon(
                    symbol = MaterialSymbols.ContentCopy,
                    contentDescription = stringRes(Res.string.copy_to_clipboard),
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    )
}

/**
 * A [FormSection] whose header folds it: the title and a one-line [subtitle] beside a chevron,
 * then [content] with the form's field spacing while [expanded].
 */
@Composable
private fun ExpandableFormSection(
    title: String,
    subtitle: String,
    expanded: MutableState<Boolean>,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { expanded.value = !expanded.value }
                    .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                )
            }
            Icon(
                symbol = if (expanded.value) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore,
                contentDescription = if (expanded.value) stringRes(Res.string.collapse) else stringRes(Res.string.expand),
                tint = MaterialTheme.colorScheme.grayText,
            )
        }

        AnimatedVisibility(
            visible = expanded.value,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(
                modifier = Modifier.padding(top = FormFieldSpacing, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
                content = content,
            )
        }
    }
}
