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
package com.vitorpamplona.amethyst.commons.model.chats

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.marmotGroups.PendingMarmotWelcome
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * A synthetic row for a Marmot invite (a Welcome) from someone the user does not follow, held
 * until the user answers it: a New Request on Messages with Accept / Decline. Nothing joins the
 * group, publishes a KeyPackage or dials its relays before Accept.
 *
 * Not a real event: [event] stays null. [idHex] is stable per Welcome, so feed diffing and
 * LazyColumn keys treat it as the same row across refreshes.
 */
class MarmotWelcomeInviteNote(
    val invite: PendingMarmotWelcome,
) : Note(idFor(invite.welcome.id)) {
    override fun createdAt(): Long = invite.welcome.createdAt

    companion object {
        fun idFor(welcomeId: HexKey): HexKey = "marmotwelcomeinvite-$welcomeId"
    }
}
