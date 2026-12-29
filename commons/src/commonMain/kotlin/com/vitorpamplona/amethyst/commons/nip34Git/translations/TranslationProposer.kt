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
package com.vitorpamplona.amethyst.commons.nip34Git.translations

import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalResult
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalTarget
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposals
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip34Git.git.GitHttpClient
import com.vitorpamplona.quartz.nip34Git.git.GitRepoSnapshot
import kotlin.coroutines.cancellation.CancellationException

/**
 * The Amethyst repository's files at one commit: the tip of a branch as its maintainers signed it,
 * read from its git servers. A fix is planned on these files and proposed on top of [parent], so
 * the pull request changes only what the plan says.
 */
class TranslationSource(
    val target: GitProposalTarget,
    val branch: String,
    /** The commit read: the branch's signed tip. */
    val parent: String,
    /** Every server the commits may come from, the one read first. */
    val clones: List<String>,
    private val snapshot: GitRepoSnapshot,
) {
    private val lock = KmpLock()
    private val texts = HashMap<List<String>, String?>()

    /** The text of [catalog]'s `<folder>/strings.xml`, or null when the repository has none. */
    suspend fun read(
        catalog: StringCatalog,
        folder: String,
    ): String? {
        val path = catalog.path(folder)
        lock.withLock { if (path in texts) return texts[path] }
        val entry = snapshot.entryAt(path)
        val text = if (entry == null || entry.isFolder) null else snapshot.readBlob(entry.oid).decodeToString(throwOnInvalidSequence = true)
        lock.withLock { texts[path] = text }
        return text
    }

    /** The locales [catalog] has a folder for, `values-*` with a `strings.xml`. */
    fun locales(catalog: StringCatalog): List<StringLocale> =
        snapshot
            .entriesAt(catalog.root.split('/'))
            .orEmpty()
            .filter { it.isFolder && it.name.startsWith("values-") && snapshot.entryAt(catalog.path(it.name)) != null }
            .mapNotNull { StringLocale.parse(it.name) }
}

/** What the person asking said, for the pull request's description. */
class TranslationNotes(
    /** Whether they said they are a native speaker of the locale; null when they didn't say. */
    val nativeSpeaker: Boolean?,
    /** Terms the translation wasn't sure of, for a native speaker to check. */
    val unsureTerms: List<String> = emptyList(),
    /** Who drafted it, for the AI disclosure line: "the Amethyst assistant", "amy". */
    val draftedBy: String,
    /** Pictures of where the strings show, for the reviewers: a caption and the picture's address. */
    val pictures: List<Pair<String, String>> = emptyList(),
)

/**
 * Proposes translation fixes to Amethyst as NIP-34 pull requests, the way the app's file editor
 * does ([GitProposals.proposeEdit]): one commit by the user on the branch's signed tip, its objects
 * pushed to the repository's GRASP servers, then the event signed and published. The app and
 * `amy git translate` both call this, with their own [GitProposals] and [git] client.
 */
class TranslationProposer(
    private val proposals: GitProposals,
    private val git: GitHttpClient,
) {
    /**
     * The repository's files at [branch]'s signed tip (the default branch when null), read from
     * the first of its servers that serves them. Throws [TranslationUnavailable] when none does.
     */
    suspend fun source(
        target: GitProposalTarget,
        branch: String? = null,
    ): TranslationSource {
        val name = branch ?: target.defaultBranch ?: DEFAULT_BRANCH
        // Only the tip the maintainers signed: a git server's own head could be stale or forged,
        // and the user would sign a commit carrying its files.
        val signed =
            target.signedState?.commitFor(name)
                ?: throw TranslationUnavailable("the maintainers' signed state for $name (kind 30618) didn't arrive")
        val clones = (target.targets.grasp.map { it.cloneUrl } + target.targets.others).distinct()
        if (clones.isEmpty()) throw TranslationUnavailable("the repository names no git server to read from")
        var last: Exception? = null
        for (url in clones) {
            try {
                val snapshot = git.open(url, signed)
                // A server that serves another tip than the signed one is behind or forged: try the next.
                if (snapshot.headCommit != signed) {
                    last = TranslationUnavailable("$url serves ${snapshot.headCommit.take(8)} for $name, not the signed ${signed.take(8)}")
                    continue
                }
                return TranslationSource(target, name, snapshot.headCommit, listOf(url) + (clones - url), snapshot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw TranslationUnavailable("no server served $name" + (last?.message?.let { ": $it" } ?: ""))
    }

    /** [edits] worked out on [source]'s files: nothing is sent. */
    suspend fun plan(
        source: TranslationSource,
        locale: StringLocale,
        edits: List<TranslationEdit>,
    ): TranslationPlan = TranslationFix.plan(locale, edits) { catalog, folder -> source.read(catalog, folder) }

    /** Opens [plan] as a pull request on [source]'s commit, described with [notes]. */
    suspend fun propose(
        source: TranslationSource,
        plan: TranslationPlan,
        notes: TranslationNotes,
    ): GitProposalResult {
        if (!plan.canPropose) return GitProposalResult.Failed(plan.problems.firstOrNull() ?: "nothing to change")
        return proposals.proposeEdit(
            target = source.target,
            sourceClones = source.clones,
            branch = source.branch,
            parent = source.parent,
            changes = plan.files.mapValues { it.value.encodeToByteArray() },
            message = TranslationMessages.commitMessage(plan),
            description = TranslationMessages.description(plan, notes),
            title = TranslationMessages.title(plan),
        )
    }

    companion object {
        const val DEFAULT_BRANCH = "main"
    }
}

class TranslationUnavailable(
    message: String,
) : Exception(message)

/** The commit message, title and description of a translation fix, in English for the maintainers. */
object TranslationMessages {
    fun title(plan: TranslationPlan): String {
        val keys = plan.changes.map { it.key }.distinct()
        val what = if (keys.size == 1) keys.single() else "${keys.size} strings"
        return "fix(i18n): ${plan.locale.tag} translation of $what"
    }

    fun commitMessage(plan: TranslationPlan): String =
        buildString {
            append(title(plan)).append("\n\n")
            plan.changes.forEach {
                append("- ")
                    .append(it.key)
                    .append(" (")
                    .append(it.catalog.root.substringBefore('/'))
                    .append(")\n")
            }
        }.trimEnd()

    fun description(
        plan: TranslationPlan,
        notes: TranslationNotes,
    ): String =
        buildString {
            append("Translation-only change to `").append(plan.locale.folder).append("` (CONTRIBUTING-WITH-AI.md, \"Exception: translation-only PRs\").\n\n")
            append("## Strings\n\n")
            plan.changes.forEach { change ->
                append("- `")
                    .append(change.key)
                    .append("` in `")
                    .append(change.catalog.root.substringBefore('/'))
                    .append("`: ")
                when (change.kind) {
                    TranslationChangeKind.CHANGED -> {
                        append(show(change.before)).append(" → ").append(show(change.after))
                    }

                    TranslationChangeKind.ADDED -> {
                        append("was missing (showed English ").append(show(change.english)).append("), now ").append(show(change.after))
                    }

                    TranslationChangeKind.REMOVED_SAME_AS_BASE -> {
                        append("regional copy removed: it said ")
                            .append(show(change.before))
                            .append(", the same as `")
                            .append(plan.locale.baseFolder)
                            .append("`")
                    }
                }
                append('\n')
            }
            // A server named the address: only a plain one goes in, so it can't end the link and write markdown.
            val pictures = notes.pictures.filter { (_, url) -> PICTURE_URL.matches(url) }
            if (pictures.isNotEmpty()) {
                append("\n## Where it shows\n\n")
                pictures.forEach { (caption, url) ->
                    append("![")
                        .append(caption.replace("]", ""))
                        .append("](")
                        .append(url)
                        .append(")\n\n")
                }
            }
            append("\n## Translator\n\n")
            append(
                when (notes.nativeSpeaker) {
                    true -> "The person who asked for this fix says they are a native speaker of ${plan.locale.tag}."
                    false -> "The person who asked for this fix says they are not a native speaker of ${plan.locale.tag}: a native speaker's read is welcome."
                    null -> "The person who asked for this fix did not say whether they are a native speaker of ${plan.locale.tag}."
                },
            ).append('\n')
            if (notes.unsureTerms.isNotEmpty()) {
                append("\nTerms to check: ").append(notes.unsureTerms.joinToString(", ") { "\"$it\"" }).append('\n')
            }
            append("\nChecked before sending: the same placeholders as English, every plural category of the language, the catalog's escaping, and no regional copy of a base value.\n")
            append("\nDrafted with AI assistance (").append(notes.draftedBy).append(") and sent by the person who asked for it.\n")
        }

    private fun show(value: StringValue?): String =
        when (value) {
            null -> "(none)"
            is StringValue.Text -> "“" + oneLine(value.text) + "”"
            is StringValue.Plural -> value.items.entries.joinToString(", ") { (q, t) -> "$q: “" + oneLine(t) + "”" }
        }

    private fun oneLine(text: String) = text.replace("\n", "\\n")

    /** An address a markdown link can hold as it is: http(s), no spaces, brackets or quotes. */
    private val PICTURE_URL = Regex("https?://[^\\s()<>\\[\\]\"']+")
}

/**
 * One commit of the repository's catalogs and a way to propose a fix on it: what a front end needs,
 * without the git servers and relays behind it (which tests replace with files in memory).
 */
interface TranslationRepository {
    val branch: String
    val parent: String

    /** The text of [catalog]'s `<folder>/strings.xml` at [parent], or null when it has none. */
    suspend fun read(
        catalog: StringCatalog,
        folder: String,
    ): String?

    /** [edits] worked out on these files: nothing is sent. */
    suspend fun plan(
        locale: StringLocale,
        edits: List<TranslationEdit>,
    ): TranslationPlan = TranslationFix.plan(locale, edits) { catalog, folder -> read(catalog, folder) }

    /** Opens [plan] as a pull request on [parent]. */
    suspend fun propose(
        plan: TranslationPlan,
        notes: TranslationNotes,
    ): GitProposalResult
}

/** [source] proposed to through [proposer]: the repository as the app and `amy` reach it. */
class SignedTranslationRepository(
    val source: TranslationSource,
    private val proposer: TranslationProposer,
) : TranslationRepository {
    override val branch get() = source.branch
    override val parent get() = source.parent

    override suspend fun read(
        catalog: StringCatalog,
        folder: String,
    ) = source.read(catalog, folder)

    override suspend fun propose(
        plan: TranslationPlan,
        notes: TranslationNotes,
    ) = proposer.propose(source, plan, notes)
}
