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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.HostingProvider
import com.vitorpamplona.amethyst.commons.hosting.HostingRegion
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerAddresses
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting.Step
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerList
import com.vitorpamplona.amethyst.commons.hosting.SetupReport
import com.vitorpamplona.amethyst.commons.hosting.addPersonalServerTo
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.hosting.hetzner.HetznerProvider
import com.vitorpamplona.amethyst.commons.hosting.lunanode.LunaNodeProvider
import com.vitorpamplona.amethyst.commons.hosting.personalServerHosting
import com.vitorpamplona.amethyst.commons.hosting.personalServerLists
import com.vitorpamplona.amethyst.commons.hosting.personalServerMaintenance
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.back
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.hosting_account_problem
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
import com.vitorpamplona.amethyst.commons.resources.hosting_copy_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_copy_dms
import com.vitorpamplona.amethyst.commons.resources.hosting_copy_posts
import com.vitorpamplona.amethyst.commons.resources.hosting_copy_private
import com.vitorpamplona.amethyst.commons.resources.hosting_copy_title
import com.vitorpamplona.amethyst.commons.resources.hosting_create
import com.vitorpamplona.amethyst.commons.resources.hosting_create_warning
import com.vitorpamplona.amethyst.commons.resources.hosting_creating_address
import com.vitorpamplona.amethyst.commons.resources.hosting_creating_machine
import com.vitorpamplona.amethyst.commons.resources.hosting_creating_server
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy_text
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy_title
import com.vitorpamplona.amethyst.commons.resources.hosting_disk_low
import com.vitorpamplona.amethyst.commons.resources.hosting_explainer
import com.vitorpamplona.amethyst.commons.resources.hosting_failed
import com.vitorpamplona.amethyst.commons.resources.hosting_failed_billed
import com.vitorpamplona.amethyst.commons.resources.hosting_forget
import com.vitorpamplona.amethyst.commons.resources.hosting_forget_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_image_missing
import com.vitorpamplona.amethyst.commons.resources.hosting_list_blossom
import com.vitorpamplona.amethyst.commons.resources.hosting_list_dm
import com.vitorpamplona.amethyst.commons.resources.hosting_list_home
import com.vitorpamplona.amethyst.commons.resources.hosting_list_inbox
import com.vitorpamplona.amethyst.commons.resources.hosting_list_private
import com.vitorpamplona.amethyst.commons.resources.hosting_lists_add
import com.vitorpamplona.amethyst.commons.resources.hosting_lists_adding
import com.vitorpamplona.amethyst.commons.resources.hosting_lists_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_lists_done
import com.vitorpamplona.amethyst.commons.resources.hosting_lists_title
import com.vitorpamplona.amethyst.commons.resources.hosting_no_secure_storage
import com.vitorpamplona.amethyst.commons.resources.hosting_open_site
import com.vitorpamplona.amethyst.commons.resources.hosting_pick_plan
import com.vitorpamplona.amethyst.commons.resources.hosting_pick_provider
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_price
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_specs
import com.vitorpamplona.amethyst.commons.resources.hosting_provider_digitalocean_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_provider_hetzner_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_provider_lunanode_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_region
import com.vitorpamplona.amethyst.commons.resources.hosting_running_at
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_failed_at
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_failed_unknown
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_log
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_certificate
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_firewall
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_images
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_packages
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_start
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_starting
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_step
import com.vitorpamplona.amethyst.commons.resources.hosting_sign_in_here
import com.vitorpamplona.amethyst.commons.resources.hosting_sign_in_here_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_signed_in_as
import com.vitorpamplona.amethyst.commons.resources.hosting_status
import com.vitorpamplona.amethyst.commons.resources.hosting_status_disk
import com.vitorpamplona.amethyst.commons.resources.hosting_status_disk_value
import com.vitorpamplona.amethyst.commons.resources.hosting_status_error
import com.vitorpamplona.amethyst.commons.resources.hosting_status_follows
import com.vitorpamplona.amethyst.commons.resources.hosting_status_no_trust
import com.vitorpamplona.amethyst.commons.resources.hosting_status_ranked
import com.vitorpamplona.amethyst.commons.resources.hosting_status_stored
import com.vitorpamplona.amethyst.commons.resources.hosting_status_version
import com.vitorpamplona.amethyst.commons.resources.hosting_step_account
import com.vitorpamplona.amethyst.commons.resources.hosting_step_account_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_step_account_lunanode_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_step_paste
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token_hetzner_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token_lunanode_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_title
import com.vitorpamplona.amethyst.commons.resources.hosting_token_label
import com.vitorpamplona.amethyst.commons.resources.hosting_token_stays
import com.vitorpamplona.amethyst.commons.resources.hosting_update
import com.vitorpamplona.amethyst.commons.resources.hosting_update_ready
import com.vitorpamplona.amethyst.commons.resources.hosting_update_rolled_back
import com.vitorpamplona.amethyst.commons.resources.hosting_updating
import com.vitorpamplona.amethyst.commons.resources.refresh
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsControlRow
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatFileSize
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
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
) {
    val services = LocalAppServices.current
    val account = accountViewModel.account
    val hosting = remember(account) { account.personalServerHosting(services) }
    val maintenance = remember(account) { account.personalServerMaintenance(services) }
    val step by hosting.step.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(hosting) { hosting.run() }

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.hosting_title), nav) },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .keyboardVerticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                text = stringRes(Res.string.hosting_explainer),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            if (!services.hostingSecrets.isAvailable) {
                Text(stringRes(Res.string.hosting_no_secure_storage), color = MaterialTheme.colorScheme.error)
                return@Column
            }

            when (val s = step) {
                Step.Loading -> {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                }

                is Step.PickProvider -> {
                    PickProvider(s.providers, onConnect = { hosting.startConnect() }) { scope.launch { hosting.pickProvider(it) } }
                }

                is Step.Connect -> {
                    Connect(s, onBack = { scope.launch { hosting.back() } }) { address -> scope.launch { hosting.connect(address) } }
                }

                is Step.SignIn -> {
                    SignIn(s, onBack = { scope.launch { hosting.back() } }) { token -> scope.launch { hosting.signIn(s.provider, token) } }
                }

                is Step.PickPlan -> {
                    PickPlan(s, onBack = { scope.launch { hosting.back() } }) { plan, region -> scope.launch { hosting.create(s.provider, plan, region) } }
                }

                is Step.Creating -> {
                    Creating(s)
                }

                is Step.Running -> {
                    val providerName = hosting.provider(s.deployment.providerId)?.name.orEmpty()
                    Running(
                        s,
                        providerName = providerName,
                        billingUrl = hosting.provider(s.deployment.providerId)?.billingUrl,
                        canUpdate = hosting.updateAvailable(s.status) != null,
                        onUpdate = { scope.launch { hosting.update() } },
                        onRefresh = { scope.launch { hosting.refreshStatus() } },
                        onDestroy = { scope.launch { hosting.destroy() } },
                        onForget = { scope.launch { hosting.forget() } },
                        onSignInHere = { hosting.signInHere() },
                        lists = { s.deployment.addresses?.let { UseYourServer(account, it, nav) } },
                        maintenanceSections = {
                            PersonalServerMaintenanceSections(maintenance, s.deployment, providerName, s.signedInHere, onResized = { scope.launch { hosting.load() } })
                        },
                    )
                }

                is Step.Failed -> {
                    Failed(s, onRetry = { scope.launch { s.deployment?.let { hosting.resume(it) } ?: hosting.back() } }, onDestroy = { scope.launch { hosting.destroy() } })
                }
            }
        }
    }
}

@Composable
private fun PickProvider(
    providers: List<HostingProvider>,
    onConnect: () -> Unit,
    onPick: (HostingProvider) -> Unit,
) {
    SettingsSection(Res.string.hosting_pick_provider) {
        providers.forEachIndexed { index, provider ->
            if (index > 0) SettingsDivider()
            SettingsControlRow(
                icon = MaterialSymbols.Dns,
                title = provider.name,
                description = stringRes(provider.description()),
                onClick = { onPick(provider) },
            ) {
                Icon(MaterialSymbols.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        SettingsDivider()
        SettingsControlRow(
            icon = MaterialSymbols.Link,
            title = stringRes(Res.string.hosting_connect_existing),
            description = stringRes(Res.string.hosting_connect_existing_desc),
            onClick = onConnect,
        ) {
            Icon(MaterialSymbols.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Connect(
    step: Step.Connect,
    onBack: () -> Unit,
    onConnect: (String) -> Unit,
) {
    var address by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringRes(Res.string.hosting_connect_existing), style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text(stringRes(Res.string.hosting_connect_address)) },
            singleLine = true,
            enabled = !step.checking,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringRes(Res.string.hosting_connect_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val error =
            when (step.error) {
                null -> null
                PersonalServerHosting.ConnectError.BAD_ADDRESS -> stringRes(Res.string.hosting_connect_bad_address)
                PersonalServerHosting.ConnectError.NOT_ANSWERING -> stringRes(Res.string.hosting_connect_not_answering, step.detail.orEmpty())
                PersonalServerHosting.ConnectError.NOT_OWNER -> stringRes(Res.string.hosting_connect_not_owner, step.detail.orEmpty())
            }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text(stringRes(Res.string.back)) }
            Button(onClick = { onConnect(address) }, enabled = address.isNotBlank() && !step.checking) {
                Text(stringRes(if (step.checking) Res.string.hosting_checking else Res.string.hosting_connect))
            }
        }
    }
}

@Composable
private fun SignIn(
    step: Step.SignIn,
    onBack: () -> Unit,
    onToken: (String) -> Unit,
) {
    val uri = LocalUriHandler.current
    var token by remember { mutableStateOf("") }
    val provider = step.provider

    val accountSteps = if (provider.id == LunaNodeProvider.ID) stringRes(Res.string.hosting_step_account_lunanode_desc) else stringRes(Res.string.hosting_step_account_desc, provider.name)
    GuideStep(stringRes(Res.string.hosting_step_account), accountSteps) { uri.openUri(provider.signUpUrl) }
    val tokenSteps =
        when (provider.id) {
            HetznerProvider.ID -> stringRes(Res.string.hosting_step_token_hetzner_desc)
            LunaNodeProvider.ID -> stringRes(Res.string.hosting_step_token_lunanode_desc)
            else -> stringRes(Res.string.hosting_step_token_desc, provider.name)
        }
    GuideStep(stringRes(Res.string.hosting_step_token), tokenSteps) { uri.openUri(provider.tokenUrl) }

    // LunaNode's key comes in two halves, its API ID and the key itself, kept as one token.
    val twoHalves = provider.id == LunaNodeProvider.ID
    var apiId by remember { mutableStateOf("") }
    val pasted = if (twoHalves) LunaNodeProvider.token(apiId, token) else token
    val ready = token.isNotBlank() && (!twoHalves || apiId.isNotBlank())

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringRes(Res.string.hosting_step_paste), style = MaterialTheme.typography.titleSmall)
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
            singleLine = true,
            visualTransformation = @Suppress("DEPRECATION") PasswordVisualTransformation(),
            enabled = !step.checking,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringRes(Res.string.hosting_token_stays), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        step.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text(stringRes(Res.string.back)) }
            Button(onClick = { onToken(pasted) }, enabled = ready && !step.checking) {
                Text(stringRes(if (step.checking) Res.string.hosting_checking else Res.string.hosting_continue))
            }
        }
    }
}

@Composable
private fun GuideStep(
    title: String,
    description: String,
    onOpen: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(description, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onOpen) {
            Icon(MaterialSymbols.AutoMirrored.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringRes(Res.string.hosting_open_site), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun PickPlan(
    step: Step.PickPlan,
    onBack: () -> Unit,
    onCreate: (HostingPlan, HostingRegion) -> Unit,
) {
    var plan by remember(step.plans) { mutableStateOf(step.plans.firstOrNull()) }
    var region by remember(plan) { mutableStateOf(plan?.regions?.firstOrNull()) }

    Text(stringRes(Res.string.hosting_signed_in_as, step.account.label), style = MaterialTheme.typography.bodyMedium)
    step.account.problem?.let { Text(stringRes(Res.string.hosting_account_problem, it), color = MaterialTheme.colorScheme.error) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringRes(Res.string.hosting_pick_plan), style = MaterialTheme.typography.titleSmall)
        step.plans.take(MAX_PLANS).forEach { p ->
            FilterChip(
                selected = p == plan,
                onClick = { plan = p },
                label = {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(stringRes(Res.string.hosting_plan_price, formatPrice(p.monthlyPriceCents, p.currency)), style = MaterialTheme.typography.titleSmall)
                        Text(stringRes(Res.string.hosting_plan_specs, formatFileSize(p.memoryMb * MIB), formatFileSize(p.diskGb * GIB)), style = MaterialTheme.typography.bodySmall)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    plan?.let { p ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringRes(Res.string.hosting_region), style = MaterialTheme.typography.titleSmall)
            p.regions.forEach { r ->
                FilterChip(selected = r == region, onClick = { region = r }, label = { Text(r.name) })
            }
        }
        Text(stringRes(Res.string.hosting_create_warning, step.provider.name, formatPrice(p.monthlyPriceCents, p.currency)), style = MaterialTheme.typography.bodySmall)
    }
    step.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    step.missingImage?.let { Text(stringRes(Res.string.hosting_image_missing, it), color = MaterialTheme.colorScheme.error) }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onBack) { Text(stringRes(Res.string.back)) }
        Button(
            onClick = { onCreate(plan ?: return@Button, region ?: return@Button) },
            enabled = plan != null && region != null && step.account.canCreate,
        ) { Text(stringRes(Res.string.hosting_create)) }
    }
}

@Composable
private fun Creating(step: Step.Creating) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(32.dp))
        Text(
            stringRes(if (step.phase == PersonalServerHosting.Phase.MACHINE) Res.string.hosting_creating_machine else Res.string.hosting_creating_server),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    step.deployment.host?.let { host ->
        SelectionContainer { Text(stringRes(Res.string.hosting_creating_address, host), style = MaterialTheme.typography.bodyMedium) }
    }
    step.setup?.stage?.let { Text(stringRes(Res.string.hosting_setup_step, stringRes(stageLabel(it))), style = MaterialTheme.typography.bodyMedium) }
}

private fun stageLabel(stage: SetupReport.Stage): StringResource =
    when (stage) {
        SetupReport.Stage.START -> Res.string.hosting_setup_stage_start
        SetupReport.Stage.PACKAGES -> Res.string.hosting_setup_stage_packages
        SetupReport.Stage.FIREWALL -> Res.string.hosting_setup_stage_firewall
        SetupReport.Stage.IMAGES -> Res.string.hosting_setup_stage_images
        SetupReport.Stage.STARTING -> Res.string.hosting_setup_stage_starting
        SetupReport.Stage.CERTIFICATE -> Res.string.hosting_setup_stage_certificate
    }

@Composable
private fun Running(
    step: Step.Running,
    providerName: String,
    billingUrl: String?,
    canUpdate: Boolean,
    onUpdate: () -> Unit,
    onRefresh: () -> Unit,
    onDestroy: () -> Unit,
    onForget: () -> Unit,
    onSignInHere: () -> Unit,
    lists: @Composable () -> Unit,
    maintenanceSections: @Composable () -> Unit,
) {
    val addresses = step.deployment.addresses ?: return
    val uri = LocalUriHandler.current
    var confirm by remember { mutableStateOf(false) }

    Text(stringRes(Res.string.hosting_running_at, addresses.host), style = MaterialTheme.typography.titleMedium)

    SettingsSection(Res.string.hosting_addresses) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Fact(stringRes(Res.string.hosting_address_inbox), addresses.inbox.url)
                    Fact(stringRes(Res.string.hosting_address_dm), addresses.dm.url)
                    Fact(stringRes(Res.string.hosting_address_private), addresses.private.url)
                    Fact(stringRes(Res.string.hosting_address_files), addresses.blossom)
                }
            }
        }
    }

    lists()

    SettingsSection(Res.string.hosting_status) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val status = step.status
            step.error?.let { Text(stringRes(Res.string.hosting_status_error, it), color = MaterialTheme.colorScheme.error) }
            if (status != null) {
                if (status.diskLow) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(MaterialSymbols.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text(stringRes(Res.string.hosting_disk_low), color = MaterialTheme.colorScheme.error)
                    }
                }
                status.version?.let { Fact(stringRes(Res.string.hosting_status_version), it) }
                val update = status.update
                val last = update?.result
                if (last != null && !last.succeeded && update.current != last.digest) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(MaterialSymbols.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text(stringRes(Res.string.hosting_update_rolled_back, last.reason.orEmpty()), color = MaterialTheme.colorScheme.error)
                    }
                }
                val free = status.diskFree
                val total = status.diskTotal
                if (free != null && total != null) {
                    Fact(stringRes(Res.string.hosting_status_disk), stringRes(Res.string.hosting_status_disk_value, formatFileSize(free), formatFileSize(total)))
                }
                Fact(stringRes(Res.string.hosting_status_stored), formatFileSize(status.storeBytes.values.sum() + (status.blobBytes ?: 0)))
                status.follows?.let { Fact(stringRes(Res.string.hosting_status_follows), it.toString()) }
                val network = status.network
                if (network != null) {
                    Fact(stringRes(Res.string.hosting_status_ranked), network.toString())
                } else {
                    Text(stringRes(Res.string.hosting_status_no_trust), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (step.updating) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    Text(stringRes(Res.string.hosting_updating), style = MaterialTheme.typography.bodyMedium)
                }
            } else if (canUpdate) {
                Text(stringRes(Res.string.hosting_update_ready), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onUpdate) { Text(stringRes(Res.string.hosting_update)) }
            }
            OutlinedButton(onClick = onRefresh) {
                Icon(MaterialSymbols.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringRes(Res.string.refresh), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }

    maintenanceSections()

    if (!step.deployment.isManaged) {
        Text(stringRes(Res.string.hosting_forget_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onForget) { Text(stringRes(Res.string.hosting_forget)) }
        return
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (billingUrl != null) {
            OutlinedButton(onClick = { uri.openUri(billingUrl) }) {
                Icon(MaterialSymbols.Payment, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringRes(Res.string.hosting_billing), modifier = Modifier.padding(start = 8.dp))
            }
        }
        if (step.signedInHere) {
            TextButton(onClick = { confirm = true }) {
                Text(stringRes(Res.string.hosting_destroy), color = MaterialTheme.colorScheme.error)
            }
        } else {
            TextButton(onClick = onSignInHere) { Text(stringRes(Res.string.hosting_sign_in_here, providerName)) }
        }
    }
    if (!step.signedInHere) {
        Text(stringRes(Res.string.hosting_sign_in_here_desc, providerName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (confirm) {
        DestroyDialog(onDismiss = { confirm = false }) {
            confirm = false
            onDestroy()
        }
    }
}

/**
 * Setup step 5: adds the server to the lists the user picks, keeping every relay already there,
 * then offers to copy the history the other relays hold (the Relay Move tool, in "copy missing" mode).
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
    var picked by remember(state.missing) { mutableStateOf(state.missing) }
    var adding by remember { mutableStateOf(false) }

    SettingsSection(Res.string.hosting_lists_title) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringRes(Res.string.hosting_lists_desc), style = MaterialTheme.typography.bodyMedium)
            PersonalServerList.entries.forEach { list ->
                val present = list in state.present
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = present || list in picked,
                        onCheckedChange = { on -> picked = if (on) picked + list else picked - list },
                        enabled = !present && !adding,
                    )
                    Text(stringRes(list.label()), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (state.missing.isEmpty()) {
                Text(stringRes(Res.string.hosting_lists_done), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Button(
                    onClick = {
                        adding = true
                        scope.launch {
                            try {
                                account.addPersonalServerTo(addresses, picked)
                            } finally {
                                adding = false
                            }
                        }
                    },
                    enabled = picked.isNotEmpty() && !adding,
                ) { Text(stringRes(if (adding) Res.string.hosting_lists_adding else Res.string.hosting_lists_add)) }
            }
        }
    }

    val copies =
        listOfNotNull(
            if (PersonalServerList.HOME in state.present || PersonalServerList.INBOX in state.present) {
                Triple(Res.string.hosting_copy_posts, addresses.inbox, listOf(RelayRole.OUTBOX, RelayRole.INBOX).filter { role -> state.present.any { role in it.roles } })
            } else {
                null
            },
            if (PersonalServerList.DM in state.present) Triple(Res.string.hosting_copy_dms, addresses.dm, PersonalServerList.DM.roles) else null,
            if (PersonalServerList.PRIVATE in state.present) Triple(Res.string.hosting_copy_private, addresses.private, PersonalServerList.PRIVATE.roles) else null,
        )
    if (copies.isNotEmpty()) {
        SettingsSection(Res.string.hosting_copy_title) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringRes(Res.string.hosting_copy_desc), style = MaterialTheme.typography.bodyMedium)
                copies.forEach { (label, relay, roles) ->
                    OutlinedButton(onClick = { nav.nav(Route.RelayMove(to = relay.url, from = null, roles = roles)) }) {
                        Text(stringRes(label))
                    }
                }
            }
        }
    }
}

private fun HostingProvider.description(): StringResource =
    when (id) {
        HetznerProvider.ID -> Res.string.hosting_provider_hetzner_desc
        LunaNodeProvider.ID -> Res.string.hosting_provider_lunanode_desc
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

@Composable
private fun Failed(
    step: Step.Failed,
    onRetry: () -> Unit,
    onDestroy: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    val setup = step.setup
    if (setup != null) {
        val stage = setup.stage
        Text(
            if (stage != null) stringRes(Res.string.hosting_setup_failed_at, stringRes(stageLabel(stage))) else stringRes(Res.string.hosting_setup_failed_unknown),
            color = MaterialTheme.colorScheme.error,
        )
        step.deployment?.host?.let { host ->
            SelectionContainer { Text(stringRes(Res.string.hosting_creating_address, host), style = MaterialTheme.typography.bodyMedium) }
        }
        SelectionContainer { LogBlock(Res.string.hosting_setup_log, setup.log) }
    } else {
        Text(stringRes(Res.string.hosting_failed, step.message), color = MaterialTheme.colorScheme.error)
    }
    if (step.deployment != null) Text(stringRes(Res.string.hosting_failed_billed), style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onRetry) { Text(stringRes(Res.string.hosting_continue)) }
        if (step.deployment != null) {
            TextButton(onClick = { confirm = true }) { Text(stringRes(Res.string.hosting_destroy), color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirm) {
        DestroyDialog(onDismiss = { confirm = false }) {
            confirm = false
            onDestroy()
        }
    }
}

@Composable
private fun DestroyDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.hosting_destroy_title)) },
        text = { Text(stringRes(Res.string.hosting_destroy_text)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringRes(Res.string.hosting_destroy), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

@Composable
private fun Fact(
    label: String,
    value: String,
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private const val MAX_PLANS = 4
private const val MIB = 1024L * 1024
private const val GIB = 1024L * MIB
