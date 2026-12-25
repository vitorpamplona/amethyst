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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.utils.Log

/**
 * The one log tag of mute sets and the subscription list, and the rules for what a line may say.
 *
 * Which sets an account subscribes to is encrypted on the relay, and a log is plain text that users
 * paste into bug reports. So a line never names a word of any set, a subscribed set's address, `d`
 * tag, title or curator, decrypted content, an event's JSON or a key. It may give counts, a list
 * version as [version], a relay URL, a [SignerExceptions] (fixed text, or the signer's own error
 * text), and the `d` tag of a set the account owns and does not subscribe to.
 *
 * Any other exception is named by its class alone, through [failure]: its message can hold what a
 * line must not, as the `IllegalStateException` quartz builds around an event's JSON when a NIP-46
 * or NIP-55 signer's answer cannot be parsed or verified.
 *
 * Lines are written when something changes, never per note, match or feed pass.
 */
internal object MuteSetsLog {
    const val TAG = "MuteSets"

    /**
     * A failed call, the one place that decides what of [e] prints. A refusal is the user's answer,
     * at INFO; any other [SignerExceptions] (a timeout, a read-only account, a signer that cannot
     * decrypt) at WARN; both with the exception. Anything else at WARN with its class name only: no
     * message, no stack.
     */
    fun failure(
        message: String,
        e: Throwable,
    ) {
        when {
            e !is SignerExceptions -> Log.w(TAG) { "$message (${e::class.simpleName})" }
            e.isRefusal() -> Log.i(TAG, message, e)
            else -> Log.w(TAG, message, e)
        }
    }

    /** Whether [this] is the user, or the signer on the user's standing order, saying no. */
    fun Throwable.isRefusal() = this is SignerExceptions.ManuallyUnauthorizedException || this is SignerExceptions.AutomaticallyUnauthorizedException

    /** A list version as a line may name it: the id shortened to 8 characters, and when it was signed. */
    fun version(event: Event) = "${event.id.take(8)} (created_at ${event.createdAt})"
}
