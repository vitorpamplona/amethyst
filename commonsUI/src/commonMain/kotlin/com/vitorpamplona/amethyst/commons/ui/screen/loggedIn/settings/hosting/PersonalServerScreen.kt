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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.hosting

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.hosting.DEFAULT_VOLUME_GB
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.HostingProvider
import com.vitorpamplona.amethyst.commons.hosting.HostingRegion
import com.vitorpamplona.amethyst.commons.hosting.MoveStage
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerAddresses
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerGuide
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting.Step
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerJoin
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerList
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerListState
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMove
import com.vitorpamplona.amethyst.commons.hosting.ServerAlert
import com.vitorpamplona.amethyst.commons.hosting.ServerHealthRules
import com.vitorpamplona.amethyst.commons.hosting.SetupReport
import com.vitorpamplona.amethyst.commons.hosting.SshPublicKey
import com.vitorpamplona.amethyst.commons.hosting.TransferRules
import com.vitorpamplona.amethyst.commons.hosting.TransferUsage
import com.vitorpamplona.amethyst.commons.hosting.addPersonalServerTo
import com.vitorpamplona.amethyst.commons.hosting.cheapest
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.hosting.formatTransfer
import com.vitorpamplona.amethyst.commons.hosting.hetzner.HetznerProvider
import com.vitorpamplona.amethyst.commons.hosting.lunanode.LunaNodeProvider
import com.vitorpamplona.amethyst.commons.hosting.personalServerHosting
import com.vitorpamplona.amethyst.commons.hosting.personalServerLists
import com.vitorpamplona.amethyst.commons.hosting.personalServerMaintenance
import com.vitorpamplona.amethyst.commons.hosting.personalServerWatch
import com.vitorpamplona.amethyst.commons.hosting.sovereignhybrid.SovereignHybridProvider
import com.vitorpamplona.amethyst.commons.hosting.worthOffering
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.back
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.copy
import com.vitorpamplona.amethyst.commons.resources.dismiss
import com.vitorpamplona.amethyst.commons.resources.hosting_account_problem
import com.vitorpamplona.amethyst.commons.resources.hosting_add_storage
import com.vitorpamplona.amethyst.commons.resources.hosting_address_dm
import com.vitorpamplona.amethyst.commons.resources.hosting_address_files
import com.vitorpamplona.amethyst.commons.resources.hosting_address_inbox
import com.vitorpamplona.amethyst.commons.resources.hosting_address_private
import com.vitorpamplona.amethyst.commons.resources.hosting_addresses
import com.vitorpamplona.amethyst.commons.resources.hosting_api_id_label
import com.vitorpamplona.amethyst.commons.resources.hosting_api_key_label
import com.vitorpamplona.amethyst.commons.resources.hosting_billing
import com.vitorpamplona.amethyst.commons.resources.hosting_checking
import com.vitorpamplona.amethyst.commons.resources.hosting_connect
import com.vitorpamplona.amethyst.commons.resources.hosting_connect_address
import com.vitorpamplona.amethyst.commons.resources.hosting_connect_bad_address
import com.vitorpamplona.amethyst.commons.resources.hosting_connect_existing
import com.vitorpamplona.amethyst.commons.resources.hosting_connect_existing_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_connect_hint
import com.vitorpamplona.amethyst.commons.resources.hosting_connect_not_answering
import com.vitorpamplona.amethyst.commons.resources.hosting_connect_not_owner
import com.vitorpamplona.amethyst.commons.resources.hosting_continue
import com.vitorpamplona.amethyst.commons.resources.hosting_copy_dms
import com.vitorpamplona.amethyst.commons.resources.hosting_copy_posts
import com.vitorpamplona.amethyst.commons.resources.hosting_copy_private
import com.vitorpamplona.amethyst.commons.resources.hosting_copy_title
import com.vitorpamplona.amethyst.commons.resources.hosting_create
import com.vitorpamplona.amethyst.commons.resources.hosting_create_warning
import com.vitorpamplona.amethyst.commons.resources.hosting_creating_machine
import com.vitorpamplona.amethyst.commons.resources.hosting_creating_payment
import com.vitorpamplona.amethyst.commons.resources.hosting_creating_server
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy_leave_lists
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy_old
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy_old_text
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy_text
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy_title
import com.vitorpamplona.amethyst.commons.resources.hosting_disk_low
import com.vitorpamplona.amethyst.commons.resources.hosting_disk_low_move
import com.vitorpamplona.amethyst.commons.resources.hosting_disk_low_storage
import com.vitorpamplona.amethyst.commons.resources.hosting_explainer
import com.vitorpamplona.amethyst.commons.resources.hosting_failed
import com.vitorpamplona.amethyst.commons.resources.hosting_failed_billed
import com.vitorpamplona.amethyst.commons.resources.hosting_forget
import com.vitorpamplona.amethyst.commons.resources.hosting_forget_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_image_missing
import com.vitorpamplona.amethyst.commons.resources.hosting_joined
import com.vitorpamplona.amethyst.commons.resources.hosting_keep_old
import com.vitorpamplona.amethyst.commons.resources.hosting_list_blossom
import com.vitorpamplona.amethyst.commons.resources.hosting_list_dm
import com.vitorpamplona.amethyst.commons.resources.hosting_list_home
import com.vitorpamplona.amethyst.commons.resources.hosting_list_inbox
import com.vitorpamplona.amethyst.commons.resources.hosting_list_private
import com.vitorpamplona.amethyst.commons.resources.hosting_lists_add
import com.vitorpamplona.amethyst.commons.resources.hosting_lists_adding
import com.vitorpamplona.amethyst.commons.resources.hosting_lists_done
import com.vitorpamplona.amethyst.commons.resources.hosting_lists_title
import com.vitorpamplona.amethyst.commons.resources.hosting_move
import com.vitorpamplona.amethyst.commons.resources.hosting_move_cancel
import com.vitorpamplona.amethyst.commons.resources.hosting_move_cancel_text
import com.vitorpamplona.amethyst.commons.resources.hosting_move_picking
import com.vitorpamplona.amethyst.commons.resources.hosting_moved
import com.vitorpamplona.amethyst.commons.resources.hosting_moving_catching_up
import com.vitorpamplona.amethyst.commons.resources.hosting_moving_copying
import com.vitorpamplona.amethyst.commons.resources.hosting_moving_events
import com.vitorpamplona.amethyst.commons.resources.hosting_moving_failed
import com.vitorpamplona.amethyst.commons.resources.hosting_moving_files
import com.vitorpamplona.amethyst.commons.resources.hosting_moving_new_too_old
import com.vitorpamplona.amethyst.commons.resources.hosting_moving_old_too_old
import com.vitorpamplona.amethyst.commons.resources.hosting_moving_update_old
import com.vitorpamplona.amethyst.commons.resources.hosting_no_secure_storage
import com.vitorpamplona.amethyst.commons.resources.hosting_offer_cheapest
import com.vitorpamplona.amethyst.commons.resources.hosting_offer_failed
import com.vitorpamplona.amethyst.commons.resources.hosting_offer_loading
import com.vitorpamplona.amethyst.commons.resources.hosting_offer_none
import com.vitorpamplona.amethyst.commons.resources.hosting_other_hosts
import com.vitorpamplona.amethyst.commons.resources.hosting_pay_invoice
import com.vitorpamplona.amethyst.commons.resources.hosting_pick_plan
import com.vitorpamplona.amethyst.commons.resources.hosting_pick_provider
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_price
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_storage
import com.vitorpamplona.amethyst.commons.resources.hosting_provider_digitalocean_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_provider_hetzner_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_provider_lunanode_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_provider_shc_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_recommended
import com.vitorpamplona.amethyst.commons.resources.hosting_region
import com.vitorpamplona.amethyst.commons.resources.hosting_server_software
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_failed_at
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_failed_unknown
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_log
import com.vitorpamplona.amethyst.commons.resources.hosting_signed_in_as
import com.vitorpamplona.amethyst.commons.resources.hosting_ssh_key
import com.vitorpamplona.amethyst.commons.resources.hosting_ssh_key_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_ssh_key_invalid
import com.vitorpamplona.amethyst.commons.resources.hosting_status_disk
import com.vitorpamplona.amethyst.commons.resources.hosting_status_disk_value
import com.vitorpamplona.amethyst.commons.resources.hosting_status_error
import com.vitorpamplona.amethyst.commons.resources.hosting_status_follows
import com.vitorpamplona.amethyst.commons.resources.hosting_status_memory
import com.vitorpamplona.amethyst.commons.resources.hosting_status_no_trust
import com.vitorpamplona.amethyst.commons.resources.hosting_status_ranked
import com.vitorpamplona.amethyst.commons.resources.hosting_status_stored
import com.vitorpamplona.amethyst.commons.resources.hosting_status_transfer
import com.vitorpamplona.amethyst.commons.resources.hosting_status_transfer_extra
import com.vitorpamplona.amethyst.commons.resources.hosting_status_transfer_pooled
import com.vitorpamplona.amethyst.commons.resources.hosting_status_transfer_used
import com.vitorpamplona.amethyst.commons.resources.hosting_status_transfer_value
import com.vitorpamplona.amethyst.commons.resources.hosting_step_account
import com.vitorpamplona.amethyst.commons.resources.hosting_step_account_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_step_account_lunanode_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_step_account_shc_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_step_paste
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token_hetzner_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token_lunanode_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token_shc_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_title
import com.vitorpamplona.amethyst.commons.resources.hosting_token_label
import com.vitorpamplona.amethyst.commons.resources.hosting_token_stays
import com.vitorpamplona.amethyst.commons.resources.hosting_undo
import com.vitorpamplona.amethyst.commons.resources.hosting_update
import com.vitorpamplona.amethyst.commons.resources.hosting_update_ready
import com.vitorpamplona.amethyst.commons.resources.hosting_update_rolled_back
import com.vitorpamplona.amethyst.commons.resources.hosting_updating
import com.vitorpamplona.amethyst.commons.resources.hosting_use_another_token
import com.vitorpamplona.amethyst.commons.resources.hosting_your_hosts
import com.vitorpamplona.amethyst.commons.resources.refresh
import com.vitorpamplona.amethyst.commons.resources.relay_management_title
import com.vitorpamplona.amethyst.commons.resources.retry
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.StatusDot
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatFileSize
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/**
 * The user's own server (`commons/plans/2026-12-20-personal-server-hosting.md`): pick a host,
 * sign in with a token made on the host's site, pick a size, create, and then watch it. Each
 * screen is one [Step] of [PersonalServerHosting]; leaving midway loses nothing, since the next
 * visit resumes from the saved deployment.
 */
@Composable
fun PersonalServerScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
    /** Opens the sizes as soon as the server shows: an alert's "Change size". */
    openSizes: Boolean = false,
) {
    val services = LocalAppServices.current
    val account = accountViewModel.account
    val hosting = remember(account) { account.personalServerHosting(services) }
    val maintenance = remember(account) { account.personalServerMaintenance(services) }
    val step by hosting.step.collectAsState()
    val joined by hosting.joined.collectAsState()
    val moving by hosting.moving.collectAsState()
    val domainCheck by hosting.domainCheck.collectAsState()
    // The disk-low banner's "Add storage" opens the maintenance section's storage dialog.
    var storageRequests by remember { mutableStateOf(0) }
    // The same for the sizes: an alert's "Change size", here or on the notifications.
    var sizesRequests by remember { mutableStateOf(if (openSizes) 1 else 0) }
    val watch = remember(account) { account.personalServerWatch(services) }
    val alerts by watch.alerts.collectAsState()
    val watchedTransfer by watch.transfer.collectAsState()
    // The host's count, read as the screen opens, so it shows without waiting for the next look.
    var transfer by remember { mutableStateOf<TransferUsage?>(null) }
    // The account's scope, not the screen's: a create, a move or a destroy goes on with the screen closed.
    val scope = account.scope
    // Destroying takes the host a few seconds; the step only changes once it is done.
    var destroying by remember { mutableStateOf(false) }
    val destroy: (Boolean) -> Unit = { leaveLists ->
        destroying = true
        scope.launch {
            try {
                hosting.destroy(leaveLists)
            } finally {
                destroying = false
            }
        }
    }

    // Started once per app run; on a later visit, a running server's status is read again.
    LaunchedEffect(hosting) { if (!hosting.start(account.scope) && hosting.step.value is Step.Running) hosting.refreshStatus() }
    // While this shows, the setup's popup stays away.
    DisposableEffect(hosting) {
        val closed = hosting.watch()
        onDispose { closed() }
    }

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.hosting_title), nav) },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .keyboardVerticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!services.hostingSecrets.isAvailable) {
                HostingBanner(stringRes(Res.string.hosting_no_secure_storage), BannerTone.ERROR)
                return@Column
            }

            moving?.takeIf { step is Step.PickProvider || step is Step.SignIn || step is Step.PickPlan }?.let { from ->
                HostingBanner(stringRes(Res.string.hosting_move_picking, from.host.orEmpty()), BannerTone.INFO, MaterialSymbols.AutoMirrored.DriveFileMove) {
                    TextButton(onClick = { scope.launch { hosting.stopPickingMove() } }) { Text(stringRes(Res.string.cancel)) }
                }
            }

            when (val s = step) {
                Step.Loading -> {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(top = 32.dp))
                }

                is Step.PickProvider -> {
                    LaunchedEffect(s) { hosting.compareHosts() }
                    val offers by hosting.offers.collectAsState()
                    PickProvider(s.providers, offers, onConnect = if (moving == null) ({ hosting.startConnect() }) else null) { scope.launch { hosting.pickProvider(it) } }
                }

                is Step.Connect -> {
                    Connect(s, onBack = { scope.launch { hosting.back() } }) { address -> scope.launch { hosting.connect(address) } }
                }

                is Step.SignIn -> {
                    SignIn(s, onBack = { scope.launch { hosting.back() } }) { token -> scope.launch { hosting.signIn(s.provider, token) } }
                }

                is Step.PickPlan -> {
                    PickPlan(
                        s,
                        onBack = { scope.launch { hosting.back() } },
                        onAnotherToken = { scope.launch { hosting.useAnotherToken(s.provider) } },
                    ) { plan, region, sshKey -> scope.launch { hosting.create(s.provider, plan, region, sshKey) } }
                }

                is Step.Creating -> {
                    Creating(s)
                }

                is Step.Moving -> {
                    Moving(
                        s,
                        canUpdateOld = s.from.addresses != null,
                        onRetry = { scope.launch { hosting.retryMove() } },
                        onUpdateOld = { scope.launch { hosting.updateOldAndRetry() } },
                        onCancel = { scope.launch { hosting.cancelMove() } },
                    )
                }

                is Step.Running -> {
                    LaunchedEffect(s.deployment.machineId, s.signedInHere) {
                        transfer =
                            try {
                                maintenance.transfer(s.deployment)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w("PersonalServerScreen", "Reading the data transfer failed", e)
                                null
                            }
                    }
                    val provider = hosting.provider(s.deployment.providerId)
                    val providerName = provider?.name.orEmpty()
                    // What a bigger size fixes; the disk, an update and an unreachable server already show below.
                    alerts.filter { it.kind.needsBiggerSize }.forEach { alert ->
                        ServerAlertCard(
                            alert = alert,
                            onFix = { sizesRequests++ },
                            onDismiss = { scope.launch { watch.dismiss(alert) } },
                        )
                    }
                    Running(
                        s,
                        diskAdvice =
                            when {
                                s.deployment.volumeId != null && s.signedInHere -> DiskAdvice.ADD_STORAGE
                                s.deployment.isManaged && provider?.resizeKeepsDisk == false -> DiskAdvice.BIGGER_SIZE
                                else -> DiskAdvice.MOVE
                            },
                        onAddStorage = { storageRequests++ },
                        onMove = { hosting.startMove() },
                        onDestroyOld = { scope.launch { hosting.destroyOld() } },
                        onKeepOld = { scope.launch { hosting.keepOld() } },
                        billingUrl = provider?.billingUrl,
                        canUpdate = hosting.updateAvailable(s.status) != null,
                        destroying = destroying,
                        joined = joined,
                        listed = hosting.listsHolding(s.deployment).isNotEmpty(),
                        onUndoJoin = { scope.launch { hosting.undoJoin() } },
                        onDismissJoin = { hosting.dismissJoin() },
                        transfer = transfer ?: watchedTransfer,
                        onUpdate = { scope.launch { hosting.update() } },
                        onRefresh = { scope.launch { hosting.refreshStatus() } },
                        onDestroy = destroy,
                        onForget = { scope.launch { hosting.forget() } },
                        lists = { s.deployment.addresses?.let { UseYourServer(account, it, nav) } },
                        onManage = { nav.nav(Route.RelayManagement(it)) },
                        ownAccess = {
                            OwnAccessSection(
                                deployment = s.deployment,
                                status = s.status,
                                check = domainCheck,
                                guide = {
                                    PersonalServerGuide.render(
                                        s.deployment,
                                        account.signer.pubKey
                                            .hexToByteArray()
                                            .toNpub(),
                                        provider?.name,
                                        s.status,
                                    )
                                },
                                onSetDomain = { scope.launch { hosting.setDomain(it) } },
                                onCheckDomain = { scope.launch { hosting.checkDomain() } },
                                onRemoveDomain = { scope.launch { hosting.removeDomain() } },
                                onDismissCheck = { hosting.dismissDomainCheck() },
                            )
                        },
                        maintenanceSections = {
                            PersonalServerMaintenanceSections(
                                maintenance,
                                scope,
                                s.deployment,
                                providerName,
                                s.signedInHere,
                                onSignInHere = { hosting.signInHere() },
                                onResized = { scope.launch { hosting.load() } },
                                onResizedPlan = {
                                    scope.launch {
                                        watch.fixed(
                                            ServerAlert.Kind.entries
                                                .filter { it.needsBiggerSize }
                                                .toSet(),
                                        )
                                    }
                                },
                                sizesRequests = sizesRequests,
                                onMove = { hosting.startMove() },
                                storageRequests = storageRequests,
                            )
                        },
                    )
                }

                is Step.Failed -> {
                    Failed(s, destroying, listed = hosting.listsHolding(s.deployment).isNotEmpty(), onRetry = { scope.launch { s.deployment?.let { hosting.resume(it) } ?: hosting.back() } }, onDestroy = destroy)
                }
            }
        }
    }
}

@Composable
internal fun PickProvider(
    providers: List<HostingProvider>,
    /** The hosts this device is signed in to, each with its pick: they go first, to compare. */
    offers: List<PersonalServerHosting.HostOffer>,
    /** Null while picking a host for a move: connecting another server would drop the rented one. */
    onConnect: (() -> Unit)?,
    onPick: (HostingProvider) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(MaterialSymbols.Dns, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(
            stringRes(Res.string.hosting_explainer),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }

    if (offers.isNotEmpty()) {
        val cheapest = offers.cheapest()
        SettingsSection(Res.string.hosting_your_hosts) {
            offers.forEachIndexed { index, offer ->
                if (index > 0) SettingsDivider()
                HostOfferRow(offer, cheapest = offer === cheapest, onClick = { onPick(offer.provider) })
            }
        }
    }
    val others = providers.filter { provider -> offers.none { it.provider.id == provider.id } }
    if (others.isNotEmpty()) {
        SettingsSection(if (offers.isEmpty()) Res.string.hosting_pick_provider else Res.string.hosting_other_hosts) {
            others.forEachIndexed { index, provider ->
                if (index > 0) SettingsDivider()
                HostingRow(MaterialSymbols.Dns, provider.name, stringRes(provider.description()), onClick = { onPick(provider) }) { Chevron() }
            }
        }
    }
    if (onConnect != null) {
        HostingCard {
            HostingRow(
                MaterialSymbols.Link,
                stringRes(Res.string.hosting_connect_existing),
                stringRes(Res.string.hosting_connect_existing_desc),
                onClick = onConnect,
            ) { Chevron() }
        }
    }
}

/** A signed-in host and what it would rent for the server: price first, then size and place. */
@Composable
private fun HostOfferRow(
    offer: PersonalServerHosting.HostOffer,
    cheapest: Boolean,
    onClick: () -> Unit,
) {
    val pick = offer.recommendation
    val line =
        when {
            pick != null -> {
                listOf(
                    stringRes(Res.string.hosting_plan_price, formatPrice(pick.plan.monthlyPriceCents, pick.plan.currency)),
                    planSpecs(pick.plan),
                    pick.region.name,
                ).joinToString(" · ")
            }

            offer.loading -> {
                stringRes(Res.string.hosting_offer_loading)
            }

            offer.failed -> {
                stringRes(Res.string.hosting_offer_failed)
            }

            else -> {
                stringRes(Res.string.hosting_offer_none)
            }
        }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(MaterialSymbols.Dns)
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(offer.provider.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                if (cheapest) {
                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(
                            stringRes(Res.string.hosting_offer_cheapest),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (offer.loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Chevron()
    }
}

/** Back on the left, the step's action on the right, as every wizard step ends. */
@Composable
private fun WizardButtons(
    onBack: () -> Unit,
    action: String,
    enabled: Boolean,
    busy: Boolean,
    onAction: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack) { Text(stringRes(Res.string.back)) }
        Box(Modifier.weight(1f))
        Button(onClick = onAction, enabled = enabled && !busy) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringRes(Res.string.hosting_checking), modifier = Modifier.padding(start = 8.dp))
            } else {
                Text(action)
            }
        }
    }
}

@Composable
internal fun Connect(
    step: Step.Connect,
    onBack: () -> Unit,
    onConnect: (String) -> Unit,
) {
    var address by remember { mutableStateOf("") }
    Text(stringRes(Res.string.hosting_connect_existing), style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
        value = address,
        onValueChange = { address = it },
        label = { Text(stringRes(Res.string.hosting_connect_address)) },
        supportingText = { Text(stringRes(Res.string.hosting_connect_hint)) },
        leadingIcon = { Icon(MaterialSymbols.Dns, contentDescription = null, modifier = Modifier.size(20.dp)) },
        singleLine = true,
        enabled = !step.checking,
        modifier = Modifier.fillMaxWidth(),
    )
    val error =
        when (step.error) {
            null -> null
            PersonalServerHosting.ConnectError.BAD_ADDRESS -> stringRes(Res.string.hosting_connect_bad_address)
            PersonalServerHosting.ConnectError.NOT_ANSWERING -> stringRes(Res.string.hosting_connect_not_answering, step.detail.orEmpty())
            PersonalServerHosting.ConnectError.NOT_OWNER -> stringRes(Res.string.hosting_connect_not_owner, step.detail.orEmpty())
        }
    error?.let { HostingBanner(it, BannerTone.ERROR) }
    WizardButtons(onBack, stringRes(Res.string.hosting_connect), enabled = address.isNotBlank(), busy = step.checking) { onConnect(address) }
}

@Composable
internal fun SignIn(
    step: Step.SignIn,
    onBack: () -> Unit,
    onToken: (String) -> Unit,
) {
    val uri = LocalUriHandler.current
    var token by remember { mutableStateOf("") }
    val provider = step.provider

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconTile(MaterialSymbols.Dns, size = 40.dp)
        Text(provider.name, style = MaterialTheme.typography.titleLarge)
    }

    val accountSteps =
        when (provider.id) {
            LunaNodeProvider.ID -> stringRes(Res.string.hosting_step_account_lunanode_desc)
            SovereignHybridProvider.ID -> stringRes(Res.string.hosting_step_account_shc_desc)
            else -> stringRes(Res.string.hosting_step_account_desc, provider.name)
        }
    val tokenSteps =
        when (provider.id) {
            HetznerProvider.ID -> stringRes(Res.string.hosting_step_token_hetzner_desc)
            LunaNodeProvider.ID -> stringRes(Res.string.hosting_step_token_lunanode_desc)
            SovereignHybridProvider.ID -> stringRes(Res.string.hosting_step_token_shc_desc)
            else -> stringRes(Res.string.hosting_step_token_desc, provider.name)
        }
    HostingCard {
        HostingRow(MaterialSymbols.PersonAdd, stringRes(Res.string.hosting_step_account), accountSteps, onClick = { uri.openUri(provider.signUpUrl) }) { OpenOut() }
        SettingsDivider()
        HostingRow(MaterialSymbols.Key, stringRes(Res.string.hosting_step_token), tokenSteps, onClick = { uri.openUri(provider.tokenUrl) }) { OpenOut() }
    }

    // LunaNode's key comes in two halves, its API ID and the key itself, kept as one token.
    val twoHalves = provider.id == LunaNodeProvider.ID
    var apiId by remember { mutableStateOf("") }
    val pasted = if (twoHalves) LunaNodeProvider.token(apiId, token) else token
    val ready = token.isNotBlank() && (!twoHalves || apiId.isNotBlank())

    Text(stringRes(Res.string.hosting_step_paste), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
    if (twoHalves) {
        OutlinedTextField(
            value = apiId,
            onValueChange = { apiId = it },
            label = { Text(stringRes(Res.string.hosting_api_id_label)) },
            singleLine = true,
            enabled = !step.checking,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    OutlinedTextField(
        value = token,
        onValueChange = { token = it },
        label = { Text(stringRes(if (twoHalves) Res.string.hosting_api_key_label else Res.string.hosting_token_label)) },
        leadingIcon = { Icon(MaterialSymbols.Key, contentDescription = null, modifier = Modifier.size(20.dp)) },
        supportingText = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(MaterialSymbols.Lock, contentDescription = null, modifier = Modifier.size(12.dp))
                Text(stringRes(Res.string.hosting_token_stays))
            }
        },
        singleLine = true,
        visualTransformation = @Suppress("DEPRECATION") PasswordVisualTransformation(),
        enabled = !step.checking,
        modifier = Modifier.fillMaxWidth(),
    )
    step.error?.let { HostingBanner(it, BannerTone.ERROR) }
    WizardButtons(onBack, stringRes(Res.string.hosting_continue), enabled = ready, busy = step.checking) { onToken(pasted) }
}

@Composable
private fun OpenOut() {
    Icon(MaterialSymbols.AutoMirrored.OpenInNew, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun PickPlan(
    step: Step.PickPlan,
    onBack: () -> Unit,
    onAnotherToken: () -> Unit,
    onCreate: (HostingPlan, HostingRegion, SshPublicKey?) -> Unit,
) {
    val recommended = step.recommendation
    var sshText by remember { mutableStateOf("") }
    val sshKey = remember(sshText) { SshPublicKey.parse(sshText) }
    val sshInvalid = sshText.isNotBlank() && sshKey == null
    val plans =
        remember(step.plans, recommended) {
            val offered = step.plans.worthOffering().take(MAX_PLANS)
            if (recommended == null || recommended.plan in offered) offered else listOf(recommended.plan) + offered.dropLast(1)
        }
    var plan by remember(plans) { mutableStateOf(recommended?.plan ?: plans.firstOrNull()) }
    var region by remember(plans) { mutableStateOf(recommended?.region ?: plan?.regions?.firstOrNull()) }
    // The suggestion alone until the user asks to choose; with none, the choices at once.
    var choosing by remember(recommended) { mutableStateOf(recommended == null) }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(MaterialSymbols.AccountCircle, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            stringRes(Res.string.hosting_signed_in_as, step.account.label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        TextButton(onClick = onAnotherToken) { Text(stringRes(Res.string.hosting_use_another_token)) }
    }
    step.account.problem?.let { HostingBanner(stringRes(Res.string.hosting_account_problem, it), BannerTone.WARN) }

    if (!choosing && recommended != null) {
        SectionTitle(Res.string.hosting_recommended)
        RecommendedPlanCard(recommended.plan, recommended.region, recommended.nearYou) { choosing = true }
    } else {
        SectionTitle(Res.string.hosting_pick_plan)
        PlanGrid(plans, { it == plan }) { picked ->
            plan = picked
            // Keep the place across sizes when the new size has it there too.
            if (picked.regions.none { it.id == region?.id }) region = picked.regions.firstOrNull()
        }
    }

    if (choosing) {
        plan?.let { p ->
            SectionTitle(Res.string.hosting_region)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                p.regions.forEach { r ->
                    FilterChip(
                        selected = r == region,
                        onClick = { region = r },
                        label = { Text(r.name) },
                        leadingIcon = { Icon(MaterialSymbols.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
            }
        }
    }
    // The one way into the machine besides the host's console: optional, and only a public key.
    OutlinedTextField(
        value = sshText,
        onValueChange = { sshText = it },
        label = { Text(stringRes(Res.string.hosting_ssh_key)) },
        supportingText = { Text(stringRes(if (sshInvalid) Res.string.hosting_ssh_key_invalid else Res.string.hosting_ssh_key_desc)) },
        isError = sshInvalid,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        modifier = Modifier.fillMaxWidth(),
    )
    step.error?.let { HostingBanner(it, BannerTone.ERROR) }
    step.missingImage?.let { HostingBanner(stringRes(Res.string.hosting_image_missing, it), BannerTone.ERROR) }

    if (step.provider.volumes) {
        Text(
            stringRes(Res.string.hosting_plan_storage, DEFAULT_VOLUME_GB),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    plan?.let { p ->
        // The bill is the machine and its data's disk together.
        val total = p.monthlyPriceCents + (step.volumePriceCents ?: 0)
        Text(
            stringRes(Res.string.hosting_create_warning, step.provider.name, formatPrice(total, p.currency)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    WizardButtons(onBack, stringRes(Res.string.hosting_create), enabled = plan != null && region != null && step.account.canCreate && !sshInvalid, busy = false) {
        onCreate(plan ?: return@WizardButtons, region ?: return@WizardButtons, sshKey)
    }
}

@Composable
private fun SectionTitle(title: StringResource) {
    Text(
        stringRes(title),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
internal fun Creating(step: Step.Creating) {
    val machine = step.phase == PersonalServerHosting.Phase.MACHINE
    val stage = step.setup?.stage
    val uri = LocalUriHandler.current
    step.paymentUrl?.let { url ->
        HostingBanner(stringRes(Res.string.hosting_creating_payment), BannerTone.WARN, icon = MaterialSymbols.Payment) {
            Button(onClick = { uri.openUri(url) }) { Text(stringRes(Res.string.hosting_pay_invoice)) }
        }
    }
    HostingCard {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringRes(if (machine) Res.string.hosting_creating_machine else Res.string.hosting_creating_server),
                style = MaterialTheme.typography.bodyLarge,
            )
            step.deployment.host?.let { HostPill(it) }
            val total = SetupReport.Stage.entries.size + 1
            if (machine || stage == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { (stage.ordinal + 1f) / total }, modifier = Modifier.fillMaxWidth())
            }
            SetupStepper(stage, started = !machine)
        }
    }
}

@Composable
internal fun Running(
    step: Step.Running,
    diskAdvice: DiskAdvice,
    onAddStorage: () -> Unit,
    onMove: () -> Unit,
    onDestroyOld: () -> Unit,
    onKeepOld: () -> Unit,
    billingUrl: String?,
    canUpdate: Boolean,
    destroying: Boolean,
    joined: PersonalServerJoin?,
    /** Whether any account list holds the server, so destroying it can offer to take it out. */
    listed: Boolean,
    onUndoJoin: () -> Unit,
    onDismissJoin: () -> Unit,
    onUpdate: () -> Unit,
    onRefresh: () -> Unit,
    onDestroy: (leaveLists: Boolean) -> Unit,
    onForget: () -> Unit,
    lists: @Composable () -> Unit,
    maintenanceSections: @Composable () -> Unit,
    /** The host's count of the month's data transfer, on a device signed in to it. */
    transfer: TransferUsage? = null,
    /** The owner's own domain and the guide to running it without the app ([OwnAccessSection]). */
    ownAccess: @Composable () -> Unit = {},
    /** Opens the NIP-86 management of one of the three relays: its name, description, icon and bans. */
    onManage: (String) -> Unit = {},
) {
    val addresses = step.deployment.addresses ?: return
    val uri = LocalUriHandler.current
    var confirm by remember { mutableStateOf(false) }

    var confirmDestroyOld by remember { mutableStateOf(false) }

    StatusCard(step, addresses.host, canUpdate, diskAdvice, transfer, onUpdate, onRefresh, onAddStorage, onMove)

    // After a move: the old server still runs and bills until the user says what to do with it.
    step.deployment.movingFrom?.takeIf { step.deployment.moveStage == MoveStage.DONE }?.let { old ->
        HostingBanner(stringRes(Res.string.hosting_moved, old.host.orEmpty()), BannerTone.INFO, MaterialSymbols.CheckCircle, actions = {
            TextButton(onClick = onKeepOld, enabled = !step.destroyingOld) { Text(stringRes(Res.string.hosting_keep_old)) }
            Button(onClick = { confirmDestroyOld = true }, enabled = !step.destroyingOld, contentPadding = ButtonDefaults.SmallContentPadding) {
                if (step.destroyingOld) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringRes(Res.string.hosting_destroy_old))
            }
        })
        if (confirmDestroyOld) {
            AlertDialog(
                onDismissRequest = { confirmDestroyOld = false },
                icon = { Icon(MaterialSymbols.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                text = { Text(stringRes(Res.string.hosting_destroy_old_text, old.host.orEmpty())) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDestroyOld = false
                        onDestroyOld()
                    }) { Text(stringRes(Res.string.hosting_destroy_old), color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { confirmDestroyOld = false }) { Text(stringRes(Res.string.cancel)) } },
            )
        }
    }

    if (joined != null) {
        HostingBanner(stringRes(Res.string.hosting_joined), BannerTone.INFO, icon = MaterialSymbols.CheckCircle) {
            TextButton(onClick = onUndoJoin) { Text(stringRes(Res.string.hosting_undo)) }
            IconButton(onClick = onDismissJoin, modifier = Modifier.size(32.dp)) {
                Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.dismiss), modifier = Modifier.size(18.dp))
            }
        }
    }

    lists()

    SettingsSection(Res.string.hosting_addresses) {
        AddressRow(Res.string.hosting_address_inbox, addresses.inbox.url) { onManage(addresses.inbox.url) }
        SettingsDivider()
        AddressRow(Res.string.hosting_address_dm, addresses.dm.url) { onManage(addresses.dm.url) }
        SettingsDivider()
        AddressRow(Res.string.hosting_address_private, addresses.private.url) { onManage(addresses.private.url) }
        SettingsDivider()
        AddressRow(Res.string.hosting_address_files, addresses.blossom)
    }

    ownAccess()

    maintenanceSections()

    HostingCard {
        if (!step.deployment.isManaged) {
            HostingRow(MaterialSymbols.RemoveCircleOutline, stringRes(Res.string.hosting_forget), stringRes(Res.string.hosting_forget_desc), isDanger = true, onClick = onForget)
            return@HostingCard
        }
        if (billingUrl != null) {
            HostingRow(MaterialSymbols.Payment, stringRes(Res.string.hosting_billing), onClick = { uri.openUri(billingUrl) }) { OpenOut() }
        }
        if (step.signedInHere) {
            if (billingUrl != null) SettingsDivider()
            HostingRow(
                MaterialSymbols.DeleteForever,
                stringRes(Res.string.hosting_destroy),
                isDanger = true,
                enabled = !destroying,
                onClick = { confirm = true },
            ) { if (destroying) SmallSpinner() }
        }
    }

    if (confirm) {
        DestroyDialog(listed, onDismiss = { confirm = false }) { leaveLists ->
            confirm = false
            onDestroy(leaveLists)
        }
    }
}

/**
 * The server at a glance: a health dot and its address, the version, the disk as a meter, what
 * it holds and who may write to it, and whatever needs the user (an update, a full disk).
 */
@Composable
private fun StatusCard(
    step: Step.Running,
    host: String,
    canUpdate: Boolean,
    diskAdvice: DiskAdvice,
    transfer: TransferUsage?,
    onUpdate: () -> Unit,
    onRefresh: () -> Unit,
    onAddStorage: () -> Unit,
    onMove: () -> Unit,
) {
    val status = step.status
    val update = status?.update
    val last = update?.result
    val rolledBack = last != null && !last.succeeded && update.current != last.digest
    val health =
        when {
            step.error != null -> CheckStatus.BAD
            status == null -> CheckStatus.NOT_TESTED
            status.diskLow || rolledBack -> CheckStatus.WARN
            else -> CheckStatus.GOOD
        }

    HostingCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(health, size = 12.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    SelectionContainer {
                        Text(host, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    status?.version?.let { Text(stringRes(Res.string.hosting_server_software, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                IconButton(onClick = onRefresh, enabled = !step.updating) {
                    Icon(MaterialSymbols.Refresh, contentDescription = stringRes(Res.string.refresh), modifier = Modifier.size(22.dp))
                }
            }

            if (status == null && step.error == null) LinearProgressIndicator(Modifier.fillMaxWidth())

            if (status != null) {
                val free = status.diskFree
                val total = status.diskTotal
                val used = status.diskUsed
                if (free != null && total != null && used != null) DiskMeter(used.toFloat(), free, total, status.diskLow)
                status.health?.let { h ->
                    val memTotal = h.memTotal
                    val memFree = h.memAvailable
                    val memUsed = h.memoryUsed
                    if (memTotal != null && memFree != null && memUsed != null) {
                        DiskMeter(memUsed.toFloat(), memFree, memTotal, ServerHealthRules.memoryShort(h), Res.string.hosting_status_memory)
                    }
                }
                transfer?.let { TransferMeter(it) }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(formatFileSize(status.storeBytes.values.sum() + (status.blobBytes ?: 0)), stringRes(Res.string.hosting_status_stored), Modifier.weight(1f))
                    StatTile(status.follows?.let { formatGrouped(it.toLong()) } ?: "-", stringRes(Res.string.hosting_status_follows), Modifier.weight(1f))
                    StatTile(status.network?.let { formatGrouped(it.toLong()) } ?: "-", stringRes(Res.string.hosting_status_ranked), Modifier.weight(1f))
                }
                if (status.network == null) {
                    Text(stringRes(Res.string.hosting_status_no_trust), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            step.error?.let { HostingBanner(stringRes(Res.string.hosting_status_error, it), BannerTone.ERROR) }
            if (status?.diskLow == true) DiskLowBanner(diskAdvice, onAddStorage, onMove)
            if (rolledBack) HostingBanner(stringRes(Res.string.hosting_update_rolled_back, last.reason.orEmpty()), BannerTone.WARN)
            if (step.updating) {
                HostingBanner(stringRes(Res.string.hosting_updating), BannerTone.INFO, MaterialSymbols.Sync) { SmallSpinner() }
            } else if (canUpdate) {
                HostingBanner(stringRes(Res.string.hosting_update_ready), BannerTone.INFO, MaterialSymbols.Download) {
                    Button(onClick = onUpdate, contentPadding = ButtonDefaults.SmallContentPadding) { Text(stringRes(Res.string.hosting_update)) }
                }
            }
        }
    }
}

/** What the host counted of the month's data transfer, against what the plan includes when it says. */
@Composable
private fun TransferMeter(usage: TransferUsage) {
    val high = TransferRules.alert(usage, TimeUtils.now()) != null
    val share = usage.share
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Text(
                stringRes(if (usage.pooled) Res.string.hosting_status_transfer_pooled else Res.string.hosting_status_transfer),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
            val used = formatTransfer(usage.usedBytes, usage.binaryUnits)
            Text(
                usage.includedBytes?.let { stringRes(Res.string.hosting_status_transfer_value, used, formatTransfer(it, usage.binaryUnits)) }
                    ?: stringRes(Res.string.hosting_status_transfer_used, used),
                style = MaterialTheme.typography.labelMedium,
                color = if (high) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (share != null) {
            LinearProgressIndicator(
                progress = { share.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = if (high) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        usage.overagePerTb?.let {
            Text(stringRes(Res.string.hosting_status_transfer_extra, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DiskMeter(
    used: Float,
    free: Long,
    total: Long,
    low: Boolean,
    label: StringResource = Res.string.hosting_status_disk,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Text(stringRes(label), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text(
                stringRes(Res.string.hosting_status_disk_value, formatFileSize(free), formatFileSize(total)),
                style = MaterialTheme.typography.labelMedium,
                color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { used.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

@Composable
private fun AddressRow(
    label: StringResource,
    url: String,
    /** For a relay: opens its management, where the owner renames it and edits what it says about itself. */
    onManage: (() -> Unit)? = null,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringRes(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer {
                Text(url, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = { scope.launch { clipboard.setText(url) } }) {
            Icon(MaterialSymbols.ContentCopy, contentDescription = stringRes(Res.string.copy), modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onManage != null) {
            IconButton(onClick = onManage) {
                Icon(MaterialSymbols.Tune, contentDescription = stringRes(Res.string.relay_management_title, url), modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Adds the server to the lists the user picks, keeping every relay already there, then offers to
 * copy the history the other relays hold (the Relay Move tool, in "copy missing" mode).
 */
@Composable
private fun UseYourServer(
    account: Account,
    addresses: PersonalServerAddresses,
    nav: INav,
) {
    // Read only to recompose when a list changes; the state itself comes from the lists' own values.
    account.nip65RelayList
        .getNIP65RelayListFlow()
        .collectAsState()
        .value
    account.dmRelayList.flow
        .collectAsState()
        .value
    account.privateStorageRelayList.flow
        .collectAsState()
        .value
    account.blossomServers.flow
        .collectAsState()
        .value
    val state = account.personalServerLists(addresses)
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }

    UseYourServerSections(
        state = state,
        addresses = addresses,
        adding = adding,
        onAdd = { picked ->
            adding = true
            scope.launch {
                try {
                    account.addPersonalServerTo(addresses, picked)
                } finally {
                    adding = false
                }
            }
        },
        onCopy = { relay, roles -> nav.nav(Route.RelayMove(to = relay, from = null, roles = roles)) },
    )
}

/** The lists as switches (or one line once the server is in all of them), then the copy shortcuts. */
@Composable
internal fun UseYourServerSections(
    state: PersonalServerListState,
    addresses: PersonalServerAddresses,
    adding: Boolean,
    onAdd: (Set<PersonalServerList>) -> Unit,
    onCopy: (String, List<RelayRole>) -> Unit,
) {
    var picked by remember(state.missing) { mutableStateOf(state.missing) }

    if (state.missing.isEmpty()) {
        HostingCard {
            HostingRow(MaterialSymbols.CheckCircle, stringRes(Res.string.hosting_lists_done))
        }
    } else {
        SettingsSection(Res.string.hosting_lists_title) {
            PersonalServerList.entries.forEachIndexed { index, list ->
                if (index > 0) SettingsDivider()
                val present = list in state.present
                val on = present || list in picked
                HostingRow(
                    list.icon(),
                    stringRes(list.label()),
                    enabled = !present && !adding,
                    onClick = { picked = if (on) picked - list else picked + list },
                ) {
                    if (present) {
                        // Already in that list: nothing to pick, so a check instead of a locked switch.
                        Icon(MaterialSymbols.CheckCircle, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                    } else {
                        Switch(checked = on, onCheckedChange = { picked = if (it) picked + list else picked - list }, enabled = !adding)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
                Button(onClick = { onAdd(picked) }, enabled = picked.isNotEmpty() && !adding) {
                    if (adding) CircularProgressIndicator(Modifier.size(16.dp).padding(end = 0.dp), strokeWidth = 2.dp)
                    Text(stringRes(if (adding) Res.string.hosting_lists_adding else Res.string.hosting_lists_add), modifier = Modifier.padding(start = if (adding) 8.dp else 0.dp))
                }
            }
        }
    }

    val copies =
        listOfNotNull(
            if (PersonalServerList.HOME in state.present || PersonalServerList.INBOX in state.present) {
                Copy(Res.string.hosting_copy_posts, MaterialSymbols.MoveToInbox, addresses.inbox.url, listOf(RelayRole.OUTBOX, RelayRole.INBOX).filter { role -> state.present.any { role in it.roles } })
            } else {
                null
            },
            if (PersonalServerList.DM in state.present) Copy(Res.string.hosting_copy_dms, MaterialSymbols.Mail, addresses.dm.url, PersonalServerList.DM.roles) else null,
            if (PersonalServerList.PRIVATE in state.present) Copy(Res.string.hosting_copy_private, MaterialSymbols.Lock, addresses.private.url, PersonalServerList.PRIVATE.roles) else null,
        )
    if (copies.isNotEmpty()) {
        SettingsSection(Res.string.hosting_copy_title) {
            copies.forEachIndexed { index, copy ->
                if (index > 0) SettingsDivider()
                HostingRow(copy.icon, stringRes(copy.label), onClick = { onCopy(copy.relay, copy.roles) }) { Chevron() }
            }
        }
    }
}

private class Copy(
    val label: StringResource,
    val icon: MaterialSymbol,
    val relay: String,
    val roles: List<RelayRole>,
)

private fun HostingProvider.description(): StringResource =
    when (id) {
        HetznerProvider.ID -> Res.string.hosting_provider_hetzner_desc
        LunaNodeProvider.ID -> Res.string.hosting_provider_lunanode_desc
        SovereignHybridProvider.ID -> Res.string.hosting_provider_shc_desc
        else -> Res.string.hosting_provider_digitalocean_desc
    }

private fun PersonalServerList.label(): StringResource =
    when (this) {
        PersonalServerList.HOME -> Res.string.hosting_list_home
        PersonalServerList.INBOX -> Res.string.hosting_list_inbox
        PersonalServerList.DM -> Res.string.hosting_list_dm
        PersonalServerList.PRIVATE -> Res.string.hosting_list_private
        PersonalServerList.BLOSSOM -> Res.string.hosting_list_blossom
    }

private fun PersonalServerList.icon(): MaterialSymbol =
    when (this) {
        PersonalServerList.HOME -> MaterialSymbols.Home
        PersonalServerList.INBOX -> MaterialSymbols.MoveToInbox
        PersonalServerList.DM -> MaterialSymbols.Mail
        PersonalServerList.PRIVATE -> MaterialSymbols.Lock
        PersonalServerList.BLOSSOM -> MaterialSymbols.Image
    }

@Composable
internal fun Failed(
    step: Step.Failed,
    destroying: Boolean,
    listed: Boolean,
    onRetry: () -> Unit,
    onDestroy: (leaveLists: Boolean) -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    val setup = step.setup
    val stage = setup?.stage
    val headline =
        when {
            setup == null -> stringRes(Res.string.hosting_failed, step.message)
            stage != null -> stringRes(Res.string.hosting_setup_failed_at, stringRes(stage.label()))
            else -> stringRes(Res.string.hosting_setup_failed_unknown)
        }
    HostingBanner(headline, BannerTone.ERROR)

    if (setup != null || step.deployment?.host != null) {
        HostingCard {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                step.deployment?.host?.let { HostPill(it) }
                if (setup != null) SetupStepper(stage, started = stage != null, failed = true)
            }
        }
    }

    if (step.deployment != null) {
        Text(stringRes(Res.string.hosting_failed_billed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = onRetry, enabled = !destroying) { Text(stringRes(Res.string.hosting_continue)) }
        if (step.deployment != null) {
            OutlinedButton(onClick = { confirm = true }, enabled = !destroying, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                if (destroying) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.error)
                    Box(Modifier.size(8.dp))
                }
                Text(stringRes(Res.string.hosting_destroy))
            }
        }
    }

    // Last, and closed: a log of thirty lines would push the buttons off the screen.
    if (setup != null && setup.log.isNotEmpty()) {
        Expandable(stringRes(Res.string.hosting_setup_log)) { LogView(setup.log) }
    }

    if (confirm) {
        DestroyDialog(listed, onDismiss = { confirm = false }) { leaveLists ->
            confirm = false
            onDestroy(leaveLists)
        }
    }
}

/** What gets a full disk more room: the data's own disk where it has one, a bigger plan where the disk grows with it, else a new server. */
internal enum class DiskAdvice { ADD_STORAGE, BIGGER_SIZE, MOVE }

@Composable
private fun DiskLowBanner(
    advice: DiskAdvice,
    onAddStorage: () -> Unit,
    onMove: () -> Unit,
) {
    when (advice) {
        DiskAdvice.ADD_STORAGE -> {
            HostingBanner(stringRes(Res.string.hosting_disk_low_storage), BannerTone.WARN) {
                Button(onClick = onAddStorage, contentPadding = ButtonDefaults.SmallContentPadding) { Text(stringRes(Res.string.hosting_add_storage)) }
            }
        }

        DiskAdvice.BIGGER_SIZE -> {
            HostingBanner(stringRes(Res.string.hosting_disk_low), BannerTone.WARN)
        }

        DiskAdvice.MOVE -> {
            HostingBanner(stringRes(Res.string.hosting_disk_low_move), BannerTone.WARN) {
                Button(onClick = onMove, contentPadding = ButtonDefaults.SmallContentPadding) { Text(stringRes(Res.string.hosting_move)) }
            }
        }
    }
}

/** A move under way: the new server copying the old one, how far it got, and what to do when it stopped. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Moving(
    step: Step.Moving,
    canUpdateOld: Boolean,
    onRetry: () -> Unit,
    onUpdateOld: () -> Unit,
    onCancel: () -> Unit,
) {
    var confirmCancel by remember { mutableStateOf(false) }
    val stopped = step.error != null || step.problem != null
    HostingCard {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringRes(if (step.deployment.moveStage == MoveStage.SWITCHED) Res.string.hosting_moving_catching_up else Res.string.hosting_moving_copying),
                style = MaterialTheme.typography.bodyLarge,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                step.from.host?.let { HostPill(it) }
                Icon(MaterialSymbols.AutoMirrored.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                step.deployment.host?.let { HostPill(it) }
            }
            if (!stopped) LinearProgressIndicator(Modifier.fillMaxWidth())
            step.transfer?.let { transfer ->
                Text(stringRes(Res.string.hosting_moving_events, formatGrouped(transfer.events)), style = MaterialTheme.typography.bodyMedium)
                transfer.files?.let { files ->
                    Text(
                        stringRes(Res.string.hosting_moving_files, formatGrouped(files.copied + files.present), formatGrouped(files.total)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
    when (step.problem) {
        PersonalServerMove.Problem.OLD_SERVER_TOO_OLD -> {
            HostingBanner(stringRes(Res.string.hosting_moving_old_too_old), BannerTone.WARN, MaterialSymbols.Download) {
                if (canUpdateOld) Button(onClick = onUpdateOld, contentPadding = ButtonDefaults.SmallContentPadding) { Text(stringRes(Res.string.hosting_moving_update_old)) }
            }
            // Why the last tap on the update didn't go through.
            step.error?.let { HostingBanner(stringRes(Res.string.hosting_moving_failed, it), BannerTone.ERROR) }
        }

        PersonalServerMove.Problem.NEW_SERVER_TOO_OLD -> {
            HostingBanner(stringRes(Res.string.hosting_moving_new_too_old), BannerTone.ERROR)
        }

        else -> {
            step.error?.let {
                HostingBanner(stringRes(Res.string.hosting_moving_failed, it), BannerTone.ERROR) {
                    Button(onClick = onRetry, contentPadding = ButtonDefaults.SmallContentPadding) { Text(stringRes(Res.string.retry)) }
                }
            }
        }
    }
    HostingCard {
        HostingRow(MaterialSymbols.Close, stringRes(Res.string.hosting_move_cancel), isDanger = true, onClick = { confirmCancel = true })
    }
    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            text = { Text(stringRes(Res.string.hosting_move_cancel_text, step.from.host.orEmpty())) },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancel = false
                    onCancel()
                }) { Text(stringRes(Res.string.hosting_move_cancel), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text(stringRes(Res.string.cancel)) } },
        )
    }
}

@Composable
internal fun DestroyDialog(
    listed: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (leaveLists: Boolean) -> Unit,
) {
    // On by default: lists left pointing at a destroyed server send posts and DMs nowhere.
    var leaveLists by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(MaterialSymbols.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringRes(Res.string.hosting_destroy_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringRes(Res.string.hosting_destroy_text))
                if (listed) {
                    Row(
                        Modifier.fillMaxWidth().clickable { leaveLists = !leaveLists },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = leaveLists, onCheckedChange = { leaveLists = it })
                        Text(stringRes(Res.string.hosting_destroy_leave_lists), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(listed && leaveLists) }) { Text(stringRes(Res.string.hosting_destroy), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

private const val MAX_PLANS = 6
