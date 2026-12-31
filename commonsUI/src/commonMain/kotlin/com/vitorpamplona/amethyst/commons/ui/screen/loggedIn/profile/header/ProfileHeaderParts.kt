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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nip01Core.UserInfo
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.Nip05State
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.Nip05VerifState
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserInfo
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.profile_followed_by_many
import com.vitorpamplona.amethyst.commons.resources.profile_followed_by_many_one_name
import com.vitorpamplona.amethyst.commons.resources.profile_followed_by_many_only
import com.vitorpamplona.amethyst.commons.resources.profile_followed_by_one
import com.vitorpamplona.amethyst.commons.resources.profile_followed_by_two
import com.vitorpamplona.amethyst.commons.resources.send_payment_title
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.util.LongPressCopyText
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.ObserveAndRenderNIP05VerifiedSymbol
import com.vitorpamplona.amethyst.commons.ui.platform.SpeakNameButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.richtext.CreateTextWithEmoji
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Size15Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size20Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.StdHorzSpacer
import com.vitorpamplona.amethyst.commons.ui.theme.ZeroPadding
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip39ExtIdentities.IdentityClaimTag

/**
 * The name, with the NIP-05 check after it once the address verifies, then one gray line with
 * the @handle, the address and the pronouns. An address that fails to verify stays plain gray:
 * no alarm icon on someone else's profile.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileIdentity(
    baseUser: User,
    user: UserInfo,
    accountViewModel: AccountViewModel,
) {
    val displayName = user.info.bestName()
    val nip05 by baseUser.nip05State().flow.collectAsStateWithLifecycle()
    val address = nip05 as? Nip05State.Exists

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 7.dp)) {
        if (displayName != null) {
            CreateTextWithEmoji(
                text = displayName,
                tags = user.tags,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                modifier = Modifier.weight(1f, fill = false),
            )
        }

        if (address != null) {
            NameVerifiedCheck(address, accountViewModel)
        }

        if (displayName != null) {
            Spacer(StdHorzSpacer)
            SpeakNameButton(displayName)
        }
    }

    val handle = user.info.name?.takeIf { it.isNotBlank() && it != displayName }
    val pronouns = user.info.pronouns?.takeIf { it.isNotBlank() }
    if (handle == null && address == null && pronouns == null) return

    val uri = LocalUriHandler.current
    val gray = MaterialTheme.colorScheme.placeholderText
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val parts =
            listOfNotNull<@Composable () -> Unit>(
                handle?.let { { Text("@$it", color = gray, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                address?.let {
                    {
                        val displayValue = it.nip05.toDisplayValue()
                        LongPressCopyText(
                            displayText = displayValue,
                            copyValue = displayValue,
                            onClick = { val _ = runCatching { uri.openUri("https://${it.nip05.domain}") } },
                            color = gray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                pronouns?.let { { Text(it, color = gray, maxLines = 1) } },
            )
        parts.forEachIndexed { i, part ->
            if (i > 0) Text("·", color = gray)
            part()
        }
    }
}

/**
 * The verified check after the name. It runs the NIP-05 check either way, but draws only once the
 * address verifies: the checking and failed states have no place beside a name.
 */
@Composable
private fun NameVerifiedCheck(
    address: Nip05State.Exists,
    accountViewModel: AccountViewModel,
) {
    val state by address.verificationState.collectAsStateWithLifecycle()
    val verified = state is Nip05VerifState.Verified
    Box(Modifier.padding(start = if (verified) 6.dp else 0.dp)) {
        ObserveAndRenderNIP05VerifiedSymbol(
            address,
            2,
            if (verified) Size20Modifier else Modifier.width(0.dp),
            accountViewModel,
        )
    }
}

/** The website, other accounts (NIP-39) and last seen, on one wrapping gray line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileFactsLine(
    baseUser: User,
    website: String?,
    identities: List<IdentityClaimTag>,
    accountViewModel: AccountViewModel,
) {
    val uri = LocalUriHandler.current
    val gray = MaterialTheme.colorScheme.placeholderText
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (!website.isNullOrEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(symbol = MaterialSymbols.Link, contentDescription = null, modifier = Size15Modifier, tint = gray)
                LongPressCopyText(
                    displayText = website.removePrefix("https://").removePrefix("http://").removeSuffix("/"),
                    copyValue = website,
                    onClick = {
                        val _ = runCatching { uri.openUri(if (website.contains("://")) website else "http://$website") }
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }

        identities.forEach { IdentityClaimRow(it, iconSize = 15.dp) }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(symbol = MaterialSymbols.Schedule, contentDescription = null, modifier = Size15Modifier, tint = gray)
            Box(Modifier.padding(start = 4.dp)) { DisplayLastSeen(baseUser, accountViewModel) }
        }
    }
}

/**
 * The ⚡ pill in the action row. The payment rails this person accepts (Lightning, on-chain,
 * CLINK, BOLT12, Cashu, payment targets) open from it, instead of a row of chips in the header.
 */
@Composable
fun ProfileZapButton(
    baseUser: User,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val userState by observeUserInfo(baseUser, accountViewModel)
    val user = userState ?: return
    val lud16 = remember(user) { user.info.lud16?.trim() ?: user.info.lud06?.trim() }
    var open by remember { mutableStateOf(false) }

    Box {
        FilledTonalButton(
            modifier = Modifier.padding(horizontal = 3.dp).width(50.dp),
            onClick = { open = true },
            contentPadding = ZeroPadding,
        ) {
            Icon(
                symbol = MaterialSymbols.Bolt,
                contentDescription = stringRes(Res.string.send_payment_title),
                modifier = Size20Modifier,
            )
        }
        RoundedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                DisplayPaymentRailChips(baseUser, lud16, user, accountViewModel, nav)
            }
        }
    }
}

/**
 * One stat, "1216 Following": the formatted [text] with its [number] in bold and the rest gray,
 * so the strip reads as numbers first. Tappable when [onClick] is set.
 */
@Composable
fun ProfileStat(
    text: String,
    number: String,
    onClick: (() -> Unit)?,
) {
    val gray = MaterialTheme.colorScheme.placeholderText
    val start = text.indexOf(number)
    Text(
        text =
            buildAnnotatedString {
                if (start < 0) {
                    append(text)
                } else {
                    withStyle(SpanStyle(color = gray)) { append(text.substring(0, start)) }
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(number) }
                    withStyle(SpanStyle(color = gray)) { append(text.substring(start + number.length)) }
                }
            },
        maxLines = 1,
        modifier =
            if (onClick != null) {
                Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(vertical = 4.dp)
            } else {
                Modifier.padding(vertical = 4.dp)
            },
    )
}

/**
 * "Followed by Ana, Bo and 17 others you follow", after up to three of their avatars. [known] are
 * the followers the account follows, best first. Only people with a name are named; everyone
 * counts in the others.
 */
@Composable
fun ProfileFollowedBy(
    known: List<User>,
    accountViewModel: AccountViewModel,
) {
    if (known.isEmpty()) return

    val named = remember(known) { known.filter { it.metadataOrNull()?.bestName() != null } }
    val names = named.take(2).map { it.toBestDisplayName() }
    val others = known.size - names.size
    val text =
        when {
            names.isEmpty() -> pluralStringRes(Res.plurals.profile_followed_by_many_only, others, others)
            others > 0 && names.size == 2 -> pluralStringRes(Res.plurals.profile_followed_by_many, others, names[0], names[1], others)
            others > 0 -> pluralStringRes(Res.plurals.profile_followed_by_many_one_name, others, names[0], others)
            names.size == 2 -> stringRes(Res.string.profile_followed_by_two, names[0], names[1])
            else -> stringRes(Res.string.profile_followed_by_one, names[0])
        }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        val faces = (named + known).distinct().take(3)
        Box {
            faces.forEachIndexed { i, user ->
                Box(Modifier.padding(start = (i * 14).dp)) { ClickableUserPicture(user, 22.dp, accountViewModel) }
            }
        }
        Text(
            text = text,
            color = MaterialTheme.colorScheme.placeholderText,
            fontSize = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}
