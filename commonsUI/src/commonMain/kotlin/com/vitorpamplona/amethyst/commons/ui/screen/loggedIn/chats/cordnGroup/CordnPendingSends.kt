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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_attachment
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_attachment_expired
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_checking
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_failed
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_held
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_offline
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_poll
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_reaction
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_rejected
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_sending
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_voice
import com.vitorpamplona.amethyst.commons.resources.cordn_pending_waiting
import com.vitorpamplona.amethyst.commons.resources.retry
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.cordn.client.CordnHeldReason
import com.vitorpamplona.cordn.client.CordnOutboxEntry
import com.vitorpamplona.cordn.client.CordnOutboxState
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageKinds
import org.jetbrains.compose.resources.StringResource

/**
 * The messages of this chat that are queued and not yet in it ([com.vitorpamplona.cordn.client.CordnOutbox]),
 * as pending bubbles on the sender's side: what each is waiting for, Cancel while it is not
 * being sent, and Retry once it failed. A held one goes by itself; the line says so.
 */
@Composable
fun CordnPendingSends(
    entries: List<CordnOutboxEntry>,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
) {
    if (entries.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        entries.forEach { CordnPendingSend(it, onCancel, onRetry) }
    }
}

@Composable
private fun CordnPendingSend(
    entry: CordnOutboxEntry,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
) {
    val failed = entry.state == CordnOutboxState.FAILED
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.widthIn(max = 420.dp),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp)) {
            Text(
                text = pendingLabel(entry),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (entry.state == CordnOutboxState.SENDING || entry.state == CordnOutboxState.IN_DOUBT) {
                    CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
                }
                Text(
                    text = stringRes(statusOf(entry)),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false).padding(start = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
                // An attachment whose epoch is gone fails the same way every time: only Cancel.
                if (failed && !entry.attachmentExpired) {
                    TextButton(onClick = { onRetry(entry.id) }) { Text(stringRes(Res.string.retry)) }
                }
                if (entry.state != CordnOutboxState.SENDING) {
                    TextButton(onClick = { onCancel(entry.id) }) { Text(stringRes(Res.string.cancel)) }
                }
            }
        }
    }
}

private fun statusOf(entry: CordnOutboxEntry): StringResource =
    when (entry.state) {
        CordnOutboxState.QUEUED -> {
            Res.string.cordn_pending_waiting
        }

        CordnOutboxState.SENDING -> {
            Res.string.cordn_pending_sending
        }

        CordnOutboxState.HELD -> {
            if (entry.held == CordnHeldReason.OFFLINE) Res.string.cordn_pending_offline else Res.string.cordn_pending_held
        }

        CordnOutboxState.IN_DOUBT -> {
            Res.string.cordn_pending_checking
        }

        CordnOutboxState.FAILED -> {
            when {
                entry.rejected -> Res.string.cordn_pending_rejected
                entry.attachmentExpired -> Res.string.cordn_pending_attachment_expired
                else -> Res.string.cordn_pending_failed
            }
        }
    }

/** What a pending bubble shows of [entry]: the text for a message, a word for what else it is. */
@Composable
private fun pendingLabel(entry: CordnOutboxEntry): String {
    val imeta = entry.tags.firstOrNull { it.firstOrNull() == "imeta" }
    return when {
        imeta != null -> {
            val voice = imeta.any { it.startsWith("m audio/") }
            val what = stringRes(if (voice) Res.string.cordn_pending_voice else Res.string.cordn_pending_attachment)
            if (entry.content.isBlank()) what else "$what · ${entry.content}"
        }

        entry.kind == CordnMessageKinds.REACTION -> {
            stringRes(Res.string.cordn_pending_reaction, entry.content)
        }

        entry.kind == CordnMessageKinds.POLL -> {
            stringRes(Res.string.cordn_pending_poll, entry.content)
        }

        else -> {
            entry.content
        }
    }
}
