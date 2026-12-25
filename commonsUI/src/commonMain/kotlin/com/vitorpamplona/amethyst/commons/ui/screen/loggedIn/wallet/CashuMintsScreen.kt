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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.hashtags.Cashu
import com.vitorpamplona.amethyst.commons.hashtags.CustomHashTagIcons
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip60Cashu.CashuMintDirectoryEntry
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.back
import com.vitorpamplona.amethyst.commons.resources.cashu_add_mint
import com.vitorpamplona.amethyst.commons.resources.cashu_mint_matches_header
import com.vitorpamplona.amethyst.commons.resources.cashu_mint_popular_header
import com.vitorpamplona.amethyst.commons.resources.cashu_mint_reachable
import com.vitorpamplona.amethyst.commons.resources.cashu_mint_reachable_named
import com.vitorpamplona.amethyst.commons.resources.cashu_mint_unreachable
import com.vitorpamplona.amethyst.commons.resources.cashu_mint_url
import com.vitorpamplona.amethyst.commons.resources.cashu_mints
import com.vitorpamplona.amethyst.commons.resources.cashu_remove_mint
import com.vitorpamplona.amethyst.commons.resources.cashu_verify
import com.vitorpamplona.amethyst.commons.resources.cashu_wallet_autosaves
import com.vitorpamplona.amethyst.commons.resources.cashu_wallet_saving
import com.vitorpamplona.amethyst.commons.resources.wallet_add_cashu_title
import com.vitorpamplona.amethyst.commons.resources.wallet_edit_cashu_title
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.wallet.CashuWalletCreateState
import com.vitorpamplona.amethyst.commons.wallet.CashuWalletViewModel
import com.vitorpamplona.amethyst.commons.wallet.MintPingState

/**
 * Manages the mints a Cashu wallet uses (and creates the wallet on the first
 * mint added). Reached only from Cashu Wallet Settings → "My mints" once a
 * wallet exists; first-time setup comes in via the find-or-create wizard. Not
 * an "add wallet" entry point — discovery/creation lives in the wizard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashuMintsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: CashuWalletViewModel = rememberViewModel { CashuWalletViewModel() }
    // Synchronous init so state-flow getters don't hit a null `account` on
    // the first composition pass. init() is idempotent — just sets refs.
    viewModel.init(accountViewModel)

    val existingWallet by viewModel.walletEvent.collectAsState()
    val existingMints by viewModel.mints.collectAsState()
    val isEditMode = existingWallet != null

    val mints = remember { mutableStateListOf<String>() }
    var mintInput by remember { mutableStateOf("") }

    // Kick the one-shot backfill so the mint-URL autocomplete has
    // suggestions on first open instead of waiting for the next relay
    // round-trip. Cheap (one sweep over the existing cache); idempotent.
    LaunchedEffect(Unit) { LocalCache.ensureMintDirectoryBackfilled() }
    val createState by viewModel.createState.collectAsState()

    // Pre-fill the mints list with the existing wallet's mints whenever we
    // enter edit mode (or the existing mints update). Without this, hitting
    // the Edit button silently wipes the user's mint list because the local
    // `mints` state holder starts empty.
    //
    // Mutates `mints` directly rather than going through `publishMints` so the
    // pre-fill never re-publishes the wallet — only genuine user add/remove
    // actions do.
    LaunchedEffect(existingMints) {
        if (existingMints.isNotEmpty()) {
            val current = mints.toSet()
            existingMints.forEach { if (it !in current) mints.add(it) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringRes(
                            if (isEditMode) Res.string.wallet_edit_cashu_title else Res.string.wallet_add_cashu_title,
                        ),
                    )
                },
                navigationIcon = {
                    if (nav.canPop()) {
                        IconButton(onClick = { nav.popBack() }) {
                            Icon(
                                symbol = MaterialSymbols.AutoMirrored.ArrowBack,
                                contentDescription = stringRes(Res.string.back),
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        FormScreenColumn(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePaddingSafe(),
        ) {
            val verifications by viewModel.mintVerifications.collectAsState()
            val pingState by viewModel.mintPingState.collectAsState()

            val addTypedMint = {
                val trimmed = mintInput.trim().trimEnd('/')
                if (trimmed.isNotEmpty() && trimmed !in mints) {
                    mints.add(trimmed)
                    mintInput = ""
                    viewModel.resetMintPing()
                    viewModel.publishMints(mints.toList())
                }
            }

            // No Save button: the wallet's kind:17375 + kind:10019 are
            // published the moment the first mint is added and re-published on
            // every later add/remove (see CashuWalletViewModel.publishMints).
            // The subtitle tells the user the screen auto-saves and that the
            // nutzap key is generated for them — the old explicit key picker is
            // gone; advanced key rotation lives in the settings Danger Zone.
            FormSection(
                title = stringRes(Res.string.cashu_mints),
                subtitle = stringRes(Res.string.cashu_wallet_autosaves),
            ) {
                if (mints.isNotEmpty()) {
                    FormCard {
                        mints.forEachIndexed { index, mint ->
                            if (index > 0) FormDivider(FormDividerIconIndent)
                            MintListRow(
                                mint = mint,
                                verifyState = verifications[mint.trim().trimEnd('/')],
                                onVerify = { viewModel.verifyMint(mint) },
                                onRemove = {
                                    mints.removeAt(index)
                                    viewModel.publishMints(mints.toList())
                                },
                            )
                        }
                    }
                }

                val pingHelper =
                    when (val ps = pingState) {
                        is MintPingState.Ok -> {
                            if (ps.name.isNullOrBlank()) {
                                stringRes(Res.string.cashu_mint_reachable)
                            } else {
                                stringRes(Res.string.cashu_mint_reachable_named, ps.name)
                            }
                        }

                        is MintPingState.Failed -> {
                            stringRes(Res.string.cashu_mint_unreachable, ps.message)
                        }

                        else -> {
                            null
                        }
                    }

                LabeledField(
                    label = Res.string.cashu_mint_url,
                    helper = pingHelper,
                    isError = pingState is MintPingState.Failed,
                ) {
                    FormTextField(
                        value = mintInput,
                        onValueChange = {
                            mintInput = it
                            viewModel.resetMintPing()
                        },
                        placeholder = "https://mint.example.com",
                        leadingIcon = MaterialSymbols.Link,
                        isError = pingState is MintPingState.Failed,
                        keyboardOptions =
                            KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Done,
                            ),
                        keyboardActions = KeyboardActions(onDone = { addTypedMint() }),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.pingMint(mintInput.trim().trimEnd('/')) },
                        enabled = mintInput.isNotBlank() && pingState !is MintPingState.Pinging,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (pingState is MintPingState.Pinging) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringRes(Res.string.cashu_verify))
                        }
                    }
                    Button(
                        onClick = addTypedMint,
                        enabled = mintInput.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(MaterialSymbols.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringRes(Res.string.cashu_add_mint))
                    }
                }

                if (createState is CashuWalletCreateState.Saving) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringRes(Res.string.cashu_wallet_saving),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                val err = (createState as? CashuWalletCreateState.Error)?.message
                if (err != null) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            // Live mint directory subscription drives the rich
            // suggestion rows below — open while this screen is on,
            // closed via DisposableEffect when the user backs out so we
            // don't keep relay subscriptions alive after the screen is
            // dismissed.
            DisposableEffect(Unit) {
                viewModel.openMintDirectory()
                onDispose { viewModel.closeMintDirectory() }
            }
            val directoryEntries by viewModel.directory.entries.collectAsState()

            // Empty input → "Popular mints" (the same ranked list the
            // old Browse sheet showed). Typed input → "Matching mints"
            // filtered case-insensitively. Either way we exclude what
            // the user already added so the list isn't padded with
            // disabled rows.
            val suggestions by remember(directoryEntries, mints) {
                derivedStateOf {
                    val typed = mintInput.trim().trimEnd('/').lowercase()
                    val alreadyAdded = mints.map { it.lowercase().trimEnd('/') }.toSet()
                    viewModel.directory
                        .search(typed, limit = 6)
                        .filter { it.url.lowercase().trimEnd('/') !in alreadyAdded }
                }
            }
            if (suggestions.isNotEmpty()) {
                FormSection(
                    title =
                        stringRes(
                            if (mintInput.isBlank()) {
                                Res.string.cashu_mint_popular_header
                            } else {
                                Res.string.cashu_mint_matches_header
                            },
                        ),
                ) {
                    MintSuggestionList(
                        suggestions = suggestions,
                        accountViewModel = accountViewModel,
                        nav = nav,
                        verifications = verifications,
                        onVerify = { url -> viewModel.verifyMint(url) },
                        onAdd = { entry ->
                            val trimmed = entry.url.trim().trimEnd('/')
                            if (trimmed.isNotEmpty() && trimmed !in mints) {
                                mints.add(trimmed)
                                viewModel.resetMintPing()
                                viewModel.publishMints(mints.toList())
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * One of the wallet's mints: Cashu tile, URL, a small Verify button and a
 * remove button; the last verify result shows under the URL.
 */
@Composable
private fun MintListRow(
    mint: String,
    verifyState: MintPingState?,
    onVerify: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = CustomHashTagIcons.Cashu,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = mint,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            MintVerifyResult(verifyState)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            VerifyButton(verifyState = verifyState, onVerify = onVerify)
            IconButton(onClick = onRemove) {
                Icon(
                    symbol = MaterialSymbols.Delete,
                    contentDescription = stringRes(Res.string.cashu_remove_mint),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** The compact "Verify" button, a spinner while the ping runs. */
@Composable
private fun VerifyButton(
    verifyState: MintPingState?,
    onVerify: () -> Unit,
) {
    OutlinedButton(
        onClick = onVerify,
        enabled = verifyState !is MintPingState.Pinging,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = Modifier.height(32.dp),
    ) {
        if (verifyState is MintPingState.Pinging) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        } else {
            Text(
                stringRes(Res.string.cashu_verify),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/** "✓ Mint name" in primary, or the unreachable reason in red; nothing before a check. */
@Composable
private fun MintVerifyResult(
    verifyState: MintPingState?,
    modifier: Modifier = Modifier,
) {
    when (verifyState) {
        is MintPingState.Ok -> {
            Text(
                text =
                    if (verifyState.name.isNullOrBlank()) {
                        stringRes(Res.string.cashu_mint_reachable)
                    } else {
                        stringRes(Res.string.cashu_mint_reachable_named, verifyState.name)
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = modifier,
            )
        }

        is MintPingState.Failed -> {
            Text(
                text = stringRes(Res.string.cashu_mint_unreachable, verifyState.message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = modifier,
            )
        }

        else -> {}
    }
}

/**
 * Mint directory autocomplete rendered under the mint input.
 * Each row uses [MintDirectoryRow] so the user sees follower avatars
 * and recommendation counts the same way they would in a dedicated
 * picker. Each row carries a small Verify button (to check the mint is
 * reachable) and, to its right, a `+` button that adds the mint straight
 * to the wallet's mint list. The verify result renders under the row.
 */
@Composable
private fun MintSuggestionList(
    suggestions: List<CashuMintDirectoryEntry>,
    accountViewModel: AccountViewModel,
    nav: INav,
    verifications: Map<String, MintPingState>,
    onVerify: (String) -> Unit,
    onAdd: (CashuMintDirectoryEntry) -> Unit,
) {
    FormCard {
        suggestions.forEachIndexed { index, entry ->
            if (index > 0) FormDivider()
            val verifyState = verifications[entry.url.trim().trimEnd('/')]
            Column {
                MintDirectoryRow(
                    entry = entry,
                    accountViewModel = accountViewModel,
                    nav = nav,
                    modifier = Modifier.padding(start = 4.dp),
                ) {
                    VerifyButton(verifyState = verifyState, onVerify = { onVerify(entry.url) })
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(onClick = { onAdd(entry) }) {
                        Icon(
                            symbol = MaterialSymbols.Add,
                            contentDescription = stringRes(Res.string.cashu_add_mint),
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                MintVerifyResult(
                    verifyState = verifyState,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                )
            }
        }
    }
}
