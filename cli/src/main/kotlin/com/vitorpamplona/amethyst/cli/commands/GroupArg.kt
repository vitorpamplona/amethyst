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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupAddress
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayReadFailure
import com.vitorpamplona.amethyst.commons.service.webaddress.WebAddress
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip05DnsIdentifiers.OkHttpNip05Fetcher
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId

/** The group a `relaygroup` verb acts on, with the NIP-11 document of its relay when it was read. */
internal class GroupTarget(
    val groupId: GroupId,
    /** The key the address names as the group's signer, checked against the relay's own `self`. */
    val addressKey: HexKey?,
    private val ctx: Context,
    private var info: Nip11RelayInformation? = null,
) {
    val id: String get() = groupId.id
    val relay: NormalizedRelayUrl get() = groupId.relayUrl

    /** The relay's NIP-11 document, or null when it could not be read. */
    suspend fun relayInfo(): Nip11RelayInformation? = info ?: ctx.relayInfo(relay).also { info = it }

    /** The keys every group verb's output opens with. */
    fun fields(): Map<String, Any?> = mapOf("group_id" to id, "relay" to relay.url)
}

/**
 * The group argument every `relaygroup` verb starts with: `RELAY GID`, `naddr1…`, `RELAY'GID` or a
 * web address (`HOST/PATH`), told apart by the first word alone ([RelayGroupAddress]). [next] is the
 * index of the verb's own first argument. Read it with the other arguments, before anything is
 * opened; the web address is looked up by [on], once there is a [Context].
 */
internal class GroupArg private constructor(
    private val address: RelayGroupAddress,
    private val idOnRelay: String?,
    val next: Int,
) {
    val inviteCode: String? get() = (address as? RelayGroupAddress.Named)?.inviteCode

    /** Runs [work] on the group, or reports why it can't be told which one it is. */
    suspend inline fun on(
        ctx: Context,
        work: (GroupTarget) -> Int,
    ): Int =
        when (val found = resolve(ctx)) {
            is Resolved.Target -> work(found.target)
            is Resolved.Failed -> Output.error(found.code, found.detail)
        }

    sealed interface Resolved {
        class Target(
            val target: GroupTarget,
        ) : Resolved

        class Failed(
            val code: String,
            val detail: String,
        ) : Resolved
    }

    suspend fun resolve(ctx: Context): Resolved {
        val named =
            when (address) {
                is RelayGroupAddress.Named -> {
                    address
                }

                is RelayGroupAddress.OnRelay -> {
                    RelayGroupAddress.Named(GroupId(checkNotNull(idOnRelay), address.relay))
                }

                is RelayGroupAddress.OnTheWeb -> {
                    when (val lookup = address.address.resolve(OkHttpNip05Fetcher(okHttpClient = { _ -> ctx.okhttp }))) {
                        is WebAddress.Lookup.Failed -> {
                            return Resolved.Failed("address_not_found", lookup.message)
                        }

                        is WebAddress.Lookup.Found -> {
                            RelayGroupAddress.ofWebTarget(lookup.target)
                                ?: return Resolved.Failed("address_not_found", "${address.address} does not name one NIP-29 group and its relay")
                        }
                    }
                }
            }
        val key = named.relayKey ?: return Resolved.Target(GroupTarget(named.groupId, null, ctx))
        val info = ctx.relayInfo(named.groupId.relayUrl)
        val self = info?.self
        if (self != null && !self.equals(key, ignoreCase = true)) {
            return Resolved.Failed("relay_key_mismatch", "the address names $key as the relay's key, but ${named.groupId.relayUrl.url} says its key is $self")
        }
        return Resolved.Target(GroupTarget(named.groupId, key, ctx, info))
    }

    companion object {
        /** How a usage line writes the argument. */
        const val USAGE = "ADDRESS|RELAY GID"

        fun read(
            args: Args,
            usage: String,
        ): GroupArg {
            val first = args.positionalOrNull(0) ?: throw BadArgs(usage)
            return when (val address = RelayGroupAddress.parse(first)) {
                null -> throw BadArgs("not a group address: $first (a relay and a group id, a kind-39000 naddr with its relay, RELAY'GID or HOST/PATH)")
                is RelayGroupAddress.OnRelay -> GroupArg(address, args.positionalOrNull(1)?.ifBlank { null } ?: throw BadArgs(usage), 2)
                else -> GroupArg(address, null, 1)
            }
        }
    }
}

/** Reports a relay's unfinished answer: `timeout` (exit 124) when it went silent, else `fetch_failed` with its words. */
internal fun RelayReadFailure.report(
    relay: NormalizedRelayUrl,
    what: String,
    consequence: String = "",
): Int {
    val why = if (message.isBlank()) reason.code else "${reason.code}: $message"
    val code = if (reason == RelayReadFailure.Reason.TIMEOUT) "timeout" else "fetch_failed"
    return Output.error(code, "could not read $what from ${relay.url} ($why)" + if (consequence.isEmpty()) "" else "; $consequence", mapOf("reason" to reason.code))
}
