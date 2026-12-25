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

import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnector
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fListener

/**
 * The computer's NIP-5F socket (`~/.local/share/nostr/signer.sock`, or `$NOSTR_SIGNER_SOCKET`):
 * where Amethyst finds a local signer to log in with, and where it serves as one for other
 * programs. Desktop has one ([JvmLocalSignerPort]); Android and iOS pass null.
 */
interface LocalSignerPort {
    /** The socket every client on this computer uses by default. */
    fun defaultSocketPath(): String

    /** A connector to the signer at [socketPath]. */
    fun connector(socketPath: String): Nip5fConnector

    /** True when a signer answers at [socketPath] right now. */
    fun isListening(socketPath: String): Boolean

    /**
     * Starts listening at [socketPath]. Throws
     * [com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSocketInUseException] when
     * another signer already does: signers MUST NOT take over each other's socket.
     */
    fun listen(socketPath: String): Nip5fListener
}
