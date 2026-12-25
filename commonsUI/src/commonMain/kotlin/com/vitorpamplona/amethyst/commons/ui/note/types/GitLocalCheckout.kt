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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.nip34Git.checkout.GitCheckoutCommands
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.copied_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.git_checkout_copy_patch
import com.vitorpamplona.amethyst.commons.resources.git_checkout_open_jetbrains
import com.vitorpamplona.amethyst.commons.resources.git_checkout_open_vscode
import com.vitorpamplona.amethyst.commons.resources.git_checkout_title
import com.vitorpamplona.amethyst.commons.resources.git_clone_address
import com.vitorpamplona.amethyst.commons.ui.components.CommandLine
import com.vitorpamplona.amethyst.commons.ui.components.rememberShortNotice
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.platform.opensGitClonesInIde
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.coroutines.launch

/**
 * "Check out locally": where the commits are served (`git clone` lines), the commands that bring a
 * pull request (or a patch series) into a reader's own clone, ngit's first and plain git's after,
 * and the repository opened in an IDE. For a patch, [patch] is its text, offered for copying to
 * `git am`. [opensInIde] offers the VS Code and JetBrains clone links, for a front end that can
 * hand those URIs to an installed IDE. Opened from the item's "more" menu, so the card itself stays
 * a title, a description and one row of actions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GitLocalCheckoutDialog(
    note: Note,
    branchName: String?,
    cloneUrls: List<String>,
    tip: String?,
    patch: String? = null,
    onDismiss: () -> Unit,
    opensInIde: Boolean = opensGitClonesInIde,
) {
    val nevent = remember(note.idHex) { note.toNEvent() }
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboard.current
    val notice = rememberShortNotice()
    val scope = rememberCoroutineScope()
    val cloneUrl = cloneUrls.firstOrNull { it.startsWith("https://") || it.startsWith("http://") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.git_checkout_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (patch == null) {
                    CommandLine(GitCheckoutCommands.ngitCheckout(nevent))
                    val branch = remember(note.idHex, branchName) { GitCheckoutCommands.ngitBranch(note.idHex, branchName) }
                    GitCheckoutCommands.gitFetchAndCheckout(cloneUrls.firstOrNull(), tip, branch)?.forEach { CommandLine(it) }
                } else {
                    CommandLine(GitCheckoutCommands.ngitApply(nevent))
                }
                if (cloneUrls.isNotEmpty()) {
                    Text(
                        stringRes(Res.string.git_clone_address).trimEnd(':'),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    cloneUrls.forEach { CommandLine("git clone $it") }
                }
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (patch != null) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                clipboard.setText(patch)
                                notice.show(loadStringRes(Res.string.copied_to_clipboard))
                            }
                        }) { Text(stringRes(Res.string.git_checkout_copy_patch)) }
                    }
                    if (cloneUrl != null && opensInIde) {
                        OutlinedButton(onClick = { val _ = runCatching { uriHandler.openUri(GitCheckoutCommands.vsCodeClone(cloneUrl)) } }) {
                            Text(stringRes(Res.string.git_checkout_open_vscode))
                        }
                        OutlinedButton(onClick = { val _ = runCatching { uriHandler.openUri(GitCheckoutCommands.jetBrainsClone(cloneUrl)) } }) {
                            Text(stringRes(Res.string.git_checkout_open_jetbrains))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.close)) } },
    )
}
