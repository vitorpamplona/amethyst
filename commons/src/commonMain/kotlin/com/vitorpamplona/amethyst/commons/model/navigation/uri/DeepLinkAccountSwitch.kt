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
package com.vitorpamplona.amethyst.commons.model.navigation.uri

/**
 * Which account an opened link asks to switch to, if any. `?account=npub…` on a `nostr:` (or
 * `marmot:`) link is how a notification opens its event under the account it was for. Anyone can
 * send such a link, though, and switching on it would let another app or a web page flip the
 * active account silently. So the parameter is honored only on an intent the app built itself
 * ([fromInternalIntent], checked by the platform against a secret the app put in it); on any other
 * link it is ignored and the link opens under the current account.
 */
object DeepLinkAccountSwitch {
    const val ACCOUNT_PARAMETER = "account"

    /** The npub to switch to before opening [uri], or null to open it under the current account. */
    fun accountToSwitchTo(
        uri: String,
        currentNpub: String?,
        fromInternalIntent: Boolean,
    ): String? {
        if (!fromInternalIntent) return null
        val npub = uri.findQueryParameterValue(ACCOUNT_PARAMETER) ?: return null
        return npub.takeIf { it != currentNpub }
    }
}
