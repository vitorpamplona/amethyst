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
package com.vitorpamplona.amethyst.commons.nip34Git

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip34Git.grasp.GraspServer

/**
 * ngit's default GRASP servers, used while the user has no kind 10317 list of their own: offered
 * when creating a repository, and asked for repository announcements until the user saves a list
 * (see `GraspRelayListState`). Once they do, only their list is asked.
 */
val DEFAULT_GRASP_SERVERS: List<String> = listOf("relay.ngit.dev", "gitnostr.com")

/** [DEFAULT_GRASP_SERVERS] as the relay URLs they answer nostr on. */
val DEFAULT_GRASP_RELAYS: Set<NormalizedRelayUrl> =
    DEFAULT_GRASP_SERVERS.mapNotNullTo(linkedSetOf()) {
        GraspServer.relayUrl(it)?.let(RelayUrlNormalizer::normalizeOrNull)
    }
