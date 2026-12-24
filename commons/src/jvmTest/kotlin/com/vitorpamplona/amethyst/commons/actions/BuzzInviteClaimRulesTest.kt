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

import com.vitorpamplona.quartz.buzz.invite.BuzzInviteClaim
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BuzzInviteClaimRulesTest {
    @Test
    fun aWorkspaceWithNoPolicyAsksForNothing() {
        assertNull(BuzzInviteClaimRules.parsePolicy("{}"))
        assertNull(BuzzInviteClaimRules.parsePolicy("not json"))
    }

    @Test
    fun onlyA404OrAnEmptyAnswerMeansNoPolicy() {
        assertNull(BuzzInviteClaimRules.policyFromResponse(404, "not found"))
        assertNull(BuzzInviteClaimRules.policyFromResponse(200, "{}"))
        assertEquals("v1", BuzzInviteClaimRules.policyFromResponse(200, """{"policy":{"version":"v1","age_attestation_required":false}}""")?.version)
    }

    @Test
    fun aFailedPolicyReadIsAnErrorNotAMissingPolicy() {
        // A 503 used to read as "no policy", so the claim went out without the receipt it needed and
        // every retry skipped the policy and failed again.
        assertFailsWith<IllegalStateException> { BuzzInviteClaimRules.policyFromResponse(503, "upstream down") }
        assertFailsWith<IllegalStateException> { BuzzInviteClaimRules.policyFromResponse(200, "<html>proxy</html>") }
        assertFailsWith<IllegalStateException> { BuzzInviteClaimRules.policyFromResponse(200, """{"policy":{}}""") }
    }

    @Test
    fun thePolicyCarriesItsTextVersionAndAgeQuestion() {
        val policy =
            BuzzInviteClaimRules.parsePolicy(
                """{"policy":{"terms_markdown":"Be kind.","privacy_markdown":"","age_attestation_required":true,"version":"v3"}}""",
            )!!
        assertEquals("v3", policy.version)
        assertEquals("Be kind.", policy.termsMarkdown)
        assertNull(policy.privacyMarkdown)
        assertTrue(policy.ageAttestationRequired)
    }

    @Test
    fun theAcceptanceNamesTheVersionShown() {
        val policy = BuzzJoinPolicy("v3", "t", null, false)
        assertEquals(
            """{"code":"abc","policy_version":"v3","age_confirmed":false}""",
            BuzzInviteClaimRules.acceptBody("abc", policy, ageConfirmed = false),
        )
        assertEquals("r1", BuzzInviteClaimRules.parseReceipt("""{"receipt":"r1"}"""))
    }

    @Test
    fun theClaimCarriesTheReceiptOnlyWhenThereIsOne() {
        assertEquals("""{"code":"abc"}""", BuzzInviteClaimRules.claimBody("abc", null))
        assertEquals("""{"code":"abc","policy_receipt":"r1"}""", BuzzInviteClaimRules.claimBody("abc", "r1"))
    }

    @Test
    fun aClaimJoinsOrFindsYouAlreadyIn() {
        val joined = BuzzInviteClaimRules.parseClaim(200, """{"status":"joined","role":"member","community_id":"c"}""")
        assertEquals(BuzzInviteClaimResult.Joined(alreadyMember = false, role = "member"), joined)
        val already = BuzzInviteClaimRules.parseClaim(200, """{"status":"${BuzzInviteClaim.STATUS_ALREADY_MEMBER}"}""")
        assertTrue((already as BuzzInviteClaimResult.Joined).alreadyMember)
    }

    @Test
    fun aRefusalKeepsTheRelaysReason() {
        assertEquals(
            BuzzInviteClaimResult.Refused(BuzzInviteClaim.ERROR_EXHAUSTED),
            BuzzInviteClaimRules.parseClaim(403, """{"error":"${BuzzInviteClaim.ERROR_EXHAUSTED}"}"""),
        )
        val bare = BuzzInviteClaimRules.parseClaim(502, "")
        assertEquals(BuzzInviteClaimResult.Refused("HTTP 502"), bare)
        assertFalse(bare is BuzzInviteClaimResult.Joined)
    }
}
