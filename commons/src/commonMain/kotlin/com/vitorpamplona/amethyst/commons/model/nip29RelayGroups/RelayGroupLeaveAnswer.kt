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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult

/** What a group's relay made of a leave request (kind 9022). */
enum class RelayGroupLeaveAnswer(
    /** Whether the group may go from the user's own list: nothing is left to belong to, or nobody to ask. */
    val leavesTheList: Boolean,
) {
    ACCEPTED(true),

    /** The relay says the user isn't in the group, or that it has no such group. */
    NOT_A_MEMBER(true),

    /** It never answered. A relay that is gone for good must not keep its groups in the list forever. */
    UNREACHABLE(true),

    /** It refused for a reason of its own (a rate limit, a login): the user may still be a member. */
    REFUSED(false),
    ;

    companion object {
        /** NIP-29 names no reason code for these, so they are told by the words relays use. */
        private val NOT_THERE =
            listOf(
                Regex("not (a |currently a )?member"),
                Regex("(isn't|aren't) (a )?member"),
                Regex("not (in|part of) (the|this|that) (group|channel)"),
                Regex("unknown (member|group|channel)"),
                Regex("(group|channel)\\b.{0,80}\\b(not found|doesn't exist|does not exist)"),
                Regex("no such (group|channel|member)"),
            )

        fun of(results: Collection<PublishResult>): RelayGroupLeaveAnswer =
            when {
                results.any { it.accepted } -> ACCEPTED
                results.all { it.isTransportFailure } -> UNREACHABLE
                results.any { result -> !result.isTransportFailure && NOT_THERE.any { it.containsMatchIn(result.message.lowercase()) } } -> NOT_A_MEMBER
                else -> REFUSED
            }
    }
}
