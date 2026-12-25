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

import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5f
import com.vitorpamplona.quartz.nip5fSocketSigner.UnixSocketConnection
import com.vitorpamplona.quartz.nip5fSocketSigner.UnixSocketConnector
import com.vitorpamplona.quartz.nip5fSocketSigner.UnixSocketListener
import com.vitorpamplona.quartz.nip5fSocketSigner.defaultSocketPath
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnector
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fListener
import java.nio.file.Path

/** [LocalSignerPort] over JDK Unix domain sockets (Linux, macOS, Windows 10+). */
object JvmLocalSignerPort : LocalSignerPort {
    override fun defaultSocketPath(): String = Nip5f.defaultSocketPath().toString()

    override fun connector(socketPath: String): Nip5fConnector = UnixSocketConnector(Path.of(socketPath))

    override fun isListening(socketPath: String): Boolean = UnixSocketConnection.isListening(Path.of(socketPath))

    override fun listen(socketPath: String): Nip5fListener = UnixSocketListener.bind(Path.of(socketPath))
}
