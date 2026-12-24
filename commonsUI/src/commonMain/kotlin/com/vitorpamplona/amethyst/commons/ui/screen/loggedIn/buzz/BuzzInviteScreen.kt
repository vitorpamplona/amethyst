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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.actions.BuzzInviteClaimResult
import com.vitorpamplona.amethyst.commons.actions.BuzzJoinPolicy
import com.vitorpamplona.amethyst.commons.actions.buzzInviteClaimSupported
import com.vitorpamplona.amethyst.commons.actions.claimBuzzInvite
import com.vitorpamplona.amethyst.commons.actions.fetchBuzzJoinPolicy
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthDecision
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_accept_terms
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_after_browser
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_body
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_body_native
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_confirm_age
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_continue
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_expired
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_heading
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_invalid
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_join
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_join_failed
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_joined
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_open_workspace
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_privacy
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_role
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_terms
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_title
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_used_up
import com.vitorpamplona.amethyst.commons.resources.buzz_invite_workspace
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.platform.AppLauncher
import com.vitorpamplona.amethyst.commons.ui.platform.rememberAppLauncher
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.buzz.invite.BuzzInviteClaim
import com.vitorpamplona.quartz.buzz.invite.BuzzInviteLink
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Landing screen for a Buzz workspace invite link (`https://<host>/invite/<token>`), reached
 * from the deep-link / tapped-link / search interceptors instead of the external browser.
 *
 * A Buzz invite is redeemed over HTTP: the workspace's join policy, the reader's consent to it,
 * then a NIP-98-signed claim. Where the platform has the app's HTTP client in common code
 * ([buzzInviteClaimSupported]) the screen does all of it natively ([claimBuzzInvite]), showing the
 * workspace's own terms and asking for the consent the policy needs. Elsewhere it hands the URL to
 * the in-app `window.nostr` browser ([AppLauncher.launchUrl]), where the Buzz web app does it.
 */
@Composable
fun BuzzInviteScreen(
    link: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val invite = remember(link) { BuzzInviteLink.parse(link) }
    val appLauncher = rememberAppLauncher()
    val scope = rememberCoroutineScope()
    // Saveable: the browser step opens another tab or window, and coming back to this one must
    // not lose it (it did, leaving no way on to the workspace).
    var launched by rememberSaveable(link) { mutableStateOf(false) }
    // The native claim: the policy once read, the reader's answers to it, and how it went.
    // Saveable like the answers to it: consent restored without the policy it was given to would
    // read a fresh (maybe newer) policy and claim with the old ticks.
    var policyRead by rememberSaveable(link) { mutableStateOf(false) }
    var policy by rememberSaveable(link, stateSaver = BuzzJoinPolicyStateSaver) { mutableStateOf<BuzzJoinPolicy?>(null) }
    var termsAccepted by rememberSaveable(link) { mutableStateOf(false) }
    var ageConfirmed by rememberSaveable(link) { mutableStateOf(false) }
    var working by remember(link) { mutableStateOf(false) }
    var joined by rememberSaveable(link) { mutableStateOf(false) }
    var failure by remember(link) { mutableStateOf<String?>(null) }
    // A workspace joined before (this invite's Continue, or an earlier one) can be opened right
    // away, even if this screen was rebuilt since.
    val joinedWorkspaces by accountViewModel.account.buzzWorkspaces.flow
        .collectAsState()

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.buzz_invite_title), nav) },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (invite == null) {
                Text(stringRes(Res.string.buzz_invite_invalid), style = MaterialTheme.typography.bodyLarge)
                return@Column
            }

            val expired = remember(invite) { invite.isExpired(TimeUtils.now()) }
            val shownPolicy = policy

            // Everything above the buttons scrolls, so a long policy or a short window never pushes
            // Join off the screen: the buttons stay below it, always reachable.
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.size(8.dp))
                Box(
                    modifier =
                        Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        symbol = MaterialSymbols.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp),
                    )
                }

                Text(
                    text = stringRes(Res.string.buzz_invite_heading),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        InviteRow(stringRes(Res.string.buzz_invite_workspace), invite.host)
                        InviteRow(stringRes(Res.string.buzz_invite_role), invite.role)
                    }
                }

                Text(
                    text = stringRes(if (buzzInviteClaimSupported) Res.string.buzz_invite_body_native else Res.string.buzz_invite_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (expired) {
                    Text(
                        text = stringRes(Res.string.buzz_invite_expired),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (shownPolicy != null && !joined) {
                    JoinPolicyTerms(shownPolicy)
                    CheckRow(stringRes(Res.string.buzz_invite_accept_terms), termsAccepted) { termsAccepted = it }
                    if (shownPolicy.ageAttestationRequired) {
                        CheckRow(stringRes(Res.string.buzz_invite_confirm_age), ageConfirmed) { ageConfirmed = it }
                    }
                }

                failure?.let { error ->
                    Text(
                        text =
                            when (error) {
                                BuzzInviteClaim.ERROR_EXPIRED -> stringRes(Res.string.buzz_invite_expired)
                                BuzzInviteClaim.ERROR_EXHAUSTED -> stringRes(Res.string.buzz_invite_used_up)
                                BuzzInviteClaim.ERROR_INVALID -> stringRes(Res.string.buzz_invite_invalid)
                                else -> stringRes(Res.string.buzz_invite_join_failed, error)
                            },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            val workspaceRelay = RelayUrlNormalizer.normalizeOrNull(invite.relayUrl(BuzzInviteLink.isSecure(link)))
            if (joined || launched || (workspaceRelay != null && workspaceRelay in joinedWorkspaces)) {
                // After the claim or the browser hand-off: point on to the workspace, which now
                // authenticates and discovers its channels (the claim granted membership).
                if (joined) {
                    Text(
                        text = stringRes(Res.string.buzz_invite_joined),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.size(4.dp))
                } else if (launched) {
                    Text(
                        text = stringRes(Res.string.buzz_invite_after_browser),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.size(4.dp))
                }
                Button(
                    onClick = {
                        // Open the relay's group screen, which now lists the channels the claim just
                        // granted you membership to (importable into Amethyst).
                        RelayUrlNormalizer.normalizeOrNull(invite.relayUrl(BuzzInviteLink.isSecure(link)))?.let { relay ->
                            nav.newStack(Route.RelayGroupServer(relay.url))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(symbol = MaterialSymbols.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringRes(Res.string.buzz_invite_open_workspace))
                }
            }
            if (buzzInviteClaimSupported && !joined) {
                val consented = shownPolicy == null || (termsAccepted && (!shownPolicy.ageAttestationRequired || ageConfirmed))
                Button(
                    onClick = {
                        working = true
                        failure = null
                        scope.launch {
                            try {
                                val httpBase = invite.httpBase(BuzzInviteLink.isSecure(link))
                                val http = accountViewModel.httpClientBuilder
                                // First read what the workspace asks new members to accept; with
                                // nothing to accept, the claim goes straight out.
                                // A failed read throws, so policyRead stays false and the next tap
                                // reads again instead of claiming as if there were no policy.
                                if (!policyRead) {
                                    val read = http.fetchBuzzJoinPolicy(httpBase)
                                    policy = read
                                    policyRead = true
                                    if (read != null) return@launch
                                }
                                when (val result = http.claimBuzzInvite(httpBase, invite.code, policy, ageConfirmed, accountViewModel.account::createHTTPAuthorization)) {
                                    is BuzzInviteClaimResult.Joined -> {
                                        // Remember the workspace (persisted; marks it a Buzz dialect) and
                                        // pre-approve NIP-42 auth to its relay, so its channel and DM
                                        // discovery authenticates without a prompt.
                                        workspaceRelay?.let { relay ->
                                            accountViewModel.account.buzzWorkspaces.join(relay)
                                            accountViewModel.account.relayAuthLedger.setDecision(relay.url, RelayAuthDecision.ALLOW)
                                        }
                                        joined = true
                                    }

                                    is BuzzInviteClaimResult.Refused -> {
                                        failure = result.error
                                    }
                                }
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                Log.w("BuzzInviteScreen", "Could not claim the invite", e)
                                failure = e.message ?: e.toString()
                            } finally {
                                working = false
                            }
                        }
                    },
                    enabled = !expired && !working && (!policyRead || consented),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(symbol = MaterialSymbols.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringRes(Res.string.buzz_invite_join))
                }
            } else if (!buzzInviteClaimSupported && !launched) {
                Button(
                    onClick = {
                        // Remember the workspace as joined (persisted; marks it a Buzz dialect) and
                        // pre-approve NIP-42 auth to its relay so the read-only channel/DM discovery
                        // authenticates without a prompt, then hand off to the in-app window.nostr
                        // browser to accept terms + sign the claim.
                        RelayUrlNormalizer.normalizeOrNull(invite.relayUrl(BuzzInviteLink.isSecure(link)))?.let { relay ->
                            accountViewModel.account.buzzWorkspaces.join(relay)
                            scope.launch { accountViewModel.account.relayAuthLedger.setDecision(relay.url, RelayAuthDecision.ALLOW) }
                        }
                        appLauncher.launchUrl(link, nav = nav)
                        launched = true
                    },
                    enabled = !expired,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(symbol = MaterialSymbols.AutoMirrored.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringRes(Res.string.buzz_invite_continue))
                }
            }
        }
    }
}

/** The workspace's own terms and privacy policy, as its operator wrote them, scrolled in place. */
@Composable
private fun JoinPolicyTerms(policy: BuzzJoinPolicy) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            policy.termsMarkdown?.let {
                Text(stringRes(Res.string.buzz_invite_terms), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            policy.privacyMarkdown?.let {
                Text(stringRes(Res.string.buzz_invite_privacy), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun CheckRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun InviteRow(
    label: String,
    value: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Keeps the policy read across a saved state, so the consent saved beside it still refers to it. */
private val BuzzJoinPolicyStateSaver: Saver<BuzzJoinPolicy?, Any> =
    listSaver(
        save = { policy ->
            if (policy == null) emptyList() else listOf(policy.version, policy.termsMarkdown ?: "", policy.privacyMarkdown ?: "", policy.ageAttestationRequired)
        },
        restore = { saved ->
            if (saved.size < 4) {
                null
            } else {
                BuzzJoinPolicy(
                    version = saved[0] as String,
                    termsMarkdown = (saved[1] as String).ifBlank { null },
                    privacyMarkdown = (saved[2] as String).ifBlank { null },
                    ageAttestationRequired = saved[3] as Boolean,
                )
            }
        },
    )
