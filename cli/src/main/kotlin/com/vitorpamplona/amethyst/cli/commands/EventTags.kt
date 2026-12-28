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

import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput

/** The tags of `amy event`: the ones in `--tags`, which stay as they are, and the ones typed as flags. */
object EventTags {
    /** Tags that name one thing by their value alone, so a second one with the same value says nothing. */
    private val NAMING = setOf("a", "d", "e", "h", "p")

    /** The tags whose first value relays index as an id, a key or an address. */
    private val REFERENCES = setOf("a", "e", "p", "q")

    /**
     * What [typed] adds to an event that has the tags [present]: all of it, minus a tag that is only a name
     * and a value (`-p USER`, `-e ID`) when the event names the same already, as nak does. The one it has
     * may hold a relay hint or a marker.
     */
    fun additions(
        present: Array<Array<String>>,
        typed: List<Array<String>>,
    ): Array<Array<String>> {
        val tags = present.toMutableList()
        typed.forEach { tag ->
            val repeats = tag.size == 2 && tag[0] in NAMING && tags.any { it.size > 1 && it[0] == tag[0] && it[1] == tag[1] }
            if (!repeats) tags += tag
        }
        return tags.drop(present.size).toTypedArray()
    }

    /** One warning for each `--tags` entry that holds a code where relays look for hex: nobody will find the event by it. */
    fun codeWarnings(json: Array<Array<String>>): List<String> =
        json
            .filter { it.size > 1 && it[0].lowercase() in REFERENCES && UserInput.codeOrNull(it[1]) != null }
            .map { "--tags is signed as it is, and relays can't find a ${it[0]} tag by ${UserInput.shown(it[1])}: `--tag ${it[0]}=…` decodes it" }
}
