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

import com.vitorpamplona.agents.McpStdioServer
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import java.io.IOException

/**
 * `amy mcp` — an MCP server on stdin and stdout, so that a coding agent can read Nostr and, when it
 * was started with `--allow-publish`, post ([NostrMcpTools]; nak's `mcp`). With `--app` it also
 * serves the Amethyst assistant's own tools on the account ([AppMcpTools], [AppToolServers]).
 */
object McpCommand {
    val USAGE: String =
        """
        |amy mcp — serve Nostr to an AI agent over MCP (JSON-RPC on stdin and stdout)
        |
        |  mcp [--app [--allow-private]] [--allow-publish]
        |
        |  Reading tools: resolve_nostr_uri, search_profile, get_outbox_relay_for_pubkey,
        |  read_events_from_relay and search_events. They need no account.
        |  --allow-publish adds publish_note, which signs a kind 1 with the active account and posts
        |  it in public as soon as the agent calls it: it needs an account, and an agent client that
        |  asks you before each call. No tool shows, takes or decodes a private key.
        |
        |  --app adds the Amethyst assistant's own tools, run on the account as the app runs them: feeds,
        |  threads, profiles, notifications, lists, relay lists and tests, raw relay sessions, Blossom,
        |  the wallet's balance. Only the ones the assistant runs without asking, unless:
        |    --allow-private  also messages, drafts, private list entries and decrypting
        |    --allow-publish  also every tool that posts, follows, sends, pays or changes the account
        |  It needs an account. Uploads go to Blossom servers only; scheduled posts and anything that
        |  opens a screen are not there.
        |
        |  Add it to a client as the command `amy mcp`, for example:
        |    claude mcp add nostr -- amy mcp
        |  With several accounts, name one: `amy --account NAME mcp`. A passphrase can't be typed
        |  while the agent has the terminal: use --passphrase-file or AMY_PASSPHRASE.
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") return Output.help(USAGE)
        val args = Args(rest)
        val publish = args.bool("allow-publish")
        val app = args.bool("app")
        val private = args.bool("allow-private")
        args.rejectUnknown()
        if (private && !app) return Output.error("bad_args", "--allow-private needs --app")
        val tier =
            when {
                publish -> AppToolTier.ALL
                private -> AppToolTier.PRIVATE
                else -> AppToolTier.READ
            }

        // Only the protocol may write to stdout: anything else that prints goes to stderr from here on.
        val protocol = System.out
        System.setOut(System.err)
        try {
            (if (publish || app) Context.open(dataDir) else Context.openOrAnonymous(dataDir)).use { ctx ->
                ctx.prepare()
                val nostr = NostrMcpTools(ctx, publish)
                val tools = if (app) AppMcpTools(nostr, AppToolServers.of(ctx), tier) else nostr
                val mode =
                    if (publish) {
                        "publishing as ${ctx.identity.npub}"
                    } else if (private) {
                        "reading as ${ctx.identity.npub}, private reads included"
                    } else if (app) {
                        "reading as ${ctx.identity.npub}"
                    } else {
                        "read-only"
                    }
                System.err.println("amy mcp: serving ${tools.tools.size} tools on stdin and stdout, $mode")
                McpStdioServer(tools, System.`in`, protocol).run()
            }
        } catch (e: IOException) {
            // The client closed the pipe: that is how a session ends.
            System.err.println("amy mcp: the client is gone (${e.message})")
        } finally {
            System.setOut(protocol)
        }
        return 0
    }
}
