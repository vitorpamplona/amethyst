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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitRepositoryName
import com.vitorpamplona.amethyst.commons.nip34Git.translations.AmethystRepository
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringLocale
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringValue
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationEdit
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationNotes
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationPlan
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationProposer
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationSearch
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationSource
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationUnavailable

/**
 * `amy git translate` and `amy git translate-find`: a translation fix to Amethyst as a pull
 * request, by the same [TranslationProposer] the app's assistant runs. The repository is the
 * official one ([AmethystRepository]) unless `--repo-addr` names another (a test setup).
 */
object GitTranslateCommands {
    private const val USAGE = "git translate LOCALE KEY=TEXT [KEY[one]=TEXT ..] [--native yes|no] [--unsure T,..] [--dry-run]"

    /**
     * `amy git translate LOCALE KEY=TEXT .. [--native yes|no] [--unsure T,..] [--branch B] [--dry-run]`.
     * `KEY[one]=TEXT` sets one category of a plural; give every category the language needs.
     * TEXT is what the app shows: no XML or Android escaping, `\n` for a line break.
     */
    suspend fun translate(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val words = args.allPositionals(2, USAGE)
        val locale = StringLocale.parse(words[0]) ?: return Output.error("bad_args", "not a locale: ${words[0]} (pt, pt-BR, zh-TW…)")
        val edits = editsOf(words.drop(1))
        val native =
            when (args.flag("native")?.lowercase()) {
                null -> null
                "yes", "true" -> true
                "no", "false" -> false
                else -> return Output.error("bad_args", "--native yes|no")
            }
        val unsure = args.listFlag("unsure")
        val branch = args.flag("branch")
        val dryRun = args.bool("dry-run")
        val repoFlag = args.flag("repo-addr")
        RawEventSupport.rejectUnknown(args)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (source, proposer) = open(ctx, repoFlag, args, branch) ?: return@use 1
            val plan = proposer.plan(source, locale, edits)
            val summary = summaryOf(plan) + mapOf("parent" to source.parent, "branch" to source.branch)
            if (!plan.canPropose) {
                return@use Output.error(if (plan.problems.isEmpty()) "nothing_to_change" else "bad_args", (plan.problems.ifEmpty { plan.unchanged }).joinToString(" "), summary)
            }
            if (dryRun) {
                Output.emit(summary + mapOf("dry_run" to true))
                return@use 0
            }
            GitProposeCommands.emit(
                GitProposeCommands.proposing { proposer.propose(source, plan, TranslationNotes(native, unsure, draftedBy = "amy git translate")) },
                summary,
            )
        }
    }

    /** `amy git translate-find TEXT [--locale L] [--limit N]`: strings by key or by the text shown. */
    suspend fun find(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val query = args.allPositionals(1, "git translate-find TEXT [--locale L]").joinToString(" ")
        val locale = args.flag("locale")?.let { StringLocale.parse(it) ?: return Output.error("bad_args", "not a locale: $it") }
        val limit = args.intFlag("limit", TranslationSearch.DEFAULT_LIMIT, min = 1).coerceAtMost(200)
        val repoFlag = args.flag("repo-addr")
        RawEventSupport.rejectUnknown(args)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (source, _) = open(ctx, repoFlag, args, null) ?: return@use 1
            val matches = TranslationSearch.find(query, locale, { catalog, folder -> source.read(catalog, folder) }, limit)
            Output.emit(
                mapOf(
                    "parent" to source.parent,
                    "matches" to
                        matches.map {
                            mapOf(
                                "key" to it.key,
                                "catalog" to it.catalog.root,
                                "english" to shown(it.english),
                                "current" to it.current?.let(::shown),
                                "current_from" to it.currentFrom,
                            )
                        },
                ),
            )
            0
        }
    }

    /** `KEY=TEXT` and `KEY[quantity]=TEXT`, the plural items of one key gathered into one edit. */
    internal fun editsOf(words: List<String>): List<TranslationEdit> {
        val texts = LinkedHashMap<String, String>()
        val plurals = LinkedHashMap<String, LinkedHashMap<String, String>>()
        for (word in words) {
            val eq = word.indexOf('=')
            if (eq <= 0) throw BadArgs("expected KEY=TEXT or KEY[one]=TEXT, got '$word'")
            val left = word.substring(0, eq).trim()
            val text = word.substring(eq + 1).replace("\\n", "\n")
            val open = left.indexOf('[')
            if (open > 0 && left.endsWith("]")) {
                plurals.getOrPut(left.substring(0, open)) { LinkedHashMap() }[left.substring(open + 1, left.length - 1).trim().lowercase()] = text
            } else {
                if (left in texts) throw BadArgs("$left is given twice")
                texts[left] = text
            }
        }
        plurals.keys.firstOrNull { it in texts }?.let { throw BadArgs("$it is given both as a string and as a plural") }
        return texts.map { TranslationEdit(it.key, StringValue.Text(it.value)) } + plurals.map { TranslationEdit(it.key, StringValue.Plural(it.value)) }
    }

    private suspend fun open(
        ctx: Context,
        repoFlag: String?,
        args: Args,
        branch: String?,
    ): Pair<TranslationSource, TranslationProposer>? {
        val locator =
            if (repoFlag != null) {
                GitRepoArg.locator(ctx, GitRepositoryName.parse(repoFlag) ?: throw BadArgs("--repo-addr: ${GitRepoArg.EXPECTED}, got '$repoFlag'"))
            } else {
                RepoLocator(AmethystRepository.ADDRESS, AmethystRepository.RELAYS.toSet())
            }
        val (target, proposals) = GitProposeCommands.targetOf(ctx, locator, args)
        val proposer = TranslationProposer(proposals, GitSupport.gitClient(ctx, target.announcements))
        return try {
            proposer.source(target, branch) to proposer
        } catch (e: TranslationUnavailable) {
            Output.error("not_found", e.message)
            null
        }
    }

    private fun summaryOf(plan: TranslationPlan): Map<String, Any?> =
        mapOf(
            "locale" to plan.locale.tag,
            "changes" to
                plan.changes.map {
                    mapOf(
                        "key" to it.key,
                        "catalog" to it.catalog.root,
                        "kind" to it.kind.name.lowercase(),
                        "before" to it.before?.let(::shown),
                        "after" to shown(it.after),
                    )
                },
            "files" to plan.files.keys.map { it.joinToString("/") },
            "problems" to plan.problems,
            "unchanged" to plan.unchanged,
        )

    private fun shown(value: StringValue): Any =
        when (value) {
            is StringValue.Text -> value.text
            is StringValue.Plural -> value.items
        }
}
