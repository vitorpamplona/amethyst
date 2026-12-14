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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.kc_buzz_reason
import com.vitorpamplona.amethyst.commons.resources.kc_buzz_send_later_message
import com.vitorpamplona.amethyst.commons.resources.kc_buzz_send_later_pill_cancelled
import com.vitorpamplona.amethyst.commons.resources.kc_buzz_send_later_pill_failed
import com.vitorpamplona.amethyst.commons.resources.kc_buzz_send_later_pill_missed
import com.vitorpamplona.amethyst.commons.resources.kc_buzz_send_later_pill_scheduled
import com.vitorpamplona.amethyst.commons.resources.kc_buzz_send_later_pill_sent
import com.vitorpamplona.amethyst.commons.resources.kc_buzz_send_later_posts_at
import com.vitorpamplona.amethyst.commons.ui.note.timeAbsoluteNoDot
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.kindName
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendEvent
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendStatusEvent

/**
 * A NIP-SL send-later instruction (kind 30360): the message its author handed the relay to post at
 * `not_before`, or the author's cancel of it. Only its author and the relay see one.
 */
@Composable
fun RenderScheduledSend(baseNote: Note) {
    val event = baseNote.event as? ScheduledSendEvent ?: return
    val notBefore = remember(event) { event.notBefore() }
    val text = remember(event) { event.message()?.content }
    val cancelled = remember(event) { event.isCancel() }
    KindCard(
        icon = MaterialSymbols.Schedule,
        title = kindName(event.kind),
        tone = KindTone.Primary,
        status = stringRes(if (cancelled) Res.string.kc_buzz_send_later_pill_cancelled else Res.string.kc_buzz_send_later_pill_scheduled),
        statusTone = if (cancelled) KindTone.Neutral else KindTone.Primary,
    ) {
        notBefore?.let { KindCardField(stringRes(Res.string.kc_buzz_send_later_posts_at), timeAbsoluteNoDot(it)) }
        KindCardField(stringRes(Res.string.kc_buzz_send_later_message), text)
    }
}

/** The relay's report on a send-later message (kind 30361): sent, missed, failed or cancelled. */
@Composable
fun RenderScheduledSendStatus(baseNote: Note) {
    val event = baseNote.event as? ScheduledSendStatusEvent ?: return
    val status = remember(event) { event.status() }
    val reason = remember(event) { event.reason() }
    val (label, tone) =
        when (status) {
            ScheduledSendStatusEvent.STATUS_SENT -> Res.string.kc_buzz_send_later_pill_sent to KindTone.Positive
            ScheduledSendStatusEvent.STATUS_MISSED -> Res.string.kc_buzz_send_later_pill_missed to KindTone.Warning
            ScheduledSendStatusEvent.STATUS_CANCELLED -> Res.string.kc_buzz_send_later_pill_cancelled to KindTone.Neutral
            else -> Res.string.kc_buzz_send_later_pill_failed to KindTone.Negative
        }
    KindCard(
        icon = MaterialSymbols.Schedule,
        title = kindName(event.kind),
        tone = tone,
        status = stringRes(label),
        statusTone = tone,
    ) {
        KindCardField(stringRes(Res.string.kc_buzz_reason), reason)
    }
}
