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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import java.io.File

private val REFUSED_TRANSPORT = Regex("transport '([^']+)' not allowed")
private val PASSWORD = Regex("//[^/@:]*:[^/@]*@")

/**
 * [output] of a command that [LocalGit] kept to http(s), saying which `url.<base>.insteadOf` setting
 * of the user's took it elsewhere: git itself only says that the transport isn't allowed. The setting
 * stays out of use on purpose. An event chose the URL, and ssh would answer it with the user's keys.
 */
internal fun GitRunner.explainRewrite(
    dir: File,
    url: String,
    output: GitOutput,
): GitOutput {
    val transport = REFUSED_TRANSPORT.find(output.stderr)?.groupValues?.get(1) ?: return output
    // origin NUL key LF value NUL, for each.
    val rule =
        run(dir, "config", "-z", "--show-origin", "--get-regexp", "^url\\..*\\.insteadof$")
            .stdout
            .split('\u0000')
            .chunked(2)
            .filter { it.size == 2 }
            .map { (origin, entry) -> Triple(origin, entry.substringBefore('\n'), entry.substringAfter('\n', "")) }
            .filter { (_, _, prefix) -> prefix.isNotEmpty() && url.startsWith(prefix) }
            // As git picks one.
            .maxByOrNull { it.third.length } ?: return output
    val (origin, key, prefix) = rule
    val name = key.removeSuffix(".insteadof").replace(PASSWORD, "//***@") + ".insteadOf"
    return GitOutput(
        output.code,
        output.stdout,
        "your git setting $name=$prefix (${origin.removePrefix("file:")}) sends $url over $transport, and a repository's servers are reached over http(s) only: " +
            "remove that setting or narrow it so that it leaves this server out",
    )
}
