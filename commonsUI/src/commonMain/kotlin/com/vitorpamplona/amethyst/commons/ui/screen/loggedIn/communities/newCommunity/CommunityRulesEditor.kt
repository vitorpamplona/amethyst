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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.communities.newCommunity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_banned_add
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_banned_hint
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_banned_placeholder
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_banned_section
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_kind_add
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_kind_comment
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_kind_custom_label
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_kind_long_form
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_kind_picture
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_kind_short_text
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_kind_short_video
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_kind_video
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_kinds_edit_hint
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_kinds_section
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_limits_max_bytes
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_limits_max_per_day
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_limits_save
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_limits_title
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_limits_unlimited
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_max_event_size_hint
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_max_event_size_section
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_wot_add
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_wot_depth
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_wot_hint
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_wot_root
import com.vitorpamplona.amethyst.commons.resources.new_community_rules_wot_section
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.Nip05OrPubkeyLine
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightPage
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import org.jetbrains.compose.resources.StringResource

private val KindChipShape = RoundedCornerShape(50)

/**
 * NIP-9B structured-rules editor, the body of the community form's "Verifiable rules" section
 * (whose subtitle explains what the rules do). Four blocks: allowed kinds, banned users, a
 * web-of-trust gate and a global size cap.
 *
 * The whole section is opt-in: when no chip is selected and no other field is
 * filled, [NewCommunityModel.publish] won't emit a `kind:34551` event and the
 * community continues to behave like any pre-9A NIP-72 community. The freeform
 * `rules: String` text on `kind:34550` is still edited above this section by
 * [CommunityFormScreen].
 */
@Composable
internal fun CommunityRulesEditorSection(
    model: NewCommunityModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    AllowedKindsBlock(model = model)
    BannedUsersBlock(model = model, accountViewModel = accountViewModel, nav = nav)
    WotGateBlock(model = model)
    MaxEventSizeField(model = model)
}

// --- Allowed kinds -----------------------------------------------------------------------------

private data class KnownKind(
    val kind: Int,
    val labelRes: StringResource,
)

private val KNOWN_KINDS =
    listOf(
        KnownKind(1, Res.string.new_community_rules_kind_short_text),
        KnownKind(20, Res.string.new_community_rules_kind_picture),
        KnownKind(21, Res.string.new_community_rules_kind_video),
        KnownKind(22, Res.string.new_community_rules_kind_short_video),
        KnownKind(1111, Res.string.new_community_rules_kind_comment),
        KnownKind(30023, Res.string.new_community_rules_kind_long_form),
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllowedKindsBlock(model: NewCommunityModel) {
    val current = model.kindRules.toList()
    var editingKind by remember { mutableStateOf<Int?>(null) }

    RulesBlock(
        title = Res.string.new_community_rules_kinds_section,
        hint = stringRes(Res.string.new_community_rules_kinds_edit_hint),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            KNOWN_KINDS.forEach { known ->
                val selected = current.any { it.kind == known.kind }
                FilterChip(
                    selected = selected,
                    onClick = {
                        if (selected) {
                            model.removeKindRule(known.kind)
                        } else {
                            model.addKindRule(KindRuleDraft(kind = known.kind))
                        }
                    },
                    label = { Text(stringRes(known.labelRes), style = MaterialTheme.typography.labelMedium) },
                    leadingIcon =
                        if (selected) {
                            { Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        } else {
                            null
                        },
                    trailingIcon =
                        if (selected) {
                            {
                                IconButton(onClick = { editingKind = known.kind }) {
                                    Icon(
                                        symbol = MaterialSymbols.Edit,
                                        contentDescription =
                                            stringRes(Res.string.new_community_rules_limits_title, known.kind),
                                    )
                                }
                            }
                        } else {
                            null
                        },
                    shape = KindChipShape,
                )
            }

            // Custom kinds the user has added that aren't in KNOWN_KINDS.
            current
                .filter { rule -> KNOWN_KINDS.none { it.kind == rule.kind } }
                .forEach { rule ->
                    AssistChip(
                        onClick = { editingKind = rule.kind },
                        label = {
                            Text(
                                stringRes(Res.string.new_community_rules_kind_custom_label) + " " + rule.kind,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                        trailingIcon = {
                            IconButton(onClick = { model.removeKindRule(rule.kind) }) {
                                Icon(
                                    symbol = MaterialSymbols.Close,
                                    contentDescription = stringRes(Res.string.remove),
                                )
                            }
                        },
                        shape = KindChipShape,
                    )
                }
        }

        CustomKindAddField(model = model)
    }

    val toEdit = editingKind
    if (toEdit != null) {
        val rule = current.firstOrNull { it.kind == toEdit }
        if (rule != null) {
            KindRuleLimitsDialog(
                rule = rule,
                onDismiss = { editingKind = null },
                onSave = { updated ->
                    model.updateKindRule(toEdit) { updated }
                    editingKind = null
                },
            )
        } else {
            editingKind = null
        }
    }
}

/** Adds a kind that has no chip: digits only, (+) or the keyboard's Done adds it. */
@Composable
private fun CustomKindAddField(model: NewCommunityModel) {
    var raw by remember { mutableStateOf("") }
    val canAdd = raw.toIntOrNull()?.let { it >= 0 } == true
    val add = {
        val parsed = raw.toIntOrNull()
        if (parsed != null && parsed >= 0) {
            model.addKindRule(KindRuleDraft(kind = parsed))
            raw = ""
        }
    }

    FormTextField(
        value = raw,
        onValueChange = { input -> raw = input.filter { it.isDigit() } },
        placeholder = stringRes(Res.string.new_community_rules_kind_custom_label),
        leadingIcon = MaterialSymbols.Numbers,
        trailingIcon = {
            IconButton(onClick = add, enabled = canAdd) {
                Icon(
                    symbol = MaterialSymbols.Add,
                    contentDescription = stringRes(Res.string.new_community_rules_kind_add),
                    tint = if (canAdd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText,
                )
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { add() }),
    )
}

@Composable
private fun KindRuleLimitsDialog(
    rule: KindRuleDraft,
    onDismiss: () -> Unit,
    onSave: (KindRuleDraft) -> Unit,
) {
    var maxBytes by remember(rule) { mutableStateOf(rule.maxBytes?.toString().orEmpty()) }
    var maxPerDay by remember(rule) { mutableStateOf(rule.maxPerAuthorPerDay?.toString().orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(stringRes(Res.string.new_community_rules_limits_title, rule.kind)) },
        text = {
            Column(
                modifier = Modifier.keyboardVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
            ) {
                LabeledField(Res.string.new_community_rules_limits_max_bytes) {
                    FormTextField(
                        value = maxBytes,
                        onValueChange = { input -> maxBytes = input.filter { it.isDigit() } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    )
                }
                LabeledField(
                    label = Res.string.new_community_rules_limits_max_per_day,
                    helper = stringRes(Res.string.new_community_rules_limits_unlimited),
                ) {
                    FormTextField(
                        value = maxPerDay,
                        onValueChange = { input -> maxPerDay = input.filter { it.isDigit() } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        rule.copy(
                            maxBytes = maxBytes.toIntOrNull()?.takeIf { it > 0 },
                            maxPerAuthorPerDay = maxPerDay.toIntOrNull()?.takeIf { it > 0 },
                        ),
                    )
                },
            ) {
                Text(stringRes(Res.string.new_community_rules_limits_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.cancel))
            }
        },
    )
}

// --- Banned users ------------------------------------------------------------------------------

/** Lines a divider up with the name, past the 36dp picture and the row's 16 + 12dp insets. */
private val PersonDividerIndent = 64.dp

@Composable
private fun BannedUsersBlock(
    model: NewCommunityModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var search by remember { mutableStateOf("") }

    val userSuggestions =
        remember {
            UserSuggestionState(accountViewModel.account, accountViewModel.nip05ClientBuilder())
        }

    DisposableEffect(Unit) {
        onDispose { userSuggestions.reset() }
    }

    RulesBlock(
        title = Res.string.new_community_rules_banned_section,
        hint = stringRes(Res.string.new_community_rules_banned_hint),
    ) {
        val banned = model.bannedPubkeys.toList()
        if (banned.isNotEmpty()) {
            FormCard {
                banned.forEachIndexed { index, entry ->
                    if (index > 0) FormDivider(startIndent = PersonDividerIndent)
                    val cachedUser = remember(entry.pubkey) { accountViewModel.account.cache.getUserIfExists(entry.pubkey) }
                    BannedPubkeyRow(
                        pubkeyHex = entry.pubkey,
                        user = cachedUser,
                        accountViewModel = accountViewModel,
                        nav = nav,
                        onRemove = { model.removeBannedPubkey(entry.pubkey) },
                    )
                }
            }
        }

        val addBanned = stringRes(Res.string.new_community_rules_banned_add)
        FormTextField(
            value = search,
            onValueChange = {
                search = it
                if (it.length > 1) {
                    userSuggestions.processCurrentWord(it)
                } else {
                    userSuggestions.reset()
                }
            },
            placeholder = stringRes(Res.string.new_community_rules_banned_placeholder),
            leadingContent = {
                Icon(symbol = MaterialSymbols.Block, contentDescription = addBanned, modifier = Modifier.size(20.dp))
            },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        )

        if (search.length > 1) {
            ShowUserSuggestionList(
                userSuggestions = userSuggestions,
                onSelect = { user ->
                    model.addBannedPubkey(BannedPubkeyDraft(pubkey = user.pubkeyHex))
                    search = ""
                    userSuggestions.reset()
                },
                accountViewModel = accountViewModel,
                modifier = SuggestionListDefaultHeightPage,
            )
        }
    }
}

@Composable
private fun BannedPubkeyRow(
    pubkeyHex: HexKey,
    user: User?,
    accountViewModel: AccountViewModel,
    nav: INav,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserPicture(
            userHex = pubkeyHex,
            size = 36.dp,
            accountViewModel = accountViewModel,
            nav = nav,
        )
        Column(
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        ) {
            Text(
                text = user?.toBestDisplayName() ?: shortenHex(pubkeyHex),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (user != null) Nip05OrPubkeyLine(user)
        }
        IconButton(onClick = onRemove) {
            Icon(symbol = MaterialSymbols.Close, contentDescription = stringRes(Res.string.remove))
        }
    }
}

private fun shortenHex(hex: String): String = if (hex.length <= 16) hex else hex.take(8) + "\u2026" + hex.takeLast(8)

// --- WoT gate ----------------------------------------------------------------------------------

@Composable
private fun WotGateBlock(model: NewCommunityModel) {
    RulesBlock(
        title = Res.string.new_community_rules_wot_section,
        hint = stringRes(Res.string.new_community_rules_wot_hint),
    ) {
        val gates = model.wotGates.toList()
        if (gates.isNotEmpty()) {
            FormCard {
                gates.forEachIndexed { index, gate ->
                    if (index > 0) FormDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = shortenHex(gate.rootPubkey) + "  \u00b7  " + gate.depth,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { model.removeWotGate(gate) }) {
                            Icon(symbol = MaterialSymbols.Close, contentDescription = stringRes(Res.string.remove))
                        }
                    }
                }
            }
        }

        var rootRaw by remember { mutableStateOf("") }
        var depthRaw by remember { mutableStateOf("") }

        FormTextField(
            value = rootRaw,
            onValueChange = { rootRaw = it },
            placeholder = stringRes(Res.string.new_community_rules_wot_root),
            leadingIcon = MaterialSymbols.Person,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FormTextField(
                value = depthRaw,
                onValueChange = { input -> depthRaw = input.filter { it.isDigit() } },
                placeholder = stringRes(Res.string.new_community_rules_wot_depth),
                leadingIcon = MaterialSymbols.Numbers,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                modifier = Modifier.weight(1f),
            )

            FilledTonalButton(
                onClick = {
                    val depth = depthRaw.toIntOrNull()?.takeIf { it > 0 } ?: return@FilledTonalButton
                    val hex = parsePubkeyToHex(rootRaw.trim()) ?: return@FilledTonalButton
                    model.addWotGate(WotGateDraft(rootPubkey = hex, depth = depth))
                    rootRaw = ""
                    depthRaw = ""
                },
                enabled =
                    rootRaw.trim().isNotEmpty() &&
                        depthRaw.toIntOrNull()?.let { it > 0 } == true &&
                        parsePubkeyToHex(rootRaw.trim()) != null,
            ) {
                Text(stringRes(Res.string.new_community_rules_wot_add))
            }
        }
    }
}

/** Accepts an `npub1...` bech32 or a raw 64-char hex pubkey. Returns canonical hex or null. */
internal fun parsePubkeyToHex(input: String): HexKey? {
    val trimmed = input.trim()
    if (trimmed.length == 64 && trimmed.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) {
        return trimmed.lowercase()
    }
    if (trimmed.startsWith("npub1")) {
        val parsed = Nip19Parser.uriToRoute(trimmed)?.entity as? NPub ?: return null
        return parsed.hex
    }
    return null
}

// --- Max event size ---------------------------------------------------------------------------

@Composable
private fun MaxEventSizeField(model: NewCommunityModel) {
    val current = model.maxEventSize
    var raw by remember(current) { mutableStateOf(current?.toString().orEmpty()) }

    RulesBlock(
        title = Res.string.new_community_rules_max_event_size_section,
        hint = stringRes(Res.string.new_community_rules_max_event_size_hint),
    ) {
        FormTextField(
            value = raw,
            onValueChange = { input ->
                val cleaned = input.filter { it.isDigit() }
                raw = cleaned
                model.maxEventSize = cleaned.toIntOrNull()?.takeIf { it > 0 }
            },
            placeholder = "65536",
            leadingIcon = MaterialSymbols.Storage,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
}

// --- Helpers ----------------------------------------------------------------------------------

/** One rule: a short title and a one-line gray [hint] over its controls, 8dp apart. */
@Composable
private fun RulesBlock(
    title: StringResource,
    hint: String?,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringRes(title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                )
            }
        }
        content()
    }
}
