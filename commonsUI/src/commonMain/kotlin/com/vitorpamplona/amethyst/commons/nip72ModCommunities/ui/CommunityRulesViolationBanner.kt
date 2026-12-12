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
package com.vitorpamplona.amethyst.commons.nip72ModCommunities.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.community_rules_violation_author_denied
import com.vitorpamplona.amethyst.commons.resources.community_rules_violation_icon
import com.vitorpamplona.amethyst.commons.resources.community_rules_violation_kind_not_allowed
import com.vitorpamplona.amethyst.commons.resources.community_rules_violation_kind_size_exceeded
import com.vitorpamplona.amethyst.commons.resources.community_rules_violation_max_size_exceeded
import com.vitorpamplona.amethyst.commons.resources.community_rules_violation_quota_exceeded
import com.vitorpamplona.amethyst.commons.resources.community_rules_violation_stale_rules
import com.vitorpamplona.amethyst.commons.resources.community_rules_violation_wot_gate_failed
import com.vitorpamplona.amethyst.commons.resources.composer_blocked_banned
import com.vitorpamplona.amethyst.commons.resources.event_kind_title
import com.vitorpamplona.amethyst.commons.resources.kc_group_rules_wot
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.components.visual.color
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesValidator

/**
 * Inline banner shown above the composer's send button when the current draft
 * violates the latest NIP-9B `kind:34551` rules document for the community
 * being posted into. The send button is disabled in lockstep — see
 * `CommentPostViewModel.canPost`.
 *
 * Each rule is drawn as what it measures: a size bar against the cap, one dot per post of today's
 * quota, the refused kind struck through. The full sentence stays as the row's description for
 * screen readers.
 */
@Composable
fun CommunityRulesViolationBanner(violation: CommunityRulesValidator.Violation) {
    val sentence = describeViolation(violation)
    val onContainer = MaterialTheme.colorScheme.onErrorContainer
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) { contentDescription = sentence },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            symbol = violation.symbol(),
            contentDescription = stringRes(Res.string.community_rules_violation_icon),
            modifier = Modifier.size(20.dp),
            tint = onContainer,
        )
        when (violation) {
            is CommunityRulesValidator.Violation.AuthorDenied -> {
                Text(stringRes(Res.string.composer_blocked_banned), style = MaterialTheme.typography.bodyMedium, color = onContainer)
            }

            is CommunityRulesValidator.Violation.KindNotAllowed -> {
                TonedPill(
                    symbol = MaterialSymbols.Category,
                    label = stringRes(Res.string.event_kind_title, violation.kind),
                    tone = VisualTone.BAD,
                    struck = true,
                )
            }

            is CommunityRulesValidator.Violation.KindSizeExceeded -> {
                SizeOverCap(violation.sizeBytes, violation.maxBytes, onContainer, Modifier.weight(1f))
            }

            is CommunityRulesValidator.Violation.MaxSizeExceeded -> {
                SizeOverCap(violation.sizeBytes, violation.maxBytes, onContainer, Modifier.weight(1f))
            }

            is CommunityRulesValidator.Violation.QuotaExceeded -> {
                QuotaDots(violation.postsToday, violation.maxPerDay, onContainer)
            }

            is CommunityRulesValidator.Violation.WotGateFailed -> {
                TonedPill(
                    symbol = MaterialSymbols.Hub,
                    label = stringRes(Res.string.kc_group_rules_wot),
                    tone = VisualTone.BAD,
                    struck = true,
                )
            }

            is CommunityRulesValidator.Violation.StaleRules -> {
                Text(sentence, style = MaterialTheme.typography.bodyMedium, color = onContainer)
            }
        }
    }
}

private fun CommunityRulesValidator.Violation.symbol(): MaterialSymbol =
    when (this) {
        is CommunityRulesValidator.Violation.AuthorDenied -> MaterialSymbols.Block
        is CommunityRulesValidator.Violation.KindNotAllowed -> MaterialSymbols.Block
        is CommunityRulesValidator.Violation.KindSizeExceeded -> MaterialSymbols.Straighten
        is CommunityRulesValidator.Violation.MaxSizeExceeded -> MaterialSymbols.Straighten
        is CommunityRulesValidator.Violation.QuotaExceeded -> MaterialSymbols.Today
        is CommunityRulesValidator.Violation.WotGateFailed -> MaterialSymbols.Block
        is CommunityRulesValidator.Violation.StaleRules -> MaterialSymbols.History
    }

/** The draft's size as a bar that runs past the community's cap, which is the tick. */
@Composable
private fun SizeOverCap(
    sizeBytes: Int,
    maxBytes: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val capFraction = if (sizeBytes <= 0) 1f else (maxBytes.toFloat() / sizeBytes).coerceIn(0f, 1f)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(VisualTone.BAD.color()),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(capFraction)
                    .height(8.dp)
                    .background(color.copy(alpha = 0.45f)),
            )
        }
        Text(
            text = "$sizeBytes / $maxBytes B",
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

/** One dot per post allowed today, all spent. */
@Composable
private fun QuotaDots(
    postsToday: Int,
    maxPerDay: Int,
    color: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(maxPerDay.coerceIn(0, MAX_QUOTA_DOTS)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(VisualTone.BAD.color()))
        }
        Text(
            text = "$postsToday / $maxPerDay",
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

private const val MAX_QUOTA_DOTS = 10

@Composable
private fun describeViolation(violation: CommunityRulesValidator.Violation): String =
    when (violation) {
        is CommunityRulesValidator.Violation.AuthorDenied -> {
            stringRes(Res.string.community_rules_violation_author_denied)
        }

        is CommunityRulesValidator.Violation.KindNotAllowed -> {
            stringRes(Res.string.community_rules_violation_kind_not_allowed, violation.kind)
        }

        is CommunityRulesValidator.Violation.KindSizeExceeded -> {
            stringRes(
                Res.string.community_rules_violation_kind_size_exceeded,
                violation.sizeBytes,
                violation.maxBytes,
            )
        }

        is CommunityRulesValidator.Violation.MaxSizeExceeded -> {
            stringRes(
                Res.string.community_rules_violation_max_size_exceeded,
                violation.sizeBytes,
                violation.maxBytes,
            )
        }

        is CommunityRulesValidator.Violation.QuotaExceeded -> {
            pluralStringRes(
                Res.plurals.community_rules_violation_quota_exceeded,
                violation.postsToday,
                violation.postsToday,
                violation.maxPerDay,
            )
        }

        is CommunityRulesValidator.Violation.WotGateFailed -> {
            stringRes(Res.string.community_rules_violation_wot_gate_failed)
        }

        is CommunityRulesValidator.Violation.StaleRules -> {
            stringRes(Res.string.community_rules_violation_stale_rules)
        }
    }
