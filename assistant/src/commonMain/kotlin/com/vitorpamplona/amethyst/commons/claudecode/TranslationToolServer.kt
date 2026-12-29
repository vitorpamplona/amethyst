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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.nip34Git.gitHttpTransport
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalResult
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposals
import com.vitorpamplona.amethyst.commons.nip34Git.translations.AmethystRepository
import com.vitorpamplona.amethyst.commons.nip34Git.translations.SignedTranslationRepository
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringLocale
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringValue
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationChangeKind
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationEdit
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationNotes
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationPlan
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationProposer
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationRepository
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationSearch
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationUnavailable
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip34Git.git.GitHttpClient
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Translation fixes to Amethyst itself: the user reads the app in their language, sees a string
 * that is wrong or still in English, and the assistant sends the fix as a pull request signed with
 * their key, with no GitHub account, clone or build (`CONTRIBUTING-WITH-AI.md`, "Exception:
 * translation-only PRs"). [FIND] and [DRAFT] read the repository and change nothing; [PROPOSE]
 * publishes, and its card shows every string's old and new text whatever the permission mode.
 *
 * The repository is always the official one ([AmethystRepository]), read at the tip its
 * maintainers signed, through [TranslationProposer], the same code `amy git translate` runs.
 */
class TranslationToolServer(
    /** The repository as a target and a proposer for it, for the account now. */
    private val open: suspend () -> TranslationRepository,
    private val canSign: () -> Boolean,
) : HostToolServer,
    ApprovalCards {
    constructor(accountViewModel: BaseAccountViewModel) : this(
        open = {
            val transport = accountViewModel.httpClientBuilder.gitHttpTransport()
            val proposals = GitProposals(accountViewModel.account, transport)
            val target = AmethystRepository.target(accountViewModel.account, proposals) ?: throw TranslationUnavailable("no relay answered with Amethyst's repository announcement")
            // The official repository is public: its servers need no signed authorization.
            val proposer = TranslationProposer(proposals, GitHttpClient(transport))
            SignedTranslationRepository(proposer.source(target), proposer)
        },
        canSign = { accountViewModel.account.isWriteable() },
    )

    override val name = NAME
    override val tools = TOOLS

    /** A plan the user may approve, by id, with what it was planned on. */
    private class Draft(
        val id: String,
        val repository: TranslationRepository,
        val plan: TranslationPlan,
        val unsure: List<String>,
    )

    private val lock = KmpLock()
    private val drafts = LinkedHashMap<String, Draft>()
    private var nextDraft = 1

    private var cached: TranslationRepository? = null
    private var cachedAt = 0L

    /** The repository read once and kept a while: its files don't change between two questions. */
    private suspend fun source(): TranslationRepository {
        lock.withLock { cached?.takeIf { TimeUtils.now() - cachedAt < SOURCE_TTL_SECONDS }?.let { return it } }
        val opened = open()
        lock.withLock {
            cached = opened
            cachedAt = TimeUtils.now()
        }
        return opened
    }

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult =
        try {
            when (tool) {
                FIND -> find(arguments)
                DRAFT -> draft(arguments)
                PROPOSE -> propose(arguments)
                else -> HostToolResult("No tool named $tool", isError = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TranslationUnavailable) {
            HostToolResult("Couldn't read Amethyst's repository: ${e.message}. Try again in a while.", isError = true)
        } catch (e: Exception) {
            Log.w(TAG, "$tool failed", e)
            HostToolResult("$tool failed: ${e.message ?: e::class.simpleName}", isError = true)
        }

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    private suspend fun find(arguments: JsonObject): HostToolResult {
        val query = arguments.string("query")?.trim().orEmpty()
        if (query.isEmpty()) return HostToolResult("Give `query`: the key, or the text the user saw.", isError = true)
        val locale = arguments.string("locale")?.let { StringLocale.parse(it) ?: return HostToolResult("`locale` is a language code: pt, pt-BR, zh-TW…", isError = true) }
        val source = source()
        val matches = TranslationSearch.find(query, locale, { catalog, folder -> source.read(catalog, folder) })
        if (matches.isEmpty()) return HostToolResult("No string's key, English or ${locale?.tag ?: "translation"} holds \"$query\". Try a shorter piece of the text.")
        return HostToolResult(
            buildString {
                append("Amethyst at ")
                    .append(source.parent.take(10))
                    .append(" (")
                    .append(source.branch)
                    .append("):\n")
                matches.forEach { m ->
                    append("- ").append(m.key).append(if (m.catalog.root.startsWith("amethyst/")) " (Android only)" else "").append('\n')
                    append("  English: ").append(show(m.english)).append('\n')
                    if (locale != null) {
                        append("  ").append(locale.tag).append(": ")
                        append(
                            when {
                                m.current == null -> "(missing: the app shows English)"
                                m.currentFrom != locale.folder -> show(m.current!!) + " (from ${m.currentFrom})"
                                else -> show(m.current!!)
                            },
                        )
                        append('\n')
                    }
                }
            },
        )
    }

    private suspend fun draft(arguments: JsonObject): HostToolResult {
        val locale = arguments.string("locale")?.let(StringLocale::parse) ?: return HostToolResult("Give `locale`: pt, pt-BR, zh-TW…", isError = true)
        val strings = arguments["strings"] as? JsonArray ?: return HostToolResult("Give `strings`: [{key, text}] or [{key, plural: {one, other…}}].", isError = true)
        val edits =
            strings.map { element ->
                val item = element as? JsonObject ?: return HostToolResult("Each of `strings` is an object {key, text} or {key, plural}.", isError = true)
                val key = item.string("key")?.trim()?.ifEmpty { null } ?: return HostToolResult("A string in `strings` has no `key`.", isError = true)
                val text = item.string("text")
                val plural = item["plural"] as? JsonObject
                when {
                    text != null && plural != null -> {
                        return HostToolResult("$key: give `text` or `plural`, not both.", isError = true)
                    }

                    text != null -> {
                        TranslationEdit(key, StringValue.Text(text))
                    }

                    plural != null -> {
                        TranslationEdit(key, StringValue.Plural(plural.entries.associate { (q, v) -> q.trim().lowercase() to ((v as? JsonPrimitive)?.content ?: "") }))
                    }

                    else -> {
                        return HostToolResult("$key has neither `text` nor `plural`.", isError = true)
                    }
                }
            }
        val unsure = (arguments["unsure_terms"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.ifEmpty { null } }.orEmpty()
        val source = source()
        val plan = source.plan(locale, edits)
        if (!plan.canPropose) {
            val why = plan.problems.ifEmpty { plan.unchanged.ifEmpty { listOf("Nothing would change.") } }
            return HostToolResult("Not a fix yet:\n" + why.joinToString("\n") { "- $it" }, isError = plan.problems.isNotEmpty())
        }
        val id =
            lock.withLock {
                val id = "t${nextDraft++}"
                drafts[id] = Draft(id, source, plan, unsure)
                while (drafts.size > MAX_DRAFTS) drafts.remove(drafts.keys.first())
                id
            }
        return HostToolResult(
            buildString {
                append("Draft ")
                    .append(id)
                    .append(": ")
                    .append(plan.changes.size)
                    .append(" change(s) to ")
                    .append(plan.locale.folder)
                    .append(", checked against English.\n")
                plan.changes.forEach {
                    append("- ")
                        .append(it.key)
                        .append(": ")
                        .append(describe(it.kind, it.before, it.after, plan))
                        .append('\n')
                }
                plan.unchanged.forEach { append("- unchanged: ").append(it).append('\n') }
                append("Show the user this, ask whether they are a native speaker of ").append(plan.locale.language)
                append(", then call ")
                    .append(PROPOSE)
                    .append(" with draft_id \"")
                    .append(id)
                    .append("\" once they want it sent.")
            },
        )
    }

    private suspend fun propose(arguments: JsonObject): HostToolResult {
        if (!canSign()) return readOnlyRefusal("Nothing was proposed.")
        val id = arguments.string("draft_id")?.trim().orEmpty()
        // Claimed before sending, so two calls with one draft can't both open a pull request.
        val draft = lock.withLock { drafts.remove(id) } ?: return HostToolResult("No draft $id: make one with $DRAFT first, or it is being sent already.", isError = true)
        val notes = TranslationNotes(arguments.bool("native_speaker"), draft.unsure, draftedBy = "the Amethyst assistant")
        val result =
            try {
                draft.repository.propose(draft.plan, notes)
            } catch (e: Throwable) {
                lock.withLock { drafts[id] = draft }
                throw e
            }
        // A pull request no relay took can be sent again with the same draft.
        if (result !is GitProposalResult.Published || result.reachedNoRelay) lock.withLock { drafts[id] = draft }
        return when (result) {
            is GitProposalResult.Failed -> {
                HostToolResult("The pull request didn't go out: ${result.reason}", isError = true)
            }

            is GitProposalResult.Published -> {
                val link = NEvent.create(result.event.id, result.event.pubKey, result.event.kind, AmethystRepository.RELAYS.firstOrNull())
                if (result.reachedNoRelay) {
                    HostToolResult("The commit is on the git servers, but no relay took the pull request (${result.refusals()}): nobody can see it yet.", isError = true)
                } else {
                    HostToolResult(
                        "Opened the pull request nostr:$link to Amethyst, signed by the user. The maintainers review it on gitworkshop.dev " +
                            "(Amethyst's pull requests) or in the app's repository screen; it lands in a release once merged.",
                    )
                }
            }
        }
    }

    private fun draftOf(arguments: JsonObject): Draft? {
        val id = arguments.string("draft_id")?.trim() ?: return null
        return lock.withLock { drafts[id] }
    }

    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        if (tool != PROPOSE) return null
        val draft = draftOf(arguments) ?: return null
        val plan = draft.plan
        val lines = ArrayList<CardText>()
        lines.add(counted(CardCountKey.TRANSLATION_PROPOSE, plan.changes.size, verbatim(plan.locale.tag)))
        plan.changes.forEach { change ->
            lines.add(
                when (change.kind) {
                    TranslationChangeKind.CHANGED -> phrase(CardKey.TRANSLATION_CHANGED, verbatim(change.key), valueCard(change.before), valueCard(change.after))
                    TranslationChangeKind.ADDED -> phrase(CardKey.TRANSLATION_ADDED, verbatim(change.key), valueCard(change.after))
                    TranslationChangeKind.REMOVED_SAME_AS_BASE -> phrase(CardKey.TRANSLATION_REMOVED_REGIONAL, verbatim(change.key), verbatim(plan.locale.baseFolder))
                },
            )
        }
        lines.add(
            when (arguments.bool("native_speaker")) {
                true -> phrase(CardKey.TRANSLATION_NATIVE, verbatim(plan.locale.tag))
                false -> phrase(CardKey.TRANSLATION_NOT_NATIVE, verbatim(plan.locale.tag))
                null -> phrase(CardKey.TRANSLATION_NATIVE_UNKNOWN)
            },
        )
        if (draft.unsure.isNotEmpty()) lines.add(phrase(CardKey.TRANSLATION_UNSURE, itemsOf(draft.unsure)))
        return ApprovalCard(lines)
    }

    private fun valueCard(value: StringValue?): CardText =
        when (value) {
            null -> phrase(CardKey.NONE)
            is StringValue.Text -> quoted(value.text)
            is StringValue.Plural -> CardText.Items(value.items.map { (q, t) -> verbatim("$q: “$t”") })
        }

    private fun describe(
        kind: TranslationChangeKind,
        before: StringValue?,
        after: StringValue,
        plan: TranslationPlan,
    ): String =
        when (kind) {
            TranslationChangeKind.CHANGED -> show(before) + " → " + show(after)
            TranslationChangeKind.ADDED -> "missing (showed English), now " + show(after)
            TranslationChangeKind.REMOVED_SAME_AS_BASE -> "says what ${plan.locale.baseFolder} says, so the regional copy goes"
        }

    private fun show(value: StringValue?): String =
        when (value) {
            null -> "(none)"
            is StringValue.Text -> "\"" + value.text.replace("\n", "\\n") + "\""
            is StringValue.Plural -> value.items.entries.joinToString(", ", "{", "}") { (q, t) -> "$q: \"" + t.replace("\n", "\\n") + "\"" }
        }

    companion object {
        const val NAME = "amethyst-translations"
        const val FIND = "translation_find"
        const val DRAFT = "translation_draft"
        const val PROPOSE = "translation_propose"
        private const val TAG = "TranslationToolServer"

        private const val SOURCE_TTL_SECONDS = 600L
        private const val MAX_DRAFTS = 20

        /** Sending the pull request publishes in the user's name, so it always asks. */
        val ALWAYS_ASK = setOf(PROPOSE)

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val LOCALE_ARG = """"locale":{"type":"string","description":"The language the user reads Amethyst in, as a code: pt, pt-BR, de, zh-TW…"}"""

        val TOOLS =
            listOf(
                HostTool(
                    FIND,
                    "Finds Amethyst's own interface strings (its translations, not notes) by key or by the text the user saw on screen, in " +
                        "English or in their language, with what `locale` shows for each now. Read-only.",
                    schema("""{"type":"object","properties":{"query":{"type":"string","description":"A key, or a piece of the text as shown"},$LOCALE_ARG},"required":["query"]}"""),
                ),
                HostTool(
                    DRAFT,
                    "Checks a translation fix against English (placeholders such as %1\$s, every plural category the language needs, the " +
                        "files' escaping) and works out the change to that language's strings.xml, without sending anything. Give each " +
                        "text as the app should show it: no XML or backslash escaping, a real line break for a new line. Returns a draft " +
                        "id for $PROPOSE, or what to fix.",
                    schema(
                        """{"type":"object","properties":{$LOCALE_ARG,"strings":{"type":"array","items":{"type":"object","properties":{"key":{"type":"string"},""" +
                            """"text":{"type":"string","description":"The new text, for a single string"},"plural":{"type":"object","description":"For a plural: category (zero, one, two, few, many, other) to text","additionalProperties":{"type":"string"}}},"required":["key"]}},""" +
                            """"unsure_terms":{"type":"array","items":{"type":"string"},"description":"Words you weren't sure how to translate, for a native speaker to check"}},"required":["locale","strings"]}""",
                    ),
                ),
                HostTool(
                    PROPOSE,
                    "Sends a draft from $DRAFT to Amethyst's developers as a public pull request (NIP-34) signed with the user's key. " +
                        "The user sees every change and approves it first.",
                    schema(
                        """{"type":"object","properties":{"draft_id":{"type":"string"},"native_speaker":{"type":"boolean","description":"Whether the user said they are a native speaker of the language; leave it out when they didn't say"}},"required":["draft_id"]}""",
                    ),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = listOf(FIND, DRAFT),
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "When the user says one of Amethyst's own labels or messages is badly translated, or still in English, in their " +
                        "language, offer to send the fix to the developers (amethyst-translations): $FIND to find the string, $DRAFT to " +
                        "check it, then $PROPOSE, which they approve. Keep the meaning of the English and its placeholders; use the " +
                        "words the rest of that language's translation already uses for Nostr terms (relay, note, zap) rather than " +
                        "coining new ones; ask when unsure rather than guess, and list what you weren't sure of in unsure_terms. " +
                        "Ask whether they are a native speaker before sending: a fix ideally comes from one. Only for Amethyst's own " +
                        "strings, never for notes or profiles.",
            )
    }
}
