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
package com.vitorpamplona.amethyst.commons.localSigner

import com.vitorpamplona.amethyst.commons.connectedApps.nip46.InMemoryNip46ClientStore
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46ClientInfo
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LocalSignerHostTest {
    private val pubKey = "a".repeat(64)
    private val coordinate = "${Nip46PermissionAuthorizer.NIP5F_COORDINATE_PREFIX}:$pubKey:app"

    @Test
    fun aLoginOutlivesItsAccountBeingUnloadedUntilLogout() =
        runBlocking {
            val store = InMemoryNip46ClientStore()
            store.store(coordinate, Nip46ClientInfo(name = "app"))
            // No account is loaded, as while Amethyst starts.
            val host = LocalSignerHost({ emptyList() }, { null }, store, Nip46ConsentPrompter.Unanswered)

            assertEquals(true, host.isLoggedIn("app", pubKey), "error 10 for this request, not 4 for the login")
            assertNull(host.signerFor(pubKey))
            assertEquals(false, host.isLoggedIn("other", pubKey))

            host.logout("app", pubKey)
            assertEquals(false, host.isLoggedIn("app", pubKey))
            assertNull(store.load(coordinate))
        }
}
