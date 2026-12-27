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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.marmotGroup.send

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.ui.note.creators.polls.CreatePollSheet
import com.vitorpamplona.amethyst.commons.ui.note.creators.polls.PollRules
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.marmot.foundation.appEvents.MarmotPolls
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/** Marmot's poll rules for the shared poll sheet: MDK's option counts, text checks and 30-day cap. */
val MarmotPollRules =
    PollRules(
        minOptions = MarmotPolls.MIN_OPTIONS,
        maxOptions = MarmotPolls.MAX_OPTIONS,
        longestDeadline = MarmotPolls.MAX_LIFETIME_SECONDS,
        isValidQuestion = { MarmotPolls.isValidDisplayText(it, MarmotPolls.MAX_QUESTION_BYTES) },
        isValidOption = { MarmotPolls.isValidDisplayText(it, MarmotPolls.MAX_OPTION_BYTES) },
    )

/**
 * Write an encrypted NIP-88 poll for a Marmot group: a question, 2-10 options, one answer or
 * several, and an optional deadline of at most 30 days.
 */
@Composable
fun CreateMarmotPollSheet(
    nostrGroupId: HexKey,
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
) {
    val account = accountViewModel.account
    CreatePollSheet(
        rules = MarmotPollRules,
        accountViewModel = accountViewModel,
        priorityPubkeys = {
            account.marmotGroupList
                .getOrCreateGroup(nostrGroupId)
                .members.value
                .mapTo(mutableSetOf()) { it.pubkey }
        },
        onCreate = { question, labels, multiple, endsAt ->
            val type = if (multiple) MarmotPolls.PollType.MULTIPLE_CHOICE else MarmotPolls.PollType.SINGLE_CHOICE
            accountViewModel.createMarmotPoll(nostrGroupId, question, labels, type, endsAt)
        },
        onDismiss = onDismiss,
    )
}
