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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.publicChannels.concord

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.concord.ConcordNicknameFold
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.concord_nickname_clear
import com.vitorpamplona.amethyst.commons.resources.concord_nickname_field
import com.vitorpamplona.amethyst.commons.resources.concord_nickname_invalid
import com.vitorpamplona.amethyst.commons.resources.concord_nickname_message
import com.vitorpamplona.amethyst.commons.resources.concord_nickname_save
import com.vitorpamplona.amethyst.commons.resources.concord_nickname_title
import com.vitorpamplona.amethyst.commons.resources.concord_timeout_confirm
import com.vitorpamplona.amethyst.commons.resources.concord_timeout_message
import com.vitorpamplona.amethyst.commons.resources.concord_timeout_title
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.concordTimerText
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.concord.cord04Roles.nicknames.ConcordNicknames
import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeout
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * "Now" in unix seconds, re-read the moment the soonest running Timeout in [timeouts] ends (CORD-04
 * §8), so whatever a screen derives from it (a collapsed post, a "Timed out until" label, a silenced
 * nickname, a hidden composer) changes on time without a fold.
 */
@Composable
fun rememberConcordTimeoutClock(timeouts: Map<HexKey, ConcordTimeout>): Long {
    var nowSecs by remember { mutableLongStateOf(TimeUtils.now()) }
    val nextEnd = timeouts.values.filter { it.isRunning(nowSecs) }.minOfOrNull { it.untilSecs }
    LaunchedEffect(nextEnd, timeouts) {
        nowSecs = TimeUtils.now()
        if (nextEnd != null) {
            delay(((nextEnd - TimeUtils.now()).coerceAtLeast(0) + 1) * 1000)
            nowSecs = TimeUtils.now()
        }
    }
    return nowSecs
}

/**
 * Reads a member's community nickname (CORD-04 §10) in [communityId], as the chat shows it: a running
 * Timeout silences the member's own name until it ends ([ConcordNicknameFold.nameOf]). For rows outside
 * the chat that name an author (the channel list's last-message preview, a Messages row, a typing
 * line); null means no nickname, so the caller falls back to the profile name.
 */
@Composable
fun rememberConcordNicknameOf(
    communityId: String,
    accountViewModel: AccountViewModel,
): (HexKey) -> String? {
    val account = accountViewModel.account
    val revision by account.concordSessions.revision.collectAsStateWithLifecycle()
    val session = remember(account, communityId, revision) { account.concordSessions.sessionFor(communityId) }
    val fold by (session?.nicknames ?: remember { MutableStateFlow(ConcordNicknameFold.EMPTY) }).collectAsStateWithLifecycle()
    val timeouts by (session?.timeouts ?: remember { MutableStateFlow(emptyMap<HexKey, ConcordTimeout>()) }).collectAsStateWithLifecycle()
    val nowSecs = rememberConcordTimeoutClock(timeouts)
    return remember(fold, nowSecs) { { pubKey -> fold.nameOf(pubKey, nowSecs) } }
}

/** How long a Timeout lasts, the lengths Concord clients offer (CORD-04 §8 caps one at 28 days). */
val CONCORD_TIMEOUT_PRESET_SECS: List<Long> =
    listOf(
        TimeUtils.ONE_MINUTE.toLong(),
        5L * TimeUtils.ONE_MINUTE,
        10L * TimeUtils.ONE_MINUTE,
        TimeUtils.ONE_HOUR.toLong(),
        TimeUtils.ONE_DAY.toLong(),
        7L * TimeUtils.ONE_DAY,
    )

/**
 * Asks how long to time a member out (CORD-04 §8): they keep reading but may not post, edit or
 * react until it ends. [onConfirm] gets the length in seconds.
 */
@Composable
fun ConcordTimeoutDialog(
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember { mutableLongStateOf(10L * TimeUtils.ONE_MINUTE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.concord_timeout_title)) },
        text = {
            Column {
                Text(stringRes(Res.string.concord_timeout_message))
                CONCORD_TIMEOUT_PRESET_SECS.forEach { secs ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .selectable(selected = secs == selected, onClick = { selected = secs }),
                    ) {
                        RadioButton(selected = secs == selected, onClick = null)
                        Text(concordTimerText(secs), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) {
                Text(stringRes(Res.string.concord_timeout_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) }
        },
    )
}

/**
 * Sets a community nickname (CORD-04 §10): at most 32 characters, no control characters, shown in
 * this community only. [current] prefills it; Clear sends "" (back to the profile name).
 */
@Composable
fun ConcordNicknameDialog(
    current: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(current.orEmpty()) }
    val clean = ConcordNicknames.cleanNickname(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.concord_nickname_title)) },
        text = {
            Column {
                Text(stringRes(Res.string.concord_nickname_message))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    isError = clean == null,
                    label = { Text(stringRes(Res.string.concord_nickname_field)) },
                    supportingText = if (clean == null) ({ Text(stringRes(Res.string.concord_nickname_invalid)) }) else null,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { clean?.let(onConfirm) }, enabled = clean != null && clean.isNotEmpty()) {
                Text(stringRes(Res.string.concord_nickname_save))
            }
        },
        dismissButton = {
            Row {
                if (!current.isNullOrEmpty()) {
                    TextButton(onClick = { onConfirm("") }) { Text(stringRes(Res.string.concord_nickname_clear)) }
                }
                TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) }
            }
        },
    )
}
