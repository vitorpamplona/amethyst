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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitMissingException
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitRepositoryName
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitCheckout
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import java.io.File
import java.io.IOException

/**
 * The repository an `amy git` verb works on: its REPO argument, `--repo-addr`, or the checkout it runs
 * in (`--repo PATH` names another). [text] is what the user wrote, for messages.
 */
class GitRepoArg private constructor(
    val text: String,
    private val name: GitRepositoryName,
    /** `argument`, `flag`, or what in the checkout named it: `nostr.repo`, `nip34.json`, `nostr-remote`. */
    val source: String,
    private val after: List<String>,
) {
    /** The [index]th argument after the repository. */
    fun textOrNull(index: Int): String? = after.getOrNull(index)

    /** Looks up a NIP-05 owner; every other form is already an address. */
    suspend fun resolve(ctx: Context): RepoLocator = locator(ctx, name)

    companion object {
        const val EXPECTED = "expected a repository: an naddr, a nostr:// URL, <npub|name@domain>/<id> or kind:pubkey:identifier"

        suspend fun locator(
            ctx: Context,
            name: GitRepositoryName,
        ) = RepoLocator(name.address ?: Address(GitRepositoryEvent.KIND, ctx.requireUserHex(name.owner), name.identifier), name.relays.toSet())

        /**
         * Reads the repository from [args], which takes up to [rest] more arguments after it. Without a
         * REPO the checkout names it; with [strict], for a verb whose next argument is free text, a single
         * word that could be a mistyped address is refused rather than published.
         */
        fun of(
            args: Args,
            rest: Int = 0,
            strict: Boolean = false,
        ): GitRepoArg {
            val folder = args.flag("repo")
            val flag = args.flag("repo-addr")
            val words = args.allPositionalsUpTo(rest + 1)
            if (flag != null) {
                val name = GitRepositoryName.parse(flag) ?: throw BadArgs("--repo-addr: $EXPECTED, got '$flag'")
                if (words.size > rest) throw BadArgs("REPO is given by --repo-addr: unexpected argument '${words.first()}'")
                return GitRepoArg(flag, name, "flag", words)
            }
            val first = words.firstOrNull()
            if (first != null) {
                GitRepositoryName.parse(first)?.let { return GitRepoArg(first, it, "argument", words.drop(1)) }
                if (words.size > rest || GitRepositoryName.looksLikeOne(first, strict)) throw BadArgs("$EXPECTED, got '$first'")
            }
            val dir = GitLocal.dir(folder)
            val found = checkoutName(dir) ?: throw BadArgs("$EXPECTED (or run this in its checkout)")
            return GitRepoArg(textOf(found.first), found.first, found.second, words)
        }

        /** The repository `--repo-addr` or, when asked to look [inCheckout], the checkout names, for a verb that can do without. */
        fun optional(
            args: Args,
            inCheckout: Boolean = true,
        ): GitRepoArg? {
            val folder = args.flag("repo")
            val flag = args.flag("repo-addr")
            if (flag != null) {
                val name = GitRepositoryName.parse(flag) ?: throw BadArgs("--repo-addr: $EXPECTED, got '$flag'")
                return GitRepoArg(flag, name, "flag", emptyList())
            }
            if (!inCheckout) return null
            return checkoutName(GitLocal.dir(folder))?.let { (name, source) -> GitRepoArg(textOf(name), name, source, emptyList()) }
        }

        private fun textOf(name: GitRepositoryName) = name.address?.toValue() ?: "${name.owner}/${name.identifier}"

        /** The repository the checkout at [dir] belongs to and what said so, or null when nothing does. */
        private fun checkoutName(dir: File): Pair<GitRepositoryName, String>? {
            val checkout = LocalGitCheckout(GitLocal.git)
            val root =
                try {
                    checkout.root(dir)
                } catch (_: GitMissingException) {
                    null
                } ?: return null
            val found =
                try {
                    checkout.find(root)
                } catch (e: IOException) {
                    throw BadArgs(e.message ?: "cannot read which repository $root is")
                }
            return found?.let { it.name to it.source.code }
        }

        private fun Args.allPositionalsUpTo(max: Int): List<String> = (0 until max).mapNotNull { positionalOrNull(it) }
    }
}

/** A repository's address and the relays whoever named it says it is on. */
class RepoLocator(
    val address: Address,
    val hints: Set<NormalizedRelayUrl> = emptySet(),
)
