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
package com.vitorpamplona.amethyst.commons.nip34Git.state

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent

/**
 * The newest signed state of a repository that is known, and whether it is sure to be the current
 * one. A state replaces the whole list of refs, so changing one that isn't current undoes what was
 * signed since: sign on top of [signed] only when [isCurrent], or when the user says so.
 *
 * The relays that decide are the ones the repository's confirmed announcements name. Any other (the
 * user's own, an index) may show a newer state, but having none there means nothing.
 */
class GitCurrentState private constructor(
    val signed: GitSignedState?,
    /** The repository's relays that did not answer: one of them may hold a newer state. */
    val silentRelays: Set<NormalizedRelayUrl>,
    /** No relay at all answered. */
    val unanswered: Boolean,
    /** None of the repository's relays that answered has [signed]: it was never delivered there, or they lost it. */
    val undelivered: Boolean,
) {
    val isCurrent: Boolean get() = silentRelays.isEmpty() && !unanswered && !undelivered

    companion object {
        /** For a repository whose states nobody asked for. */
        val NOT_ASKED = GitCurrentState(null, emptySet(), unanswered = false, undelivered = false)

        /**
         * @param served the maintainers' states, each with the relay that returned it.
         * @param stored those this device holds.
         * @param repositoryRelays the relays the confirmed announcements name; empty when they name
         *   none, and then any relay that answers will do.
         * @param answered the relays that answered to the end, with or without a state.
         */
        fun of(
            served: Collection<Pair<NormalizedRelayUrl, GitRepositoryStateEvent>>,
            stored: Collection<GitRepositoryStateEvent>,
            repositoryRelays: Set<NormalizedRelayUrl>,
            answered: Set<NormalizedRelayUrl>,
        ): GitCurrentState {
            val newest = GitSignedState.latest(served.map { it.second } + stored)
            val delivered = newest == null || served.any { (relay, state) -> state.id == newest.event.id && (repositoryRelays.isEmpty() || relay in repositoryRelays) }
            return GitCurrentState(
                signed = newest,
                silentRelays = repositoryRelays - answered,
                unanswered = answered.isEmpty(),
                undelivered = !delivered,
            )
        }
    }
}
