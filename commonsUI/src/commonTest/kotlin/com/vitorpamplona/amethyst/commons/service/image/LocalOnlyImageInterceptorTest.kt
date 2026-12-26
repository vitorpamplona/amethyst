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
package com.vitorpamplona.amethyst.commons.service.image

import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A local-only run must not even try a public image: A4 asked brainstorm.world three times at
 * startup, and the browser 48 public hosts, each refused by the HTTP gate (interop lab, round 5).
 */
class LocalOnlyImageInterceptorTest {
    private val lab = RelayUrlNormalizer.normalize("ws://relay.interop-lab.test:7777")

    @AfterTest
    fun liftGate() = LocalOnlyNetwork.lift()

    @Test
    fun aPublicImageIsNotFetchedInALocalOnlyRun() {
        LocalOnlyNetwork.restrictTo(listOf(lab))
        assertTrue(isUnreachableImage("https://brainstorm.world/apple-touch-icon.png"))
        assertTrue(isUnreachableImage("HTTP://primal.net/a.png"))
    }

    @Test
    fun localAndInlineImagesStillLoad() {
        LocalOnlyNetwork.restrictTo(listOf(lab))
        assertFalse(isUnreachableImage("http://relay.interop-lab.test:7777/a.png"))
        assertFalse(isUnreachableImage("http://127.0.0.1:3000/a.png"))
        assertFalse(isUnreachableImage("file:///tmp/browser_icons/primal.net.png"))
        assertFalse(isUnreachableImage("data:image/png;base64,AAAA"))
        assertFalse(isUnreachableImage("blossom:abc"))
        assertFalse(isUnreachableImage(42))
    }

    @Test
    fun withoutTheGateEveryImageLoads() {
        assertFalse(isUnreachableImage("https://brainstorm.world/apple-touch-icon.png"))
    }
}
