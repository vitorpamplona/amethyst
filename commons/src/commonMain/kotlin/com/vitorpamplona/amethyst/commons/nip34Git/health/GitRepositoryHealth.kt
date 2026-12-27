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
package com.vitorpamplona.amethyst.commons.nip34Git.health

import com.vitorpamplona.amethyst.commons.nip34Git.state.PEELED_SUFFIX
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip34Git.merge.GraspTarget
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag

/**
 * Whether each GRASP server of a repository has what its maintainers signed: the newest
 * announcement and state on its relay (without them it takes no push), and every branch and tag of
 * that state on its git side.
 */
object GitRepositoryHealth {
    /** A server's copy of an event the maintainers signed. [UNREACHABLE]: its relay didn't answer. */
    enum class Copy { CURRENT, OUTDATED, MISSING, UNREACHABLE }

    /** [BEHIND]: it points somewhere else than signed. */
    enum class RefState { SYNCED, BEHIND, NOT_PUSHED }

    class Ref(
        val name: String,
        val signed: String,
        /** Null when the server doesn't have it. */
        val actual: String?,
    ) {
        val state: RefState
            get() =
                when (actual) {
                    null -> RefState.NOT_PUSHED
                    signed -> RefState.SYNCED
                    else -> RefState.BEHIND
                }
    }

    /** What a server's git side said: its refs, or why it couldn't be read. */
    class Advertised(
        val refs: Map<String, String>?,
        val error: String? = null,
    )

    class Server(
        val target: GraspTarget,
        /** The announcement that puts the repository on this server. */
        val announced: GitRepositoryEvent,
        val announcement: Copy,
        /** Null when the maintainers signed no state. */
        val state: Copy?,
        /** Null when the server's git side couldn't be read; [error] says why. */
        val refs: List<Ref>?,
        /** Branches and tags it has that the maintainers didn't sign. */
        val unsigned: List<String>,
        val error: String?,
    ) {
        val isHealthy: Boolean
            get() = announcement == Copy.CURRENT && (state == null || state == Copy.CURRENT) && refs != null && refs.all { it.state == RefState.SYNCED }

        /** Whether re-sending the signed events would help it. */
        val lacksEvents: Boolean get() = announcement.isBehind || state?.isBehind == true
    }

    val Copy.isBehind: Boolean get() = this == Copy.OUTDATED || this == Copy.MISSING

    /** The GRASP servers of [announcements], each with the first announcement that names it. */
    fun serversOf(announcements: List<GitRepositoryEvent>): List<Pair<GraspTarget, GitRepositoryEvent>> =
        announcements
            .flatMap { announcement -> GraspTarget.of(announcement).map { it to announcement } }
            .distinctBy { it.first.cloneUrl }

    /**
     * Judges the servers of the confirmed [announcements]. [seen] is what each relay itself
     * returned: a store keeps only the newest version and would hide an old copy. [answered] are the
     * relays that replied at all, and [advertised] each clone URL's live refs.
     */
    fun of(
        announcements: List<GitRepositoryEvent>,
        state: GitRepositoryStateEvent?,
        seen: Collection<Pair<NormalizedRelayUrl, Event>>,
        answered: Set<NormalizedRelayUrl>,
        advertised: Map<String, Advertised>,
    ): List<Server> {
        val copies = seen.groupBy({ it.first }, { it.second })
        return serversOf(announcements).map { (target, announcement) ->
            val here = copies[target.relay].orEmpty()
            val reached = target.relay in answered || here.isNotEmpty()
            val git = advertised[target.cloneUrl]
            val live = git?.refs
            val signed = state?.refs().orEmpty().filterNot { it.name.endsWith(PEELED_SUFFIX) }
            Server(
                target = target,
                announced = announcement,
                announcement = copyOf(announcement, here, reached) { it.address() == announcement.address() },
                state = state?.let { newest -> copyOf(newest, here, reached) { it is GitRepositoryStateEvent && it.dTag() == newest.dTag() } },
                refs = live?.let { refs -> signed.map { Ref(it.name, it.commit, refs[it.name]) } },
                unsigned =
                    live
                        ?.keys
                        .orEmpty()
                        .filter { isBranchOrTag(it) && signed.none { ref -> ref.name == it } }
                        .sorted(),
                error = git?.error,
            )
        }
    }

    private fun copyOf(
        newest: Event,
        here: List<Event>,
        reached: Boolean,
        isVersion: (Event) -> Boolean,
    ): Copy =
        when {
            !reached -> Copy.UNREACHABLE
            here.any { it.id == newest.id } -> Copy.CURRENT
            here.any(isVersion) -> Copy.OUTDATED
            else -> Copy.MISSING
        }

    private fun Event.address(): Address? = (this as? GitRepositoryEvent)?.let { Address(it.kind, it.pubKey, it.dTag()) }

    private fun isBranchOrTag(name: String) = !name.endsWith(PEELED_SUFFIX) && (name.startsWith(RefTag.PREFIX_HEADS) || name.startsWith(RefTag.PREFIX_TAGS))
}
