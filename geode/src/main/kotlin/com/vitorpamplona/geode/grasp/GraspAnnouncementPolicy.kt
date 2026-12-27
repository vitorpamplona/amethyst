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
package com.vitorpamplona.geode.grasp

import com.vitorpamplona.geode.ServedAddresses
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip34Git.git.GitHttpAuth
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent

/**
 * GRASP-01's rule for a repository announcement (30617): it is taken only when it names this server
 * in both its `clone` and its `relays` tags. One rule for the two places that need it: the relay's
 * [GraspAnnouncementPolicy], and [GraspGitHost], since an announcement already in the store
 * (preloaded, or from an earlier run) never passed the policy.
 */
class GraspRules(
    private val addresses: ServedAddresses,
) {
    /** Why [announcement] is not for this server, or null when it is. */
    fun refusal(announcement: GitRepositoryEvent): String? {
        val clone = announcement.clones().any { rootOf(it) in addresses.httpRoots }
        val relay = announcement.relaysNorm().any { it in addresses.all }
        val missing = listOfNotNull("clone".takeUnless { clone }, "relays".takeUnless { relay })
        if (missing.isEmpty()) return null
        return "the repository announcement does not list this server (${addresses.primary.url}) in ${missing.joinToString(" and ")}"
    }

    private fun rootOf(cloneUrl: String): String {
        val url = GitHttpAuth.repositoryUrl(cloneUrl)
        val scheme = url.substringBefore("://", "")
        return "$scheme://${url.substringAfter("://").substringBefore('/')}".lowercase()
    }
}

/** Refuses the repository announcements [GraspRules] does, and has no say on anything else. */
class GraspAnnouncementPolicy(
    private val rules: GraspRules,
) : PassThroughPolicy() {
    override fun accept(cmd: EventCmd): PolicyResult<EventCmd> {
        val refusal = (cmd.event as? GitRepositoryEvent)?.let(rules::refusal) ?: return PolicyResult.Accepted(cmd)
        return PolicyResult.Rejected("blocked: $refusal")
    }
}
