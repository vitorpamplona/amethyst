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
package com.vitorpamplona.amethyst.commons.relayClient.auth

import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthContext
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthVerdict
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * Whether a crawl client (Event Sync, Cashu wallet discovery) answers [relayUrl]'s AUTH challenge
 * as the account. A crawl dials every relay the cache has ever heard of, most of them named by
 * other people, and nobody is there to answer a prompt. So it signs only where the account's own
 * policy would without asking: the relay-auth ledger's verdict, where a relay in [myRelays] is
 * first-party and anything that would need a prompt (ASK) is a no. Under "decide per relay" a
 * stranger's relay is not authenticated; "always" keeps meaning every relay that asks, a
 * product choice the ledger owns.
 */
suspend fun crawlMayAuthenticate(
    ledger: RelayAuthPermissionLedger,
    relayUrl: NormalizedRelayUrl,
    myRelays: Set<NormalizedRelayUrl>,
): Boolean = ledger.decide(RelayAuthContext(relayUrl.url), isFirstParty = relayUrl in myRelays) == RelayAuthVerdict.ALLOW
