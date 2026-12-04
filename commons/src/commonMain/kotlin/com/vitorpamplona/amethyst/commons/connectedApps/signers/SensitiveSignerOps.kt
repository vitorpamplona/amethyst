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
package com.vitorpamplona.amethyst.commons.connectedApps.signers

import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkSet.BookmarkSetEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.relaySets.RelaySetEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent

/**
 * The operations no app may hold a standing grant for. Each one can, in a single signature, wipe
 * or rewrite account state (profile, follows, relay/mute/DM-relay/wallet lists, people/relay/
 * bookmark sets), delete content, spend ecash, act as the user towards a relay or an HTTP server, or
 * read every private conversation. An app the user approved once for an honest change ("follow
 * Alice") could replay that grant later to do the destructive version (an empty follow list).
 *
 * So for these the consent surfaces offer only "Allow once" and "Allow for this session", the
 * ledger refuses to store an ALLOW for them ([NostrSignerPermissionLedger.setOpDecision]), connect
 * links never pre-grant them from `perms`, and the batch sheet never remembers them. An explicit
 * DENY is still kept: refusing is always safe.
 *
 * The narrow per-counterparty decrypt grant ([NostrSignerOp.DecryptFrom]) is deliberately NOT here:
 * it reveals one conversation the user picked by name, and without it a DM app would prompt for
 * every message. Encryption reveals nothing and is not here either.
 */
object SensitiveSignerOps {
    /** Replaceable events (NIP-01 range 10000..19999): user configuration lists, one write wipes them. */
    val REPLACEABLE_CONFIG_KINDS: IntRange = 10_000..19_999

    /** The individually listed sensitive kinds, outside [REPLACEABLE_CONFIG_KINDS]. */
    val SENSITIVE_SIGN_KINDS: Set<Int> =
        setOf(
            MetadataEvent.KIND, // 0 — profile
            ContactListEvent.KIND, // 3 — follow list
            DeletionRequestEvent.KIND, // 5 — deletion
            NutzapEvent.KIND, // 9321 — publishing it is the payment
            RelayAuthEvent.KIND, // 22242 — AUTH as the user to a relay the app names
            HTTPAuthorizationEvent.KIND, // 27235 — NIP-98: any HTTP request as the user
            FollowSetEvent.KIND, // 30000 — people lists
            RelaySetEvent.KIND, // 30002 — relay sets
            BookmarkSetEvent.KIND, // 30003 — bookmark sets
        )

    fun isSensitiveKind(kind: Int): Boolean = kind in SENSITIVE_SIGN_KINDS || kind in REPLACEABLE_CONFIG_KINDS

    /** True when [op] must never be granted beyond one request or the current session. */
    fun isSensitive(op: NostrSignerOp): Boolean =
        when (op) {
            is NostrSignerOp.SignKind -> isSensitiveKind(op.kind)
            NostrSignerOp.Decrypt -> true
            NostrSignerOp.Encrypt, is NostrSignerOp.DecryptFrom -> false
        }
}
