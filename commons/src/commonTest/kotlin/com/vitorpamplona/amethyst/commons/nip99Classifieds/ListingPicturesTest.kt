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
package com.vitorpamplona.amethyst.commons.nip99Classifieds

import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListingPicturesTest {
    @Test
    fun addressesOfTheReadersOwnNetworkAreMissing() {
        val local =
            listOf(
                "http://localhost:4173/mug.png",
                "HTTPS://LOCALHOST/mug.png",
                "http://shop.localhost/mug.png",
                "http://127.0.0.1/mug.png",
                "http://127.8.9.10:8080/mug.png",
                "http://127.1/mug.png",
                "http://2130706433/mug.png",
                "http://0x7f.0.0.1/mug.png",
                "http://0.0.0.0/mug.png",
                "http://10.0.0.5/mug.png",
                "http://172.16.3.4/mug.png",
                "http://172.31.255.1/mug.png",
                "http://192.168.1.1/mug.png",
                "http://169.254.169.254/latest",
                "http://100.64.0.1/mug.png",
                "http://nas/mug.png",
                "http://nas.local/mug.png",
                "http://nas.local./mug.png",
                "http://router.lan/mug.png",
                "http://printer.home.arpa/mug.png",
                "http://db.internal/mug.png",
                "http://[::1]:4173/mug.png",
                "http://[::]/mug.png",
                "http://[fc00::1]/mug.png",
                "http://[fd12:3456::1]/mug.png",
                "http://[fe80::1]/mug.png",
                "http://[fe80::1%25eth0]/mug.png",
                "http://[::ffff:192.168.1.1]/mug.png",
                " http://localhost/mug.png",
                "http:/localhost/mug.png",
                "http:///127.0.0.1/mug.png",
                "http:\\\\127.0.0.1\\mug.png",
                "http://example.com@127.0.0.1/mug.png",
                "http://%6cocalhost/mug.png",
                "http:///",
            )
        for (url in local) assertFalse(isPublicPicture(url), url)
    }

    @Test
    fun publicAddressesAreShown() {
        val public =
            listOf(
                "https://cdn.example.com/mug.png",
                "http://cdn.example.com:8080/mug.png?from=http://localhost/",
                "https://cdn.example.com/127.0.0.1/@me.png",
                "https://localhost.example.com/mug.png",
                "https://192.168.example.com/mug.png",
                "https://93.184.216.34/mug.png",
                "http://172.32.0.1/mug.png",
                "http://[2606:2800:220:1::1]/mug.png",
                "blossom:${"ab".repeat(32)}.png",
                "data:image/png;base64,AAAA",
            )
        for (url in public) assertTrue(isPublicPicture(url), url)
    }

    @Test
    fun theFirstPictureThatCanBeShownStandsForTheListing() {
        val tags = arrayOf(arrayOf("d", "mug"), arrayOf("image", "http://localhost:4173/a.png"), arrayOf("image", "https://cdn.example.com/b.png"))
        val listing = ClassifiedsEvent("ab".repeat(32), "cd".repeat(32), 1, tags, "", "22".repeat(64))
        assertEquals(listOf("https://cdn.example.com/b.png"), listing.shownImages())
        assertEquals(listOf("https://cdn.example.com/b.png"), listing.shownImageMetas().map { it.url })
    }
}
