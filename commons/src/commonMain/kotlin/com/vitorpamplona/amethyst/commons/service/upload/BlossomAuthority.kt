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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer

/**
 * The host and port of a server's base url, lowercased and without the port its scheme implies: what
 * tells two Blossom servers apart. `BlossomServerUrl.domain` drops the port, as BUD-11 asks of the
 * `server` tag, so two servers on one machine look the same to it.
 */
fun blossomAuthority(serverBaseUrl: String): String {
    val scheme = serverBaseUrl.substringBefore("://", "").lowercase()
    val authority =
        serverBaseUrl
            .substringAfter("://")
            .substringBefore('/')
            .substringBefore('?')
            .lowercase()
    return when (scheme) {
        "https" -> authority.removeSuffix(":443")
        "http" -> authority.removeSuffix(":80")
        else -> authority
    }
}

/**
 * Whether a Blossom server that someone else's event names may be asked for a blob: an http(s) base url
 * on the public internet, without a query or a login. A site manifest that names `http://192.168.1.1/x?y=`
 * would otherwise have its reader send requests to their own router. It judges the url alone: a public name
 * can still resolve to a private address.
 */
fun isPublicBlossomServer(serverBaseUrl: String): Boolean {
    val isHttp = serverBaseUrl.startsWith("https://", ignoreCase = true) || serverBaseUrl.startsWith("http://", ignoreCase = true)
    return isHttp && serverBaseUrl.none { it in "?#@\\" || it.isWhitespace() } && RelayUrlNormalizer.isDialableFromOthers(serverBaseUrl)
}
