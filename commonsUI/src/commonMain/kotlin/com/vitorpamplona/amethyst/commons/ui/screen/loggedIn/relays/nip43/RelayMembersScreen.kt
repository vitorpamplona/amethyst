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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.nip43

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzCommunityGrants
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzCommunityStanding
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip43RelayMembers.ui.RelayRoleChips
import com.vitorpamplona.amethyst.commons.relayManagement.nip43.requestRelayJoin
import com.vitorpamplona.amethyst.commons.relayManagement.nip43.requestRelayLeave
import com.vitorpamplona.amethyst.commons.relays.nip43.relayRoster
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_members_count
import com.vitorpamplona.amethyst.commons.resources.relay_members_empty
import com.vitorpamplona.amethyst.commons.resources.relay_members_invite_code
import com.vitorpamplona.amethyst.commons.resources.relay_members_invite_code_hint
import com.vitorpamplona.amethyst.commons.resources.relay_members_join_sent
import com.vitorpamplona.amethyst.commons.resources.relay_members_leave_sent
import com.vitorpamplona.amethyst.commons.resources.relay_members_loading
import com.vitorpamplona.amethyst.commons.resources.relay_members_maintainer
import com.vitorpamplona.amethyst.commons.resources.relay_members_make_maintainer
import com.vitorpamplona.amethyst.commons.resources.relay_members_remove_maintainer
import com.vitorpamplona.amethyst.commons.resources.relay_members_request_join
import com.vitorpamplona.amethyst.commons.resources.relay_members_request_leave
import com.vitorpamplona.amethyst.commons.resources.relay_members_title
import com.vitorpamplona.amethyst.commons.resources.relay_members_unverifiable
import com.vitorpamplona.amethyst.commons.resources.relay_members_you_are_member
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.UserCompose
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.buzz.relayAdmin.tags.CommunityGrant
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.nip43RelayMembers.list.tags.RelayMember
import com.vitorpamplona.quartz.nip43RelayMembers.roles.RelayRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RelayMembersScreen(
    relayUrl: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val normalizedRelayUrl = remember(relayUrl) { RelayUrlNormalizer.normalizeOrNull(relayUrl) }
    if (normalizedRelayUrl == null) return

    var members by remember { mutableStateOf<List<RelayMember>>(emptyList()) }
    var roles by remember { mutableStateOf<Map<String, RelayRole>>(emptyMap()) }
    var isLoading by remember { mutableStateOf(true) }
    // The relay publishes no NIP-11 `self`, so nothing it serves can be verified as relay-signed.
    var isUnverifiable by remember { mutableStateOf(false) }
    var isMember by remember { mutableStateOf(false) }
    var joinRequestSent by remember { mutableStateOf(false) }
    var leaveRequestSent by remember { mutableStateOf(false) }
    var inviteCode by remember { mutableStateOf("") }
    // Buzz community standings (role + grants, e.g. maintainer) from the same 13534 roster, and
    // whether the relay takes kind:9034 grant changes (NIP-11 `buzz-community-maintainers`).
    var standings by remember { mutableStateOf<Map<HexKey, BuzzCommunityStanding>>(emptyMap()) }
    var grantsSupported by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // NIP-43 lists (13534) and roles (33534) MUST be signed by the relay's NIP-11 `self`. Resolve it
    // first (loading state meanwhile), then read them by that author only and keep watching while the
    // screen is open. A relay that publishes no `self` gets an explanatory state instead of lists
    // anyone could have signed.
    LaunchedEffect(normalizedRelayUrl) {
        launch(Dispatchers.IO) {
            var relaySelf: HexKey? = null
            LocalCache.appHost.nip11Cache.loadRelayInfo(
                relay = normalizedRelayUrl,
                onInfo = {
                    relaySelf = it.self
                    grantsSupported = it.supportsExtension(CommunityGrant.NIP11_EXTENSION)
                },
                onError = { _, _, _ -> },
            )

            val self = relaySelf
            if (self == null) {
                members = emptyList()
                roles = emptyMap()
                isMember = false
                isUnverifiable = true
                isLoading = false
                return@launch
            }

            // The relay answers a join or leave request (or an admin's change) with a new list, so the
            // flow goes on while the screen is open.
            accountViewModel.account.client.relayRoster(normalizedRelayUrl, self).collect { roster ->
                roles = roster.roles
                standings = roster.membership?.let { BuzzCommunityGrants.standingsOf(it) } ?: emptyMap()
                members = roster.members
                val nowMember = members.any { it.pubKey == accountViewModel.account.signer.pubKey }
                if (nowMember != isMember) {
                    // The relay answered: a pending join or leave is done, so the screen offers the
                    // other action again. The invite code was spent on the join.
                    joinRequestSent = false
                    leaveRequestSent = false
                    if (nowMember) inviteCode = ""
                }
                isMember = nowMember
                isUnverifiable = false
                isLoading = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringRes(Res.string.relay_members_title, normalizedRelayUrl.displayUrl()),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (nav.canPop()) {
                        IconButton(onClick = { nav.popBack() }) {
                            Icon(
                                symbol = MaterialSymbols.AutoMirrored.ArrowBack,
                                contentDescription = null,
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePaddingSafe(),
        ) {
            MembershipActions(
                isMember = isMember,
                isLoading = isLoading,
                joinRequestSent = joinRequestSent,
                leaveRequestSent = leaveRequestSent,
                inviteCode = inviteCode,
                onInviteCodeChange = { inviteCode = it },
                onJoinRequest = {
                    val claim = inviteCode.trim()
                    accountViewModel.launchSigner {
                        sendJoinRequest(normalizedRelayUrl, claim, accountViewModel)
                        joinRequestSent = true
                    }
                },
                onLeaveRequest = {
                    accountViewModel.launchSigner {
                        sendLeaveRequest(normalizedRelayUrl, accountViewModel)
                        leaveRequestSent = true
                    }
                },
            )

            HorizontalDivider()

            if (isLoading) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = stringRes(Res.string.relay_members_loading))
                }
            } else if (members.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        symbol = MaterialSymbols.People,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringRes(if (isUnverifiable) Res.string.relay_members_unverifiable else Res.string.relay_members_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                Text(
                    text = pluralStringRes(Res.plurals.relay_members_count, members.size, members.size),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val myStanding = standings[accountViewModel.account.signer.pubKey]
                val maintainerLabel = stringRes(Res.string.relay_members_maintainer)
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(members, key = { it.pubKey }) { member ->
                        val user = remember(member.pubKey) { accountViewModel.account.cache.getOrCreateUser(member.pubKey) }
                        Column {
                            UserCompose(
                                baseUser = user,
                                accountViewModel = accountViewModel,
                                nav = nav,
                            )
                            // Role ids without a published 33534 definition still show, by id.
                            // A Buzz grant shows as one more chip, after the roles.
                            val standing = standings[member.pubKey]
                            val isMaintainer = standing?.isMaintainer() == true
                            val memberRoles = remember(member, roles) { member.roles.map { roles[it] ?: RelayRole(it) } }
                            val grantChips =
                                remember(isMaintainer, maintainerLabel) {
                                    listOfNotNull(if (isMaintainer) RelayRole(CommunityGrant.MAINTAINER, label = maintainerLabel) else null)
                                }
                            RelayRoleChips(
                                roles = memberRoles,
                                trailing = grantChips,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                            )
                            if (grantsSupported && BuzzCommunityGrants.mayChangeGrants(myStanding, standing)) {
                                MaintainerToggle(
                                    isMaintainer = isMaintainer,
                                    onToggle = { accountViewModel.setCommunityGrant(normalizedRelayUrl, member.pubKey, CommunityGrant.MAINTAINER, !isMaintainer) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** An owner's or admin's switch for a member's Buzz maintainer grant (kind:9034). */
@Composable
private fun MaintainerToggle(
    isMaintainer: Boolean,
    onToggle: () -> Unit,
) {
    TextButton(
        onClick = onToggle,
        modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
    ) {
        Text(stringRes(if (isMaintainer) Res.string.relay_members_remove_maintainer else Res.string.relay_members_make_maintainer))
    }
}

@Composable
fun MembershipActions(
    isMember: Boolean,
    isLoading: Boolean,
    joinRequestSent: Boolean,
    leaveRequestSent: Boolean,
    inviteCode: String,
    onInviteCodeChange: (String) -> Unit,
    onJoinRequest: () -> Unit,
    onLeaveRequest: () -> Unit,
) {
    if (!isLoading && !isMember && !joinRequestSent) {
        // NIP-43 join requests (kind 28934) must carry the invite code the relay issued.
        LabeledField(
            label = Res.string.relay_members_invite_code,
            helper = stringRes(Res.string.relay_members_invite_code_hint),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
        ) {
            FormTextField(
                value = inviteCode,
                onValueChange = onInviteCodeChange,
                leadingIcon = MaterialSymbols.Key,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions =
                    KeyboardOptions(
                        autoCorrectEnabled = false,
                        capitalization = KeyboardCapitalization.None,
                        imeAction = ImeAction.Send,
                    ),
                keyboardActions = KeyboardActions(onSend = { if (inviteCode.isNotBlank()) onJoinRequest() }),
            )
        }
    }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isLoading) return@Row

        if (isMember) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    symbol = MaterialSymbols.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringRes(Res.string.relay_members_you_are_member),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            if (leaveRequestSent) {
                Text(
                    text = stringRes(Res.string.relay_members_leave_sent),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                OutlinedButton(
                    onClick = onLeaveRequest,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(
                        symbol = MaterialSymbols.AutoMirrored.ExitToApp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = stringRes(Res.string.relay_members_request_leave))
                }
            }
        } else {
            if (joinRequestSent) {
                Text(
                    text = stringRes(Res.string.relay_members_join_sent),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            } else {
                Button(onClick = onJoinRequest, enabled = inviteCode.isNotBlank()) {
                    Icon(
                        symbol = MaterialSymbols.PersonAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = stringRes(Res.string.relay_members_request_join))
                }
            }
        }
    }
}

@Preview
@Composable
private fun MembershipActionsNotMemberPreview() {
    ThemeComparisonColumn {
        MembershipActions(
            isMember = false,
            isLoading = false,
            joinRequestSent = false,
            leaveRequestSent = false,
            inviteCode = "",
            onInviteCodeChange = {},
            onJoinRequest = {},
            onLeaveRequest = {},
        )
    }
}

@Preview
@Composable
private fun MembershipActionsIsMemberPreview() {
    ThemeComparisonColumn {
        MembershipActions(
            isMember = true,
            isLoading = false,
            joinRequestSent = false,
            leaveRequestSent = false,
            inviteCode = "",
            onInviteCodeChange = {},
            onJoinRequest = {},
            onLeaveRequest = {},
        )
    }
}

@Preview
@Composable
private fun MembershipActionsJoinSentPreview() {
    ThemeComparisonColumn {
        MembershipActions(
            isMember = false,
            isLoading = false,
            joinRequestSent = true,
            leaveRequestSent = false,
            inviteCode = "",
            onInviteCodeChange = {},
            onJoinRequest = {},
            onLeaveRequest = {},
        )
    }
}

@Preview
@Composable
private fun MembershipActionsLeaveSentPreview() {
    ThemeComparisonColumn {
        MembershipActions(
            isMember = true,
            isLoading = false,
            joinRequestSent = false,
            leaveRequestSent = true,
            inviteCode = "",
            onInviteCodeChange = {},
            onJoinRequest = {},
            onLeaveRequest = {},
        )
    }
}

suspend fun sendJoinRequest(
    relay: NormalizedRelayUrl,
    claim: String,
    accountViewModel: AccountViewModel,
) {
    accountViewModel.account.requestRelayJoin(relay, claim)
}

suspend fun sendLeaveRequest(
    relay: NormalizedRelayUrl,
    accountViewModel: AccountViewModel,
) {
    accountViewModel.account.requestRelayLeave(relay)
}
