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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import kotlin.concurrent.Volatile

/**
 * Options of the whole run that code far from the command line asks for. A run is one command, so
 * they are process-wide; [runCli] sets them anew each time, and one run never sees another's.
 */
object RunOptions {
    /**
     * `--auth` ([RelayAuthPolicy.ALWAYS]) or `--no-auth` ([RelayAuthPolicy.NEVER]): how this run answers
     * NIP-42 challenges, whatever the account saved. Null follows the account ([RelayAuthGate]).
     */
    @Volatile
    var auth: RelayAuthPolicy? = null

    /** `--password-file`: where [com.vitorpamplona.amethyst.cli.secrets.KeyPassword] reads a key's password from. */
    @Volatile
    var keyPasswordFile: String? = null
        private set

    /** `--data-dir`: the folder that stands in for `~/.amy` ([DataDir.DEFAULT_ROOT]). */
    @Volatile
    var dataDir: String? = null
        private set

    /** `--no-open`: `--nip07` prints its page's address and leaves opening it to the user. */
    @Volatile
    var noOpen: Boolean = false
        private set

    fun reset(globals: GlobalArgs) {
        auth = globals.auth
        keyPasswordFile = globals.passwordFile
        dataDir = globals.dataDir
        noOpen = globals.noOpen
    }
}
