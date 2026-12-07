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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.claudecode.AgentWorkspaces
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.claudecode.NostrWorkspaces
import com.vitorpamplona.amethyst.commons.claudecode.RepoCandidate
import com.vitorpamplona.amethyst.commons.claudecode.RepoGroup
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.claude_code_repo_add
import com.vitorpamplona.amethyst.commons.resources.claude_code_repo_source_github
import com.vitorpamplona.amethyst.commons.resources.claude_code_repo_source_local
import com.vitorpamplona.amethyst.commons.resources.claude_code_repo_source_nostr
import com.vitorpamplona.amethyst.commons.resources.claude_code_repo_uses
import com.vitorpamplona.amethyst.commons.resources.claude_code_workspace_add
import com.vitorpamplona.amethyst.commons.resources.claude_code_workspace_add_repo
import com.vitorpamplona.amethyst.commons.resources.claude_code_workspace_forget_group
import com.vitorpamplona.amethyst.commons.resources.claude_code_workspace_group_name
import com.vitorpamplona.amethyst.commons.resources.claude_code_workspace_last_used
import com.vitorpamplona.amethyst.commons.resources.claude_code_workspace_remove_repo
import com.vitorpamplona.amethyst.commons.resources.claude_code_workspace_save_group
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText

/** URLs typed or pasted into the field: one or many, split on spaces, commas and new lines. */
internal fun splitUrls(text: String): List<String> = text.split(Regex("[\\s,]+")).map { it.trim() }.filter { it.isNotEmpty() }

/**
 * The repositories to clone: the chosen ones as chips (a tap removes one), the saved groups and
 * "Save as group" as actions, a field to search or paste a URL, and what fits it as rows to add.
 * With nothing typed, the rows are the repositories cloned here before, most used first.
 */
@Composable
internal fun RepoPicker(
    repos: List<String>,
    candidates: List<RepoCandidate>,
    groups: List<RepoGroup>,
    searchingGitHub: Boolean,
    adding: String,
    onAddingChange: (String) -> Unit,
    onAdd: () -> Unit,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onUseGroup: (RepoGroup) -> Unit,
    onForgetGroup: (RepoGroup) -> Unit,
    onSaveGroup: (String) -> Unit,
) {
    var naming by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    // Derived, not remembered by the list: [repos] is one mutable list whose instance never changes,
    // so a set keyed on it went stale and a picked repository stayed among the suggestions.
    val chosen by remember(repos) { derivedStateOf { repos.map { NostrWorkspaces.normalize(it) }.toSet() } }
    // Names for the chips: the catalog knows them even when the search no longer shows them.
    val names = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(candidates) { candidates.forEach { names[NostrWorkspaces.normalize(it.url)] = it.label } }
    val offered = remember(candidates, chosen) { candidates.filter { NostrWorkspaces.normalize(it.url) !in chosen }.take(OFFERED_REPOS) }

    fun saveGroup() {
        if (groupName.isBlank()) return
        onSaveGroup(groupName)
        naming = false
        groupName = ""
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (repos.isNotEmpty()) {
            Dense {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(InlineGap), verticalArrangement = Arrangement.spacedBy(InlineGap)) {
                    repos.forEach { url ->
                        val label = names[NostrWorkspaces.normalize(url)] ?: AgentWorkspaces.ownerAndName(url)
                        val remove = stringRes(Res.string.claude_code_workspace_remove_repo, label)
                        HoverTooltip(url) {
                            InputChip(
                                selected = true,
                                onClick = { onRemove(url) },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                trailingIcon = { Icon(MaterialSymbols.Close, contentDescription = remove, modifier = Modifier.size(16.dp)) },
                                shape = RoundedCornerShape(50),
                            )
                        }
                    }
                }
            }
        }
        RepoGroupActions(
            groups = groups,
            canSave = repos.isNotEmpty() && !naming,
            onUse = onUseGroup,
            onForget = onForgetGroup,
            onSave = { naming = true },
        )
        if (naming) {
            // Typing goes to the name as soon as the field appears; Enter saves.
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            FormTextField(
                value = groupName,
                onValueChange = { groupName = it },
                placeholder = stringRes(Res.string.claude_code_workspace_group_name),
                leadingIcon = MaterialSymbols.BookmarkAdd,
                trailingIcon = { TextButton(enabled = groupName.isNotBlank(), onClick = ::saveGroup) { Text(stringRes(Res.string.save)) } },
                modifier =
                    Modifier.focusRequester(focus).onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && groupName.isNotBlank()) {
                            saveGroup()
                            true
                        } else {
                            false
                        }
                    },
            )
        }
        FormTextField(
            value = adding,
            onValueChange = onAddingChange,
            placeholder = stringRes(Res.string.claude_code_workspace_add_repo),
            leadingIcon = MaterialSymbols.Search,
            // Only when it has something to show: an empty slot still takes the placeholder's room.
            trailingIcon =
                when {
                    searchingGitHub -> {
                        { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) }
                    }

                    looksLikeUrl(adding) -> {
                        { TextButton(onClick = onAdd) { Text(stringRes(Res.string.claude_code_workspace_add)) } }
                    }

                    else -> {
                        null
                    }
                },
            modifier =
                Modifier.onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || event.key != Key.Enter || adding.isBlank()) return@onPreviewKeyEvent false
                    // A URL is added as it is; a word adds its first match.
                    if (looksLikeUrl(adding)) onAdd() else offered.firstOrNull()?.let { onPick(it.url) }
                    true
                },
        )
        if (offered.isNotEmpty()) {
            Column {
                offered.forEach { candidate -> RepoSuggestionRow(candidate) { onPick(candidate.url) } }
            }
        }
    }
}

/** How many unchosen repositories the picker lists at once: past that, typing narrows it. */
private const val OFFERED_REPOS = 6

/**
 * The saved groups as actions that fill the list ("Last used" first), then "Save as group":
 * action chips with icons, not filters, since a tap replaces the list rather than marking a state.
 */
@Composable
private fun RepoGroupActions(
    groups: List<RepoGroup>,
    canSave: Boolean,
    onUse: (RepoGroup) -> Unit,
    onForget: (RepoGroup) -> Unit,
    onSave: () -> Unit,
) {
    if (groups.isEmpty() && !canSave) return
    val last = stringRes(Res.string.claude_code_workspace_last_used)
    Dense {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(InlineGap), verticalAlignment = Alignment.CenterVertically) {
            groups.sortedByDescending { it.name == ClaudeCodeService.LAST_GROUP }.forEach { group ->
                val isLast = group.name == ClaudeCodeService.LAST_GROUP
                HoverTooltip(group.urls.joinToString("\n") { AgentWorkspaces.ownerAndName(it) }) {
                    AssistChip(
                        onClick = { onUse(group) },
                        label = { Text(if (isLast) last else group.name, maxLines = 1) },
                        leadingIcon = { Icon(if (isLast) MaterialSymbols.History else MaterialSymbols.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        trailingIcon =
                            if (isLast) {
                                null
                            } else {
                                {
                                    val forget = stringRes(Res.string.claude_code_workspace_forget_group, group.name)
                                    Icon(MaterialSymbols.Close, contentDescription = forget, modifier = Modifier.size(16.dp).clip(CircleShape).clickable { onForget(group) })
                                }
                            },
                        shape = RoundedCornerShape(50),
                    )
                }
            }
            if (canSave) {
                AssistChip(
                    onClick = onSave,
                    label = { Text(stringRes(Res.string.claude_code_workspace_save_group), maxLines = 1) },
                    leadingIcon = { Icon(MaterialSymbols.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    shape = RoundedCornerShape(50),
                )
            }
        }
    }
}

/** Whether the field holds a repository URL (or several) rather than words to search for. */
internal fun looksLikeUrl(text: String): Boolean = splitUrls(text).let { parts -> parts.isNotEmpty() && parts.all { it.contains("://") || it.contains('@') || it.startsWith("/") || it.matches(Regex("^[A-Za-z]:\\\\.*")) } }

/** Where a repository is known from, and how often it was cloned here: the row's second line. */
@Composable
private fun repoDetail(candidate: RepoCandidate): String {
    val source =
        when (candidate.source) {
            RepoCandidate.Source.LOCAL -> {
                if (candidate.uses > 0) {
                    pluralStringRes(Res.plurals.claude_code_repo_uses, candidate.uses, candidate.uses)
                } else {
                    stringRes(Res.string.claude_code_repo_source_local)
                }
            }

            RepoCandidate.Source.GITHUB -> {
                stringRes(Res.string.claude_code_repo_source_github)
            }

            // Its tag already says Nostr: the server it clones from says more.
            RepoCandidate.Source.NOSTR -> {
                candidate.url.substringAfter("://").substringBefore('/')
            }
        }
    return listOfNotNull(source, candidate.description).joinToString(" · ")
}

/** A repository to add: its name, where it is known from, and a plus; the whole row adds it. */
@Composable
private fun RepoSuggestionRow(
    candidate: RepoCandidate,
    onAdd: () -> Unit,
) {
    val add = stringRes(Res.string.claude_code_repo_add, candidate.label)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClickLabel = add, onClick = onAdd)
            // The plus under the search field's magnifier: both sit 14 dp in.
            .padding(start = 14.dp, end = RowPaddingH, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(MaterialSymbols.AddCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(candidate.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                // A NIP-34 repository: its changes can go back as a proposal.
                if (candidate.nostr != null) {
                    Text(
                        stringRes(Res.string.claude_code_repo_source_nostr),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp).border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Text(repoDetail(candidate), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
