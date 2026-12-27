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
package com.vitorpamplona.amethyst.commons.relays.settings

import com.vitorpamplona.amethyst.commons.defaults.DefaultDMRelayList
import com.vitorpamplona.amethyst.commons.defaults.DefaultIndexerRelayList
import com.vitorpamplona.amethyst.commons.defaults.DefaultNIP65List
import com.vitorpamplona.amethyst.commons.defaults.DefaultNIP65RelaySet
import com.vitorpamplona.amethyst.commons.defaults.DefaultSearchRelayList
import com.vitorpamplona.amethyst.commons.model.nip82SoftwareApps.DEFAULT_APP_CATALOG_RELAYS
import com.vitorpamplona.amethyst.commons.nip34Git.DEFAULT_GRASP_RELAYS
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isLocalHost
import kotlinx.serialization.Serializable

/** Where the relay settings show a job. */
enum class RelayJobGroup {
    /** Other people's apps read these lists to find the user and to reach them. */
    REACH,

    /** Where this app asks for people and searches. */
    LOOK,

    /** Relays only the user reads. */
    PRIVATE,

    /** Rules most people never touch. */
    SPECIAL,
}

/**
 * A job the user can give a relay: every list the relay settings edit. [role] is the same job as the
 * Relay Checkup, Finder and Move name it, null for the lists those tools don't cover.
 */
@Serializable
enum class RelayJob(
    val role: RelayRole?,
    val group: RelayJobGroup,
) {
    OUTBOX(RelayRole.OUTBOX, RelayJobGroup.REACH),
    INBOX(RelayRole.INBOX, RelayJobGroup.REACH),
    DM_INBOX(RelayRole.DM_INBOX, RelayJobGroup.REACH),
    KEY_PACKAGE(RelayRole.KEY_PACKAGE, RelayJobGroup.REACH),
    INDEXER(RelayRole.INDEXER, RelayJobGroup.LOOK),
    SEARCH(RelayRole.SEARCH, RelayJobGroup.LOOK),
    PRIVATE_HOME(RelayRole.PRIVATE_HOME, RelayJobGroup.PRIVATE),
    LOCAL(RelayRole.LOCAL, RelayJobGroup.PRIVATE),
    FAVORITE(RelayRole.FAVORITE, RelayJobGroup.SPECIAL),
    BROADCAST(RelayRole.BROADCAST, RelayJobGroup.SPECIAL),
    PROXY(RelayRole.PROXY, RelayJobGroup.SPECIAL),
    TRUSTED(RelayRole.TRUSTED, RelayJobGroup.SPECIAL),
    GRASP(null, RelayJobGroup.SPECIAL),
    APP_CATALOG(null, RelayJobGroup.SPECIAL),
    BLOCKED(null, RelayJobGroup.SPECIAL),
    ;

    /** How many relays the job should have; null when there is no advice. */
    val idealCount: Int? get() = role?.idealCount

    /** True when leaving the list empty breaks something, so it needs the user's attention. */
    val required: Boolean get() = idealCount != null && role?.optional == false

    /** What "Use the app's defaults" puts in the list; empty for the lists with no defaults. */
    val defaults: Set<NormalizedRelayUrl>
        get() =
            when (this) {
                OUTBOX -> DefaultNIP65List.filter { it.type.isWrite() }.mapTo(LinkedHashSet()) { it.relayUrl }
                INBOX -> DefaultNIP65List.filter { it.type.isRead() }.mapTo(LinkedHashSet()) { it.relayUrl }
                DM_INBOX -> DefaultDMRelayList.toSet()
                KEY_PACKAGE -> DefaultNIP65RelaySet
                INDEXER -> DefaultIndexerRelayList
                SEARCH -> DefaultSearchRelayList
                GRASP -> DEFAULT_GRASP_RELAYS
                APP_CATALOG -> DEFAULT_APP_CATALOG_RELAYS
                PRIVATE_HOME, LOCAL, FAVORITE, BROADCAST, PROXY, TRUSTED, BLOCKED -> emptySet()
            }

    /**
     * Whether a switch or a suggestion offers [relay] for this job: nobody else can open a relay on
     * the local network, and a copy at home is only that on one. The add-by-address field doesn't
     * ask: what the user types is theirs.
     */
    fun offers(relay: NormalizedRelayUrl): Boolean =
        when (this) {
            LOCAL -> relay.isLocalHost()
            OUTBOX, INBOX, DM_INBOX, KEY_PACKAGE -> !relay.isLocalHost() && role?.list?.accepts(relay) != false
            else -> role?.list?.accepts(relay) ?: true
        }

    companion object {
        /** The job [role] is. */
        fun of(role: RelayRole): RelayJob = entries.first { it.role == role }

        /** The columns of the wide layout's table: every job but the special rules. */
        val MAIN = entries.filter { it.group != RelayJobGroup.SPECIAL }

        val SPECIAL = entries.filter { it.group == RelayJobGroup.SPECIAL }
    }
}
