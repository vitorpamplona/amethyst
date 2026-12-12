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
package com.vitorpamplona.amethyst.commons.chats.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.vitorpamplona.amethyst.commons.resources.chat_trait_discoverable
import com.vitorpamplona.amethyst.commons.resources.chat_trait_fixed_members
import com.vitorpamplona.amethyst.commons.resources.chat_trait_huge_groups
import com.vitorpamplona.amethyst.commons.resources.chat_trait_large_groups
import com.vitorpamplona.amethyst.commons.resources.chat_trait_one_order
import com.vitorpamplona.amethyst.commons.resources.chat_trait_one_relay
import com.vitorpamplona.amethyst.commons.resources.git_file_history
import com.vitorpamplona.amethyst.commons.resources.post_anonymously
import com.vitorpamplona.amethyst.commons.ui.components.visual.ConversationKind
import com.vitorpamplona.amethyst.commons.ui.components.visual.ConversationKindTile
import com.vitorpamplona.amethyst.commons.ui.components.visual.GlyphLabel
import com.vitorpamplona.amethyst.commons.ui.components.visual.ReadAccessChip
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.components.visual.legibleAccent
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cordn_invitations_entry_action
import com.vitorpamplona.amethyst.commons.resources.new_conversation_concord_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_concord_cta
import com.vitorpamplona.amethyst.commons.resources.new_conversation_concord_tagline
import com.vitorpamplona.amethyst.commons.resources.new_conversation_concord_title
import com.vitorpamplona.amethyst.commons.resources.new_conversation_cordn_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_cordn_con_1
import com.vitorpamplona.amethyst.commons.resources.new_conversation_cordn_cta
import com.vitorpamplona.amethyst.commons.resources.new_conversation_cordn_tagline
import com.vitorpamplona.amethyst.commons.resources.new_conversation_cordn_title
import com.vitorpamplona.amethyst.commons.resources.new_conversation_dm_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_dm_cta
import com.vitorpamplona.amethyst.commons.resources.new_conversation_dm_tagline
import com.vitorpamplona.amethyst.commons.resources.new_conversation_dm_title
import com.vitorpamplona.amethyst.commons.resources.new_conversation_ephemeral_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_ephemeral_cta
import com.vitorpamplona.amethyst.commons.resources.new_conversation_ephemeral_tagline
import com.vitorpamplona.amethyst.commons.resources.new_conversation_ephemeral_title
import com.vitorpamplona.amethyst.commons.resources.new_conversation_location_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_location_cta
import com.vitorpamplona.amethyst.commons.resources.new_conversation_location_tagline
import com.vitorpamplona.amethyst.commons.resources.new_conversation_location_title
import com.vitorpamplona.amethyst.commons.resources.new_conversation_marmot_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_marmot_cta
import com.vitorpamplona.amethyst.commons.resources.new_conversation_marmot_tagline
import com.vitorpamplona.amethyst.commons.resources.new_conversation_marmot_title
import com.vitorpamplona.amethyst.commons.resources.new_conversation_public_chat_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_public_chat_cta
import com.vitorpamplona.amethyst.commons.resources.new_conversation_public_chat_tagline
import com.vitorpamplona.amethyst.commons.resources.new_conversation_public_chat_title
import com.vitorpamplona.amethyst.commons.resources.new_conversation_relay_group_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_relay_group_cta
import com.vitorpamplona.amethyst.commons.resources.new_conversation_relay_group_tagline
import com.vitorpamplona.amethyst.commons.resources.new_conversation_relay_group_title
import com.vitorpamplona.amethyst.commons.resources.new_conversation_section_direct
import com.vitorpamplona.amethyst.commons.resources.new_conversation_section_encrypted
import com.vitorpamplona.amethyst.commons.resources.new_conversation_section_relay
import com.vitorpamplona.amethyst.commons.resources.new_conversation_title
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import org.jetbrains.compose.resources.StringResource

/**
 * One trait of a conversation type as a pictogram: a glyph and one or two words, toned good,
 * neutral or "mind this". [struck] crosses out something the type does not have ("History").
 */
@Immutable
private class Trait(
    val symbol: MaterialSymbol,
    val label: StringResource,
    val tone: VisualTone = VisualTone.NEUTRAL,
    val struck: Boolean = false,
)

/**
 * One selectable conversation type. Every card shows the same facts in the same order: who can read
 * it (the shared [ConversationKind.access] chip), then its [traits] as pictograms, so the types can
 * be compared by eye instead of by reading pros and cons. Tapping the card reveals the [cta] button
 * that routes to that type's creation (or browse) flow. A type whose joining is its own flow adds it
 * as [secondary], an outlined button under the main one. [note] is a sentence that must stay a
 * sentence (cordn's exposure), shown on the card itself.
 */
@Immutable
private class ConversationType(
    val kind: ConversationKind,
    val title: StringResource,
    val tagline: StringResource,
    val traits: List<Trait>,
    val cta: StringResource,
    val route: Route,
    val note: StringResource? = null,
    val secondary: SecondaryAction? = null,
)

@Immutable
private class SecondaryAction(
    val label: StringResource,
    val route: Route,
)

@Immutable
private class ConversationSection(
    val header: StringResource,
    val types: List<ConversationType>,
)

// Grouped by intent so the protocols read as three simple buckets: talk privately, run an
// encrypted group, or use a relay-aware room (where the relay can see/moderate who's there).
private val conversationSections =
    listOf(
        ConversationSection(
            header = Res.string.new_conversation_section_direct,
            types =
                listOf(
                    ConversationType(
                        kind = ConversationKind.DIRECT,
                        title = Res.string.new_conversation_dm_title,
                        tagline = Res.string.new_conversation_dm_tagline,
                        traits =
                            listOf(
                                Trait(MaterialSymbols.Person, Res.string.new_conversation_dm_chip),
                                Trait(MaterialSymbols.PersonAddDisabled, Res.string.chat_trait_fixed_members, VisualTone.WARN),
                            ),
                        cta = Res.string.new_conversation_dm_cta,
                        route = Route.NewGroupDM(),
                    ),
                ),
        ),
        ConversationSection(
            header = Res.string.new_conversation_section_encrypted,
            types =
                listOf(
                    ConversationType(
                        kind = ConversationKind.MARMOT,
                        title = Res.string.new_conversation_marmot_title,
                        tagline = Res.string.new_conversation_marmot_tagline,
                        traits =
                            listOf(
                                Trait(MaterialSymbols.Groups, Res.string.chat_trait_large_groups, VisualTone.GOOD),
                                Trait(MaterialSymbols.PhonelinkLock, Res.string.new_conversation_marmot_chip, VisualTone.WARN),
                            ),
                        cta = Res.string.new_conversation_marmot_cta,
                        route = Route.CreateMarmotGroup,
                    ),
                    ConversationType(
                        kind = ConversationKind.CONCORD,
                        title = Res.string.new_conversation_concord_title,
                        tagline = Res.string.new_conversation_concord_tagline,
                        traits =
                            listOf(
                                Trait(MaterialSymbols.Diversity3, Res.string.chat_trait_huge_groups, VisualTone.GOOD),
                                Trait(MaterialSymbols.Tag, Res.string.new_conversation_concord_chip),
                            ),
                        cta = Res.string.new_conversation_concord_cta,
                        route = Route.ConcordCreate,
                    ),
                    ConversationType(
                        kind = ConversationKind.CORDN,
                        title = Res.string.new_conversation_cordn_title,
                        tagline = Res.string.new_conversation_cordn_tagline,
                        traits =
                            listOf(
                                Trait(MaterialSymbols.Hub, Res.string.new_conversation_cordn_chip),
                                Trait(MaterialSymbols.FormatListNumbered, Res.string.chat_trait_one_order, VisualTone.GOOD),
                            ),
                        cta = Res.string.new_conversation_cordn_cta,
                        route = Route.CordnCreateGroup,
                        // The §8 exposure, stated where the choice is made rather than discovered
                        // later: a coordinator learns who is in which group and when they talk,
                        // even though it can never read a word. It stays a sentence on the card.
                        note = Res.string.new_conversation_cordn_con_1,
                        // Being invited is the other half of "start a conversation", so it sits
                        // on the same card as creating one. It is a button you press, never a
                        // count: a count would take a call to every coordinator, and every call
                        // to a coordinator is metadata (spec/00.md §8).
                        secondary = SecondaryAction(Res.string.cordn_invitations_entry_action, Route.CordnInvitations),
                    ),
                ),
        ),
        ConversationSection(
            header = Res.string.new_conversation_section_relay,
            types =
                listOf(
                    ConversationType(
                        kind = ConversationKind.PUBLIC_CHANNEL,
                        title = Res.string.new_conversation_public_chat_title,
                        tagline = Res.string.new_conversation_public_chat_tagline,
                        traits =
                            listOf(
                                Trait(MaterialSymbols.Search, Res.string.chat_trait_discoverable, VisualTone.GOOD),
                                Trait(MaterialSymbols.Gavel, Res.string.new_conversation_public_chat_chip, VisualTone.WARN),
                            ),
                        cta = Res.string.new_conversation_public_chat_cta,
                        route = Route.ChannelMetadataEdit(),
                    ),
                    ConversationType(
                        kind = ConversationKind.RELAY_GROUP,
                        title = Res.string.new_conversation_relay_group_title,
                        tagline = Res.string.new_conversation_relay_group_tagline,
                        traits =
                            listOf(
                                Trait(MaterialSymbols.Gavel, Res.string.new_conversation_relay_group_chip, VisualTone.GOOD),
                                Trait(MaterialSymbols.Dns, Res.string.chat_trait_one_relay),
                            ),
                        cta = Res.string.new_conversation_relay_group_cta,
                        route = Route.RelayGroupBrowse,
                    ),
                    ConversationType(
                        kind = ConversationKind.EPHEMERAL,
                        title = Res.string.new_conversation_ephemeral_title,
                        tagline = Res.string.new_conversation_ephemeral_tagline,
                        traits =
                            listOf(
                                Trait(MaterialSymbols.Timer, Res.string.new_conversation_ephemeral_chip),
                                Trait(MaterialSymbols.History, Res.string.git_file_history, VisualTone.WARN, struck = true),
                            ),
                        cta = Res.string.new_conversation_ephemeral_cta,
                        route = Route.NewEphemeralChat,
                    ),
                    ConversationType(
                        kind = ConversationKind.GEOHASH,
                        title = Res.string.new_conversation_location_title,
                        tagline = Res.string.new_conversation_location_tagline,
                        traits =
                            listOf(
                                Trait(MaterialSymbols.NearMe, Res.string.new_conversation_location_chip),
                                Trait(MaterialSymbols.VisibilityOff, Res.string.post_anonymously, VisualTone.GOOD),
                                Trait(MaterialSymbols.History, Res.string.git_file_history, VisualTone.WARN, struck = true),
                            ),
                        cta = Res.string.new_conversation_location_cta,
                        route = Route.NewGeohashChat,
                    ),
                ),
        ),
    )

@Composable
fun NewConversationScreen(nav: INav) {
    // Accordion: at most one row expanded, keyed by its (unique) title resource key. The key is
    // the resource's String id rather than the StringResource itself, which is not Saveable.
    // Survives config changes so an opened card stays open on rotation.
    var expandedId by rememberSaveable { mutableStateOf("") }

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.new_conversation_title), nav) },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding =
                PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = pad.calculateTopPadding() + 4.dp,
                    bottom = pad.calculateBottomPadding() + 16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            conversationSections.forEach { section ->
                item(key = section.header.key) {
                    Text(
                        text = stringRes(section.header),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.grayText,
                        modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                    )
                }

                section.types.forEach { type ->
                    item(key = type.title.key) {
                        ConversationRow(
                            type = type,
                            expanded = expandedId == type.title.key,
                            onToggle = { expandedId = if (expandedId == type.title.key) "" else type.title.key },
                            onCreate = { nav.nav(type.route) },
                            onSecondary = { type.secondary?.let { nav.nav(it.route) } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(
    type: ConversationType,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCreate: () -> Unit,
    onSecondary: () -> Unit,
) {
    // The shared accent, lightened in dark mode so outlines and labels stay legible; the solid
    // tile keeps the saturated base colour in both themes.
    val accent = type.kind.legibleAccent()

    ElevatedCard(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.animateContentSize().padding(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ConversationKindTile(type.kind, size = 44.dp)

                Spacer(Modifier.width(13.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringRes(type.title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringRes(type.tagline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.grayText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            TraitRow(type, Modifier.padding(start = 57.dp, top = 8.dp))

            type.note?.let { note ->
                GlyphLabel(
                    symbol = type.kind.access.symbol,
                    text = stringRes(note),
                    tint = MaterialTheme.colorScheme.grayText,
                    modifier = Modifier.padding(start = 57.dp, top = 6.dp),
                )
            }

            if (expanded) {
                HorizontalDivider(
                    modifier = Modifier.padding(top = 13.dp),
                    color = accent.copy(alpha = 0.22f),
                )

                Button(
                    onClick = onCreate,
                    modifier = Modifier.fillMaxWidth().padding(top = 13.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = type.kind.accent, contentColor = Color.White),
                ) {
                    Text(stringRes(type.cta), fontWeight = FontWeight.Bold)
                }

                // Stacked rather than side by side: at phone width each half
                // would be ~150dp and the bold primary label would wrap.
                type.secondary?.let { secondary ->
                    OutlinedButton(
                        onClick = onSecondary,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, accent),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = accent),
                    ) {
                        Text(stringRes(secondary.label), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/** Who can read it first, then the type's traits: the same order on every card, so they compare by eye. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TraitRow(
    type: ConversationType,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ReadAccessChip(type.kind.access)
        type.traits.forEach { trait ->
            TonedPill(
                symbol = trait.symbol,
                label = stringRes(trait.label),
                tone = trait.tone,
                struck = trait.struck,
            )
        }
    }
}

@Preview
@Composable
private fun NewConversationScreenPreview() {
    ThemeComparisonColumn {
        NewConversationScreen(nav = EmptyNav())
    }
}
