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
package com.vitorpamplona.amethyst.commons.service.upload.blossom

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.service.upload.BlossomBlobClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * "Mirror uploads to all servers" (BUD-04): once an upload is finished, every *other* Blossom
 * server in the user's kind-10063 list is asked to pull the blob. Pure background redundancy: it
 * runs after the upload, never delays or fails it, and swallows each server's failure. Shared so
 * the setting does the same on every platform.
 */
object BlossomUploadMirror {
    /**
     * Whether an upload should be mirrored: the user asked for it, the account's own signer made
     * it (a forced signer, as for a NIP-46 draft, is not asked again), and it is not in a Buzz
     * workspace, whose blobs are private to it.
     */
    fun wanted(
        account: Account,
        buzzWorkspace: Boolean,
        forcedSigner: NostrSigner?,
    ): Boolean = !buzzWorkspace && forcedSigner == null && account.settings.mirrorUploadsToAllServers.value

    /**
     * The servers to mirror to: the user's [configured] ones on another domain than [primary].
     * Only the kind-10063 list, never the default servers the upload picker falls back to, so
     * nothing goes to a public server the user never chose.
     */
    fun targets(
        primary: String,
        configured: List<String>,
    ): List<String> {
        val primaryDomain = BlossomServerUrl.domain(primary)
        return configured.filter { BlossomServerUrl.domain(it) != primaryDomain }.distinct()
    }

    /**
     * Mirrors the blob at [sourceUrl] to the user's other servers. [sha256] names it; without one
     * the URL's file name must be the hash. One `t=upload` token serves every target: upload
     * tokens are not server-scoped and last an hour, so a remote signer is asked once.
     */
    suspend fun mirror(
        sourceUrl: String?,
        sha256: String?,
        size: Long?,
        contentType: String?,
        primary: String,
        account: Account,
        clientFor: (serverBaseUrl: String) -> BlossomBlobClient,
    ) {
        val url = sourceUrl ?: return
        val hash = sha256 ?: url.substringAfterLast('/').substringBefore('.')
        if (hash.length != 64) return

        val targets = targets(primary, account.blossomServers.flow.value)
        if (targets.isEmpty()) return

        val auth = account.createBlossomUploadAuth(hash, size ?: 0L, "Mirror $hash").toAuthorizationHeader()
        // All at once: each server takes as long as it needs to fetch the blob, so one at a time
        // would leave the last server waiting for every other one.
        coroutineScope {
            targets.forEach { target ->
                launch {
                    try {
                        clientFor(target).mirrorOrUpload(url, hash, contentType ?: OCTET_STREAM, target, auth)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w(TAG, "Failed to mirror $hash to $target", e)
                    }
                }
            }
        }
    }

    private const val TAG = "BlossomUploadMirror"
    private const val OCTET_STREAM = "application/octet-stream"
}
