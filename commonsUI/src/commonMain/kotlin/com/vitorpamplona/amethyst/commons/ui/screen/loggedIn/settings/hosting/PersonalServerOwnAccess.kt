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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting.DomainCheck
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerStatus
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.copied_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.hosting_access_title
import com.vitorpamplona.amethyst.commons.resources.hosting_domain
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_active
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_check
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_checking
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_invalid
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_label
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_not_yet
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_old_setup
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_record
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_remove
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_text
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_use
import com.vitorpamplona.amethyst.commons.resources.hosting_domain_waiting
import com.vitorpamplona.amethyst.commons.resources.hosting_guide
import com.vitorpamplona.amethyst.commons.resources.hosting_guide_copy
import com.vitorpamplona.amethyst.commons.resources.hosting_guide_desc
import com.vitorpamplona.amethyst.commons.resources.hosting_guide_text
import com.vitorpamplona.amethyst.commons.resources.hosting_maintenance_error
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.coroutines.launch

/**
 * What keeps the server the owner's without the app: their own domain, which survives a move and
 * outlives Amethyst, and the guide ([com.vitorpamplona.amethyst.commons.hosting.PersonalServerGuide])
 * that tells them, or an AI assistant they trust, how to run it by hand.
 */
@Composable
internal fun OwnAccessSection(
    deployment: Deployment,
    status: PersonalServerStatus?,
    check: DomainCheck?,
    /** The guide's text, built when it opens. */
    guide: () -> String,
    onSetDomain: (String) -> Unit,
    onCheckDomain: () -> Unit,
    onRemoveDomain: () -> Unit,
    onDismissCheck: () -> Unit,
) {
    var dialog by remember { mutableStateOf<OwnAccessDialog?>(null) }
    // A name the server holds that the app doesn't use yet: set here earlier, or on another device.
    val pending = check?.domain?.takeIf { check.state != DomainCheck.State.INVALID } ?: status?.domain?.takeIf { it != deployment.domain }

    SettingsSection(Res.string.hosting_access_title) {
        HostingRow(
            MaterialSymbols.Language,
            stringRes(Res.string.hosting_domain),
            deployment.domain ?: pending?.let { stringRes(Res.string.hosting_domain_waiting, it) } ?: stringRes(Res.string.hosting_domain_desc),
            onClick = { dialog = OwnAccessDialog.DOMAIN },
        ) { if (check?.state == DomainCheck.State.WAITING || check?.state == DomainCheck.State.SWITCHING) SmallSpinner() else Chevron() }
        SettingsDivider()
        HostingRow(
            MaterialSymbols.MenuBook,
            stringRes(Res.string.hosting_guide),
            stringRes(Res.string.hosting_guide_desc),
            onClick = { dialog = OwnAccessDialog.GUIDE },
        ) { Chevron() }
    }

    when (dialog) {
        OwnAccessDialog.DOMAIN -> {
            DomainDialog(deployment, status, check, pending, onSetDomain, onCheckDomain, onRemoveDomain) {
                dialog = null
                if (check?.state == DomainCheck.State.INVALID || check?.state == DomainCheck.State.FAILED) onDismissCheck()
            }
        }

        OwnAccessDialog.GUIDE -> {
            GuideDialog(remember { guide() }) { dialog = null }
        }

        null -> {}
    }
}

private enum class OwnAccessDialog { DOMAIN, GUIDE }

@Composable
private fun DomainDialog(
    deployment: Deployment,
    status: PersonalServerStatus?,
    check: DomainCheck?,
    pending: String?,
    onSetDomain: (String) -> Unit,
    onCheckDomain: () -> Unit,
    onRemoveDomain: () -> Unit,
    onDismiss: () -> Unit,
) {
    val active = deployment.domain
    val busy = check?.state == DomainCheck.State.SAVING || check?.state == DomainCheck.State.WAITING || check?.state == DomainCheck.State.SWITCHING
    var text by remember { mutableStateOf(check?.takeIf { it.state == DomainCheck.State.INVALID }?.domain.orEmpty()) }
    val ready = status?.domainReady == true

    HostingDialog(
        stringRes(Res.string.hosting_domain),
        onDismiss = onDismiss,
        action =
            when {
                active != null -> {
                    { TextButton(onClick = onRemoveDomain, enabled = !busy) { Text(stringRes(Res.string.hosting_domain_remove), color = MaterialTheme.colorScheme.error) } }
                }

                pending != null -> {
                    {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = onRemoveDomain, enabled = !busy) { Text(stringRes(Res.string.hosting_domain_remove)) }
                            Button(onClick = onCheckDomain, enabled = !busy) { Text(stringRes(Res.string.hosting_domain_check)) }
                        }
                    }
                }

                ready -> {
                    { Button(onClick = { onSetDomain(text) }, enabled = !busy && text.isNotBlank()) { Text(stringRes(Res.string.hosting_domain_use)) } }
                }

                else -> {
                    null
                }
            },
    ) {
        DomainContent(deployment, ready, check, pending, text) { text = it }
    }
}

/** The domain dialog's body: in use, waiting for its record, or asking for one. */
@Composable
internal fun DomainContent(
    deployment: Deployment,
    ready: Boolean,
    check: DomainCheck?,
    pending: String?,
    text: String,
    onText: (String) -> Unit,
) {
    val active = deployment.domain
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            active != null -> {
                Text(stringRes(Res.string.hosting_domain_active, active), style = MaterialTheme.typography.bodyMedium)
                DnsRecord(active, deployment.host.orEmpty())
            }

            pending != null -> {
                Text(stringRes(Res.string.hosting_domain_record), style = MaterialTheme.typography.bodyMedium)
                DnsRecord(pending, deployment.host.orEmpty())
                when (check?.state) {
                    DomainCheck.State.SAVING, DomainCheck.State.WAITING, DomainCheck.State.SWITCHING -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SmallSpinner()
                            Text(stringRes(Res.string.hosting_domain_checking, pending), style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    DomainCheck.State.FAILED -> {
                        HostingBanner(stringRes(Res.string.hosting_maintenance_error, check.detail.orEmpty()), BannerTone.ERROR)
                    }

                    else -> {
                        HostingBanner(stringRes(Res.string.hosting_domain_not_yet, pending), BannerTone.INFO)
                    }
                }
            }

            !ready -> {
                HostingBanner(stringRes(Res.string.hosting_domain_old_setup), BannerTone.INFO)
            }

            else -> {
                Text(stringRes(Res.string.hosting_domain_text), style = MaterialTheme.typography.bodyMedium)
                val invalid = check?.state == DomainCheck.State.INVALID && check.domain == text.trim()
                OutlinedTextField(
                    value = text,
                    onValueChange = onText,
                    label = { Text(stringRes(Res.string.hosting_domain_label)) },
                    placeholder = { Text("relay.example.com") },
                    isError = invalid,
                    supportingText = if (invalid) ({ Text(stringRes(Res.string.hosting_domain_invalid)) }) else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                check?.takeIf { it.state == DomainCheck.State.FAILED }?.let {
                    HostingBanner(stringRes(Res.string.hosting_maintenance_error, it.detail.orEmpty()), BannerTone.ERROR)
                }
            }
        }
    }
}

/** The A record to create, as the DNS provider's form asks for it: type, name, value. */
@Composable
private fun DnsRecord(
    domain: String,
    ip: String,
) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        SelectionContainer {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                listOf("A", domain, ip).forEach {
                    Text(it, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun GuideDialog(
    guide: String,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    HostingDialog(
        stringRes(Res.string.hosting_guide),
        onDismiss = onDismiss,
        action = {
            Button(onClick = {
                scope.launch {
                    clipboard.setText(guide)
                    copied = true
                }
            }) {
                Icon(MaterialSymbols.ContentCopy, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(stringRes(if (copied) Res.string.copied_to_clipboard else Res.string.hosting_guide_copy))
            }
        },
    ) {
        GuideContent(guide)
    }
}

/** The guide dialog's body: what it is for, and the text itself, selectable. */
@Composable
internal fun GuideContent(guide: String) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringRes(Res.string.hosting_guide_text), style = MaterialTheme.typography.bodyMedium)
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
            SelectionContainer {
                Text(
                    guide,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(12.dp),
                )
            }
        }
    }
}
