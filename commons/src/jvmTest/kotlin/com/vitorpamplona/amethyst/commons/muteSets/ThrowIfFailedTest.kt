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
package com.vitorpamplona.amethyst.commons.muteSets

import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.notices.MuteSetSubscriptionNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class ThrowIfFailedTest {
    @Test
    fun resultsThatSignedNothingAndDidNotFailReturn() {
        MuteSetSubscriptionResult.NotSubscribed.throwIfFailed()
        MuteSetSubscriptionResult.AlreadySubscribed.throwIfFailed()
    }

    @Test
    fun aSignerFailureIsRethrownAsItIs() {
        val refusal = SignerExceptions.ReadOnlyException()
        val thrown = assertFailsWith<SignerExceptions.ReadOnlyException> { MuteSetSubscriptionResult.Failed(refusal).throwIfFailed() }
        assertSame(refusal, thrown)
    }

    /** A subscription list no relay could be asked for reaches the user as its notice, not as a signer failure. */
    @Test
    fun aListNotLoadedIsRethrownAsItsNotice() {
        val notLoaded = UserNoticeException(MuteSetSubscriptionNotice.ListNotLoaded)
        val thrown = assertFailsWith<UserNoticeException> { MuteSetSubscriptionResult.Failed(notLoaded).throwIfFailed() }
        assertSame(notLoaded, thrown)
    }

    @Test
    fun aFailureReportingDoesNotSortBecomesAFailedAction() {
        val io = IOException("signer app went away")
        val thrown = assertFailsWith<IllegalStateException> { MuteSetSubscriptionResult.Failed(io).throwIfFailed() }
        assertSame(io, thrown.cause)
    }
}
