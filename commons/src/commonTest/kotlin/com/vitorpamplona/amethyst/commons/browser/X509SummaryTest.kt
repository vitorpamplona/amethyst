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

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Certificates made with OpenSSL 3.0 for this test; the expected fields are OpenSSL's own reading. */
@OptIn(ExperimentalEncodingApi::class)
class X509SummaryTest {
    // subject CN=primal.net, O=Primal; issuer C=US, O=Example Trust, CN=Example Root CA;
    // a v1 certificate (no version field); notAfter 2028-07-22 01:36:10Z as a UTCTime.
    private val leaf = Base64.decode("MIICDjCB9wICEjQwDQYJKoZIhvcNAQELBQAwPzELMAkGA1UEBhMCVVMxFjAUBgNVBAoMDUV4YW1wbGUgVHJ1c3QxGDAWBgNVBAMMD0V4YW1wbGUgUm9vdCBDQTAeFw0yNjExMzAwMTM2MTBaFw0yODA3MjIwMTM2MTBaMCYxEzARBgNVBAMMCnByaW1hbC5uZXQxDzANBgNVBAoMBlByaW1hbDBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABPv6JH4/NzRuZ5SEUzsZOcfIo4PpieZf3uZteXFsJL47/o7Ww5ffpkHtFUayr2TJOteN3xnqdJS2C6QrBHgyXh4wDQYJKoZIhvcNAQELBQADggEBADt2t+5WekNPk8w4xvN2Xkk1SdSs6UPFAJeSmH5lJxAN7AK3gzUda7aIpYpi5nFSejPxKNiWMEhLyZ47b7IZBLzG8RdQbFyAoJQyIIZ3qcl/FGh/3mzcz06xwlt/WB2NX/Q67j64xPe66ugOewdX0AeDaO2eFvwQJf8gAtt3sYylbKF+Z1rCXipToL55KjtiHdEMUPt+twv1NrQfxWBKvKA3S/MXtA8PZM3a6GEFOUfufV1ruzb2SkQYTkbDH899WcF/OKhwzXCyWxsYLz6E9FP7WnYxsMNDWUdYTLmhrGEcUIjSLrLHaHkv+liqoeZXpQGxdd6zbrmzIbr9YGJ7Omg=")

    // Self-signed, subject and issuer O=Only Org with no common name; notAfter 2067-12-25 01:36:10Z,
    // past 2049, so a GeneralizedTime.
    private val far = Base64.decode("MIIBfDCCASOgAwIBAgIUaW7I8IBgL9KRgkeuVUl0VAPKzB0wCgYIKoZIzj0EAwIwEzERMA8GA1UECgwIT25seSBPcmcwIBcNMjYxMTMwMDEzNjEwWhgPMjA2NzEyMjUwMTM2MTBaMBMxETAPBgNVBAoMCE9ubHkgT3JnMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEQ/iE1j0cdn9xb5rUB2kJ5LlCMN49RCG0NAbkZw5qM8euPEtK7boFJCm9T5Bu21ST7luh/6cbDJ3WW3UsA+FZx6NTMFEwHQYDVR0OBBYEFApc9TE/H7J2YU0cqXtItq45GVi8MB8GA1UdIwQYMBaAFApc9TE/H7J2YU0cqXtItq45GVi8MA8GA1UdEwEB/wQFMAMBAf8wCgYIKoZIzj0EAwIDRwAwRAIgAcK2kmLpSuXfeGprZl6LVHnSC5PZdLLY0xGN2fVyEAkCIFHLDpPFJuNw6A8C2Z32ra9f7VcNGPsGCijCeKyH1iuo")

    // The RSA CA that signed [leaf]: lengths in the long form, and a v3 version field.
    private val ca = Base64.decode("MIIDXzCCAkegAwIBAgIUAu3P4uis9/aax6uAVNRQsMig8gYwDQYJKoZIhvcNAQELBQAwPzELMAkGA1UEBhMCVVMxFjAUBgNVBAoMDUV4YW1wbGUgVHJ1c3QxGDAWBgNVBAMMD0V4YW1wbGUgUm9vdCBDQTAeFw0yNjExMzAwMTM2MDJaFw0zNjExMjcwMTM2MDJaMD8xCzAJBgNVBAYTAlVTMRYwFAYDVQQKDA1FeGFtcGxlIFRydXN0MRgwFgYDVQQDDA9FeGFtcGxlIFJvb3QgQ0EwggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIBAQCiYiA2P7TLbr5A77wC/3vWH37wdXzODqLHnXLMWcvQnDUblmr/G5S+J1X03w3tajQ+AhT+WZtuJvBCXMk9taW5EYE05isfTj+qT5KbKdmxXdRCBRPjkpREYduLtn9MN5KnhlDOm9217iVI3/ZA+IQ7NkkJvU6Xy4RZaLnwa2uP7KZ3CjuvPgqBu2boQf6YxaT0lJDgvHyqiHV1iIc47n9LZ8NBlKPY8R9aGxf5tbYa3lyBXJdlF98Gzb2DsanaQI2zq849m4oCoU9kZFsh0pHsv91gjfB73Xad+GGZFWfOn86Px7F/lj5uZ+7IuvmgcG3DBHxZZGIO3FINvCNOdL7vAgMBAAGjUzBRMB0GA1UdDgQWBBS5MGN/CKknXXqUePP+lGvIUWzb8zAfBgNVHSMEGDAWgBS5MGN/CKknXXqUePP+lGvIUWzb8zAPBgNVHRMBAf8EBTADAQH/MA0GCSqGSIb3DQEBCwUAA4IBAQA7XxBs4bDyNl24Mh2X3r8my20F+KELg0GMnD02VwPfu3tbKkgTgc64iA/BaPl9CfGn8QI//zcqLK50JRqSr97PXx55MWTlJ+PZaWATsQ6HjKGUfKlQugPi4UKtHDfzLUNtv5TwwunfgDp1mGCzLYWz7PMW3n4b3Q0qT4ThMIOa4ljKPkKa2n0zTmV1n3xMIGO96+DqJQAxHy9PzNILi7ToBD+3qkX+lUNVfHlz3VINeEFcxN88wbiCWPG+4orND/5+wGNUpQXKANOAcimlIy+GCPnXocrjtut0Iitsd2EpSg2eM9lN+s3vGV3DnIyAQ8G249tuROZWhfDt+Q5airBe")

    @Test
    fun readsSubjectIssuerAndAUtcTimeExpiry() {
        val summary = assertNotNull(X509Summary.parse(leaf))
        assertEquals("primal.net", summary.subjectCommonName)
        assertEquals("Primal", summary.subjectOrganization)
        assertEquals("Example Root CA", summary.issuerCommonName)
        assertEquals("Example Trust", summary.issuerOrganization)
        assertEquals(1847842570L, summary.notAfterEpochSeconds)
        assertEquals("primal.net", summary.issuedTo)
        assertEquals("Example Trust", summary.issuedBy)
    }

    @Test
    fun readsAGeneralizedTimeAndFallsBackToTheOrganization() {
        val summary = assertNotNull(X509Summary.parse(far))
        assertNull(summary.subjectCommonName)
        assertEquals("Only Org", summary.issuedTo)
        assertEquals("Only Org", summary.issuedBy)
        assertEquals(3092002570L, summary.notAfterEpochSeconds)
    }

    @Test
    fun readsAVersion3Certificate() {
        val summary = assertNotNull(X509Summary.parse(ca))
        assertEquals("Example Root CA", summary.subjectCommonName)
        assertEquals("Example Trust", summary.issuedBy)
    }

    @Test
    fun refusesWhatIsNotACertificate() {
        assertNull(X509Summary.parse(ByteArray(0)))
        assertNull(X509Summary.parse(byteArrayOf(0x30, 0x03, 0x02, 0x01)))
        assertNull(X509Summary.parse(leaf.copyOf(leaf.size / 2)))
        assertNull(X509Summary.parse("not a certificate".encodeToByteArray()))
    }
}
