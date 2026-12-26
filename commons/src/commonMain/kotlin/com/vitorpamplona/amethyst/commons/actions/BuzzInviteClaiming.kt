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

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.buzz.invite.BuzzInviteClaim
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** What a Buzz workspace asks a new member to accept (`GET /api/join-policy`). */
data class BuzzJoinPolicy(
    val version: String,
    val termsMarkdown: String?,
    val privacyMarkdown: String?,
    val ageAttestationRequired: Boolean,
)

/** How a Buzz invite claim ended. */
sealed interface BuzzInviteClaimResult {
    /** A member now: joined with this claim, or [alreadyMember] before it (no use spent). */
    data class Joined(
        val alreadyMember: Boolean,
        val role: String?,
    ) : BuzzInviteClaimResult

    /** The relay said no; [error] is its slug ([BuzzInviteClaim.ERROR_EXPIRED], …) or the HTTP status. */
    data class Refused(
        val error: String,
    ) : BuzzInviteClaimResult
}

/**
 * The request and answer shapes of Buzz's invite HTTP API (`crates/buzz-relay/src/api/invites.rs`),
 * kept apart from the transport so every platform reads them the same way.
 */
object BuzzInviteClaimRules {
    /** The join policy's body: `{}` (or a 404) when the workspace has none. */
    fun parsePolicy(body: String): BuzzJoinPolicy? {
        val policy = objectOf(body)?.get("policy") as? JsonObject ?: return null
        val version = policy["version"]?.stringOrNull() ?: return null
        return BuzzJoinPolicy(
            version = version,
            termsMarkdown = policy["terms_markdown"]?.stringOrNull()?.ifBlank { null },
            privacyMarkdown = policy["privacy_markdown"]?.stringOrNull()?.ifBlank { null },
            ageAttestationRequired = (policy["age_attestation_required"] as? JsonPrimitive)?.content == "true",
        )
    }

    /**
     * The policy from `GET /api/join-policy`'s HTTP [code] and [body]. Only a 404 (a relay without
     * the endpoint) or a 200 without a `policy` (`{}`) means the workspace has none; any other answer
     * (a 5xx, a proxy's error page, a policy that doesn't parse) throws, so the caller reads it again
     * instead of claiming as if there were nothing to accept.
     */
    fun policyFromResponse(
        code: Int,
        body: String,
    ): BuzzJoinPolicy? {
        if (code == 404) return null
        if (code !in 200..299) throw IllegalStateException("join policy: HTTP $code")
        val answer = objectOf(body) ?: throw IllegalStateException("join policy: unreadable answer")
        if (answer["policy"] == null) return null
        return parsePolicy(body) ?: throw IllegalStateException("join policy: unreadable policy")
    }

    /** `POST /api/invites/accept-policy`'s body: the invite, the version shown, the age answer. */
    fun acceptBody(
        code: String,
        policy: BuzzJoinPolicy,
        ageConfirmed: Boolean,
    ): String =
        buildJsonObject {
            put("code", code)
            put("policy_version", policy.version)
            put("age_confirmed", ageConfirmed)
        }.toString()

    /** The receipt an accepted policy returns, or null. */
    fun parseReceipt(body: String): String? = objectOf(body)?.get("receipt")?.stringOrNull()

    /** `POST /api/invites/claim`'s body, the bytes its NIP-98 payload hash covers. */
    fun claimBody(
        code: String,
        receipt: String?,
    ): String =
        buildJsonObject {
            put("code", code)
            receipt?.let { put("policy_receipt", it) }
        }.toString()

    /** A claim's answer, from its HTTP [status] and [body]. */
    fun parseClaim(
        status: Int,
        body: String,
    ): BuzzInviteClaimResult {
        if (status !in 200..299) return refusal(status, body)
        val tree = objectOf(body)
        return BuzzInviteClaimResult.Joined(
            alreadyMember = tree?.get("status")?.stringOrNull() == BuzzInviteClaim.STATUS_ALREADY_MEMBER,
            role = tree?.get("role")?.stringOrNull(),
        )
    }

    /** A refused request, by the relay's error slug or else its HTTP [status]. */
    fun refusal(
        status: Int,
        body: String,
    ): BuzzInviteClaimResult.Refused = BuzzInviteClaimResult.Refused(BuzzInviteClaim.errorOf(body) ?: objectOf(body)?.get("error")?.stringOrNull() ?: "HTTP $status")

    private fun objectOf(body: String): JsonObject? = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()

    private fun JsonElement.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/** Whether this platform claims Buzz invites itself; where not, the invite opens in the browser. */
expect val buzzInviteClaimSupported: Boolean

/** The join policy of the workspace at [httpBase] (`https://<host>`), or null when it has none. */
expect suspend fun IRoleBasedHttpClientBuilder.fetchBuzzJoinPolicy(httpBase: String): BuzzJoinPolicy?

/**
 * Accepts [policy] (when the workspace has one) and claims the invite [code] at [httpBase], the
 * claim NIP-98 signed by [httpAuth]. Call only once the reader agreed to [policy] and answered its
 * age question: [ageConfirmed] is their answer. Only call it where [buzzInviteClaimSupported].
 */
expect suspend fun IRoleBasedHttpClientBuilder.claimBuzzInvite(
    httpBase: String,
    code: String,
    policy: BuzzJoinPolicy?,
    ageConfirmed: Boolean,
    httpAuth: suspend (url: String, method: String, body: ByteArray?) -> HTTPAuthorizationEvent,
): BuzzInviteClaimResult
