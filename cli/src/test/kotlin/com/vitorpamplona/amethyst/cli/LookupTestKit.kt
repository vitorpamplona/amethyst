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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent

/** Runs [body] with [relay] in place of every public relay amy knows. */
internal fun <T> withBootstrap(
    relay: String,
    body: () -> T,
): T {
    val previous = Env.read
    Env.read = { name -> if (name == Context.BOOTSTRAP_ENV) relay else previous(name) }
    return try {
        body()
    } finally {
        Env.read = previous
    }
}

/** Answers every REQ with one new note by [author] after another, and never says that it is done. */
internal fun endlessRelay(author: NostrSignerSync) =
    ScriptedRelay { subId ->
        generateSequence(1) { it + 1 }
            .map { n ->
                Thread.sleep(20)
                """["EVENT","$subId",${author.sign(TextNoteEvent.build("note $n")).toJson()}]"""
            }.asIterable()
    }
