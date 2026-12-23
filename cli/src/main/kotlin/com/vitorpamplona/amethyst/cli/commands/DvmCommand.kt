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
import com.vitorpamplona.amethyst.commons.dvms.actions.DvmTemplates

/**
 * `amy dvm request DVM` — a NIP-90 content-discovery request built by commons' [DvmTemplates]
 * (the app's DVM feeds), sent where the app sends it, asking for the reply on your inbox.
 */
object DvmCommand {
    const val USAGE = "dvm request DVM [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = route("dvm", tail, "dvm <request>", mapOf("request" to { rest -> request(dataDir, rest) }), help = USAGE)

    private suspend fun request(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val dvmArg = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val dvm = ctx.requireUserHex(dvmArg)
            val replyTo = ctx.nip65ReadRelays().ifEmpty { ctx.outboxRelays() }
            val template = DvmTemplates.contentDiscovery(dvm, ctx.identity.pubKeyHex, replyTo)
            val targets =
                relays.ifEmpty {
                    DvmTemplates.requestRelays(ActionSupport.inboxesOf(ctx, args, listOf(dvm)).ifEmpty { null }, emptyList(), RawEventSupport.queryTargets(ctx, args))
                }
            ActionSupport.sendSigned(ctx, ctx.signer.sign(template), targets) { mapOf("dvm" to dvm, "reply_relays" to replyTo.map { it.url }) }
        }
    }
}
