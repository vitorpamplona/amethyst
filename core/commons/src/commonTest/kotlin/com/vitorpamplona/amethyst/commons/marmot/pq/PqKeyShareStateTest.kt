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
package com.vitorpamplona.amethyst.commons.marmot.pq

import com.vitorpamplona.amethyst.commons.model.marmot.devices.AccountPqKeyShare
import kotlin.test.Test
import kotlin.test.assertEquals

class PqKeyShareStateTest {
    private fun share(
        postQuantum: Boolean = true,
        linkerSlot: String? = "aa".repeat(32),
        linkerLabel: String? = "Phone",
        linkerPresent: Boolean = true,
        sharedByLinker: Boolean = false,
        holdsAccountKey: Boolean = false,
        holdUntil: Long? = 1_000L,
    ) = AccountPqKeyShare(postQuantum, linkerSlot, linkerLabel, linkerPresent, sharedByLinker, holdsAccountKey, holdUntil, emptyList())

    @Test
    fun noDeviceGroupWithoutAShare() = assertEquals(PqKeyShareState.NoDeviceGroup, PqKeyShareState.of(null))

    @Test
    fun aClassicalDeviceGroupSharesNothingWhateverTheRest() = assertEquals(PqKeyShareState.ClassicalDeviceGroup, PqKeyShareState.of(share(postQuantum = false, sharedByLinker = true)))

    @Test
    fun theFounderHasNoLinker() = assertEquals(PqKeyShareState.Founder, PqKeyShareState.of(share(linkerSlot = null, holdsAccountKey = true)))

    @Test
    fun sharedOnceTheLeafCarriesTheLinkersKey() = assertEquals(PqKeyShareState.Shared("Phone"), PqKeyShareState.of(share(sharedByLinker = true, holdsAccountKey = true)))

    @Test
    fun sharedStaysSharedAfterTheLinkerLeft() = assertEquals(PqKeyShareState.Shared(null), PqKeyShareState.of(share(linkerLabel = null, linkerPresent = false, sharedByLinker = true)))

    @Test
    fun waitingWhileTheLinkerIsThere() = assertEquals(PqKeyShareState.Waiting("Phone", 1_000L), PqKeyShareState.of(share()))

    @Test
    fun linkerGoneBeforeSharing() = assertEquals(PqKeyShareState.LinkerGone, PqKeyShareState.of(share(linkerLabel = null, linkerPresent = false)))
}
