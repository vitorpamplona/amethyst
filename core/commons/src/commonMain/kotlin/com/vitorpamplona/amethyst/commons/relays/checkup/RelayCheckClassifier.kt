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
package com.vitorpamplona.amethyst.commons.relays.checkup

import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DONE_REASON_AUTH_REFUSED
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DONE_REASON_EOSE
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.collections.immutable.toImmutableList

/**
 * The Checkup's pure rules: how a relay's answers become [WriteOutcome]s, [RelayReach]es,
 * [CheckStatus]es, [RelayVerdict]s, [RoleSummary]s and [FindabilityRow]s. Extracted from the
 * assistant's relay tests (`ConfigToolServer.writeVerdictOf`/`verdictOf`), which now call these.
 * No I/O, so every rule has a unit test.
 */
object RelayCheckClassifier {
    /** Above these a relay that works is called slow. */
    const val SLOW_CONNECT_MS = 2_000
    const val SLOW_READ_MS = 5_000L

    private val PAYMENT_WORDS = listOf("payment", "paid", "pay ", "subscri", "invoice", "admission")

    /** True when a relay's refusal talks about paying. */
    fun mentionsPayment(message: String?): Boolean {
        val text = message?.trim()?.lowercase() ?: return false
        return PAYMENT_WORDS.any { it in text }
    }

    // Phrases, not bare words: "not allowed" or "follow" alone also say "kind 20166 not allowed" or
    // "does not follow NIP-01", which are not about who may post.
    private val RESTRICTION_WORDS =
        listOf(
            "web of trust",
            "web-of-trust",
            "followed by",
            "not followed",
            "follows of",
            "follow list",
            "whitelist",
            "allowlist",
            "allow list",
            "not allowed to post",
            "not allowed to write",
            "not allowed to publish",
            "members only",
            "member only",
            "only members",
            "not a member",
            "invite",
            "trusted",
        )
    private val WOT = Regex("\\bwot\\b")

    /**
     * True when a refusal says the relay only takes events from some people: a web of trust
     * ("not in web of trust", "you must be followed by…"), an allow list, members, invitees.
     */
    fun mentionsRestriction(message: String?): Boolean {
        val text = message?.trim()?.lowercase() ?: return false
        return RESTRICTION_WORDS.any { it in text } || WOT.containsMatchIn(text)
    }

    /** True when a relay's refusal uses NIP-01's `restricted:` or `blocked:` prefix, or says who it takes. */
    fun isRestriction(message: String?): Boolean {
        val prefix =
            message
                ?.trim()
                ?.lowercase()
                ?.substringBefore(':')
                ?.trim() ?: return false
        return prefix == "restricted" || prefix == "blocked" || mentionsRestriction(message)
    }

    /** The relay's answer to a probe event; [paidRelay] is its NIP-11 `payment_required`, when read. */
    fun writeOutcomeOf(
        result: PublishResult,
        paidRelay: Boolean?,
    ): WriteOutcome {
        if (result.accepted) return WriteOutcome.ACCEPTED
        if (result.message == PublishResult.NO_RESPONSE) return WriteOutcome.NO_ANSWER
        if (result.isTransportFailure) return WriteOutcome.UNREACHABLE
        val message = result.message.trim().lowercase()
        val prefix = message.substringBefore(':').trim()
        return when {
            prefix == "auth-required" -> WriteOutcome.AUTH_REQUIRED

            prefix == "rate-limited" || result.retryAfterMs != null -> WriteOutcome.RATE_LIMITED

            prefix == "pow" -> WriteOutcome.POW

            mentionsPayment(message) -> WriteOutcome.PAYMENT_REQUIRED

            (prefix == "restricted" || prefix == "blocked") && paidRelay == true -> WriteOutcome.PAYMENT_REQUIRED

            // NIP-01's `restricted:` is about who writes; `blocked:` may be a kind as well, so only its words decide.
            prefix == "restricted" -> WriteOutcome.RESTRICTED

            mentionsRestriction(message) -> WriteOutcome.RESTRICTED

            else -> WriteOutcome.REJECTED
        }
    }

    /**
     * How a read went: [error] is the exception the fetch threw, [doneReason] the relay's terminal
     * reason from `fetchAllWithHooks` (null when it never finished), [served] how many events came.
     */
    fun reachOf(
        error: String?,
        doneReason: String?,
        served: Int,
    ): RelayReach =
        when {
            error != null -> RelayReach.OFFLINE

            doneReason == null -> if (served > 0) RelayReach.CONNECTED else RelayReach.TIMEOUT

            doneReason == DONE_REASON_EOSE -> RelayReach.CONNECTED

            doneReason.startsWith(DONE_REASON_AUTH_REFUSED) -> RelayReach.AUTH_REQUIRED

            // It served events first: connected, whatever it closed afterwards.
            doneReason.startsWith("closed") -> if (served > 0) RelayReach.CONNECTED else RelayReach.REFUSED

            else -> RelayReach.OFFLINE
        }

    /** The relay's own words in a terminal reason (`closed:<msg>` → `<msg>`), or null. */
    fun messageOf(doneReason: String?): String? = doneReason?.substringAfter(':', "")?.trim()?.ifBlank { null }

    fun connectsStatus(
        reach: RelayReach,
        connectMs: Int?,
        readMs: Long?,
    ): CheckStatus =
        when (reach) {
            RelayReach.BLOCKED, RelayReach.WAITING_FOR_TOR -> CheckStatus.NOT_TESTED
            RelayReach.OFFLINE, RelayReach.TIMEOUT, RelayReach.REFUSED -> CheckStatus.BAD
            RelayReach.AUTH_REQUIRED -> CheckStatus.WARN
            RelayReach.CONNECTED -> if (isSlow(connectMs, readMs)) CheckStatus.WARN else CheckStatus.GOOD
        }

    fun isSlow(
        connectMs: Int?,
        readMs: Long?,
    ) = (connectMs ?: 0) > SLOW_CONNECT_MS || (readMs ?: 0) > SLOW_READ_MS

    fun infoStatus(info: Nip11RelayInformation?): CheckStatus = if (info == null) CheckStatus.WARN else CheckStatus.GOOD

    fun writeStatus(outcome: WriteOutcome): CheckStatus =
        when (outcome) {
            WriteOutcome.ACCEPTED -> CheckStatus.GOOD
            WriteOutcome.NOT_TESTED -> CheckStatus.NOT_TESTED
            WriteOutcome.RATE_LIMITED, WriteOutcome.NO_ANSWER, WriteOutcome.PAYMENT_REQUIRED, WriteOutcome.AUTH_REQUIRED -> CheckStatus.WARN
            WriteOutcome.RESTRICTED, WriteOutcome.POW, WriteOutcome.REJECTED, WriteOutcome.UNREACHABLE -> CheckStatus.BAD
        }

    /** One replaceable on a relay: [foundAt] the newest `created_at` it served, [knownAt] the newest the app holds. */
    fun replaceableStateOf(
        foundAt: Long?,
        knownAt: Long,
    ): ReplaceableState =
        when {
            foundAt == null -> ReplaceableState.MISSING
            foundAt < knownAt -> ReplaceableState.STALE
            else -> ReplaceableState.CURRENT
        }

    fun replaceablesStatus(kinds: Map<Int, ReplaceableState>): CheckStatus =
        when {
            kinds.isEmpty() -> CheckStatus.NOT_TESTED
            kinds.values.any { it != ReplaceableState.CURRENT } -> CheckStatus.WARN
            else -> CheckStatus.GOOD
        }

    fun holdsStatus(
        found: Int,
        expected: Int,
    ): CheckStatus = if (found >= expected) CheckStatus.GOOD else CheckStatus.WARN

    /**
     * The privacy probe. A relay that must refuse is fine when it refused or served nothing; it leaks
     * when it served anything, which is a fault only where [mustKeepPrivate]. A relay that must serve is fine when it served, or had nothing to
     * serve ([holdsAny] false); it hides the user when it refused, or served nothing while it holds
     * the user's events for a logged-in reader. A read that never finished (error, or no EOSE or
     * CLOSED before the deadline) and served nothing proves neither: it is NOT_TESTED.
     */
    fun anonymousStatus(
        shouldRefuse: Boolean,
        served: Int,
        refused: Boolean,
        holdsAny: Boolean?,
        finished: Boolean = true,
        mustKeepPrivate: Boolean = true,
    ): CheckStatus =
        if (!finished && served == 0) {
            CheckStatus.NOT_TESTED
        } else if (shouldRefuse) {
            when {
                served > 0 -> if (mustKeepPrivate) CheckStatus.BAD else CheckStatus.NOT_TESTED

                refused -> CheckStatus.GOOD

                // Served nothing without refusing: proof only when it holds some for the user.
                holdsAny == true -> CheckStatus.GOOD

                else -> CheckStatus.NOT_TESTED
            }
        } else {
            when {
                served > 0 -> CheckStatus.GOOD
                refused -> CheckStatus.WARN
                holdsAny == true -> CheckStatus.WARN
                else -> CheckStatus.GOOD
            }
        }

    /** A search relay is judged on searching: it says it supports NIP-50 and answers a search. */
    fun searchStatus(
        supportsNip50: Boolean,
        answered: Boolean,
    ): CheckStatus = if (supportsNip50 && answered) CheckStatus.GOOD else CheckStatus.BAD

    fun sampleStatus(events: Int): CheckStatus = if (events > 0) CheckStatus.GOOD else CheckStatus.WARN

    /** A probe the relay accepted and handed back to the user is good; one it kept to itself is bad. */
    fun deliveredStatus(delivered: Boolean): CheckStatus = if (delivered) CheckStatus.GOOD else CheckStatus.BAD

    /** The user's deletion of the probe: gone is good, kept is worth a note, never a fault. */
    fun deletionStatus(deleted: Boolean): CheckStatus = if (deleted) CheckStatus.GOOD else CheckStatus.NOT_TESTED

    /** Other people's events on a private relay: any at all and it is a public one. */
    fun othersStatus(authors: Int): CheckStatus = if (authors > 0) CheckStatus.WARN else CheckStatus.GOOD

    /**
     * The share of the sampled follows' relay lists an indexer serves current: at least
     * [RoleExpectations.FOLLOWS_GOOD_RATIO] is good, at least [RoleExpectations.FOLLOWS_WARN_RATIO] a
     * warning, less is bad. An outdated copy counts as missing: it sends the app to relays the
     * follow left. No sample is NOT_TESTED.
     */
    fun followsListsStatus(
        current: Int,
        sampled: Int,
    ): CheckStatus {
        if (sampled <= 0) return CheckStatus.NOT_TESTED
        val ratio = current.toDouble() / sampled
        return when {
            ratio >= RoleExpectations.FOLLOWS_GOOD_RATIO -> CheckStatus.GOOD
            ratio >= RoleExpectations.FOLLOWS_WARN_RATIO -> CheckStatus.WARN
            else -> CheckStatus.BAD
        }
    }

    /** The roles strangers write to, where a relay that picks who may post limits who reaches the user. */
    fun isInboxRole(role: RelayRole) = role == RelayRole.INBOX || role == RelayRole.DM_INBOX

    /**
     * One relay's verdict in [role], from the [common] checks (connection, NIP-11, the user's own
     * write) and the role's own [checks]. The worst finding wins, in this order:
     *
     *  1. NOT_TESTED: blocked, waiting for Tor, or no connection check yet.
     *  2. OFFLINE: no connection, no answer, or a refusal with no login, payment or restriction to
     *     explain it.
     *  3. PAID / NEEDS_LOGIN: the read was refused, and NIP-11 or the refusal says why;
     *     TRUSTED_ONLY: an inbox that refused the user's own read as `restricted:`/`blocked:`.
     *  4. LEAKY: private storage served a stranger, anonymous or logged in with its own key.
     *  5. From a write the role needs (the user's own for the roles the user writes to, a stranger's
     *     for inbox and DM inbox): PAID / NEEDS_LOGIN / READ_ONLY / OFFLINE for the user's own;
     *     for a stranger's, STRANGERS_PAY when strangers must pay, TRUSTED_ONLY when the relay
     *     restricts who may post (a `restricted:`/`blocked:` OK, web-of-trust words, a login the
     *     stranger could not pass, or a plain refusal from a relay whose NIP-11 says
     *     `restricted_writes`), READ_ONLY for any other refusal.
     *  6. NOT_DELIVERED: it accepted the probe but never handed it to the user.
     *  7. NEEDS_LOGIN: an outbox that does not serve the user's events to a reader even after it
     *     logs in, or a key package relay that does not serve them to one who never logs in.
     *  8. POOR_INDEX / PARTIAL_INDEX: an indexer missing the follows' relay lists.
     *  9. PUBLIC: a private-storage relay that shows the user other people's posts.
     * 10. MISSING_DATA: a replaceable missing, events missing next to the role's other relays (not
     *     for DMs, [RoleExpectations.mustHoldWhatOthersHold]), a search that does not find the user, a sample read that came back empty.
     * 11. STALE: an older copy of a replaceable than the newest the app knows.
     * 12. NOT_PRIVATE / NO_DELETE: notes on a DM inbox that works, but served the user's gift wraps
     *     to a stranger, or kept the one the user deleted.
     * 13. SLOW: a slow connection or read, or a write the relay rate-limited or never answered.
     */
    fun verdictOf(
        role: RelayRole,
        common: List<RelayCheck>,
        checks: List<RelayCheck>,
    ): RelayVerdict {
        val connects = common.firstNotNullOfOrNull { it as? RelayCheck.Connects } ?: return RelayVerdict.NOT_TESTED
        val info = common.firstNotNullOfOrNull { it as? RelayCheck.Info }
        val paid = info?.paid == true
        val inbox = isInboxRole(role)
        when (connects.reach) {
            RelayReach.BLOCKED, RelayReach.WAITING_FOR_TOR -> {
                return RelayVerdict.NOT_TESTED
            }

            RelayReach.OFFLINE, RelayReach.TIMEOUT -> {
                return RelayVerdict.OFFLINE
            }

            RelayReach.AUTH_REQUIRED -> {
                return if (paid || mentionsPayment(connects.message)) RelayVerdict.PAID else RelayVerdict.NEEDS_LOGIN
            }

            RelayReach.REFUSED -> {
                return when {
                    paid || mentionsPayment(connects.message) -> RelayVerdict.PAID
                    info?.authRequired == true -> RelayVerdict.NEEDS_LOGIN
                    inbox && isRestriction(connects.message) -> RelayVerdict.TRUSTED_ONLY
                    else -> RelayVerdict.OFFLINE
                }
            }

            RelayReach.CONNECTED -> {}
        }

        val anonymous = checks.firstNotNullOfOrNull { it as? RelayCheck.Anonymous }
        val loggedInStranger = checks.firstNotNullOfOrNull { it as? RelayCheck.LoggedInStranger }
        val strangersRead = (anonymous != null && anonymous.shouldRefuse && anonymous.served > 0) || (loggedInStranger != null && loggedInStranger.served > 0)
        if (strangersRead && RoleExpectations.mustKeepPrivate(role)) return RelayVerdict.LEAKY

        var slow = RelayCheckClassifier.isSlow(connects.connectMs, connects.readMs)
        val own = if (RoleExpectations.writesOwn(role)) common.firstNotNullOfOrNull { (it as? RelayCheck.Write)?.takeIf { w -> !w.asStranger } } else null
        if (own != null) {
            when (own.outcome) {
                WriteOutcome.PAYMENT_REQUIRED -> {
                    return RelayVerdict.PAID
                }

                WriteOutcome.AUTH_REQUIRED -> {
                    return if (paid) RelayVerdict.PAID else RelayVerdict.NEEDS_LOGIN
                }

                WriteOutcome.RESTRICTED, WriteOutcome.REJECTED, WriteOutcome.POW -> {
                    return if (paid) RelayVerdict.PAID else RelayVerdict.READ_ONLY
                }

                WriteOutcome.UNREACHABLE -> {
                    return RelayVerdict.OFFLINE
                }

                WriteOutcome.RATE_LIMITED, WriteOutcome.NO_ANSWER -> {
                    slow = true
                }

                WriteOutcome.ACCEPTED, WriteOutcome.NOT_TESTED -> {}
            }
        }
        val stranger = checks.firstNotNullOfOrNull { (it as? RelayCheck.Write)?.takeIf { w -> w.asStranger } }
        if (stranger != null) {
            val restrictedWrites = info?.info?.limitation?.restricted_writes == true
            when (stranger.outcome) {
                WriteOutcome.PAYMENT_REQUIRED -> {
                    return if (inbox) RelayVerdict.STRANGERS_PAY else RelayVerdict.PAID
                }

                WriteOutcome.AUTH_REQUIRED -> {
                    return if (inbox) {
                        (if (paid) RelayVerdict.STRANGERS_PAY else RelayVerdict.TRUSTED_ONLY)
                    } else if (paid) {
                        RelayVerdict.PAID
                    } else {
                        RelayVerdict.NEEDS_LOGIN
                    }
                }

                WriteOutcome.RESTRICTED -> {
                    return if (inbox) {
                        (if (paid) RelayVerdict.STRANGERS_PAY else RelayVerdict.TRUSTED_ONLY)
                    } else if (paid) {
                        RelayVerdict.PAID
                    } else {
                        RelayVerdict.READ_ONLY
                    }
                }

                WriteOutcome.REJECTED, WriteOutcome.POW -> {
                    return if (inbox && restrictedWrites) {
                        RelayVerdict.TRUSTED_ONLY
                    } else if (paid) {
                        RelayVerdict.PAID
                    } else {
                        RelayVerdict.READ_ONLY
                    }
                }

                WriteOutcome.UNREACHABLE -> {
                    return RelayVerdict.OFFLINE
                }

                WriteOutcome.RATE_LIMITED, WriteOutcome.NO_ANSWER -> {
                    slow = true
                }

                WriteOutcome.ACCEPTED, WriteOutcome.NOT_TESTED -> {}
            }
        }

        val delivered = checks.firstNotNullOfOrNull { it as? RelayCheck.Delivered }
        if (delivered != null && !delivered.delivered) return RelayVerdict.NOT_DELIVERED

        if (anonymous != null && !anonymous.shouldRefuse && anonymous.status == CheckStatus.WARN) return RelayVerdict.NEEDS_LOGIN

        val follows = checks.firstNotNullOfOrNull { it as? RelayCheck.FollowsLists }
        if (follows?.status == CheckStatus.BAD) return RelayVerdict.POOR_INDEX
        if (follows?.status == CheckStatus.WARN) return RelayVerdict.PARTIAL_INDEX

        val others = checks.firstNotNullOfOrNull { it as? RelayCheck.OthersVisible }
        if (others != null && others.authors > 0) return RelayVerdict.PUBLIC

        val replaceables = checks.firstNotNullOfOrNull { it as? RelayCheck.Replaceables }
        val holds = checks.firstNotNullOfOrNull { (it as? RelayCheck.Holds)?.takeIf { h -> h.exact } }
        val search = checks.firstNotNullOfOrNull { it as? RelayCheck.Search }
        val sample = checks.firstNotNullOfOrNull { it as? RelayCheck.Sample }
        if (replaceables != null && replaceables.kinds.values.any { it == ReplaceableState.MISSING }) return RelayVerdict.MISSING_DATA
        if (holds != null && holds.missing > 0 && RoleExpectations.mustHoldWhatOthersHold(role)) return RelayVerdict.MISSING_DATA
        if (search != null && search.status == CheckStatus.BAD) return RelayVerdict.MISSING_DATA
        if (sample != null && sample.events == 0) return RelayVerdict.MISSING_DATA

        if (replaceables != null && replaceables.kinds.values.any { it == ReplaceableState.STALE }) return RelayVerdict.STALE

        if (strangersRead) return RelayVerdict.NOT_PRIVATE
        val deletion = checks.firstNotNullOfOrNull { it as? RelayCheck.Deletion }
        if (deletion != null && !deletion.deleted && RoleExpectations.shouldDelete(role)) return RelayVerdict.NO_DELETE
        return if (slow) RelayVerdict.SLOW else RelayVerdict.GOOD
    }

    /** True for the verdicts a role counts as a working relay: good, or good with a note (slow, trusted only). */
    fun isHealthy(verdict: RelayVerdict) = verdict.status == CheckStatus.GOOD

    /**
     * The role-level advice (plan §4, "Relay count per role"). [verdictOf] is each relay's verdict in
     * this role, null while it is still being checked. A role with fewer relays than its
     * [RelayRole.idealCount] is TOO_FEW and asks for the missing ones; a relay that fails is not a
     * missing one, its own verdict asks to replace it, so it never asks to grow the list past ideal.
     */
    fun roleSummaryOf(
        role: RelayRole,
        relays: List<NormalizedRelayUrl>,
        verdictOf: (NormalizedRelayUrl) -> RelayVerdict?,
    ): RoleSummary {
        val verdicts = relays.map(verdictOf)
        val healthy = verdicts.count { it != null && isHealthy(it) }
        val running = verdicts.any { it == null }
        val ideal = role.idealCount
        val advice =
            when {
                ideal == null -> RoleCountAdvice.OK
                relays.isEmpty() -> RoleCountAdvice.EMPTY
                running -> RoleCountAdvice.OK
                relays.size < ideal -> RoleCountAdvice.TOO_FEW
                relays.size > ideal && role.warnAboveIdeal -> RoleCountAdvice.MORE_THAN_IDEAL
                else -> RoleCountAdvice.OK
            }
        val toAdd =
            when (advice) {
                RoleCountAdvice.EMPTY -> ideal ?: 0
                RoleCountAdvice.TOO_FEW -> (ideal ?: 0) - relays.size
                else -> 0
            }
        val adviceStatus =
            when (advice) {
                // The data roles reach nobody with no relay; indexer and search fall back to the app's defaults.
                // Private storage is optional.
                RoleCountAdvice.EMPTY -> {
                    when {
                        role.optional -> CheckStatus.NOT_TESTED
                        role.warnAboveIdeal -> CheckStatus.BAD
                        else -> CheckStatus.WARN
                    }
                }

                RoleCountAdvice.TOO_FEW -> {
                    CheckStatus.WARN
                }

                RoleCountAdvice.OK, RoleCountAdvice.MORE_THAN_IDEAL -> {
                    CheckStatus.GOOD
                }
            }
        val status =
            if (running) {
                CheckStatus.RUNNING
            } else {
                (verdicts.mapNotNull { it?.status } + adviceStatus).maxBy { it.severity }
            }
        return RoleSummary(role, relays.toImmutableList(), healthy, advice, toAdd, status)
    }

    /**
     * One of the user's replaceables across the relays others look it up on: [states] is each
     * relay's copy compared with the newest the app holds. Relays that could not be read are left
     * out by the caller.
     */
    fun findabilityRowOf(
        kind: Int,
        states: Map<NormalizedRelayUrl, ReplaceableState>,
    ): FindabilityRow {
        val stale = states.filterValues { it == ReplaceableState.STALE }.keys.toImmutableList()
        val missing = states.filterValues { it == ReplaceableState.MISSING }.keys.toImmutableList()
        val total = states.size
        val upToDate = total - stale.size - missing.size
        val status =
            when {
                total == 0 -> CheckStatus.NOT_TESTED
                upToDate == total -> CheckStatus.GOOD
                upToDate == 0 -> CheckStatus.BAD
                else -> CheckStatus.WARN
            }
        return FindabilityRow(kind, upToDate, total, stale, missing, status)
    }
}
