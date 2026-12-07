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

/**
 * Reads what page info shows of a site's certificate (who it was issued to, who issued it, when it
 * expires) from its DER bytes. A front end whose engine hands over only the raw certificate (iOS's
 * `SecCertificateCopyData`; its issuer and expiry APIs are macOS-only or iOS 18+) reads it here, the
 * same fields Android's `SslCertificate` gives. It reads; it verifies nothing (the engine did).
 */
object X509Summary {
    data class Summary(
        val subjectCommonName: String?,
        val subjectOrganization: String?,
        val issuerCommonName: String?,
        val issuerOrganization: String?,
        /** The end of the validity period, in seconds since the epoch. */
        val notAfterEpochSeconds: Long?,
    ) {
        /** Who the certificate names: its common name, else its organization (as Android shows it). */
        val issuedTo: String get() = subjectCommonName?.takeIf { it.isNotBlank() } ?: subjectOrganization.orEmpty()

        /** Who signed it: the issuer's organization, else its common name (as Android shows it). */
        val issuedBy: String get() = issuerOrganization?.takeIf { it.isNotBlank() } ?: issuerCommonName.orEmpty()
    }

    /** The fields of the certificate in [der], or null when it is not one this can read. */
    fun parse(der: ByteArray): Summary? =
        try {
            parseOrThrow(der)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }

    private fun parseOrThrow(der: ByteArray): Summary {
        val certificate = Der(der).read(SEQUENCE)
        val tbs = Der(der, certificate.start, certificate.end).read(SEQUENCE)
        val fields = Der(der, tbs.start, tbs.end)
        if (fields.peekTag() == VERSION_TAG) fields.read(VERSION_TAG)
        fields.read(INTEGER) // serial number
        fields.read(SEQUENCE) // signature algorithm
        val issuer = names(der, fields.read(SEQUENCE))
        val validity = fields.read(SEQUENCE)
        val times = Der(der, validity.start, validity.end)
        times.readAny() // not before
        val notAfter = times.readAny()
        val subject = names(der, fields.read(SEQUENCE))
        return Summary(
            subjectCommonName = subject[COMMON_NAME],
            subjectOrganization = subject[ORGANIZATION],
            issuerCommonName = issuer[COMMON_NAME],
            issuerOrganization = issuer[ORGANIZATION],
            notAfterEpochSeconds = epochSecondsOf(der, notAfter),
        )
    }

    /** A Name's attributes by OID (the last of each kind wins, as the most specific). */
    private fun names(
        der: ByteArray,
        name: Element,
    ): Map<String, String> {
        val out = HashMap<String, String>()
        val sets = Der(der, name.start, name.end)
        while (sets.hasMore()) {
            val set = sets.read(SET)
            val attributes = Der(der, set.start, set.end)
            while (attributes.hasMore()) {
                val attribute = attributes.read(SEQUENCE)
                val parts = Der(der, attribute.start, attribute.end)
                val oid = parts.read(OID)
                val value = parts.readAny()
                val key = der.copyOfRange(oid.start, oid.end).toHex()
                stringOf(der, value)?.let { out[key] = it }
            }
        }
        return out
    }

    private fun stringOf(
        der: ByteArray,
        value: Element,
    ): String? {
        val bytes = der.copyOfRange(value.start, value.end)
        return when (value.tag) {
            UTF8_STRING, PRINTABLE_STRING, IA5_STRING, T61_STRING -> {
                bytes.decodeToString()
            }

            BMP_STRING -> {
                val chars = CharArray(bytes.size / 2) { i -> (((bytes[2 * i].toInt() and 0xFF) shl 8) or (bytes[2 * i + 1].toInt() and 0xFF)).toChar() }
                chars.concatToString()
            }

            else -> {
                null
            }
        }
    }

    /** UTCTime (`YYMMDDHHMMSSZ`, years 1950 to 2049) or GeneralizedTime (`YYYYMMDDHHMMSSZ`). */
    private fun epochSecondsOf(
        der: ByteArray,
        time: Element,
    ): Long? {
        val text = der.copyOfRange(time.start, time.end).decodeToString()
        if (!text.endsWith('Z')) return null
        val digits = text.dropLast(1)
        val (year, rest) =
            when (time.tag) {
                UTC_TIME -> {
                    if (digits.length != 12) return null
                    val yy = digits.substring(0, 2).toIntOrNull() ?: return null
                    (if (yy >= 50) 1900 + yy else 2000 + yy) to digits.substring(2)
                }

                GENERALIZED_TIME -> {
                    if (digits.length != 14) return null
                    (digits.substring(0, 4).toIntOrNull() ?: return null) to digits.substring(4)
                }

                else -> {
                    return null
                }
            }
        val month = rest.substring(0, 2).toIntOrNull() ?: return null
        val day = rest.substring(2, 4).toIntOrNull() ?: return null
        val hour = rest.substring(4, 6).toIntOrNull() ?: return null
        val minute = rest.substring(6, 8).toIntOrNull() ?: return null
        val second = rest.substring(8, 10).toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31 || hour > 23 || minute > 59 || second > 60) return null
        return daysFromCivil(year, month, day) * 86_400L + hour * 3_600L + minute * 60L + second
    }

    /** Days since 1970-01-01 of a proleptic Gregorian date (Howard Hinnant's algorithm). */
    private fun daysFromCivil(
        year: Int,
        month: Int,
        day: Int,
    ): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    private class Element(
        val tag: Int,
        val start: Int,
        val end: Int,
    )

    /** A cursor over the DER elements in `bytes[from, to)`. */
    private class Der(
        private val bytes: ByteArray,
        private var at: Int = 0,
        private val to: Int = bytes.size,
    ) {
        fun hasMore(): Boolean = at < to

        fun peekTag(): Int = bytes[at].toInt() and 0xFF

        fun read(tag: Int): Element {
            val element = readAny()
            require(element.tag == tag) { "Expected tag $tag, got ${element.tag}" }
            return element
        }

        fun readAny(): Element {
            require(at < to) { "Nothing left" }
            val tag = bytes[at++].toInt() and 0xFF
            require(tag and 0x1F != 0x1F) { "Multi-byte tags are not used here" }
            var length = bytes[at++].toInt() and 0xFF
            if (length and 0x80 != 0) {
                val count = length and 0x7F
                require(count in 1..3) { "Unsupported length" }
                length = 0
                repeat(count) { length = (length shl 8) or (bytes[at++].toInt() and 0xFF) }
            }
            val start = at
            val end = start + length
            require(end <= to) { "Element runs past its parent" }
            at = end
            return Element(tag, start, end)
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private const val SEQUENCE = 0x30
    private const val SET = 0x31
    private const val INTEGER = 0x02
    private const val OID = 0x06
    private const val VERSION_TAG = 0xA0
    private const val UTF8_STRING = 0x0C
    private const val PRINTABLE_STRING = 0x13
    private const val T61_STRING = 0x14
    private const val IA5_STRING = 0x16
    private const val BMP_STRING = 0x1E
    private const val UTC_TIME = 0x17
    private const val GENERALIZED_TIME = 0x18

    // 2.5.4.3 and 2.5.4.10, as DER OID bytes in hex.
    private const val COMMON_NAME = "550403"
    private const val ORGANIZATION = "55040a"
}
