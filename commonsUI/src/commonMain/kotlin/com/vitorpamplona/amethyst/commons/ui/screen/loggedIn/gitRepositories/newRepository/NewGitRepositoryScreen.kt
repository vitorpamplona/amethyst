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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepositories.newRepository

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip34Git.create.NewGitRepositoryViewModel
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitIconTile
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_new_repository
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_add_server
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_advanced_summary
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_description_placeholder
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_euc
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_euc_help
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_euc_invalid
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_hosting_help
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_identifier
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_identifier_help
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_identifier_taken
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_invalid_server
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_name_placeholder
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_no_hosting
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_other_clone_urls
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_relays
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_remove_topic
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_section_about
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_section_advanced
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_section_hosting
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_topics
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_topics_placeholder
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_untitled
import com.vitorpamplona.amethyst.commons.resources.git_new_repository_web_urls
import com.vitorpamplona.amethyst.commons.resources.git_repo_settings_description
import com.vitorpamplona.amethyst.commons.resources.git_repo_settings_name
import com.vitorpamplona.amethyst.commons.ui.components.CommandLine
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.formFieldLabel
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.CreatingTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerCardShape
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionBadge
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionIcon
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerSwitchTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileShape
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileSpacing
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerCardColor
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerTileColor
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

private val PreviewShape = RoundedCornerShape(24.dp)
private val InsetShape = RoundedCornerShape(12.dp)
private val Mono = TextStyle(fontFamily = FontFamily.Monospace)

/**
 * Announces a new NIP-34 repository. A live preview of the repository card sits on top and
 * follows the form: name, `npub/identifier` address, description, topics and the
 * `git clone nostr://…` line to copy. Below it, About, Hosting (GRASP servers as chips) and a
 * folded Advanced section for the fields most people never touch.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewGitRepositoryScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val model: NewGitRepositoryViewModel = rememberViewModel { NewGitRepositoryViewModel() }

    LaunchedEffect(accountViewModel.account) {
        model.init(accountViewModel.account)
    }

    val shortNpub = remember(accountViewModel) { accountViewModel.userProfile().pubkeyDisplayHex() }

    Scaffold(
        topBar = {
            CreatingTopBar(
                titleRes = Res.string.git_new_repository,
                isActive = model::canCreate,
                onCancel = { nav.popBack() },
                onPost = {
                    model.create(accountViewModel) { route ->
                        nav.popBack()
                        nav.nav(route)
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
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .keyboardVerticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RepositoryPreviewCard(model, shortNpub)
                    if (model.isCreating) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().clip(InsetShape))
                    }
                }

                ComposerOptionCard(icon = MaterialSymbols.Info, title = stringRes(Res.string.git_new_repository_section_about)) {
                    AboutFields(model, shortNpub)
                }

                ComposerOptionCard(icon = MaterialSymbols.Dns, title = stringRes(Res.string.git_new_repository_section_hosting)) {
                    ComposerHelpText(stringRes(Res.string.git_new_repository_hosting_help))
                    HostingFields(model)
                }

                AdvancedSection(model)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Live preview
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepositoryPreviewCard(
    model: NewGitRepositoryViewModel,
    shortNpub: String,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(PreviewShape)
                .background(Brush.linearGradient(listOf(colors.primary.copy(alpha = 0.26f), colors.secondary.copy(alpha = 0.08f))))
                .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            GitIconTile()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val untitled = model.name.isBlank()
                Text(
                    text = if (untitled) stringRes(Res.string.git_new_repository_untitled) else model.name.trim(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (untitled) colors.grayText else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$shortNpub/${model.identifier.trim().ifEmpty { "…" }}",
                    style = MaterialTheme.typography.labelMedium.merge(Mono),
                    color = colors.grayText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (model.description.isNotBlank()) {
            Text(
                text = model.description.trim(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (model.topics.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                model.topics.forEach { TopicPill(it) }
            }
        }

        // npub is "" for the frame before init() runs; a command without it would be wrong to copy.
        if (model.npub.isNotEmpty()) {
            val cloneUrl = model.nostrCloneUrl
            CommandLine(
                command = "git clone $cloneUrl",
                display = "git clone ${cloneUrl.replace(model.npub, shortNpub)}" + if (model.identifier.isBlank()) "…" else "",
            )
        }
    }
}

@Composable
private fun TopicPill(topic: String) {
    Text(
        text = "#$topic",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

// ---------------------------------------------------------------------------
// Sections
// ---------------------------------------------------------------------------

/** Space between the labelled fields of a card: more than between tiles, so each label reads with its field. */
private val LabeledFieldSpacing = 14.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AboutFields(
    model: NewGitRepositoryViewModel,
    shortNpub: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(LabeledFieldSpacing)) {
        LabeledField(Res.string.git_repo_settings_name) {
            ComposerTextTile(
                value = model.name,
                onValueChange = { model.name = it },
                placeholder = stringRes(Res.string.git_new_repository_name_placeholder),
                prose = false,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                modifier = Modifier.formFieldLabel(),
            )
        }

        LabeledField(
            label = Res.string.git_new_repository_identifier,
            helper = stringRes(if (model.isIdentifierTaken) Res.string.git_new_repository_identifier_taken else Res.string.git_new_repository_identifier_help),
            isError = model.isIdentifierTaken,
        ) {
            GitTextTile(
                value = model.identifier,
                onValueChange = { model.updateIdentifier(it) },
                prefix = "$shortNpub/",
                mono = true,
                isError = model.isIdentifierTaken,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
        }

        LabeledField(Res.string.git_repo_settings_description) {
            ComposerTextTile(
                value = model.description,
                onValueChange = { model.description = it },
                placeholder = stringRes(Res.string.git_new_repository_description_placeholder),
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.formFieldLabel(),
            )
        }

        LabeledField(Res.string.git_new_repository_topics) {
            // The topics typed so far as removable chips, and a draft that commits on a comma, a
            // space, a newline or Done.
            Column(verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
                if (model.topics.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
                        model.topics.forEach { topic ->
                            val remove = stringRes(Res.string.git_new_repository_remove_topic, topic)
                            InputChip(
                                selected = true,
                                onClick = { model.removeTopic(topic) },
                                label = { Text("#$topic") },
                                trailingIcon = { Icon(MaterialSymbols.Close, contentDescription = remove, modifier = Modifier.size(16.dp)) },
                                shape = ComposerTileShape,
                            )
                        }
                    }
                }
                GitTextTile(
                    value = model.topicDraft,
                    onValueChange = { value ->
                        model.topicDraft = value
                        if (value.endsWith(',') || value.endsWith(' ') || value.endsWith('\n')) model.commitTopicDraft()
                    },
                    placeholder = stringRes(Res.string.git_new_repository_topics_placeholder),
                    leadingIcon = MaterialSymbols.Tag,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { model.commitTopicDraft() }),
                )
            }
        }
    }
}

@Composable
private fun HostingFields(model: NewGitRepositoryViewModel) {
    model.graspServers.forEach { choice ->
        ComposerSwitchTile(
            title = choice.server,
            subtitle = null,
            icon = MaterialSymbols.Dns,
            checked = choice.selected,
            onChange = { model.toggleGraspServer(choice.server) },
        )
    }

    val canAdd = model.serverDraft.isNotBlank() && model.isServerDraftValid
    GitTextTile(
        value = model.serverDraft,
        onValueChange = { model.serverDraft = it },
        placeholder = stringRes(Res.string.git_new_repository_add_server),
        leadingIcon = MaterialSymbols.Dns,
        trailingIcon = {
            IconButton(onClick = { model.addServerDraft() }, enabled = canAdd) {
                Icon(
                    MaterialSymbols.Add,
                    contentDescription = stringRes(Res.string.git_new_repository_add_server),
                    tint = if (canAdd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText,
                )
            }
        },
        isError = !model.isServerDraftValid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { model.addServerDraft() }),
    )
    if (!model.isServerDraftValid) {
        ErrorText(stringRes(Res.string.git_new_repository_invalid_server, model.serverDraft.trim()))
    }

    AnimatedVisibility(visible = model.selectedGraspServers.isEmpty() && model.cloneUrls.isBlank()) {
        ErrorText(stringRes(Res.string.git_new_repository_no_hosting))
    }
}

@Composable
private fun ErrorText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

/**
 * The fields most people never touch, folded: a section card whose header row opens and closes
 * it, its chevron where other cards put nothing.
 */
@Composable
private fun AdvancedSection(model: NewGitRepositoryViewModel) {
    var expanded by rememberSaveable { mutableStateOf(model.hasAdvancedInput) }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(ComposerCardShape)
                .background(composerCardColor()),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .heightIn(min = 56.dp)
                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ComposerOptionBadge { ComposerOptionIcon(MaterialSymbols.Tune) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringRes(Res.string.git_new_repository_section_advanced),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringRes(Res.string.git_new_repository_advanced_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                if (expanded) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(LabeledFieldSpacing),
            ) {
                LabeledField(
                    label = Res.string.git_new_repository_euc,
                    helper = stringRes(if (model.isCommitValid) Res.string.git_new_repository_euc_help else Res.string.git_new_repository_euc_invalid),
                    isError = !model.isCommitValid,
                ) {
                    GitTextTile(
                        value = model.earliestCommit,
                        onValueChange = { model.earliestCommit = it },
                        placeholder = "3c7af0b95a53d7d9…",
                        mono = true,
                        isError = !model.isCommitValid,
                    )
                }
                LabeledField(Res.string.git_new_repository_other_clone_urls) {
                    ComposerTextTile(
                        value = model.cloneUrls,
                        onValueChange = { model.cloneUrls = it },
                        placeholder = "https://",
                        prose = false,
                        maxLines = Int.MAX_VALUE,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.formFieldLabel(),
                    )
                }
                LabeledField(Res.string.git_new_repository_web_urls) {
                    ComposerTextTile(
                        value = model.webUrls,
                        onValueChange = { model.webUrls = it },
                        placeholder = "https://",
                        prose = false,
                        maxLines = Int.MAX_VALUE,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.formFieldLabel(),
                    )
                }
                val invalidRelay = model.invalidRelay
                LabeledField(
                    label = Res.string.git_new_repository_relays,
                    helper = invalidRelay?.let { stringRes(Res.string.git_new_repository_invalid_server, it) },
                    isError = invalidRelay != null,
                ) {
                    ComposerTextTile(
                        value = model.relays,
                        onValueChange = { model.relays = it },
                        placeholder = "wss://",
                        prose = false,
                        isError = invalidRelay != null,
                        maxLines = Int.MAX_VALUE,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.formFieldLabel(),
                    )
                }
            }
        }
    }
}

/**
 * A [ComposerTextTile] for the fields it has no slot for: an address prefix, monospace text
 * (identifiers, commit hashes), an inline add button and an action on Done.
 */
@Composable
private fun GitTextTile(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String? = null,
    prefix: String? = null,
    leadingIcon: MaterialSymbol? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    mono: Boolean = false,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val fill = composerTileColor()
    val textStyle = if (mono) MaterialTheme.typography.bodyMedium.merge(Mono) else MaterialTheme.typography.bodyMedium
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = textStyle,
        placeholder = placeholder?.let { { Text(it, style = textStyle) } },
        prefix = prefix?.let { { Text(it, style = textStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        leadingIcon =
            leadingIcon?.let {
                { Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
            },
        trailingIcon = trailingIcon,
        isError = isError,
        singleLine = true,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        shape = ComposerTileShape,
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = fill,
                unfocusedContainerColor = fill,
                disabledContainerColor = fill,
                errorContainerColor = fill,
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent,
            ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).formFieldLabel(),
    )
}
