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
package com.vitorpamplona.amethyst.commons.relayClient.authCommand.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip11RelayInfo.loadRelayInfo
import com.vitorpamplona.amethyst.commons.relayClient.auth.RelayAuthPrompt
import com.vitorpamplona.amethyst.commons.relayClient.auth.UserAuthChoice
import com.vitorpamplona.amethyst.commons.relayClient.authCommand.compose.LoadRelayAuthUser
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.channel.observeChannel
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserInfo
import com.vitorpamplona.amethyst.commons.relayauth.AuthPurpose
import com.vitorpamplona.amethyst.commons.relayauth.AuthPurposeKind
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_auth_name_and_n_others
import com.vitorpamplona.amethyst.commons.resources.relay_auth_not_now
import com.vitorpamplona.amethyst.commons.resources.relay_auth_prompt_all_accounts
import com.vitorpamplona.amethyst.commons.resources.relay_auth_prompt_always
import com.vitorpamplona.amethyst.commons.resources.relay_auth_prompt_only_this
import com.vitorpamplona.amethyst.commons.resources.relay_auth_prompt_title
import com.vitorpamplona.amethyst.commons.resources.relay_auth_someone_unloaded
import com.vitorpamplona.amethyst.commons.resources.relay_auth_why_my_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_auth_why_my_own_relay
import com.vitorpamplona.amethyst.commons.resources.relay_auth_why_notify_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_auth_why_other
import com.vitorpamplona.amethyst.commons.resources.relay_auth_why_post_venue
import com.vitorpamplona.amethyst.commons.resources.relay_auth_why_read_outbox
import com.vitorpamplona.amethyst.commons.resources.relay_auth_why_read_venue
import com.vitorpamplona.amethyst.commons.resources.relay_auth_why_send_dm
import com.vitorpamplona.amethyst.commons.resources.relay_auth_why_thread
import com.vitorpamplona.amethyst.commons.resources.relay_auth_why_thread_with
import com.vitorpamplona.amethyst.commons.resources.settings
import com.vitorpamplona.amethyst.commons.ui.components.RobohashFallbackAsyncImage
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.RelayIconFilter
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId

/** Id of the avatar placeholder spliced into the reason sentence. */
private const val AVATAR_SLOT = "avatar"

/** Longest relay address shown whole in the title. */
private const val MAX_TITLE_URL = 48

/** Below this window height (a phone on its side) the icon gives its room to the answers. */
private val MIN_HEIGHT_FOR_ICON = 480.dp

/**
 * App-wide host for NIP-42 auth prompts. Collects [RelayAuthPromptBus.prompts] and shows one
 * dialog at a time explaining *why* a relay wants the user to log in (who it serves), letting the
 * user answer for every relay at once or for this one. Dismissing answers [UserAuthChoice.DISMISS],
 * which the bus also falls back to on timeout, so a relay connection never blocks on the UI.
 */
@Composable
fun RelayAuthPromptHost(
    accountViewModel: AccountViewModel,
    sessionManager: AccountSessionManager,
    nav: INav,
) {
    val coordinator = LocalAppServices.current.authCoordinator
    val bus = remember { coordinator.promptBus }
    val queue = remember { mutableStateListOf<RelayAuthPrompt>() }

    LaunchedEffect(bus) {
        bus.prompts.collect { prompt ->
            queue.add(prompt)
            // Drop the prompt whenever it resolves by any path (answered here, answered on another
            // account's dialog, or timed out in the bus) so we never show a stale one.
            prompt.onResolved { queue.remove(prompt) }
        }
    }

    // Answers [prompt] and every queued one [alsoAnswers] picks: those were decided before this
    // answer existed, so nothing else resolves them, and asking again right after "stop asking" reads
    // as the answer not having taken.
    //
    // markShown() first even though these are never shown: a prompt still waiting its turn is parked
    // in the bus's queue-wait window, and an answer dropped into it does not land until that window
    // ends, five minutes of an unauthenticated relay the user already answered for. Marking it shown
    // opens its answer window immediately.
    fun answer(
        prompt: RelayAuthPrompt,
        choice: UserAuthChoice,
        alsoAnswers: (RelayAuthPrompt) -> Boolean = { false },
    ) {
        queue.toList().filter { it !== prompt && alsoAnswers(it) }.forEach {
            it.markShown()
            it.respond(choice)
        }
        prompt.respond(choice)
        queue.remove(prompt)
    }

    // One dialog at a time. Everything else waits its turn, and tells the bus when its turn comes so
    // its answer window starts from the moment it is visible rather than from the challenge.
    queue.firstOrNull { !it.isResolved }?.let { prompt ->
        LaunchedEffect(prompt) { prompt.markShown() }

        val savedAccounts by sessionManager.localPreferences.accountsFlow().collectAsState()
        LaunchedEffect(sessionManager) {
            if (savedAccounts == null) sessionManager.localPreferences.allSavedAccounts()
        }

        // Keyed, so a switch turned on for one relay is not still on for the next.
        key(prompt) {
            RelayAuthPromptDialog(
                prompt = prompt,
                accountViewModel = accountViewModel,
                hasOtherAccounts = savedAccounts.orEmpty().count { it.canSign() } > 1,
                onAlways = { allAccounts ->
                    // Applied here, not left to the answer, so the setting survives an expired prompt:
                    // the answer window runs while the user reads.
                    sessionManager.alwaysLogInToRelays(prompt.askingAccount)
                    if (allAccounts) sessionManager.stopAskingRelayAuthOnAllAccounts()
                    answer(prompt, UserAuthChoice.ALWAYS_ALLOW_EVERYWHERE) {
                        allAccounts || it.askingAccount == prompt.askingAccount
                    }
                },
                onOnlyThisRelay = { answer(prompt, UserAuthChoice.ALWAYS_ALLOW) },
                onNotNow = { answer(prompt, UserAuthChoice.DISMISS) },
                // The settings screen is the current account's, so a prompt about another one has no
                // link to it.
                onSettings =
                    if (prompt.askingAccount == accountViewModel.account.pubKey) {
                        {
                            // The queued ones too, or the next would cover the screen just opened.
                            answer(prompt, UserAuthChoice.DISMISS) { it.askingAccount == prompt.askingAccount }
                            nav.nav(Route.RelayAuthSettings)
                        }
                    } else {
                        null
                    },
            )
        }
    }
}

/**
 * One question, one reason, two answers. It interrupts, so it has to read at a glance.
 *
 * The title is the question, with the relay in it. It used to read "Log in as X?", which people who
 * were already logged in to Amethyst took for having been logged out. Below it a single sentence
 * says what the relay is refusing to do, with the counterparty's avatar spliced in.
 *
 * The main button is the answer that ends the prompts ([UserAuthChoice.ALWAYS_ALLOW_EVERYWHERE]).
 * It used to be a small link under a "Log in" button that only answered once, so people met one
 * prompt per relay and never found it. It reveals the account to every relay that asks, so its label
 * says "all relays" next to "Only this relay", rather than a paragraph explaining it.
 *
 * Refusing for good is rare and costs messages, so it lives on the settings screen, one tap away.
 */
@Composable
private fun RelayAuthPromptDialog(
    prompt: RelayAuthPrompt,
    accountViewModel: AccountViewModel,
    hasOtherAccounts: Boolean,
    onAlways: (allAccounts: Boolean) -> Unit,
    onOnlyThisRelay: () -> Unit,
    onNotNow: () -> Unit,
    onSettings: (() -> Unit)?,
) {
    // The purpose the user is most likely to recognize as "what I was just doing".
    val primary = remember(prompt) { prompt.purposes.primary() }

    // A thread names nobody by itself, so the sentence used to say "the rest of this conversation"
    // about something the reader may not have on screen — these prompts routinely surface over the
    // home feed or the settings screen. Resolving the notes to their authors turns the vague
    // reference into a person the reader recognizes.
    val threadFaces =
        remember(primary) {
            if (primary?.kind == AuthPurposeKind.THREAD) {
                // Participants we can actually name come first. The label renders the *first* face, so
                // taking them in note order let one unloaded author send the whole sentence to the
                // generic fallback even when someone else in the same thread was perfectly nameable.
                primary.notes
                    .mapNotNullTo(LinkedHashSet()) { LocalCache.getNoteIfExists(it)?.author?.pubkeyHex }
                    .sortedByDescending { LocalCache.getUserIfExists(it)?.metadataOrNull()?.bestName() != null }
            } else {
                emptyList()
            }
        }

    val faces =
        primary
            ?.counterparties
            ?.toList()
            .orEmpty()
            .ifEmpty { threadFaces }
    val who =
        when (primary?.kind) {
            AuthPurposeKind.POST_VENUE, AuthPurposeKind.READ_VENUE -> {
                primary.venues.firstOrNull()?.let { rememberVenueLabel(it, primary.kind, prompt.relayUrl, accountViewModel) }
            }

            else -> {
                counterpartyLabel(faces, accountViewModel)
            }
        }

    RelayAuthPromptLayout(
        onDismissRequest = onNotNow,
        icon = { RelayIcon(prompt.relayUrl) },
        title = { PromptTitle(prompt.relayUrl) },
        reason = {
            // One socket serves every logged-in account, so the one being asked about is not
            // necessarily the one on screen. With several to choose from, the switch names it.
            if (!hasOtherAccounts && prompt.askingAccount != accountViewModel.account.pubKey) {
                AskingAccount(prompt.askingAccount, accountViewModel)
            }
            ReasonSentence(
                reason = reasonFor(primary?.kind, who, prompt.isMyOwnRelay),
                name = who,
                face = faces.firstOrNull(),
                accountViewModel = accountViewModel,
            )
        },
        actions = {
            RelayAuthPromptActions(
                hasOtherAccounts = hasOtherAccounts,
                askingAccountName = rememberDisplayName(prompt.askingAccount, accountViewModel),
                onAlways = onAlways,
                onOnlyThisRelay = onOnlyThisRelay,
                onNotNow = onNotNow,
                onSettings = onSettings,
            )
        },
    )
}

/**
 * The dialog's frame. The reason and the answers scroll as one: in AlertDialog's own slots the answers
 * are measured first, so on a phone on its side they left the reason no height at all, and with several
 * accounts pushed the last answers out too.
 */
@Composable
internal fun RelayAuthPromptLayout(
    onDismissRequest: () -> Unit,
    icon: @Composable () -> Unit,
    title: @Composable () -> Unit,
    reason: @Composable ColumnScope.() -> Unit,
    actions: @Composable () -> Unit,
) {
    val windowHeight =
        with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.height
                .toDp()
        }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        icon = if (windowHeight >= MIN_HEIGHT_FOR_ICON) icon else null,
        title = title,
        confirmButton = {
            Column(modifier = Modifier.fillMaxWidth().keyboardVerticalScroll(rememberScrollState())) {
                // This slot colors its text as a button's.
                CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.textContentColor) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        content = reason,
                    )
                }
                actions()
            }
        },
    )
}

/** The answers, the one that ends the prompts first. [onSettings] null hides the settings link. */
@Composable
internal fun RelayAuthPromptActions(
    hasOtherAccounts: Boolean,
    askingAccountName: String,
    onAlways: (allAccounts: Boolean) -> Unit,
    onOnlyThisRelay: () -> Unit,
    onNotNow: () -> Unit,
    onSettings: (() -> Unit)?,
) {
    var allAccounts by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (hasOtherAccounts) {
            AccountScope(
                allAccounts = allAccounts,
                onAllAccounts = { allAccounts = it },
                askingAccountName = askingAccountName,
            )
        }
        Button(
            onClick = { onAlways(allAccounts) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringRes(Res.string.relay_auth_prompt_always), textAlign = TextAlign.Center) }
        OutlinedButton(
            onClick = onOnlyThisRelay,
            modifier = Modifier.fillMaxWidth(),
            // It answers for the asking account alone, so it would quietly ignore the switch.
            enabled = !allAccounts,
        ) { Text(stringRes(Res.string.relay_auth_prompt_only_this), textAlign = TextAlign.Center) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (onSettings == null) Arrangement.Center else Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = onNotNow) { Text(stringRes(Res.string.relay_auth_not_now)) }
            if (onSettings != null) {
                TextButton(onClick = onSettings) { Text(stringRes(Res.string.settings)) }
            }
        }
    }
}

/** Whose login the main button gives: the asking account's, or with the switch on, all of them. */
@Composable
private fun AccountScope(
    allAccounts: Boolean,
    onAllAccounts: (Boolean) -> Unit,
    askingAccountName: String,
) {
    val chosen = MaterialTheme.colorScheme.onSurface
    val other = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)

    Row(
        modifier = Modifier.padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // No picture: the name needs the room, and is the part that tells accounts apart.
        Text(
            text = askingAccountName,
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelMedium,
            color = if (allAccounts) other else chosen,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier =
                Modifier
                    // Leaves the name its share when a translation runs long; the label wraps.
                    .widthIn(max = 180.dp)
                    .clip(MaterialTheme.shapes.small)
                    .toggleable(value = allAccounts, role = Role.Switch, onValueChange = onAllAccounts)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Switch(checked = allAccounts, onCheckedChange = null)
            Text(
                text = stringRes(Res.string.relay_auth_prompt_all_accounts),
                style = MaterialTheme.typography.labelMedium,
                color = if (allAccounts) chosen else other,
            )
        }
    }
}

/** The relay leads the dialog, because the relay is the thing being trusted. */
@Composable
private fun RelayIcon(relayUrl: NormalizedRelayUrl) {
    val info = loadRelayInfo(relayUrl).value
    RobohashFallbackAsyncImage(
        robot = info.id ?: relayUrl.displayUrl(),
        model = info.icon,
        contentDescription = null,
        colorFilter = RelayIconFilter,
        modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium),
        loadProfilePicture = LocalDisplaySettings.current.showProfilePictures,
        loadRobohash = LocalDisplaySettings.current.loadRobohash,
    )
}

/** "**relay.example.com** wants to know who you are". */
@Composable
private fun PromptTitle(relayUrl: NormalizedRelayUrl) {
    val name = remember(relayUrl) { relayUrl.displayUrl().shortenedForTitle() }
    val title = stringRes(Res.string.relay_auth_prompt_title, name)
    Text(
        text =
            remember(title, name) {
                buildAnnotatedString {
                    append(title)
                    val at = title.indexOf(name)
                    if (at >= 0) addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), at, at + name.length)
                }
            },
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
    )
}

/**
 * Cuts a long address so it can't push the question off the dialog, but never the end of its host: that
 * is the domain being trusted, and `relay.damus.io.<something long>.evil.example` must not read as Damus.
 */
internal fun String.shortenedForTitle(): String {
    if (length <= MAX_TITLE_URL) return this
    val host = substringBefore('/')
    return if (host.length < MAX_TITLE_URL) take(MAX_TITLE_URL - 1) + "\u2026" else "\u2026" + host.takeLast(MAX_TITLE_URL - 1)
}

/** Which of the user's accounts the relay would get to know. */
@Composable
private fun AskingAccount(
    pubkey: HexKey,
    accountViewModel: AccountViewModel,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LoadRelayAuthUser(pubkey) { user ->
            if (user != null) ClickableUserPicture(user, 20.dp, accountViewModel)
        }
        Text(
            text = rememberDisplayName(pubkey, accountViewModel),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The one variable line, with [face]'s avatar spliced in ahead of [name] so the person reads as part
 * of the sentence rather than a separate block to parse.
 */
@Composable
private fun ReasonSentence(
    reason: String,
    name: String?,
    face: HexKey?,
    accountViewModel: AccountViewModel,
) {
    // The reason is already formatted with the name in it, so we locate that substring to bold it and
    // to splice the avatar in ahead of it. Nothing depends on finding it: a translation that drops or
    // rewrites the placeholder simply renders as plain text with no avatar.
    val subject = name?.takeIf { it.isNotBlank() && reason.contains(it) }
    val annotated: AnnotatedString =
        remember(reason, subject, face) {
            buildAnnotatedString {
                if (subject == null) {
                    append(reason)
                } else {
                    val at = reason.indexOf(subject)
                    append(reason.substring(0, at))
                    if (face != null) appendInlineContent(AVATAR_SLOT, " ")
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(subject) }
                    append(reason.substring(at + subject.length))
                }
            }
        }

    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        inlineContent =
            if (face == null) {
                emptyMap()
            } else {
                mapOf(
                    AVATAR_SLOT to
                        InlineTextContent(
                            Placeholder(22.sp, 22.sp, PlaceholderVerticalAlign.TextCenter),
                        ) {
                            LoadRelayAuthUser(face) { user ->
                                if (user != null) ClickableUserPicture(user, 20.dp, accountViewModel)
                            }
                        },
                )
            },
    )
}

/**
 * The purpose that best describes what the user was doing, most user-facing first. Unlike the old
 * ordering this also considers the purposes that name nobody — reading your own inbox and reading the
 * conversation on screen — which previously had no representation at all.
 */
private fun List<AuthPurpose>.primary(): AuthPurpose? =
    listOf(
        AuthPurposeKind.SEND_DM,
        AuthPurposeKind.NOTIFY_INBOX,
        AuthPurposeKind.POST_VENUE,
        AuthPurposeKind.MY_INBOX,
        AuthPurposeKind.THREAD,
        AuthPurposeKind.READ_OUTBOX,
        AuthPurposeKind.READ_VENUE,
    ).firstNotNullOfOrNull { kind ->
        firstOrNull { it.kind == kind && (it.counterparties.isNotEmpty() || it.venues.isNotEmpty() || it.kind.namesNobody()) }
    }

/** True for the purposes that are fully described without a counterparty or a venue. */
private fun AuthPurposeKind.namesNobody() = this == AuthPurposeKind.MY_INBOX || this == AuthPurposeKind.THREAD

/**
 * What the relay is refusing to do. One sentence — it states the reason *and* the consequence of
 * declining ("won't accept … unless"), which is why there is no separate red consequence line.
 */
@Composable
private fun reasonFor(
    kind: AuthPurposeKind?,
    who: String?,
    isMyOwnRelay: Boolean,
): String =
    when (kind) {
        AuthPurposeKind.SEND_DM -> {
            stringRes(Res.string.relay_auth_why_send_dm, who ?: "")
        }

        AuthPurposeKind.NOTIFY_INBOX -> {
            stringRes(Res.string.relay_auth_why_notify_inbox, who ?: "")
        }

        AuthPurposeKind.READ_OUTBOX -> {
            stringRes(Res.string.relay_auth_why_read_outbox, who ?: "")
        }

        AuthPurposeKind.POST_VENUE -> {
            stringRes(Res.string.relay_auth_why_post_venue, who ?: "")
        }

        AuthPurposeKind.READ_VENUE -> {
            stringRes(Res.string.relay_auth_why_read_venue, who ?: "")
        }

        AuthPurposeKind.MY_INBOX -> {
            stringRes(Res.string.relay_auth_why_my_inbox)
        }

        // Name the conversation by who is in it — but only when that name is a real one. Splicing the
        // unloaded placeholder in gives "your conversation with someone you haven't loaded yet", which
        // is longer than the vague version and no more informative, so it falls back instead.
        AuthPurposeKind.THREAD -> {
            if (who.isNullOrBlank() || who.startsWith(stringRes(Res.string.relay_auth_someone_unloaded))) {
                stringRes(Res.string.relay_auth_why_thread)
            } else {
                stringRes(Res.string.relay_auth_why_thread_with, who)
            }
        }

        // No attributable purpose. If it is the user's own relay we can at least say that much,
        // which is the only way MY_OWN_RELAY is ever reachable — the deriver is account-agnostic
        // (one shared socket, many accounts) so it cannot know whose relay this is.
        else -> {
            if (isMyOwnRelay) {
                stringRes(Res.string.relay_auth_why_my_own_relay)
            } else {
                stringRes(Res.string.relay_auth_why_other)
            }
        }
    }

/** A short label for a set of counterparties: the first person's name, or "Alice and 4 others". */
@Composable
private fun counterpartyLabel(
    pubkeys: List<HexKey>,
    accountViewModel: AccountViewModel,
): String {
    val first = pubkeys.firstOrNull() ?: return ""
    val name = rememberCounterpartyName(first, accountViewModel)
    if (pubkeys.size == 1) return name
    val others = pubkeys.size - 1
    return pluralStringRes(Res.plurals.relay_auth_name_and_n_others, others, name, others)
}

/**
 * Like [rememberDisplayName], but never renders a bare npub.
 *
 * The reason sentence exists to name *a person* — "it won't serve posts from Alice". A pubkey we
 * have no metadata for has no name to give, and [User.toBestDisplayName] falls back to the shortened
 * npub, so the sentence became "it won't serve posts from npub1j9hlsge8…kqy003h0 unless you log in":
 * a string the reader cannot recognize, dressed up as if it were a name. Falling back to the generic
 * phrase says the same amount and reads as language.
 *
 * [AskingAccount] deliberately keeps the npub ([rememberDisplayName]): it names the account whose
 * identity is about to be revealed, where an unrecognizable-but-exact key still beats "someone you
 * haven't loaded yet" — the user can at least match it against the account they are logged in as.
 */
@Composable
private fun rememberCounterpartyName(
    pubkey: HexKey,
    accountViewModel: AccountViewModel,
): String {
    var user by remember(pubkey) { mutableStateOf(LocalCache.getUserIfExists(pubkey)) }
    if (user == null) {
        LaunchedEffect(pubkey) { user = LocalCache.checkGetOrCreateUser(pubkey) }
    }
    val loaded = user ?: return stringRes(Res.string.relay_auth_someone_unloaded)
    val metadata by observeUserInfo(loaded, accountViewModel)
    return metadata?.info?.bestName()
        ?: loaded.metadataOrNull()?.bestName()
        ?: stringRes(Res.string.relay_auth_someone_unloaded)
}

/**
 * A display name for a venue id — a public chat channel (64-hex event id), a NIP-53 live activity, a
 * NIP-72 community, a NIP-29 relay group, or a Concord community.
 *
 * Only a [AuthPurposeKind.POST_VENUE] id is *known* to be a channel (it is the root of a channel
 * message we are sending). A READ id may have come from the tag-shape fallback, where a bare `#e`
 * list is as likely to be note ids on a thread as channel roots — so we only ever *look up* an
 * existing channel there. Get-or-creating on read is what used to mint phantom public chats in
 * [LocalCache] for ordinary notes, complete with a metadata subscription for a room that never was.
 *
 * Both joined-room shapes are resolved **before** any of that, because the rules above would not just
 * mislabel them, they would act on them. A NIP-29 group id is only meaningful together with its host
 * relay ([relayUrl], the relay doing the asking). A Concord community id is a bare 64-hex string, so
 * the public-chat branch would take it: on a `POST_VENUE` — which is exactly what a pending plane wrap
 * now derives — that get-or-create mints the phantom channel this function was rewritten to stop
 * minting, and then names the room after its own nevent.
 */
@Composable
private fun rememberVenueLabel(
    venueId: String,
    kind: AuthPurposeKind,
    relayUrl: NormalizedRelayUrl,
    accountViewModel: AccountViewModel,
): String {
    // Resolved off LocalCache first and the active account's list second: a prompt is raised per
    // account, so the account on screen is not necessarily the one being asked about — the cache is
    // shared by all of them, the list is not.
    val concordName = remember(venueId) { concordCommunityLabel(venueId, accountViewModel) }
    if (concordName != null) return concordName

    val channel: Channel? =
        remember(venueId, kind, relayUrl) {
            LocalCache.getRelayGroupChannelIfExists(GroupId(venueId, relayUrl))
                ?: when {
                    venueId.length == 64 -> {
                        if (kind == AuthPurposeKind.POST_VENUE) {
                            LocalCache.getOrCreatePublicChatChannel(venueId)
                        } else {
                            LocalCache.getPublicChatChannelIfExists(venueId)
                        }
                    }

                    venueId.startsWith("30311:") -> {
                        Address.parse(venueId)?.let { LocalCache.getOrCreateLiveChannel(it) }
                    }

                    else -> {
                        null
                    }
                }
        }

    if (channel != null) {
        // Subscribes for the channel's metadata and recomposes when it arrives.
        val state by observeChannel(channel, accountViewModel)
        val name = (state?.channel ?: channel).toBestDisplayName()
        if (name.isNotBlank()) return name
    }

    // Community: the d-identifier is the name in NIP-72. Also the fallback for an unresolved channel.
    return venueId.substringAfterLast(':').ifEmpty { venueId.take(8) }
}

/**
 * The label for a Concord community id, or null when [venueId] is not a community we know of — which
 * is what tells the caller to go on treating the id as a channel root.
 *
 * A community has no metadata event to look up: its name comes from the folded Control Plane, held on
 * the `ConcordChannel`s in [LocalCache] (shared by every logged-in account, so this still resolves a
 * prompt raised for a different one), and failing that from the active account's joined list. A
 * community we can place but cannot name still returns a label, so the caller never falls through to
 * the channel branches with an id it would get-or-create.
 */
private fun concordCommunityLabel(
    venueId: String,
    accountViewModel: AccountViewModel,
): String? {
    val folded = LocalCache.getAnyConcordChannelOfCommunity(venueId)
    val joined =
        accountViewModel.account.concordChannelList.liveCommunities.value
            .firstOrNull { it.id == venueId }
    if (folded == null && joined == null) return null
    return folded?.communityName?.takeIf { it.isNotBlank() }
        ?: joined?.name?.takeIf { it.isNotBlank() }
        ?: venueId.take(8)
}

/**
 * The best display name for [pubkey], reactive to metadata arriving from relays. Falls back to a
 * generic "someone you haven't loaded yet" rather than a hex prefix dressed up as a person's name.
 */
@Composable
private fun rememberDisplayName(
    pubkey: HexKey,
    accountViewModel: AccountViewModel,
): String {
    var user by remember(pubkey) { mutableStateOf(LocalCache.getUserIfExists(pubkey)) }
    if (user == null) {
        LaunchedEffect(pubkey) { user = LocalCache.checkGetOrCreateUser(pubkey) }
    }
    val loaded = user ?: return stringRes(Res.string.relay_auth_someone_unloaded)
    // Reading the observed metadata registers a snapshot read, so the name updates when it arrives.
    val metadata by observeUserInfo(loaded, accountViewModel)
    return metadata?.info?.bestName() ?: loaded.toBestDisplayName()
}
