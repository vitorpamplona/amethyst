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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.cordnGroup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.cordn.ui.CordnExposureCard
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cordn.CordnRuntime
import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnAdminChanges
import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnGroupChatroom
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.back
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.copy_npub_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_action_failed
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_behind
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_commit_lost
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_commit_unconfirmed
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_coordinator_silent
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_no_key_package
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_no_self_remove
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_no_welcome
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_not_a_member
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_someone
import com.vitorpamplona.amethyst.commons.resources.cordn_admin_wrong_key_package
import com.vitorpamplona.amethyst.commons.resources.cordn_create_description
import com.vitorpamplona.amethyst.commons.resources.cordn_create_name
import com.vitorpamplona.amethyst.commons.resources.cordn_delete_group
import com.vitorpamplona.amethyst.commons.resources.cordn_delete_group_confirm
import com.vitorpamplona.amethyst.commons.resources.cordn_delete_group_explainer
import com.vitorpamplona.amethyst.commons.resources.cordn_delete_group_goodbye
import com.vitorpamplona.amethyst.commons.resources.cordn_delete_group_title
import com.vitorpamplona.amethyst.commons.resources.cordn_exposure_close
import com.vitorpamplona.amethyst.commons.resources.cordn_exposure_open
import com.vitorpamplona.amethyst.commons.resources.cordn_group_info
import com.vitorpamplona.amethyst.commons.resources.cordn_group_unavailable
import com.vitorpamplona.amethyst.commons.resources.cordn_group_unavailable_detail
import com.vitorpamplona.amethyst.commons.resources.cordn_info_add_member
import com.vitorpamplona.amethyst.commons.resources.cordn_info_add_member_none
import com.vitorpamplona.amethyst.commons.resources.cordn_info_add_member_note
import com.vitorpamplona.amethyst.commons.resources.cordn_info_add_member_placeholder
import com.vitorpamplona.amethyst.commons.resources.cordn_info_admin_badge
import com.vitorpamplona.amethyst.commons.resources.cordn_info_admins_kept
import com.vitorpamplona.amethyst.commons.resources.cordn_info_admins_only
import com.vitorpamplona.amethyst.commons.resources.cordn_info_coordinator
import com.vitorpamplona.amethyst.commons.resources.cordn_info_coordinator_key
import com.vitorpamplona.amethyst.commons.resources.cordn_info_coordinator_nprofile
import com.vitorpamplona.amethyst.commons.resources.cordn_info_copy_nprofile
import com.vitorpamplona.amethyst.commons.resources.cordn_info_edit_details
import com.vitorpamplona.amethyst.commons.resources.cordn_info_egalitarian
import com.vitorpamplona.amethyst.commons.resources.cordn_info_epoch
import com.vitorpamplona.amethyst.commons.resources.cordn_info_first_admin_body
import com.vitorpamplona.amethyst.commons.resources.cordn_info_gid
import com.vitorpamplona.amethyst.commons.resources.cordn_info_has_key_package
import com.vitorpamplona.amethyst.commons.resources.cordn_info_icon
import com.vitorpamplona.amethyst.commons.resources.cordn_info_icon_placeholder
import com.vitorpamplona.amethyst.commons.resources.cordn_info_last_admin
import com.vitorpamplona.amethyst.commons.resources.cordn_info_lose_admin_title
import com.vitorpamplona.amethyst.commons.resources.cordn_info_make_admin
import com.vitorpamplona.amethyst.commons.resources.cordn_info_member_actions
import com.vitorpamplona.amethyst.commons.resources.cordn_info_members
import com.vitorpamplona.amethyst.commons.resources.cordn_info_picture
import com.vitorpamplona.amethyst.commons.resources.cordn_info_remove_admin
import com.vitorpamplona.amethyst.commons.resources.cordn_info_remove_confirm_body
import com.vitorpamplona.amethyst.commons.resources.cordn_info_remove_confirm_title
import com.vitorpamplona.amethyst.commons.resources.cordn_info_remove_member
import com.vitorpamplona.amethyst.commons.resources.cordn_info_save
import com.vitorpamplona.amethyst.commons.resources.cordn_info_step_down_body
import com.vitorpamplona.amethyst.commons.resources.cordn_info_technical
import com.vitorpamplona.amethyst.commons.resources.cordn_member_count
import com.vitorpamplona.amethyst.commons.resources.cordn_requests_accept
import com.vitorpamplona.amethyst.commons.resources.cordn_requests_admin_only
import com.vitorpamplona.amethyst.commons.resources.cordn_requests_check
import com.vitorpamplona.amethyst.commons.resources.cordn_requests_decline
import com.vitorpamplona.amethyst.commons.resources.cordn_requests_failed
import com.vitorpamplona.amethyst.commons.resources.cordn_requests_none
import com.vitorpamplona.amethyst.commons.resources.cordn_requests_title
import com.vitorpamplona.amethyst.commons.resources.cordn_send_no_session
import com.vitorpamplona.amethyst.commons.resources.cordn_share_copied
import com.vitorpamplona.amethyst.commons.resources.cordn_share_copy
import com.vitorpamplona.amethyst.commons.resources.cordn_share_explainer
import com.vitorpamplona.amethyst.commons.resources.cordn_share_title
import com.vitorpamplona.amethyst.commons.ui.components.EmptyState
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.QrCodeDrawer
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SectionCollapse
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SectionExpand
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.cordn.CoordinatorIdentityRow
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightChat
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.util.toShortDisplay
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.cordn.client.CordnGroupException
import com.vitorpamplona.cordn.client.CordnShareMetadata
import com.vitorpamplona.cordn.client.GroupExposure
import com.vitorpamplona.cordn.groups.CordnGroupPolicy
import com.vitorpamplona.cordn.spec00Coordinator.JoinRequest
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * What this room is, and what the coordinator can see of it.
 *
 * The **exposure card's real home**. The link screen shows the same disclosure
 * before joining, when it is a decision; this shows it after, when it is a
 * fact worth being able to check. §8 is only meaningful if it is available at
 * both moments — a privacy property nobody can look up again is a claim, not a
 * property.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CordnGroupInfoScreen(
    coordinatorPubKey: HexKey,
    gid: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val runtime = accountViewModel.account.cordnRuntime
    val room = remember(coordinatorPubKey, gid) { runtime?.groups?.get(coordinatorPubKey, gid) }

    if (room == null) {
        Scaffold(topBar = { InfoTopBar(nav) }) { padding ->
            // The app's own empty state, centred and titled, rather than a
            // sentence stranded in the top-left corner.
            EmptyState(
                title = stringRes(Res.string.cordn_group_unavailable),
                description = stringRes(Res.string.cordn_group_unavailable_detail),
                modifier = Modifier.padding(padding),
            )
        }
        return
    }

    CordnGroupInfo(room, coordinatorPubKey, accountViewModel, nav)
}

/**
 * The bar both states share, with a slot for the one action only a loaded
 * group can offer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InfoTopBar(
    nav: INav,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        navigationIcon = {
            if (nav.canPop()) {
                IconButton(onClick = { nav.popBack() }) {
                    Icon(MaterialSymbols.AutoMirrored.ArrowBack, contentDescription = stringRes(Res.string.back))
                }
            }
        },
        title = { Text(stringRes(Res.string.cordn_group_info)) },
        actions = actions,
    )
}

@Composable
private fun CordnGroupInfo(
    room: CordnGroupChatroom,
    coordinatorPubKey: HexKey,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val name by room.name.collectAsStateWithLifecycle()
    val description by room.description.collectAsStateWithLifecycle()
    val icon by room.icon.collectAsStateWithLifecycle()
    val imageUrl by room.imageUrl.collectAsStateWithLifecycle()
    val members by room.members.collectAsStateWithLifecycle()
    val admins by room.adminPubkeys.collectAsStateWithLifecycle()
    val epoch by room.epoch.collectAsStateWithLifecycle()

    val me = accountViewModel.account.signer.pubKey
    // The same rule the policy enforces, asked here so the screen offers only
    // what would actually go through: empty is egalitarian and everyone
    // administers, otherwise it is the named set.
    val canAdminister = CordnGroupPolicy.isAdmin(admins, me)

    val scope = rememberCoroutineScope()
    val runtime = accountViewModel.account.cordnRuntime
    val manager = runtime?.sessionOrNull(coordinatorPubKey)?.manager

    // The user's own name for it, when they gave it one. Read from the stored
    // config, never from the coordinator: serverInfo() is a live MCP request over
    // kind 25910, and a screen that fired one on open would tell the coordinator
    // every time somebody glanced at a group (spec/00.md §8). The announced name
    // and the profile are read from the cache by CoordinatorIdentityRow itself.
    val coordinatorLabel =
        runtime
            ?.coordinators
            ?.collectAsStateWithLifecycle()
            ?.value
            ?.firstOrNull { it.pubKey == coordinatorPubKey }
            ?.label
    var adminError by remember(room.gid) { mutableStateOf<String?>(null) }
    var busy by remember(room.gid) { mutableStateOf(false) }
    var renaming by remember(room.gid) { mutableStateOf(false) }
    var removing by remember(room.gid) { mutableStateOf<HexKey?>(null) }

    // A change to the admin list waiting on the user: the member it is about and what it does.
    var adminChange by remember(room.gid) { mutableStateOf<Pair<CordnAdminChanges.Request, CordnAdminChanges.Outcome>?>(null) }
    var memberSearch by remember(room.gid) { mutableStateOf("") }

    // The app's own people-finder, not a second one: the same state object the
    // composers and the sibling group screen drive, so a name, an npub and a
    // NIP-05 address all resolve here exactly as they do everywhere else.
    val userSuggestions =
        remember {
            UserSuggestionState(accountViewModel.account, accountViewModel.nip05ClientBuilder())
        }

    DisposableEffect(Unit) {
        onDispose { userSuggestions.reset() }
    }
    val failed = stringRes(Res.string.cordn_admin_action_failed)
    val noSession = stringRes(Res.string.cordn_send_no_session)

    // Computed, never asserted: hardcoding these made the card look like a
    // disclosure while reporting the same four values for every group.
    val exposure by
        produceState<GroupExposure?>(null, runtime, coordinatorPubKey, room.gid) {
            value =
                runtime
                    ?.sessionOrNull(coordinatorPubKey)
                    ?.runCatching { exposure(room.gid) }
                    ?.getOrNull()
        }
    var showExposure by remember { mutableStateOf(false) }

    /**
     * Runs an admin commit, reporting rather than swallowing what it costs.
     *
     * A room whose coordinator has no open session cannot commit anything, and
     * saying so beats a button that does nothing.
     *
     * Hands over the **runtime**, not the manager. The manager commits and posts
     * but does not touch the [CordnGroupChatroom] these rows are drawn from, so
     * reaching it directly left every one of these actions invisible until
     * something else refreshed the room: a member removed here stayed in the
     * roster, and a rename stayed the old name. The runtime's own methods pair
     * each commit with that refresh.
     */
    fun runAdmin(
        who: String? = null,
        block: suspend (CordnRuntime) -> Unit,
    ) {
        val target = runtime
        if (target == null || manager == null) {
            adminError = noSession
            return
        }
        busy = true
        adminError = null
        scope.launch {
            try {
                block(target)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                // Not e.message. Those are written for a log and name pubkeys
                // and gids in full, so the screen that had just shown a face
                // answered with 64 hex characters.
                Log.w("CordnGroupInfo", "admin action failed", e)
                adminError = adminFailureText(e, who, failed)
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        topBar = {
            InfoTopBar(nav) {
                // Where the sibling group-info screen keeps it. It was the only
                // action on the page, so it was also the only reason the body
                // held a button between the roster and the share block.
                if (canAdminister) {
                    IconButton(onClick = { renaming = true }, enabled = !busy) {
                        Icon(
                            symbol = MaterialSymbols.Edit,
                            contentDescription = stringRes(Res.string.cordn_info_edit_details),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                // The add-member field sits low on this page: without the IME inset the scroll
                // brings it into view under the keyboard. Consumed first so it unions with the
                // nav-bar part of `padding` instead of stacking on it.
                .consumeWindowInsets(padding)
                .imePaddingSafe()
                .fillMaxSize()
                .keyboardVerticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CordnGroupAvatar(
                    gid = room.gid,
                    icon = icon,
                    imageUrl = imageUrl,
                    accountViewModel = accountViewModel,
                    modifier = Modifier.size(48.dp).clip(CircleShape),
                    iconSize = 28.sp,
                ) {}
                Text(
                    text = cordnGroupTitle(name, room.gid, members, accountViewModel),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }
            description?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            // A subtitle, not a labelled row above a list that is itself the count.
            Text(
                text = pluralStringRes(Res.plurals.cordn_member_count, members.size, members.size),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )

            HorizontalDivider(Modifier.padding(vertical = 16.dp))

            // First, because it is the fact that shapes everything below it: one
            // server carries every message in this group, in order, and which one
            // that is matters more than any of the group's own settings. It used
            // to sit below Members, Share and Requests, where a reader met the
            // people before the machine that sees all of them.
            //
            // A coordinator is a Nostr identity, not an opaque service address:
            // ContextVM addresses it with ordinary p-tags, so it has a kind 0 like
            // anyone else and the app can already resolve it to a name, an avatar
            // and a profile to tap through to.
            Text(stringRes(Res.string.cordn_info_coordinator), style = MaterialTheme.typography.titleMedium)

            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoordinatorIdentityRow(
                    pubKey = coordinatorPubKey,
                    label = coordinatorLabel,
                    accountViewModel = accountViewModel,
                    nav = nav,
                    modifier = Modifier.weight(1f),
                ) { name ->
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }

                // What it can see is a paragraph, and one nobody reads twice. As a
                // card it took a screenful on every visit; behind an (i) it is one
                // tap away the once it is wanted.
                IconButton(onClick = { showExposure = true }, enabled = exposure != null) {
                    Icon(
                        symbol = MaterialSymbols.Info,
                        contentDescription = stringRes(Res.string.cordn_exposure_open),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 16.dp))

            Text(stringRes(Res.string.cordn_info_members), style = MaterialTheme.typography.titleMedium)

            // Who may change this group, said as the policy enforces it
            // (CordnGroupPolicy.authorizeCommit). An empty admin set is egalitarian: any
            // member may add, remove and change the details -- and naming admins is a
            // details change, so any member may also end it, as cordn-web lets them.
            // With admins, only they can; the badges below say who they are.
            Text(
                text = stringRes(if (admins.isEmpty()) Res.string.cordn_info_egalitarian else Res.string.cordn_info_admins_only),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
            )

            members.forEach { member ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UserPicture(userHex = member, size = 28.dp, accountViewModel = accountViewModel, nav = nav)
                    Text(
                        text = observeUserNameByHex(member, accountViewModel),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (member in admins) {
                        Text(
                            text = stringRes(Res.string.cordn_info_admin_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    if (canAdminister) {
                        CordnMemberMenu(
                            isAdmin = member in admins,
                            // Never against yourself: cordn has no self-removal, and the
                            // manager refuses it, so offering it would only be a way to be told no.
                            canRemove = member != me,
                            busy = busy,
                            onMakeAdmin = { CordnAdminChanges.Request(member, making = true).let { adminChange = it to it.against(admins, me) } },
                            onRemoveAdmin = { CordnAdminChanges.Request(member, making = false).let { adminChange = it to it.against(admins, me) } },
                            onRemove = { removing = member },
                        )
                    }
                }
            }
            // Admins only: CordnGroupPolicy refuses an `add` from anyone else once
            // a group names admins, in both directions, so offering this to
            // everybody would build commits the rest of the group drops on
            // receipt.
            if (canAdminister) {
                // Asked only once the field is in use. `kp_list` is unpaginated,
                // so opening this screen must not download the coordinator's
                // whole table on behalf of somebody who never types.
                val searching = memberSearch.length > 2
                val reachable by
                    produceState<Set<HexKey>?>(null, runtime, coordinatorPubKey, searching) {
                        if (searching) value = runtime?.identitiesWithKeyPackages(coordinatorPubKey)
                    }
                CordnAddMember(
                    userSuggestions = userSuggestions,
                    search = memberSearch,
                    reachable = reachable,
                    onSearchChange = {
                        memberSearch = it
                        adminError = null
                        if (it.length > 2) userSuggestions.processCurrentWord(it) else userSuggestions.reset()
                    },
                    busy = busy,
                    accountViewModel = accountViewModel,
                    onInvite = { user ->
                        memberSearch = ""
                        userSuggestions.reset()
                        runAdmin(user.toBestDisplayName()) { it.invite(coordinatorPubKey, room.gid, user.pubkeyHex) }
                    },
                )
            }

            adminError?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            if (renaming) {
                EditGroupDetailsDialog(
                    name = name.orEmpty(),
                    description = description.orEmpty(),
                    icon = icon.orEmpty(),
                    picture = imageUrl.orEmpty(),
                    admins = admins,
                    onDismiss = { renaming = false },
                    onSave = { newName, newDescription, newIcon, newPicture ->
                        renaming = false
                        runAdmin {
                            // Applied to the metadata the group carries now: the extension is
                            // replaced whole, so building a fresh one from the edited fields
                            // erased the image (and the admins) on every rename.
                            it.updateGroupMetadata(coordinatorPubKey, room.gid) { current ->
                                current.copy(name = newName, description = newDescription, icon = newIcon, imageUrl = newPicture)
                            }
                        }
                    },
                )
            }

            adminChange?.let { (request, outcome) ->
                val target = request.member
                val targetName = observeUserNameByHex(target, accountViewModel)

                fun apply(confirmedCost: Boolean) {
                    adminChange = null
                    runAdmin(targetName) {
                        // Applied to the metadata the group carries now, as the details editor
                        // does, so the name, icon and image ride through untouched; and the admin
                        // list worked out against the group's own, not the one this screen showed,
                        // so an admin named meanwhile is not dropped.
                        it.updateGroupMetadata(coordinatorPubKey, room.gid) { current ->
                            current.copy(adminPubkeys = request.applyTo(current.adminPubkeys, me, confirmedCost))
                        }
                    }
                }

                when (outcome) {
                    is CordnAdminChanges.Change -> {
                        if (outcome.costsMe) {
                            CordnLoseAdminDialog(
                                steppingDown = target == me,
                                targetName = targetName,
                                onDismiss = { adminChange = null },
                                onConfirm = { apply(confirmedCost = true) },
                            )
                        } else {
                            // Gains or takes nothing from this account: no question to ask.
                            LaunchedEffect(outcome) { apply(confirmedCost = false) }
                        }
                    }

                    // Refused here rather than sent: an emptied list would make the group
                    // egalitarian, not leave it with nobody in charge.
                    CordnAdminChanges.LastAdmin -> {
                        AlertDialog(
                            onDismissRequest = { adminChange = null },
                            text = { Text(stringRes(Res.string.cordn_info_last_admin, targetName)) },
                            confirmButton = { TextButton(onClick = { adminChange = null }) { Text(stringRes(Res.string.close)) } },
                        )
                    }

                    // The menu offers only what the list allows, so this is a stale tap.
                    CordnAdminChanges.NotAllowed -> {
                        LaunchedEffect(Unit) { adminChange = null }
                    }
                }
            }

            removing?.let { target ->
                val removingName = observeUserNameByHex(target, accountViewModel)

                // A plain confirm rather than the shared quick-action dialog: that
                // one offers "don't ask again", which for an irreversible removal
                // would be a setting nobody should be nudged into.
                AlertDialog(
                    onDismissRequest = { removing = null },
                    title = { Text(stringRes(Res.string.cordn_info_remove_confirm_title)) },
                    text = {
                        Text(stringRes(Res.string.cordn_info_remove_confirm_body, removingName))
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            removing = null
                            runAdmin(removingName) { it.removeMember(coordinatorPubKey, room.gid, target) }
                        }) {
                            Text(
                                text = stringRes(Res.string.cordn_info_remove_member),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { removing = null }) { Text(stringRes(Res.string.cancel)) }
                    },
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 16.dp))

            ShareGroup(room, coordinatorPubKey, accountViewModel)

            // Only where they could be accepted. The manager already asks the
            // coordinator only for groups this account administers, so a non-admin
            // would otherwise see an empty list that reads as "nobody has asked"
            // rather than "these are not yours to answer".
            if (canAdminister) {
                HorizontalDivider(Modifier.padding(vertical = 16.dp))

                JoinRequests(room, coordinatorPubKey, accountViewModel, nav)
            }

            if (showExposure) {
                exposure?.let {
                    AlertDialog(
                        onDismissRequest = { showExposure = false },
                        text = { CordnExposureCard(it) },
                        confirmButton = {
                            TextButton(onClick = { showExposure = false }) {
                                Text(stringRes(Res.string.cordn_exposure_close))
                            }
                        },
                    )
                }
            }

            // The exact values, for filing a bug or telling two devices apart.
            // The key stays here as well as above because the two answer
            // different questions: the row above says who the coordinator is,
            // this says which bytes to compare against a share ref, a device
            // document or a log -- all of which speak hex.
            TechnicalDetails(coordinatorPubKey, room.gid, epoch)

            HorizontalDivider(Modifier.padding(vertical = 16.dp))

            DeleteFromDevice(room, coordinatorPubKey, accountViewModel, nav)
        }
    }
}

/**
 * Deletes this one group from the device, with an optional goodbye, as Staircase's
 * "Delete… from this device" does. The account stays a member: cordn has no self-removal, so
 * leaving for good is an admin removing you. Before this the only way out was purging a whole
 * coordinator.
 */
@Composable
private fun DeleteFromDevice(
    room: CordnGroupChatroom,
    coordinatorPubKey: HexKey,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val runtime = accountViewModel.account.cordnRuntime ?: return
    val scope = rememberCoroutineScope()
    var asking by remember(room.gid) { mutableStateOf(false) }
    var goodbye by remember(room.gid) { mutableStateOf("") }
    var busy by remember(room.gid) { mutableStateOf(false) }
    var error by remember(room.gid) { mutableStateOf<String?>(null) }
    val failed = stringRes(Res.string.cordn_admin_action_failed)

    OutlinedButton(
        onClick = { asking = true },
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Text(stringRes(Res.string.cordn_delete_group))
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

    if (asking) {
        AlertDialog(
            onDismissRequest = { if (!busy) asking = false },
            title = { Text(stringRes(Res.string.cordn_delete_group_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringRes(Res.string.cordn_delete_group_explainer), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = goodbye,
                        onValueChange = { goodbye = it },
                        label = { Text(stringRes(Res.string.cordn_delete_group_goodbye)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                runtime.deleteGroup(coordinatorPubKey, room.gid, goodbye.trim().ifEmpty { null })
                                asking = false
                                nav.popBack()
                                nav.popBack()
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                error = failed + (e.message?.let { ": " + it } ?: "")
                                asking = false
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) {
                    Text(stringRes(Res.string.cordn_delete_group_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { asking = false }) { Text(stringRes(Res.string.cancel)) }
            },
        )
    }
}

/**
 * Finding someone to add, the way the rest of the app finds people.
 *
 * [ShowUserSuggestionList] over [UserSuggestionState] -- the same pair the
 * composers and the sibling group-info screen use -- rather than a field
 * wanting 64 hex characters. A name, an npub and a NIP-05 address all work,
 * because that state already resolves all three.
 *
 * ## The search finding somebody is not a promise
 *
 * cordn can only add a member by spending a KeyPackage they published **to
 * this coordinator** (`spec/00.md`). [reachable] is who the coordinator says
 * did, so the common disappointment is visible before the tap rather than
 * after it, and `CordnGroupManager.invite` still says which of the two went
 * wrong when one does -- "the coordinator holds no KeyPackage for ..." is a
 * different problem from a name that matched nobody.
 *
 * ## Why the badge marks the yes and says nothing about the no
 *
 * [reachable] has three states, not two: a set, an empty set, and null for a
 * lookup that never came back (`CordnRuntime.identitiesWithKeyPackages`). Only
 * membership in it is something we were told; absence covers both "has not
 * published here" and "we could not ask". Marking the yes therefore asserts
 * exactly what we verified, and an unmarked row asserts nothing -- where a
 * "cannot be added" marker would turn an unreachable coordinator into a claim
 * about a person. Unmarked rows stay fully tappable for the same reason: the
 * listing can be up to a minute stale, and the coordinator gets the last word.
 */
@Composable
private fun CordnAddMember(
    userSuggestions: UserSuggestionState,
    search: String,
    reachable: Set<HexKey>?,
    onSearchChange: (String) -> Unit,
    busy: Boolean,
    accountViewModel: AccountViewModel,
    onInvite: (User) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        // The person-add icon says what the field is for; the placeholder says what it takes.
        FormTextField(
            value = search,
            onValueChange = onSearchChange,
            placeholder = stringRes(Res.string.cordn_info_add_member_placeholder),
            leadingIcon = MaterialSymbols.PersonAdd,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
        )

        Text(
            text = stringRes(Res.string.cordn_info_add_member_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp),
        )

        // Three characters, as everywhere else this list appears: fewer matches
        // most of the address book and is never what someone meant.
        if (!busy && search.length > 2) {
            ShowUserSuggestionList(
                userSuggestions = userSuggestions,
                onSelect = onInvite,
                accountViewModel = accountViewModel,
                modifier = SuggestionListDefaultHeightChat,
                onEmpty = {
                    Text(
                        text = stringRes(Res.string.cordn_info_add_member_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                },
                trailingContent = { user ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (reachable?.contains(user.pubkeyHex) == true) {
                            Icon(
                                symbol = MaterialSymbols.Key,
                                contentDescription = stringRes(Res.string.cordn_info_has_key_package),
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(onClick = { onInvite(user) }) {
                            Icon(
                                symbol = MaterialSymbols.PersonAdd,
                                contentDescription = stringRes(Res.string.cordn_info_add_member),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
            )
        }
    }
}

/**
 * What to tell somebody when an admin action failed.
 *
 * `CordnGroupException` carries a [CordnGroupException.Reason] precisely so this
 * can be a `when` rather than a search for substrings in English. [who] is the
 * display name already on screen; the exception only knows the pubkey, and a
 * person who just tapped a face should not be answered with 64 hex characters.
 *
 * Anything with no better wording falls back to the message, which is still
 * better than silence — and the caller has logged the throwable in full either
 * way.
 */
private suspend fun adminFailureText(
    e: Throwable,
    who: String?,
    fallback: String,
): String {
    val name = who ?: loadStringRes(Res.string.cordn_admin_someone)
    return when (e) {
        is CordnGroupException -> {
            when (e.reason) {
                CordnGroupException.Reason.NO_KEY_PACKAGE -> loadStringRes(Res.string.cordn_admin_no_key_package, name)

                CordnGroupException.Reason.WRONG_KEY_PACKAGE_OWNER -> loadStringRes(Res.string.cordn_admin_wrong_key_package, name)

                CordnGroupException.Reason.NO_WELCOME -> loadStringRes(Res.string.cordn_admin_no_welcome, name)

                CordnGroupException.Reason.NOT_A_MEMBER -> loadStringRes(Res.string.cordn_admin_not_a_member, name)

                CordnGroupException.Reason.COMMIT_LOST -> loadStringRes(Res.string.cordn_admin_commit_lost)

                CordnGroupException.Reason.COMMIT_UNCONFIRMED -> loadStringRes(Res.string.cordn_admin_commit_unconfirmed)

                CordnGroupException.Reason.BEHIND -> loadStringRes(Res.string.cordn_admin_behind)

                // Only a send catches up first; an admin change never raises it.
                CordnGroupException.Reason.CATCH_UP_FAILED,
                CordnGroupException.Reason.EPOCH_MOVED,
                CordnGroupException.Reason.OTHER,
                -> e.message ?: fallback
            }
        }

        // The UI hides Remove against yourself, so reaching this means the
        // roster and the button disagreed rather than that anyone tried.
        is IllegalArgumentException -> {
            if (e.message?.contains("self-removal") == true) {
                loadStringRes(Res.string.cordn_admin_no_self_remove)
            } else {
                e.message ?: fallback
            }
        }

        // The list moved under the screen; its own words are for a log.
        is CordnAdminChanges.StaleChange -> {
            fallback
        }

        // A coordinator that does not answer is the single commonest failure
        // here and says nothing useful in its own words.
        is TimeoutCancellationException -> {
            loadStringRes(Res.string.cordn_admin_coordinator_silent)
        }

        else -> {
            e.message ?: fallback
        }
    }
}

/**
 * The three values that only matter when something is wrong.
 *
 * Collapsed by default and selectable when open: the reason to look at a
 * 64-character coordinator key is to copy it somewhere else, never to read it.
 */
@Composable
private fun TechnicalDetails(
    coordinatorPubKey: HexKey,
    gid: String,
    epoch: Long,
) {
    var expanded by remember { mutableStateOf(false) }

    HorizontalDivider(Modifier.padding(vertical = 16.dp))

    Row(
        Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringRes(Res.string.cordn_info_technical),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        Icon(
            symbol = if (expanded) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    AnimatedVisibility(visible = expanded, enter = SectionExpand, exit = SectionCollapse) {
        Column {
            // Through the User, in the encodings the rest of the app uses for a
            // person's key. A profile screen shows a short npub with a button that
            // copies the full one, then does the same for the nprofile
            // (DrawAdditionalInfo); nothing user-facing anywhere shows raw hex,
            // and there was no reason for a coordinator to be the exception. The
            // nprofile earns its place here more than on a profile, because it
            // carries the relay hints that are how a coordinator is reached at all.
            val coordinator = remember(coordinatorPubKey) { LocalCache.getOrCreateUser(coordinatorPubKey) }

            CopyableKeyRow(
                label = stringRes(Res.string.cordn_info_coordinator_key),
                shown = coordinator.pubkeyDisplayHex(),
                copied = coordinator.pubkeyNpub(),
                copyDescription = stringRes(Res.string.copy_npub_to_clipboard),
            )
            CopyableKeyRow(
                label = stringRes(Res.string.cordn_info_coordinator_nprofile),
                shown = coordinator.toNProfile().toShortDisplay(6),
                copied = coordinator.toNProfile(),
                copyDescription = stringRes(Res.string.cordn_info_copy_nprofile),
            )

            SelectionContainer {
                Column {
                    InfoRow(stringRes(Res.string.cordn_info_gid), gid)
                    InfoRow(stringRes(Res.string.cordn_info_epoch), epoch.toString())
                }
            }
        }
    }
}

/**
 * A key, short enough to read, with a button that copies the whole thing.
 *
 * The shape a profile uses for the same job: nobody reads a bech32 string off a
 * screen, they copy it, so the visible half is there to confirm which key it is
 * and the button is there to do the actual work.
 */
@Composable
internal fun CopyableKeyRow(
    label: String,
    shown: String,
    copied: String,
    copyDescription: String,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = shown,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            IconButton(
                onClick = { scope.launch { clipboard.setText(copied) } },
                modifier = Modifier.size(24.dp).padding(start = 4.dp),
            ) {
                Icon(
                    symbol = MaterialSymbols.ContentCopy,
                    contentDescription = copyDescription,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InfoRow(
    label: String,
    value: String,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Who is asking to get in, and the two buttons that answer them.
 *
 * ## Admins only, because the commit would be refused anyway
 *
 * `CordnGroupPolicy.authorizeCommit` rejects an `add` from a non-admin once a
 * group carries `admin_pubkeys`, in both directions — so a non-admin pressing
 * accept would build a commit the other members drop on receipt. The manager
 * matches it: `pendingJoinRequests` only asks the coordinator about groups
 * this account administers. An empty admin set is egalitarian, which makes
 * every member an admin and shows this to everyone.
 *
 * ## Fetched on a tap, never polled
 *
 * Same reason as the invitations screen: every call to a coordinator is
 * metadata (`spec/00.md` §8), so a live count of pending requests would be a
 * steady heartbeat telling the coordinator this group is open on someone's
 * screen.
 */
@Composable
private fun JoinRequests(
    room: CordnGroupChatroom,
    coordinatorPubKey: HexKey,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val runtime = accountViewModel.account.cordnRuntime ?: return
    val scope = rememberCoroutineScope()
    val failed = stringRes(Res.string.cordn_requests_failed)

    var requests by remember { mutableStateOf<List<JoinRequest>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        busy = true
        error = null
        try {
            requests = runtime.joinRequests(coordinatorPubKey, room.gid)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            error = e.message ?: failed
        } finally {
            busy = false
        }
    }

    Text(stringRes(Res.string.cordn_requests_title), style = MaterialTheme.typography.titleMedium)
    Text(
        text = stringRes(Res.string.cordn_requests_admin_only),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    OutlinedButton(onClick = { scope.launch { reload() } }, enabled = !busy) {
        Text(stringRes(Res.string.cordn_requests_check))
    }

    error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }

    val loaded = requests
    if (loaded != null && !busy) {
        if (loaded.isEmpty()) {
            Text(
                text = stringRes(Res.string.cordn_requests_none),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        loaded.forEach { request ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UserPicture(userHex = request.pubKey, size = 28.dp, accountViewModel = accountViewModel, nav = nav)
                Text(
                    // Admitting someone to an encrypted group off sixteen hex
                    // characters is not a decision anyone can actually make.
                    text = observeUserNameByHex(request.pubKey, accountViewModel),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = {
                    scope.launch {
                        try {
                            runtime.acceptJoinRequest(coordinatorPubKey, request)
                        } catch (e: Exception) {
                            currentCoroutineContext().ensureActive()
                            Log.w("CordnGroupInfo", "accepting a join request failed", e)
                            // Accepting is an Add commit, so it can lose a race
                            // or wait on the coordinator like any other change.
                            error = adminFailureText(e, null, failed)
                        }
                        reload()
                    }
                }) {
                    Text(stringRes(Res.string.cordn_requests_accept))
                }
                TextButton(onClick = {
                    scope.launch {
                        try {
                            runtime.declineJoinRequest(coordinatorPubKey, request)
                        } catch (e: Exception) {
                            currentCoroutineContext().ensureActive()
                            error = e.message ?: failed
                        }
                        reload()
                    }
                }) {
                    Text(stringRes(Res.string.cordn_requests_decline))
                }
            }
        }
    }
}

/**
 * The group's `cordn1…` ref, as text and as a QR.
 *
 * The ref is built from the live MLS group (`CordnGroupManager.shareRef`), so
 * it carries the `gid` and the coordinator that actually serves it rather than
 * whatever this screen was navigated with. It is public by design — `spec/02.md`
 * gives it no secret — and holding one makes nobody a member: the most it does
 * is let someone ask, which is what the line under it says.
 *
 * A QR because a ref is a long bech32 string nobody wants to read aloud, and
 * because the person you are handing a group to is usually in the room.
 */
@Composable
private fun ShareGroup(
    room: CordnGroupChatroom,
    coordinatorPubKey: HexKey,
    accountViewModel: AccountViewModel,
) {
    val runtime = accountViewModel.account.cordnRuntime ?: return
    val name by room.name.collectAsStateWithLifecycle()
    val icon by room.icon.collectAsStateWithLifecycle()
    // The code carries the group's name and icon in `?m=`, as cordn-web and Staircase write
    // it, so whoever opens it sees what they are joining before they ask.
    val ref =
        remember(room.gid, coordinatorPubKey, name, icon) {
            runtime
                .sessionOrNull(coordinatorPubKey)
                ?.manager
                ?.runCatching { CordnShareMetadata.code(shareRef(room.gid).encode(), name, icon) }
                ?.getOrNull()
        } ?: return

    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }

    Text(stringRes(Res.string.cordn_share_title), style = MaterialTheme.typography.titleMedium)
    Text(
        text = stringRes(Res.string.cordn_share_explainer),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // The bech32 itself is not shown. It is three lines of characters nobody
    // reads, and both things a person actually does with it are already here:
    // point a camera at the QR, or press Copy link.
    QrCodeDrawer(ref, Modifier.padding(top = 8.dp).size(220.dp))

    OutlinedButton(
        onClick = {
            scope.launch { clipboard.setText(ref) }
            copied = true
        },
        modifier = Modifier.padding(top = 8.dp),
    ) {
        Text(stringRes(if (copied) Res.string.cordn_share_copied else Res.string.cordn_share_copy))
    }
}

/** The longest icon the details editor takes: enough for a ZWJ emoji sequence, not a sentence. */
private const val MAX_ICON_CHARS = 16

/**
 * Renames a group, or rewrites its description and its emoji icon.
 *
 * [admins] rides through untouched. A GroupContextExtensions proposal replaces
 * the whole `cordn_group_metadata` extension, so a save that dropped the admin
 * list would quietly turn an administered group egalitarian — which nobody can
 * undo from inside an egalitarian group's own rules.
 */
@Composable
private fun EditGroupDetailsDialog(
    name: String,
    description: String,
    icon: String,
    picture: String,
    admins: List<HexKey>,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit,
) {
    var draftName by remember { mutableStateOf(name) }
    var draftDescription by remember { mutableStateOf(description) }
    var draftIcon by remember { mutableStateOf(icon) }
    var draftPicture by remember { mutableStateOf(picture) }
    val pictureOk = draftPicture.isBlank() || draftPicture.trim().let { it.startsWith("https://") || it.startsWith("http://") }

    AlertDialog(
        onDismissRequest = onDismiss,
        // A dialog's default surfaceContainerHigh is the fields' own fill; one step lower keeps them visible.
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(stringRes(Res.string.cordn_info_edit_details)) },
        text = {
            Column(
                modifier = Modifier.keyboardVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
            ) {
                LabeledField(Res.string.cordn_create_name) {
                    FormTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    )
                }
                // An emoji or a short glyph standing in for a picture, as cordn-web sets it.
                // Capped so a pasted paragraph cannot become the group's avatar.
                LabeledField(Res.string.cordn_info_icon) {
                    FormTextField(
                        value = draftIcon,
                        onValueChange = { if (it.length <= MAX_ICON_CHARS) draftIcon = it },
                        placeholder = stringRes(Res.string.cordn_info_icon_placeholder),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    )
                }
                // The group's picture (image_url), as Staircase and cordn-web set it. Shown only
                // through the app's image loader, so the picture setting and network gate apply.
                LabeledField(Res.string.cordn_info_picture, isError = !pictureOk) {
                    FormTextField(
                        value = draftPicture,
                        onValueChange = { draftPicture = it },
                        isError = !pictureOk,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    )
                }
                LabeledField(
                    label = Res.string.cordn_create_description,
                    // The admin list rides through the save untouched; saying so here answers
                    // "will editing this change who runs the group?" before it is asked.
                    helper = if (admins.isNotEmpty()) pluralStringRes(Res.plurals.cordn_info_admins_kept, admins.size, admins.size) else null,
                ) {
                    FormProseField(
                        value = draftDescription,
                        onValueChange = { draftDescription = it },
                        minLines = 3,
                        maxLines = 6,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(draftName.trim(), draftDescription.trim(), draftIcon.trim(), draftPicture.trim()) },
                enabled = draftName.isNotBlank() && pictureOk,
            ) {
                Text(stringRes(Res.string.cordn_info_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) }
        },
    )
}

/**
 * A member row's actions for whoever may change the group: make or remove an admin, and remove
 * the member. One menu rather than a row of buttons, so a row keeps its name readable.
 */
@Composable
private fun CordnMemberMenu(
    isAdmin: Boolean,
    canRemove: Boolean,
    busy: Boolean,
    onMakeAdmin: () -> Unit,
    onRemoveAdmin: () -> Unit,
    onRemove: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = !busy) {
            Icon(
                symbol = MaterialSymbols.MoreVert,
                contentDescription = stringRes(Res.string.cordn_info_member_actions),
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringRes(if (isAdmin) Res.string.cordn_info_remove_admin else Res.string.cordn_info_make_admin)) },
                onClick = {
                    open = false
                    if (isAdmin) onRemoveAdmin() else onMakeAdmin()
                },
            )
            if (canRemove) {
                DropdownMenuItem(
                    text = { Text(stringRes(Res.string.cordn_info_remove_member), color = MaterialTheme.colorScheme.error) },
                    onClick = {
                        open = false
                        onRemove()
                    },
                )
            }
        }
    }
}

/**
 * Confirms an admin change after which this account can no longer change the group: stepping
 * down, or naming somebody else the first admin of a group where every member could.
 */
@Composable
private fun CordnLoseAdminDialog(
    steppingDown: Boolean,
    targetName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.cordn_info_lose_admin_title)) },
        text = {
            Text(
                if (steppingDown) {
                    stringRes(Res.string.cordn_info_step_down_body)
                } else {
                    stringRes(Res.string.cordn_info_first_admin_body, targetName)
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringRes(if (steppingDown) Res.string.cordn_info_remove_admin else Res.string.cordn_info_make_admin),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}
