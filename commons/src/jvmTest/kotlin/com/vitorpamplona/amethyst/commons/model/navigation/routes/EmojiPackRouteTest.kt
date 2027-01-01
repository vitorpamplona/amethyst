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
package com.vitorpamplona.amethyst.commons.model.navigation.routes

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A pack's note opens the pack's own page, for its author and for everyone else, not the thread. */
class EmojiPackRouteTest {
    private val me = NostrSignerInternal(KeyPair())
    private val curator = NostrSignerInternal(KeyPair())

    private val account =
        mockk<Account>(relaxed = true) {
            every { signer } returns me
        }

    @Test
    fun anotherAuthorsPackOpensItsPage() =
        runTest {
            val theirs = curator.sign(EmojiPackEvent.build("Cats", dTag = "cats"))
            assertEquals(Route.EmojiPackView("cats", curator.pubKey), routeFor(theirs, account))
        }

    @Test
    fun theAccountsOwnPackOpensItsPage() =
        runTest {
            val own = me.sign(EmojiPackEvent.build("Mine", dTag = "mine"))
            assertEquals(Route.EmojiPackView("mine", me.pubKey), routeFor(own, account))
        }
}
