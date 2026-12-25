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
package com.vitorpamplona.amethyst.ios.browser

import cnames.structs.__SecCertificate
import com.vitorpamplona.amethyst.commons.browser.X509Summary
import com.vitorpamplona.amethyst.commons.browser.ui.pill.CertificateInfo
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFRelease
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Security.SecCertificateCopyData
import platform.Security.SecTrustCopyCertificateChain
import platform.Security.SecTrustRef

/**
 * Page info's certificate row on iOS. WebKit hands over the page's trust ([platform.WebKit.WKWebView.serverTrust]);
 * iOS 17 reads only a certificate's subject summary from it (the issuer and expiry calls are macOS-only
 * or iOS 18+), so the leaf's DER bytes go to the shared [X509Summary], which reads the fields Android's
 * `SslCertificate` gives.
 */
@OptIn(ExperimentalForeignApi::class)
internal object IosCertificates {
    /** The fields page info shows of the leaf certificate in [trust], or null when there is none. */
    fun infoOf(trust: SecTrustRef?): CertificateInfo? {
        val der = leafDer(trust) ?: return null
        val summary = X509Summary.parse(der) ?: return null
        return CertificateInfo(
            issuedTo = summary.issuedTo,
            issuedBy = summary.issuedBy,
            validUntil = summary.notAfterEpochSeconds?.let(::mediumDate).orEmpty(),
        )
    }

    private fun leafDer(trust: SecTrustRef?): ByteArray? {
        if (trust == null) return null
        val chain = SecTrustCopyCertificateChain(trust) ?: return null
        try {
            if (CFArrayGetCount(chain) < 1) return null
            val leaf = CFArrayGetValueAtIndex(chain, 0)?.reinterpret<__SecCertificate>() ?: return null
            val data = SecCertificateCopyData(leaf) ?: return null
            try {
                val length = CFDataGetLength(data).toInt()
                if (length <= 0) return null
                return CFDataGetBytePtr(data)?.readBytes(length)
            } finally {
                CFRelease(data)
            }
        } finally {
            CFRelease(chain)
        }
    }

    /** The date as the user's locale writes it in a medium style ("Dec 14, 2026"), as Android shows it. */
    private fun mediumDate(epochSeconds: Long): String =
        NSDateFormatter()
            .apply {
                dateStyle = NSDateFormatterMediumStyle
                timeStyle = NSDateFormatterNoStyle
            }.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochSeconds.toDouble()))
}
