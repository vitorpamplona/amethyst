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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.relays.dialableReadRelays
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent

/**
 * `amy outbox USER [--refresh] [--timeout SECS]` — show a user's NIP-65
 * (kind:10002) read/write relays — the outbox-model relay hints (nak's
 * `outbox`). USER accepts npub/nprofile/hex/NIP-05.
 *
 * Cache-first: reads the local store, falling back to a relay drain on a
 * miss (or always with `--refresh`).
 */
object OutboxCommand {
    val USAGE: String =
        """
        |amy outbox — show a user's NIP-65 (kind:10002) outbox-model relays
        |
        |  outbox USER [--refresh]       show USER's NIP-65 read/write relays (outbox model)
        |        [--timeout SECS]         (USER: npub|nprofile|hex|name@domain; cache-first,
        |                                  --refresh forces a relay drain; default timeout 8s)
        |        [--all]                  also USER's DM inbox (kind:10050) and key package (10051)
        |                                  relays, as `dm` and `key_package`; null when unpublished
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        val args = Args(rest)
        val user = args.positional(0, "user")
        val refresh = args.bool("refresh")
        val everyList = args.bool("all")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(1)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val pubkey = ctx.requireUserHex(user)

            suspend fun missing(): List<Int> =
                buildList {
                    if (ctx.relaysOf(pubkey) == null) add(AdvertisedRelayListEvent.KIND)
                    if (everyList && ctx.dmInboxOf(pubkey) == null) add(DmRelayListEvent.KIND)
                    if (everyList && ctx.keyPackageRelaysOf(pubkey) == null) add(KeyPackageRelayListEvent.KIND)
                }

            val wanted = if (refresh) listOf(AdvertisedRelayListEvent.KIND) + (if (everyList) listOf(DmRelayListEvent.KIND, KeyPackageRelayListEvent.KIND) else emptyList()) else missing()
            if (wanted.isNotEmpty()) {
                val filters = wanted.map { Filter(authors = listOf(pubkey), kinds = listOf(it), limit = 1) }
                ctx.drain(ctx.bootstrapRelays().associateWith { filters }, timeoutMs)
                // The other two lists live on their author's own relays, not on the shared ones.
                // With --refresh both are asked for there again: a copy held here says nothing about its age.
                val still = (if (refresh) wanted else missing()).filter { it != AdvertisedRelayListEvent.KIND }
                val own = ctx.relaysOf(pubkey)?.dialableWriteRelays().orEmpty()
                if (still.isNotEmpty() && own.isNotEmpty()) {
                    ctx.drain(own.associateWith { still.map { kind -> Filter(authors = listOf(pubkey), kinds = listOf(kind), limit = 1) } }, timeoutMs)
                }
            }
            val event = ctx.relaysOf(pubkey)

            val lists =
                if (everyList) {
                    mapOf(
                        "dm" to ctx.dmInboxOf(pubkey)?.allRelays()?.map { it.url },
                        "key_package" to ctx.keyPackageRelaysOf(pubkey)?.allRelays()?.map { it.url },
                    )
                } else {
                    emptyMap()
                }

            if (event == null) {
                Output.emit(mapOf("pubkey" to pubkey, "npub" to NPub.create(pubkey), "found" to false) + lists)
                return 0
            }

            Output.emit(
                mapOf(
                    "pubkey" to pubkey,
                    "npub" to NPub.create(pubkey),
                    "found" to true,
                    "created_at" to event.createdAt,
                    // read/write are the relays we may dial for this user; "all" is the list as published.
                    "read" to (event.dialableReadRelays()?.map { it.url } ?: emptyList()),
                    "write" to (event.dialableWriteRelays()?.map { it.url } ?: emptyList()),
                    "all" to event.relaysNorm().map { it.url },
                ) + lists,
            )
            return 0
        }
    }
}
