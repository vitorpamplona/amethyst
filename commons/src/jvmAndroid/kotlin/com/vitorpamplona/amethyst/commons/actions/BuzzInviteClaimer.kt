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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.coroutines.executeAsync

/**
 * Redeems a `block/buzz` workspace invite natively, as Buzz's own web app does: read the join
 * policy, trade the reader's consent for an invite-bound receipt, then claim, NIP-98 signed
 * ([BuzzInviteClaimRules] holds the shapes). Every call goes to the invite's own host through
 * [okHttpClient], the app's client, so local-only and Tor settings apply to it.
 */
object BuzzInviteClaimer {
    private val JSON = "application/json".toMediaType()

    /** The workspace's join policy, or null when it has none; throws when it could not be read. */
    suspend fun fetchPolicy(
        httpBase: String,
        okHttpClient: (String) -> OkHttpClient,
    ): BuzzJoinPolicy? =
        withContext(Dispatchers.IO) {
            val url = "$httpBase/api/join-policy"
            okHttpClient(url)
                .newCall(
                    Request
                        .Builder()
                        .url(url)
                        .get()
                        .build(),
                ).executeAsync()
                .use { response ->
                    BuzzInviteClaimRules.policyFromResponse(response.code, response.body.string())
                }
        }

    suspend fun claim(
        httpBase: String,
        code: String,
        policy: BuzzJoinPolicy?,
        ageConfirmed: Boolean,
        okHttpClient: (String) -> OkHttpClient,
        httpAuth: suspend (url: String, method: String, body: ByteArray?) -> HTTPAuthorizationEvent,
    ): BuzzInviteClaimResult =
        withContext(Dispatchers.IO) {
            val receipt =
                if (policy == null) {
                    null
                } else {
                    val url = "$httpBase/api/invites/accept-policy"
                    val request =
                        Request
                            .Builder()
                            .url(url)
                            .post(BuzzInviteClaimRules.acceptBody(code, policy, ageConfirmed).toRequestBody(JSON))
                            .build()
                    okHttpClient(url).newCall(request).executeAsync().use { response ->
                        val body = response.body.string()
                        if (!response.isSuccessful) return@withContext BuzzInviteClaimRules.refusal(response.code, body)
                        BuzzInviteClaimRules.parseReceipt(body) ?: return@withContext BuzzInviteClaimRules.refusal(response.code, body)
                    }
                }

            // Signed over the URL as OkHttp sends it, so the NIP-98 `u` tag matches byte for byte.
            val httpUrl = "$httpBase/api/invites/claim".toHttpUrl()
            val url = httpUrl.toString()
            val bodyBytes = BuzzInviteClaimRules.claimBody(code, receipt).encodeToByteArray()
            val auth = httpAuth(url, "POST", bodyBytes)
            val request =
                Request
                    .Builder()
                    .url(httpUrl)
                    .addHeader("Authorization", auth.toAuthToken())
                    .post(bodyBytes.toRequestBody(JSON))
                    .build()
            okHttpClient(url).newCall(request).executeAsync().use { response ->
                BuzzInviteClaimRules.parseClaim(response.code, response.body.string())
            }
        }
}
