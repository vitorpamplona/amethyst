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
package com.vitorpamplona.amethyst.commons.connectedApps.consent

import com.vitorpamplona.amethyst.commons.connectedApps.signers.SensitiveSignerOps
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SignerOpGrant

/**
 * Which grants a consent prompt may offer, decided once for the single prompt and the batch sheet
 * alike. A [SensitiveSignerOps] op gets "Allow once" and "for this session" only; the batch sheet
 * neither preselects nor remembers one.
 */
object SignerConsentChoices {
    /** Whether "Always allow", the timed grants and "Allow all" may be offered for [info]. */
    fun offersStandingGrant(info: SignerConsentInfo): Boolean = !SensitiveSignerOps.isSensitive(info.op)

    /** The requests the batch sheet starts with ticked: every one but the sensitive ones. */
    fun initiallySelected(pending: List<PendingConsent>): Set<String> = pending.filter { offersStandingGrant(it.info) }.mapTo(LinkedHashSet()) { it.token }

    /**
     * The grant an "Allow selected" tap gives [info]. With "Remember" on that is a standing grant
     * of the narrowest op the request offers, unless it is sensitive: those are allowed once.
     */
    fun batchGrant(
        info: SignerConsentInfo,
        remember: Boolean,
    ): SignerOpGrant {
        val remembered = info.narrowOp ?: info.op
        return if (remember && !SensitiveSignerOps.isSensitive(remembered)) SignerOpGrant.AllowForOp(remembered) else SignerOpGrant.AllowOnce
    }
}

/** Text an app chose for itself (a title, a d tag), made safe to show on one line of a prompt. */
object ConsentText {
    const val MAX_TITLE_CHARS = 64

    /**
     * [raw] on a single line: line breaks, tabs and other control or invisible format characters
     * become spaces, runs of spaces collapse, and anything past [max] characters is cut with an
     * ellipsis, so an author cannot push a fake second line ("Amethyst\nwants to …") into a prompt.
     */
    fun singleLine(
        raw: String,
        max: Int = MAX_TITLE_CHARS,
    ): String {
        val flat =
            buildString(raw.length) {
                for (c in raw) append(if (c.isISOControl() || c.isInvisibleFormat()) ' ' else c)
            }.replace(WHITESPACE, " ").trim()
        return if (flat.length <= max) flat else flat.take(max - 1).trimEnd() + "…"
    }

    private val WHITESPACE = Regex("\\s+")

    // Line/paragraph separators, bidi controls and zero-width characters (not ISO controls).
    private fun Char.isInvisibleFormat(): Boolean =
        this == '\u2028' ||
            this == '\u2029' ||
            this in '\u200B'..'\u200F' ||
            this in '\u202A'..'\u202E' ||
            this in '\u2066'..'\u2069' ||
            this == '\u2060' ||
            this == '\uFEFF' ||
            this == '\u061C'
}
