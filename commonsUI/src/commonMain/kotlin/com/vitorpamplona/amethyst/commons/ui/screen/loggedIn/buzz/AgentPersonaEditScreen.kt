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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.buzz.AgentPersonaEditViewModel
import com.vitorpamplona.amethyst.commons.buzz.ui.DropdownOption
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.agent_console_row_model
import com.vitorpamplona.amethyst.commons.resources.agent_console_row_provider
import com.vitorpamplona.amethyst.commons.resources.agent_console_row_runtime
import com.vitorpamplona.amethyst.commons.resources.avatar_url
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_description_help
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_display_name
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_edit_title
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_new_title
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_publish
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_publishing
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_shared
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_shared_help
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_slug
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_slug_help
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_system_prompt
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_thread_sessions
import com.vitorpamplona.amethyst.commons.resources.buzz_persona_thread_sessions_help
import com.vitorpamplona.amethyst.commons.resources.description
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.buzz.apPersonas.PersonaContent

// Well-known values for the persona's optional model / provider / runtime — suggestions only; any
// string is still accepted (the fields are free-form both in NIP-AP and in Buzz's persona events).
private val MODEL_OPTIONS =
    listOf(
        "claude-opus-4-8",
        "claude-opus-4",
        "claude-sonnet-4-5",
        "claude-haiku-4-5",
        "gpt-4o",
        "gpt-4.1",
        "o3",
        "gemini-2.5-pro",
        "gemini-2.5-flash",
        "llama-3.3-70b",
    ).map { DropdownOption(it) }

private val PROVIDER_OPTIONS =
    listOf("anthropic", "openai", "google", "groq", "openrouter", "ollama", "bedrock", "azure").map { DropdownOption(it) }

private val RUNTIME_OPTIONS =
    listOf("goose", "claude-code", "custom").map { DropdownOption(it) }

// Identifiers, not prose: no autocorrect, no capitals.
private val IdentifierKeyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)

/**
 * Create or edit a Buzz Agent Persona (NIP-AP `kind:30175`). [slug] null → a new persona;
 * otherwise edits the existing one (slug locked). Publishes to the workspace's Buzz relays
 * on save and pops back. Backed by [AgentPersonaEditViewModel], keyed by owner+slug so an
 * in-progress edit survives recomposition.
 */
@Composable
fun AgentPersonaEditScreen(
    slug: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val pubkey = accountViewModel.account.userProfile().pubkeyHex
    val viewModel: AgentPersonaEditViewModel = rememberViewModel(key = "PersonaEdit-$pubkey-${slug ?: "new"}") { AgentPersonaEditViewModel() }
    viewModel.bind(accountViewModel.account, slug)

    val state by viewModel.state.collectAsStateWithLifecycle()
    val title = if (slug == null) stringRes(Res.string.buzz_persona_new_title) else stringRes(Res.string.buzz_persona_edit_title)

    Scaffold(
        topBar = { TopBarWithBackButton(title, nav) },
    ) { padding ->
        FormScreenColumn(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePaddingSafe(),
        ) {
            // Who the persona is: the two required fields first, then how it shows.
            FormSection {
                LabeledField(Res.string.buzz_persona_display_name) {
                    FormTextField(
                        value = state.displayName,
                        onValueChange = viewModel::onDisplayNameChange,
                        leadingIcon = MaterialSymbols.Person,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    )
                }
                LabeledField(Res.string.buzz_persona_slug, helper = stringRes(Res.string.buzz_persona_slug_help)) {
                    FormTextField(
                        value = state.slug,
                        onValueChange = viewModel::onSlugChange,
                        placeholder = "code-reviewer",
                        leadingIcon = MaterialSymbols.Tag,
                        enabled = !state.slugLocked,
                        keyboardOptions = IdentifierKeyboard,
                    )
                }
                LabeledField(Res.string.avatar_url) {
                    FormTextField(
                        value = state.avatarUrl,
                        onValueChange = viewModel::onAvatarUrlChange,
                        placeholder = "https://",
                        leadingIcon = MaterialSymbols.Image,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                    )
                }
                LabeledField(
                    label = Res.string.description,
                    helper = stringRes(Res.string.buzz_persona_description_help),
                    counter = "${state.description.length}/${PersonaContent.DESCRIPTION_MAX_CHARS}",
                ) {
                    FormProseField(
                        value = state.description,
                        onValueChange = viewModel::onDescriptionChange,
                        minLines = 2,
                        maxLines = 5,
                    )
                }
            }

            // How it works: the prompt, then the model it runs on.
            FormSection {
                LabeledField(Res.string.buzz_persona_system_prompt) {
                    FormProseField(
                        value = state.systemPrompt,
                        onValueChange = viewModel::onSystemPromptChange,
                        minLines = 4,
                        maxLines = 14,
                    )
                }
                // Model / provider / runtime are free-form strings upstream, but their real-world values
                // are a small known set — offer them as suggestions while keeping free entry.
                LabeledField(Res.string.agent_console_row_model) {
                    BuzzFormSuggestField(
                        value = state.model,
                        onValueChange = viewModel::onModelChange,
                        options = MODEL_OPTIONS,
                        placeholder = "claude-sonnet-4-5",
                        keyboardOptions = IdentifierKeyboard,
                    )
                }
                LabeledField(Res.string.agent_console_row_provider) {
                    BuzzFormSuggestField(
                        value = state.provider,
                        onValueChange = viewModel::onProviderChange,
                        options = PROVIDER_OPTIONS,
                        placeholder = "anthropic",
                        keyboardOptions = IdentifierKeyboard,
                    )
                }
                LabeledField(Res.string.agent_console_row_runtime) {
                    BuzzFormSuggestField(
                        value = state.runtime,
                        onValueChange = viewModel::onRuntimeChange,
                        options = RUNTIME_OPTIONS,
                        placeholder = "goose",
                        keyboardOptions = IdentifierKeyboard,
                    )
                }
            }

            FormCard {
                FormSwitchRow(
                    title = stringRes(Res.string.buzz_persona_shared),
                    subtitle = stringRes(Res.string.buzz_persona_shared_help),
                    checked = state.shared,
                    onCheckedChange = viewModel::onSharedChange,
                    icon = MaterialSymbols.Groups,
                )
                FormDivider(FormDividerIconIndent)
                FormSwitchRow(
                    title = stringRes(Res.string.buzz_persona_thread_sessions),
                    subtitle = stringRes(Res.string.buzz_persona_thread_sessions_help),
                    checked = state.threadSessions,
                    onCheckedChange = viewModel::onThreadSessionsChange,
                    icon = MaterialSymbols.Forum,
                )
            }

            FormSection {
                state.error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Button(
                    onClick = { viewModel.save(onDone = nav::popBack) },
                    enabled = state.canSave,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.isSaving) stringRes(Res.string.buzz_persona_publishing) else stringRes(Res.string.buzz_persona_publish))
                }
            }
        }
    }
}

/**
 * A [FormTextField] that also offers a dropdown of known [options]: pick a suggestion or type any
 * value. The menu narrows to the options matching the current text. The form-look twin of
 * [com.vitorpamplona.amethyst.commons.buzz.ui.EditableSuggestDropdown], whose label goes in a
 * [LabeledField] above it instead of inside the field. Shared by the Buzz form screens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BuzzFormSuggestField(
    value: String,
    onValueChange: (String) -> Unit,
    options: List<DropdownOption>,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    leadingIcon: MaterialSymbol? = null,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    var expanded by remember { mutableStateOf(false) }
    val filtered = remember(value, options) { if (value.isBlank()) options else options.filter { it.matches(value) } }
    val showMenu = expanded && filtered.isNotEmpty()

    ExposedDropdownMenuBox(expanded = showMenu, onExpandedChange = { expanded = it }, modifier = modifier.fillMaxWidth()) {
        FormTextField(
            value = value,
            onValueChange = {
                onValueChange(it)
                expanded = true
            },
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            isError = isError,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = showMenu) },
            keyboardOptions = keyboardOptions,
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
        )
        ExposedDropdownMenu(expanded = showMenu, onDismissRequest = { expanded = false }) {
            filtered.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt.label) },
                    onClick = {
                        onValueChange(opt.value)
                        expanded = false
                    },
                )
            }
        }
    }
}
