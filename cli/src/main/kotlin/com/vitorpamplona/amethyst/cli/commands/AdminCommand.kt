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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.UserArgs
import com.vitorpamplona.amethyst.commons.relayManagement.Nip86Retriever
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip86RelayManagement.Nip86Client
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Response
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * `amy admin RELAY[,RELAY…] METHOD [args]`: NIP-86 Relay Management. Signs a NIP-98 request with the
 * account's key and calls the relay's management endpoint over HTTP. [AdminMethods] is the table of
 * methods and what each takes.
 *
 * Everything is checked before anything is signed or sent. Several relays are called side by side,
 * each with a signature of its own (it names the relay), and reported in the order they were given,
 * by the rule every verb with several inputs follows: a result per relay on stdout, a failure on
 * stderr with its `input_index`, exit 1 if any failed.
 */
object AdminCommand {
    val USAGE: String =
        """
        |NIP-86 Relay Management (signs a NIP-98 request with the account key):
        |  admin RELAY[,RELAY…] METHOD [args]         one or more relays, comma-separated
        |    [--dry-run]                              print the request and stop: no signature, no
        |                                             connection, and no account unless USER is a name
        |  USER is an npub, nprofile, hex, NIP-05 or alias; EVENT is hex, note or nevent
        |  admin RELAY supported-methods              list the methods the relay implements
        |  admin RELAY ban-pubkey USER [--reason R]   ban a pubkey
        |  admin RELAY unban-pubkey USER [--reason R] lift a pubkey ban
        |  admin RELAY list-banned-pubkeys            list banned pubkeys
        |  admin RELAY allow-pubkey USER [--reason R] allow-list a pubkey
        |  admin RELAY unallow-pubkey USER [--reason R] remove a pubkey from the allow-list
        |  admin RELAY list-allowed-pubkeys           list allowed pubkeys
        |  admin RELAY ban-event EVENT [--reason R]      ban an event id (drops it from the allow-list)
        |  admin RELAY unban-event EVENT [--reason R]    lift an event ban (does not allow-list it)
        |  admin RELAY list-banned-events             list banned events
        |  admin RELAY allow-event EVENT [--reason R]    allow-list an event id (lifts any ban)
        |  admin RELAY unallow-event EVENT [--reason R]  remove an event id from the allow-list
        |  admin RELAY list-allowed-events            list allow-listed events
        |  admin RELAY list-needing-moderation        list events flagged for moderation
        |  admin RELAY create-role ROLE [--label L] [--description D] [--color HUE] [--order N]
        |                                             define a NIP-43 member role (hue 0-360; order 0
        |                                             unless given)
        |  admin RELAY edit-role ROLE [--label L] [--description D] [--color HUE] [--order N]
        |                                             replace a role's definition: what is not given
        |                                             is cleared
        |  admin RELAY delete-role ROLE               delete a role
        |  admin RELAY assign-role USER ROLE          give a pubkey a role
        |  admin RELAY unassign-role USER ROLE        take a role from a pubkey
        |  admin RELAY list-claims                    list NIP-43 invite codes the relay accepts
        |  admin RELAY create-claim [CODE]            create a NIP-43 invite code (a random one without CODE)
        |  admin RELAY delete-claim CODE              revoke a NIP-43 invite code
        |  admin RELAY change-name NAME               set the relay's name
        |  admin RELAY change-description TEXT        set the relay's description
        |  admin RELAY change-icon URL                set the relay's icon
        |  admin RELAY allow-kind N                   allow an event kind
        |  admin RELAY disallow-kind N                disallow an event kind
        |  admin RELAY list-allowed-kinds             list allowed kinds
        |  admin RELAY list-disallowed-kinds          list disallowed kinds
        |  admin RELAY block-ip IP [--reason R]       block an IP address
        |  admin RELAY unblock-ip IP [--reason R]     unblock an IP address
        |  admin RELAY list-blocked-ips               list blocked IPs
        |  khatru relays only:
        |  admin RELAY stats                          the relay's own counters
        |  admin RELAY grant-admin USER --methods A,B let someone else call these methods
        |  admin RELAY revoke-admin USER --methods A,B take them back
        |  admin RELAY assign-method USER METHOD      the same, one method at a time
        |  admin RELAY unassign-method USER METHOD
        |  admin RELAY call METHOD [--params JSON]    any other method, with its parameters as a JSON
        |                                             array, sent as given
        |  The relay's own names (banpubkey, changerelayname, …) work too.
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(rest)
        val relays = relays(args.positionalOrNull(0) ?: throw BadArgs("usage: admin RELAY METHOD [args]"))
        val dryRun = args.bool("dry-run")
        val call = AdminMethods.read(args, from = 1)
        val pubkeys = UserArgs.resolve(call.users) { Context.openOrAnonymous(dataDir) }
        val request = call.request(pubkeys)
        val target = call.target(pubkeys)
        if (dryRun) {
            val body = CliJson.parse(JsonMapper.toJson(request))
            relays.forEach { Output.emit(result(it, call) + target + mapOf("dry_run" to true, "request" to body)) }
            return 0
        }

        val answers = Context.open(dataDir).use { ctx -> ask(ctx, relays, request) }
        var failed = 0
        relays.zip(answers).forEachIndexed { index, (relay, answer) ->
            val code = Output.forInput(index.takeIf { relays.size > 1 }) { report(relay, call, target, answer, several = relays.size > 1) }
            if (code != 0) failed++
        }
        return if (failed > 0) 1 else 0
    }

    private fun relays(argument: String): List<NormalizedRelayUrl> =
        argument
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { throw BadArgs("usage: admin RELAY METHOD [args]") }
            .map(RawEventSupport::relayUrl)
            .distinct()

    private suspend fun ask(
        ctx: Context,
        relays: List<NormalizedRelayUrl>,
        request: Nip86Request,
    ): List<Nip86Response> {
        // A bunker signs over its own relays, which must be up first. A local key needs none.
        if (ctx.remoteSigner != null) ctx.prepare()
        val http = LocalOnly.httpClient()
        val retriever = Nip86Retriever { _ -> http }
        return coroutineScope { relays.map { relay -> async { retriever.execute(Nip86Client(relay, ctx.signer), request) } }.awaitAll() }
    }

    private fun result(
        relay: NormalizedRelayUrl,
        call: AdminMethods.Call,
    ): Map<String, Any?> = linkedMapOf("relay" to relay.url, "method" to call.name)

    private fun report(
        relay: NormalizedRelayUrl,
        call: AdminMethods.Call,
        target: Map<String, String>,
        answer: Nip86Response,
        several: Boolean,
    ): Int {
        // Some relays send an empty error beside a good result.
        val error = answer.error?.takeIf { it.isNotBlank() }
        if (error != null) {
            return Output.error("relay_error", error, mapOf("relay" to relay.url.takeIf { several }, "result" to answer.result))
        }
        Output.emit(result(relay, call) + mapOf("result" to answer.result) + target + (if (call.warning == null) emptyMap() else mapOf("warning" to call.warning)))
        return 0
    }
}
