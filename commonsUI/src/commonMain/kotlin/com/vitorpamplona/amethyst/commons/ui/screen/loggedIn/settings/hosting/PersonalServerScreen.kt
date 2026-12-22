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
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting.Step
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerSettings
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerStatus
import com.vitorpamplona.amethyst.commons.hosting.digitalocean.DigitalOceanProvider
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.back
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.hosting_account_problem
import com.vitorpamplona.amethyst.commons.resources.hosting_address_dm
import com.vitorpamplona.amethyst.commons.resources.hosting_address_files
import com.vitorpamplona.amethyst.commons.resources.hosting_address_inbox
import com.vitorpamplona.amethyst.commons.resources.hosting_address_private
import com.vitorpamplona.amethyst.commons.resources.hosting_addresses
import com.vitorpamplona.amethyst.commons.resources.hosting_billing
import com.vitorpamplona.amethyst.commons.resources.hosting_checking
import com.vitorpamplona.amethyst.commons.resources.hosting_continue
import com.vitorpamplona.amethyst.commons.resources.hosting_create
import com.vitorpamplona.amethyst.commons.resources.hosting_create_warning
import com.vitorpamplona.amethyst.commons.resources.hosting_creating_machine
import com.vitorpamplona.amethyst.commons.resources.hosting_creating_server
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy_text
import com.vitorpamplona.amethyst.commons.resources.hosting_destroy_title
import com.vitorpamplona.amethyst.commons.resources.hosting_disk_low
import com.vitorpamplona.amethyst.commons.resources.hosting_explainer
import com.vitorpamplona.amethyst.commons.resources.hosting_failed
import com.vitorpamplona.amethyst.commons.resources.hosting_failed_billed
import com.vitorpamplona.amethyst.commons.resources.hosting_no_secure_storage
import com.vitorpamplona.amethyst.commons.resources.hosting_open_site
import com.vitorpamplona.amethyst.commons.resources.hosting_pick_plan
import com.vitorpamplona.amethyst.commons.resources.hosting_pick_provider
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_price
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_specs
import com.vitorpamplona.amethyst.commons.resources.hosting_provider_digitalocean_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_region
import com.vitorpamplona.amethyst.commons.resources.hosting_running_at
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
import com.vitorpamplona.amethyst.commons.resources.hosting_step_paste
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token
import com.vitorpamplona.amethyst.commons.resources.hosting_step_token_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_title
import com.vitorpamplona.amethyst.commons.resources.hosting_token_label
import com.vitorpamplona.amethyst.commons.resources.hosting_token_stays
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
    val hosting =
        remember(account) {
            val providers: List<HostingProvider> = listOf(DigitalOceanProvider(services.hostingHttp))
            PersonalServerHosting(
                owner = account.signer.pubKey,
                providers = providers,
                secrets = services.hostingSecrets,
                http = services.hostingHttp,
                settings = {
                    val provider = account.trustProvider()
                    PersonalServerSettings(
                        owner = account.signer.pubKey,
                        trustProvider = provider?.pubkey,
                        trustRelay = provider?.relayUrl?.url,
                        minRank =
                            account.settings.syncedSettings.security.minTrustScore.value
                                .coerceIn(0, 100),
                    )
                },
                fetchStatus = { addresses -> PersonalServerStatus.fetch(services.nip86Executor, addresses.inbox, account.signer) },
            )
        }
    val step by hosting.step.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(hosting) { hosting.load() }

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
                    PickProvider(s.providers) { hosting.pickProvider(it) }
                }

                is Step.SignIn -> {
                    SignIn(s, onBack = { hosting.back() }) { token -> scope.launch { hosting.signIn(s.provider, token) } }
                }

                is Step.PickPlan -> {
                    PickPlan(s, onBack = { hosting.back() }) { plan, region -> scope.launch { hosting.create(s.provider, plan, region) } }
                }

                is Step.Creating -> {
                    Creating(s)
                }

                is Step.Running -> {
                    Running(s, billingUrl = hosting.provider(s.deployment.providerId)?.billingUrl, onRefresh = { scope.launch { hosting.refreshStatus() } }, onDestroy = { scope.launch { hosting.destroy() } })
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
    onPick: (HostingProvider) -> Unit,
) {
    SettingsSection(Res.string.hosting_pick_provider) {
        providers.forEachIndexed { index, provider ->
            if (index > 0) SettingsDivider()
            SettingsControlRow(
                icon = MaterialSymbols.Dns,
                title = provider.name,
                description = stringRes(Res.string.hosting_provider_digitalocean_desc),
                onClick = { onPick(provider) },
            ) {
                Icon(MaterialSymbols.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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

    GuideStep(stringRes(Res.string.hosting_step_account), stringRes(Res.string.hosting_step_account_desc, provider.name)) { uri.openUri(provider.signUpUrl) }
    GuideStep(stringRes(Res.string.hosting_step_token), stringRes(Res.string.hosting_step_token_desc, provider.name)) { uri.openUri(provider.tokenUrl) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringRes(Res.string.hosting_step_paste), style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            label = { Text(stringRes(Res.string.hosting_token_label)) },
            singleLine = true,
            visualTransformation = @Suppress("DEPRECATION") PasswordVisualTransformation(),
            enabled = !step.checking,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringRes(Res.string.hosting_token_stays), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        step.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text(stringRes(Res.string.back)) }
            Button(onClick = { onToken(token) }, enabled = token.isNotBlank() && !step.checking) {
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
}

@Composable
private fun Running(
    step: Step.Running,
    billingUrl: String?,
    onRefresh: () -> Unit,
    onDestroy: () -> Unit,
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
            OutlinedButton(onClick = onRefresh) {
                Icon(MaterialSymbols.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringRes(Res.string.refresh), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (billingUrl != null) {
            OutlinedButton(onClick = { uri.openUri(billingUrl) }) {
                Icon(MaterialSymbols.Payment, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringRes(Res.string.hosting_billing), modifier = Modifier.padding(start = 8.dp))
            }
        }
        TextButton(onClick = { confirm = true }) {
            Text(stringRes(Res.string.hosting_destroy), color = MaterialTheme.colorScheme.error)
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
private fun Failed(
    step: Step.Failed,
    onRetry: () -> Unit,
    onDestroy: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    Text(stringRes(Res.string.hosting_failed, step.message), color = MaterialTheme.colorScheme.error)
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
