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

/**
 * What every verb that takes a Blossom server or a blob hash reads them with, so that a bad one is
 * `bad_args` in all of them and not a blob that "is not there".
 */
internal object BlossomArgs {
    /** `--[name] URL`: the base URL of one Blossom server, null without the flag. */
    fun server(
        args: Args,
        name: String = "server",
    ): String? = args.flag(name)?.let { serverUrl(it, name) }

    fun requireServer(
        args: Args,
        name: String = "server",
    ): String = serverUrl(args.requireFlag(name), name)

    /** Every `--server URL[,URL]`, in order, each once. */
    fun servers(args: Args): List<String> =
        args
            .flagAll("server")
            .flatMap { it.split(',') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { serverUrl(it, "server") }
            .distinctBy { it.trimEnd('/') }

    private fun serverUrl(
        raw: String,
        name: String,
    ): String {
        val url = raw.trim()
        if (SERVER.matches(url)) return url
        val meant = "https://$url".takeIf { "://" !in url && SERVER.matches(it) && ('.' in url || url.startsWith("localhost")) }
        throw BadArgs("--$name takes the http(s) URL of a Blossom server, got '$raw'", meant)
    }

    /**
     * The sha256 a blob is named by in [input]: a bare hash, `<hash>.ext`, or the last part of a URL's
     * path. Lowercased; null when there is none.
     */
    fun hashIn(input: String): String? {
        val name =
            input
                .trim()
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('/')
                .substringBefore('.')
                .lowercase()
        return name.takeIf { HASH.matches(it) }
    }

    fun requireHash(input: String): String = hashIn(input) ?: throw BadArgs("expected a blob's sha256 (64 hex characters) or a URL that ends in one, got '${input.take(80)}'")

    /** The file extension [input] names its blob with, or "" when it has none that is safe in a file name. */
    fun extensionIn(input: String): String =
        input
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('/')
            .substringAfter('.', "")
            .takeIf { EXTENSION.matches(it) }
            .orEmpty()

    fun isUrl(input: String): Boolean = URL.containsMatchIn(input)

    /**
     * The hash the bytes at [url] must have, when its name is a promise about them. Two URLs end in 64
     * hex characters and promise nothing: `/list/<pubkey>` and a thumbnail (`<hash>.thumb.jpg`).
     */
    fun promisedHash(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#')
        if (path.substringBeforeLast('/').endsWith("/list") || ".thumb." in path.substringAfterLast('/')) return null
        return hashIn(url)
    }

    private val SERVER = Regex("https?://(\\[[0-9a-fA-F:.]+]|[^\\s/?#@,:\\[\\]\\\\]+)(:[0-9]{1,5})?(/[^\\s?#]*)?", RegexOption.IGNORE_CASE)
    private val URL = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val HASH = Regex("[0-9a-f]{64}")
    private val EXTENSION = Regex("[A-Za-z0-9]{1,10}")
}
