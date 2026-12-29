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
package com.vitorpamplona.nestsclient.transport

import com.vitorpamplona.quic.tls.CertificateValidator
import com.vitorpamplona.quic.tls.systemCertificateValidator

/** A page cannot read the browser's trust store: quic-kmp's web validator rejects every certificate. */
internal actual fun platformCertificateValidator(): CertificateValidator = systemCertificateValidator()

/**
 * A page has no DNS lookup and no UDP socket, so [QuicWebTransportFactory] cannot connect at all: it
 * stops here, before the socket, with the failure its callers already turn into a Failed state.
 */
internal actual fun resolvePreferIpv4(host: String): String =
    throw WebTransportException(
        kind = WebTransportException.Kind.NotImplemented,
        message = "QUIC needs a UDP socket, which the web does not have",
    )
