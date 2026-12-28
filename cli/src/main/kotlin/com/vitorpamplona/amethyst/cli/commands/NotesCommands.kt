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

import com.vitorpamplona.amethyst.cli.DataDir

/**
 * `amy notes …` — NIP-10 kind:1 short text notes and the interactions on any
 * event (reply, quote, react, repost, delete, show, thread). Sits alongside
 * `profile` (kind:0) and `dm` (NIP-17) as a top-level verb group so the CLI
 * shape mirrors the Amethyst UI: one subcommand group per event family.
 *
 * EVENT is a 64-hex id, `note1…`, `nevent1…`, `naddr1…` (optionally
 * `nostr:`-prefixed) or `kind:pubkey:d`. Every verb that takes one looks it up cache-first;
 * `--refresh` re-drains it from relays.
 */
object NotesCommands {
    val USAGE: String =
        """
        |Notes (NIP-10 kind:1) and interactions:
        |  notes post [TEXT]                           publish a kind:1 short text note
        |  notes reply EVENT [TEXT]                    reply: NIP-10 kind:1 to a kind:1, else (and
        |                                              to top-level Amethyst posts, like the app)
        |                                              a NIP-22 kind:1111 comment
        |             [--as comment|reply]             (--as picks one)
        |  notes quote EVENT [TEXT]                    NIP-18 quote post (kind:1 + q tag); TEXT may
        |                                              be `-` or --file PATH, but is never awaited
        |  notes fork EVENT [TEXT]                     your version of someone's note
        |  notes comment SUBJECT [TEXT]                comment on '#hashtag', geo:HASH, a web address
        |  notes comments SUBJECT [--limit N]          or another NIP-73 id; and read them
        |  notes message USER[,USER] [TEXT]            NIP-A4 public message (kind:24)
        |  notes scheduled list|cancel|publish-now|run-due   posts parked with --at
        |  No TEXT: stdin; `-` too, or --file PATH. post and reply take --edit, to write in
        |  ${'$'}VISUAL or ${'$'}EDITOR (what you wrote is kept in a file, and named, whenever it is
        |  not posted).
        |
        |  What the composer offers, on every verb that writes text:
        |    [--attach FILE|… [--alt TEXT|…] [--server URL] [--keep-metadata]]
        |                                              upload to Blossom and add; metadata removed first
        |    [--cw REASON] [--expire WHEN] [--geohash HASH] [--subject TEXT]
        |    [--zap-split USER[:W],…] [--zapraiser SATS] [--imeta 'URL k=v'|…]
        |    [--emoji CODE=URL,…]                      `:code:` also resolves from your emoji packs
        |    [--mention USER,…] [--no-notify]          who else, or nobody but whom the text names
        |    [--tag NAME=VALUE]…                       an extra tag (repeatable; more values after `;`;
        |                                              `--tag -`: protected)
        |    [--created-at WHEN]                       its time, instead of now
        |    [--pow BITS [--pow-timeout SECS]]         NIP-13 proof of work (exit 124 on timeout,
        |                                              nothing published); default: your settings
        |  How it goes out (one of):
        |    --private [--to USER,…]                   gift-wrapped to them (a reply: to its thread)
        |    --anonymous                               signed by a throwaway key
        |    --at WHEN                                 later: a date, unix seconds or a span (30m, 7d)
        |    --draft [--draft-tag TAG]                 saved, not sent (see `amy draft`)
        |    --dry-run                                 sign and show the event and the relays it would
        |                                              go to; send nothing
        |  On post and quote, a poll:
        |    --poll-option 'A|B' [--poll-closes WHEN] [--poll-multi]
        |    --poll-zap [--poll-min N] [--poll-max N] [--poll-consensus PCT]   voted with zaps
        |
        |  notes feed [SELECTION] [--type T,…]         read notes. SELECTION: --author USER,
        |             [--limit N]                      --following, --hashtag TAG, --global,
        |             [--since TS] [--until TS]        --relay URL, --geohash HASH, --list LIST,
        |             [--timeout SECS]                 --community ADDR, --private (default: your own)
        |  notes show EVENT [--raw]                    render one event (any kind): author, body
        |                                              spans, reply/root, mentions, media, details
        |  notes thread EVENT [--limit N]              the whole conversation EVENT is in, depth-first
        |             [--relay URL]                    (--relay looks there too)
        |  notes interactions EVENT [--limit N]        who reacted, reposted, zapped, replied, quoted
        |
        |  notes react EVENT [--content +|-|EMOJI|:CODE:]    NIP-25 reaction (default +, a like)
        |  notes unreact EVENT [--content …]           take your reactions back
        |  notes repost EVENT                          NIP-18 repost (kind:6, or kind:16 for non-notes)
        |  notes unrepost EVENT                        take your reposts back
        |  notes broadcast EVENT                       send an event again, as it is
        |  notes delete EVENT…                         NIP-09 deletion of your own events (= amy delete)
        |
        |  Interaction verbs publish to your outbox + the relays the target was seen on +
        |  the target author's inbox; --relay URL,… adds more. Every EVENT verb takes
        |  --refresh (skip the cache) and --timeout SECS (default 8).
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "notes",
            tail,
            "notes <post|reply|quote|fork|comment|comments|message|scheduled|feed|show|thread|interactions|react|unreact|repost|unrepost|broadcast|delete> …",
            help = USAGE,
            routes =
                mapOf(
                    "post" to { rest -> PostCommand.run(dataDir, rest) },
                    "feed" to { rest -> FeedCommand.run(dataDir, rest) },
                    "show" to { rest -> NoteShowCommand.run(dataDir, rest) },
                    "thread" to { rest -> ThreadCommand.run(dataDir, rest) },
                    "reply" to { rest -> NoteActionCommands.reply(dataDir, rest) },
                    "quote" to { rest -> NoteActionCommands.quote(dataDir, rest) },
                    "react" to { rest -> NoteActionCommands.react(dataDir, rest) },
                    "repost" to { rest -> NoteActionCommands.repost(dataDir, rest) },
                    "fork" to { rest -> NoteActionCommands.fork(dataDir, rest) },
                    "unreact" to { rest -> NoteActionCommands.unreact(dataDir, rest) },
                    "unrepost" to { rest -> NoteActionCommands.unrepost(dataDir, rest) },
                    "broadcast" to { rest -> NoteActionCommands.broadcast(dataDir, rest) },
                    "interactions" to { rest -> NoteActionCommands.interactions(dataDir, rest) },
                    "comment" to { rest -> CommentCommands.comment(dataDir, rest) },
                    "comments" to { rest -> CommentCommands.comments(dataDir, rest) },
                    "message" to { rest -> CommentCommands.message(dataDir, rest) },
                    "scheduled" to { rest -> ScheduledCommands.dispatch(dataDir, rest) },
                    "delete" to { rest -> DeleteCommand.run(dataDir, rest) },
                ),
        )
}
