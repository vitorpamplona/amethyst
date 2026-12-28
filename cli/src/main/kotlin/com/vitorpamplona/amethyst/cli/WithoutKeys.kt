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

/** Everything after the prefix, up to what ends a word: a mistyped key is no longer valid bech32, and still the secret. */
private val BECH32_KEY = Regex("\\b(nsec|ncryptsec)1[^\\s\"'`,;&]*", RegexOption.IGNORE_CASE)

/** 64 hex digits may be a private key; a few fewer or more, one with a typo. */
private val HEX_KEY = Regex("[0-9a-fA-F]{48,}")

/** The secret of a `bunker://`, `nostrconnect://` or `nostr+walletconnect://` address. */
private val URI_SECRET = Regex("\\b(secret=)[^\\s\"'`&]+", RegexOption.IGNORE_CASE)

private const val HEX_SHOWN = 4

/**
 * [text] as an error about arguments may print it: a key pasted in the wrong place must not end up on
 * the terminal, in a log or in a bug report. An id has the shape of a key, so it is cut too, to enough
 * digits to find it by. [BadArgs] does this to every message.
 */
fun withoutKeys(text: String): String =
    text
        .replace(BECH32_KEY) { "${it.groupValues[1].lowercase()}1…" }
        .replace(URI_SECRET) { "${it.groupValues[1]}…" }
        .replace(HEX_KEY) { "${it.value.take(HEX_SHOWN)}…" }
