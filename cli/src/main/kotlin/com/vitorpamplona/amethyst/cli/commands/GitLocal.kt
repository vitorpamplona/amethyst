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

import com.vitorpamplona.amethyst.cli.KEY_VARIABLES
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.withoutKeys
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGit
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

/** An `amy git` verb that stops with an error: thrown from wherever the reason is found, reported by [GitCommands.dispatch]. */
class GitFailure(
    val code: String,
    message: String,
    val extra: Map<String, Any?> = emptyMap(),
) : RuntimeException(message)

/** The user's `git`, held to [LocalOnly] like every other way out of this process. */
object GitLocal {
    val git by lazy {
        LocalGit(
            progress = System.err,
            direct = LocalOnly.enabled,
            hidden = KEY_VARIABLES,
            mayReach = { url -> !LocalOnly.enabled || URI(url).host?.let { LocalOnly.allows(it) } == true },
        )
    }

    /** `--repo PATH`, else the current folder. */
    fun dir(path: String?): File {
        val dir = File(path ?: ".").absoluteFile.normalize()
        if (path != null && !dir.isDirectory) throw GitFailure("bad_args", "--repo $path is not a folder")
        return dir
    }

    /** Whether someone watches stderr: git's transfer meter is only for them. */
    val watched: Boolean by lazy {
        try {
            val test = ProcessBuilder("test", "-t", "2").withoutKeys().redirectError(ProcessBuilder.Redirect.INHERIT).start()
            test.waitFor(1, TimeUnit.SECONDS) && test.exitValue() == 0
        } catch (_: Exception) {
            false
        }
    }
}
