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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.nip86

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.nip86.RelayManagementViewModel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.copy_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.relay_management_cancel
import com.vitorpamplona.amethyst.commons.resources.relay_management_claims
import com.vitorpamplona.amethyst.commons.resources.relay_management_confirm
import com.vitorpamplona.amethyst.commons.resources.relay_management_new_claim
import com.vitorpamplona.amethyst.commons.resources.relay_management_no_claims
import com.vitorpamplona.amethyst.commons.resources.relay_management_remove
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Method
import kotlinx.coroutines.launch

/** NIP-86 claims: the invite codes a NIP-43 join request presents to become a member. */
@Composable
internal fun RelayClaimsTab(
    viewModel: RelayManagementViewModel,
    supportedMethods: List<String>,
) {
    val claims by viewModel.claims.collectAsState()
    var creating by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            SectionHeaderWithAdd(
                stringRes(Res.string.relay_management_claims),
                showAdd = supportedMethods.contains(Nip86Method.CREATE_CLAIM),
                onAdd = { creating = true },
            )
        }

        if (claims.isEmpty()) {
            item { EmptyListMessage(stringRes(Res.string.relay_management_no_claims)) }
        } else {
            items(claims, key = { it }) { claim ->
                ClaimCard(
                    claim = claim,
                    onRemove = { viewModel.deleteClaim(claim) }.takeIf { supportedMethods.contains(Nip86Method.DELETE_CLAIM) },
                )
            }
        }
    }

    if (creating) {
        NewClaimDialog(
            onConfirm = {
                viewModel.createClaim(it)
                creating = false
            },
            onDismiss = { creating = false },
        )
    }
}

@Composable
private fun ClaimCard(
    claim: String,
    onRemove: (() -> Unit)?,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                claim,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { scope.launch { clipboard.setText(claim) } }) {
                Icon(
                    MaterialSymbols.ContentCopy,
                    contentDescription = stringRes(Res.string.copy_to_clipboard),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            onRemove?.let {
                IconButton(onClick = it) {
                    Icon(
                        MaterialSymbols.Close,
                        contentDescription = stringRes(Res.string.relay_management_remove),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun NewClaimDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var claim by remember { mutableStateOf(RandomInstance.randomChars(12)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(stringRes(Res.string.relay_management_new_claim)) },
        text = {
            // Prefilled with a random code; the refresh button rolls a new one.
            FormTextField(
                value = claim,
                onValueChange = { claim = it },
                leadingIcon = MaterialSymbols.Key,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
                trailingIcon = {
                    IconButton(onClick = { claim = RandomInstance.randomChars(12) }) {
                        Icon(MaterialSymbols.Refresh, contentDescription = stringRes(Res.string.relay_management_new_claim), modifier = Modifier.size(20.dp))
                    }
                },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(claim.trim()) },
                enabled = claim.isNotBlank(),
            ) {
                Text(stringRes(Res.string.relay_management_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.relay_management_cancel))
            }
        },
    )
}
