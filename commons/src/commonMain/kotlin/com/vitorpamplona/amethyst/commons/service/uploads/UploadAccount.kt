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
package com.vitorpamplona.amethyst.commons.service.uploads

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import kotlinx.coroutines.CoroutineScope

/**
 * What [ServerUploader] needs from the account an upload goes up for. The apps adapt their
 * [Account] ([uploadAccount]); amy builds one from its signer and its kind 10063 list, without an
 * [Account].
 */
interface UploadAccount {
    /** Signs the upload tokens, unless the caller forces another signer. */
    val signer: NostrSigner

    /** The servers the picker offered, in order: a Blossom upload falls back through them after the chosen one. */
    val offeredServers: List<ServerName>

    /** The account's Blossom servers (kind 10063), the targets of a mirror. */
    val mirrorServers: List<String>

    /** BUD-05: the user asked servers to optimize their media (`PUT /media`). */
    val optimizeMedia: Boolean

    /** BUD-04: the user asked for every upload to be mirrored to their other servers. */
    val mirrorUploads: Boolean

    /**
     * Where the background mirror runs, after the upload is done, so it never delays or fails it.
     * Null runs it before the upload returns: amy exits when its verb does.
     */
    val mirrorScope: CoroutineScope?
}

/** The app [Account] as an [UploadAccount]: its picker's servers, its settings and its scope. */
fun Account.uploadAccount(): UploadAccount {
    val account = this
    return object : UploadAccount {
        override val signer get() = account.signer
        override val offeredServers get() = account.blossomServers.hostNameFlow.value
        override val mirrorServers get() = account.blossomServers.flow.value
        override val optimizeMedia get() = account.settings.optimizeMediaOnUpload.value
        override val mirrorUploads get() = account.settings.mirrorUploadsToAllServers.value
        override val mirrorScope: CoroutineScope get() = account.scope
    }
}
