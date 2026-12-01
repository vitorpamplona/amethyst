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
package com.vitorpamplona.amethyst.commons.browser

import com.vitorpamplona.amethyst.commons.browser.BrowserSitePermission.Decision
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrowserPageRulesTest {
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)

    @Test
    fun aPolledPngIconIsKept() {
        val outcome = BrowserFaviconCapture.outcome("ok", Base64.encode(png))
        assertIs<BrowserFaviconCapture.Outcome.Icon>(outcome)
        assertTrue(outcome.bytes.contentEquals(png))
    }

    @Test
    fun anSvgIconIsTrimmedToItsTag() {
        val svg = "\n  <svg xmlns='http://www.w3.org/2000/svg'></svg>".encodeToByteArray()
        val outcome = BrowserFaviconCapture.outcome("ok", Base64.encode(svg))
        assertIs<BrowserFaviconCapture.Outcome.Icon>(outcome)
        assertEquals('<'.code.toByte(), outcome.bytes[0])
    }

    @Test
    fun aPageThatIsNotAnImageIsNoIcon() {
        assertEquals(BrowserFaviconCapture.Outcome.None, BrowserFaviconCapture.outcome("ok", Base64.encode("<html>404</html>".encodeToByteArray())))
        assertEquals(BrowserFaviconCapture.Outcome.None, BrowserFaviconCapture.outcome("ok", "not base64!!"))
        assertEquals(BrowserFaviconCapture.Outcome.None, BrowserFaviconCapture.outcome("none", ""))
    }

    @Test
    fun nothingStashedYetMeansPollAgain() {
        assertEquals(BrowserFaviconCapture.Outcome.Pending, BrowserFaviconCapture.outcome(null, null))
        assertEquals(BrowserFaviconCapture.Outcome.Pending, BrowserFaviconCapture.outcome("pending", ""))
    }

    @Test
    fun rememberedAnswersDecideBeforeAnyQuestion() {
        val decisions = mapOf(BrowserSitePermission.CAMERA to Decision.ALLOW, BrowserSitePermission.MICROPHONE to Decision.ASK)
        val resolution = BrowserSitePermissionPolicy.resolve(listOf(BrowserSitePermission.CAMERA, BrowserSitePermission.MICROPHONE)) { decisions[it] ?: Decision.ASK }
        assertEquals(setOf(BrowserSitePermission.CAMERA), resolution.allowed)
        assertEquals(setOf(BrowserSitePermission.MICROPHONE), resolution.ask)
        assertEquals(setOf(BrowserSitePermission.CAMERA, BrowserSitePermission.MICROPHONE), resolution.granted(allowAsked = true))
        assertEquals(setOf(BrowserSitePermission.CAMERA), resolution.granted(allowAsked = false))
        assertEquals(Decision.BLOCK, BrowserSitePermissionPolicy.remembered(allow = false))
    }

    @Test
    fun aBlockedPermissionIsNeverAskedAgain() {
        val resolution = BrowserSitePermissionPolicy.resolve(listOf(BrowserSitePermission.LOCATION)) { Decision.BLOCK }
        assertEquals(setOf(BrowserSitePermission.LOCATION), resolution.blocked)
        assertTrue(resolution.ask.isEmpty())
    }

    @Test
    fun aReplacedAddressIsTheSameVisitMoved() {
        val visits = BrowserVisitTracker()
        val entry = Any()
        assertNull(visits.replaced(entry, "https://a.example/?q=x"))
        assertEquals("https://a.example/?q=x", visits.replaced(entry, "https://a.example/search?q=x"))
        assertNull(visits.replaced(Any(), "https://b.example/"))
        assertNull(visits.replaced(null, "https://c.example/"))
    }

    @Test
    fun onlyCleanWebLoadsAreVisits() {
        assertTrue(BrowserVisitTracker.isRecordable("https://a.example/", failed = false))
        assertFalse(BrowserVisitTracker.isRecordable("https://a.example/", failed = true))
        assertFalse(BrowserVisitTracker.isRecordable("about:blank", failed = false))
    }

    @Test
    fun theSecondDialogOffersToBlockAndANewPageLiftsIt() {
        val gate = PageDialogGate()
        assertFalse(gate.showing())
        assertTrue(gate.showing())
        gate.block()
        assertTrue(gate.blocked)
        gate.reset()
        assertFalse(gate.blocked)
        assertFalse(gate.showing())
    }

    @Test
    fun aDownloadOfferNamesWhatWouldBeSaved() {
        val offer = BrowserDownloadOffer.of("../invoice.apk", null, 0, "https://files.example/x")
        assertEquals("files.example", offer.sourceHost)
        assertEquals(-1, offer.sizeBytes)
        assertTrue(offer.risky)
        assertFalse(offer.fileName.contains('/'))
        assertEquals(BrowserDownloadOffer.FALLBACK_NAME, BrowserDownloadOffer.of(null, null, 10, null).fileName)
    }

    @Test
    fun torSwitchIsOfferedOnlyWhereItCanHelp() {
        val url = "https://a.example/"
        assertFalse(PageLoadFailure.offersTorSwitch(PageLoadFailure.UNREACHABLE, url, torAvailable = false, useTor = true) { false })
        assertTrue(PageLoadFailure.offersTorSwitch(PageLoadFailure.UNREACHABLE, url, torAvailable = true, useTor = true) { false })
        assertFalse(PageLoadFailure.offersTorSwitch(PageLoadFailure.UNREACHABLE, url, torAvailable = true, useTor = true) { true })
        assertFalse(PageLoadFailure.offersTorSwitch(PageLoadFailure.NOT_FOUND, url, torAvailable = true, useTor = true) { false })
        assertTrue(PageLoadFailure.offersTorSwitch(PageLoadFailure.ONION_NEEDS_TOR, "http://x.onion/", torAvailable = true, useTor = false) { true })
        assertFalse(PageLoadFailure.offersTorSwitch(PageLoadFailure.TIMED_OUT, "http://x.onion/", torAvailable = true, useTor = true) { false })
    }
}
