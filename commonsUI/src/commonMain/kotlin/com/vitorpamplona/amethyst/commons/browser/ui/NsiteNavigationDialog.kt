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
package com.vitorpamplona.amethyst.commons.browser.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.browser.NsiteFailure
import com.vitorpamplona.amethyst.commons.browser.NsiteOutcome
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.nsite_event_failure_invalid_identifier
import com.vitorpamplona.amethyst.commons.resources.nsite_event_failure_title
import com.vitorpamplona.amethyst.commons.resources.nsite_event_resolving_title
import com.vitorpamplona.amethyst.commons.resources.nsite_failure_bad_signature
import com.vitorpamplona.amethyst.commons.resources.nsite_failure_different_site
import com.vitorpamplona.amethyst.commons.resources.nsite_failure_not_on_relays
import com.vitorpamplona.amethyst.commons.resources.nsite_failure_relays_too_slow
import com.vitorpamplona.amethyst.commons.resources.nsite_step_address
import com.vitorpamplona.amethyst.commons.resources.nsite_step_fetch
import com.vitorpamplona.amethyst.commons.resources.nsite_step_verify
import com.vitorpamplona.amethyst.commons.resources.retry
import com.vitorpamplona.amethyst.commons.ui.components.visual.StepTrack
import com.vitorpamplona.amethyst.commons.ui.components.visual.TrackStep
import com.vitorpamplona.amethyst.commons.ui.stringRes
import org.jetbrains.compose.resources.StringResource

/** Loading and failure UI for a NIP-19 manifest request on Android and desktop. */
@Composable
fun NsiteNavigationDialog(
    resolving: String?,
    outcome: NsiteOutcome?,
    onDismiss: () -> Unit,
    onRetry: (String) -> Unit,
) {
    if (resolving != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringRes(Res.string.nsite_event_resolving_title)) },
            text = {
                Column {
                    NsiteSteps(current = FETCH_STEP, failed = false)
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    OriginalTarget(resolving)
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
        )
    }

    if (outcome is NsiteOutcome.Failure) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringRes(Res.string.nsite_event_failure_title)) },
            text = {
                Column {
                    NsiteSteps(current = outcome.reason.failedStep(), failed = true)
                    Spacer(Modifier.height(16.dp))
                    Text(stringRes(outcome.reason.messageResource()))
                    OriginalTarget(outcome.original)
                }
            },
            confirmButton = {
                if (outcome.reason == NsiteFailure.INVALID_IDENTIFIER) {
                    // The same text fails the same way: there is nothing to retry.
                    TextButton(onClick = onDismiss) { Text(stringRes(Res.string.close)) }
                } else {
                    TextButton(onClick = { onRetry(outcome.original) }) { Text(stringRes(Res.string.retry)) }
                }
            },
            dismissButton =
                if (outcome.reason == NsiteFailure.INVALID_IDENTIFIER) {
                    null
                } else {
                    { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } }
                },
        )
    }
}

@Composable
private fun OriginalTarget(target: String) {
    Spacer(Modifier.height(12.dp))
    Text(target, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private const val ADDRESS_STEP = 0
private const val FETCH_STEP = 1
private const val VERIFY_STEP = 2

/** Address → Fetch → Verify: how far opening the site got, and which stage broke. */
@Composable
private fun NsiteSteps(
    current: Int,
    failed: Boolean,
) {
    val address = stringRes(Res.string.nsite_step_address)
    val fetch = stringRes(Res.string.nsite_step_fetch)
    val verify = stringRes(Res.string.nsite_step_verify)
    val steps =
        remember(address, fetch, verify) {
            listOf(
                TrackStep(MaterialSymbols.Link, address),
                TrackStep(MaterialSymbols.Dns, fetch),
                TrackStep(MaterialSymbols.Verified, verify),
            )
        }
    StepTrack(steps = steps, current = current, failed = failed)
}

private fun NsiteFailure.failedStep(): Int =
    when (this) {
        NsiteFailure.INVALID_IDENTIFIER -> ADDRESS_STEP
        NsiteFailure.FETCH_FAILED, NsiteFailure.TIMEOUT -> FETCH_STEP
        NsiteFailure.WRONG_EVENT, NsiteFailure.INVALID_SITE -> VERIFY_STEP
    }

private fun NsiteFailure.messageResource(): StringResource =
    when (this) {
        NsiteFailure.INVALID_IDENTIFIER -> Res.string.nsite_event_failure_invalid_identifier
        NsiteFailure.FETCH_FAILED -> Res.string.nsite_failure_not_on_relays
        NsiteFailure.TIMEOUT -> Res.string.nsite_failure_relays_too_slow
        NsiteFailure.WRONG_EVENT -> Res.string.nsite_failure_different_site
        NsiteFailure.INVALID_SITE -> Res.string.nsite_failure_bad_signature
    }
