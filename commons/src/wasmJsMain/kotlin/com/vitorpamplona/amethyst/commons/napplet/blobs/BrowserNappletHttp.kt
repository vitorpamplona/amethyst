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
package com.vitorpamplona.amethyst.commons.napplet.blobs

import com.vitorpamplona.amethyst.commons.service.http.DualKtorClients

/**
 * The browser's [NappletHttp]. A page can't resolve a name or see the address it connected to, so a
 * [NappletHttpRequest.publicOnly] request goes by the name alone: one that can only be on the user's own
 * network is refused, and an address is checked as everywhere. The rest is the browser's to refuse
 * (Chrome asks the user before a public page reaches a private address). A server must allow web pages
 * to read it (CORS).
 */
fun browserNappletHttp(clients: DualKtorClients): NappletHttp = KtorNappletHttp(clients::get, ::looksPublic, hidesRedirects = true)

private suspend fun looksPublic(host: String): Boolean {
    val name = host.lowercase().removeSuffix(".")
    return '.' in name && LOCAL_SUFFIXES.none { name.endsWith(it) }
}

private val LOCAL_SUFFIXES = listOf(".localhost", ".local", ".internal", ".lan", ".home", ".home.arpa", ".intranet", ".corp")
