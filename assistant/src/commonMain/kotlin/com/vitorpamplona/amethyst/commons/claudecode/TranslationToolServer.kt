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
import com.vitorpamplona.agents.ImageInput
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.nip34Git.gitHttpTransport
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalResult
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposals
import com.vitorpamplona.amethyst.commons.nip34Git.translations.AmethystRepository
import com.vitorpamplona.amethyst.commons.nip34Git.translations.SignedTranslationRepository
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringLocale
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringValue
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationChange
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationChangeKind
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationEdit
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationNotes
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationPlan
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationProposer
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationRepository
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationSearch
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationUnavailable
import com.vitorpamplona.amethyst.commons.service.upload.BlossomBlobClient
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip34Git.git.GitHttpClient
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.encoding.Base64

/** A fix shown in place on the app's own screen ([TranslationToolServer.TRY]): the label's part of the screen now and fixed, PNGs. */
class TriedLabel(
    val before: ByteArray,
    val after: ByteArray,
)

/** A label the user pointed at on the app's own screen ([TranslationToolServer.POINT]): PNGs and the keys it drew. */
class LabelPicture(
    /** Every key the screen drew, with its text in the user's language. */
    val drawn: Map<String, String>,
    /** The part of the screen around the label, as the user sees it, with a ring where they tapped. */
    val picture: ByteArray,
    /** The same part with every label drawn as its key. */
    val keyPicture: ByteArray,
)

/** [png] on the first of the account's Blossom servers that takes it; its address, or null. */
private suspend fun uploadPicture(
    account: Account,
    blossomClient: (server: String) -> BlossomBlobClient,
    png: ByteArray,
): String? {
    val servers =
        account.blossomServers.flow.value
            .map { it.trimEnd('/') }
            .distinct()
    if (servers.isEmpty()) return null
    val hash = Hex.encode(sha256(png))
    val auth = account.createBlossomUploadAuth(hash, png.size.toLong(), "Picture for a translation fix", servers).toAuthorizationHeader()
    for (server in servers) {
        try {
            val result = blossomClient(server).upload(png, "image/png", server, auth)
            return result.url ?: "$server/$hash.png"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TranslationToolServer", "Could not upload the label's picture to $server", e)
        }
    }
    return null
}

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
    /** Asks the user to point at a label on the app's own screen; null where the app can't. */
    private val point: (suspend () -> LabelPicture?)? = null,
    /** Puts a picture where the pull request can show it, its address back; null where it can't. */
    private val publishPicture: (suspend (ByteArray) -> String?)? = null,
    /** A picture of where a key shows, from the string preview catalog (a PNG, the label boxed); null where there is none. */
    private val preview: (suspend (key: String) -> ByteArray?)? = null,
    /** Shows [TranslationChange]s in place in the app until the user captures their label; null where the app can't. */
    private val tryOut: (suspend (List<TranslationChange>) -> TriedLabel?)? = null,
) : HostToolServer,
    ApprovalCards {
    constructor(
        accountViewModel: BaseAccountViewModel,
        point: (suspend () -> LabelPicture?)? = null,
        blossomClient: ((server: String) -> BlossomBlobClient)? = null,
        preview: (suspend (key: String) -> ByteArray?)? = null,
        tryOut: (suspend (List<TranslationChange>) -> TriedLabel?)? = null,
    ) : this(
        point = point,
        preview = preview,
        tryOut = tryOut,
        publishPicture = blossomClient?.let { client -> { png -> uploadPicture(accountViewModel.account, client, png) } },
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
        /** The picture of the label the user pointed at, for the pull request. */
        val picture: ByteArray?,
    ) {
        /** The label before and after the fix, once the user saw it in place ([TRY]); under [lock]. */
        var tried: TriedLabel? = null
    }

    private val lock = KmpLock()
    private val drafts = LinkedHashMap<String, Draft>()
    private var nextDraft = 1
    private val pictures = LinkedHashMap<String, ByteArray>()
    private var nextPicture = 1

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
                POINT -> pointAt()
                TRY -> tryDraft(arguments)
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
        // Where the first few show, when the catalog has them: for the user to tell which one they mean.
        val shown =
            preview
                ?.let { pictureOf ->
                    coroutineScope {
                        matches
                            .take(MAX_PREVIEWS)
                            .map { m -> async { pictureOf(m.key)?.let { png -> m.key to png } } }
                            .awaitAll()
                            .filterNotNull()
                            .associate { (key, png) -> key to (keepPicture(png) to png) }
                    }
                }.orEmpty()
        return HostToolResult(
            buildString {
                append("Amethyst at ")
                    .append(source.parent.take(10))
                    .append(" (")
                    .append(source.branch)
                    .append("):\n")
                matches.forEach { m ->
                    append("- ").append(m.key).append(if (m.catalog.root.startsWith("amethyst/")) " (Android only)" else "").append('\n')
                    shown[m.key]?.let { (id, _) -> append("  Where it shows: picture_id \"").append(id).append("\", a preview of the app in English, the label boxed\n") }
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
                if (shown.isNotEmpty()) append("Show the user the picture of the one they mean; give its picture_id to $DRAFT so the pull request shows it too.\n")
            },
            images = shown.values.map { (id, png) -> ImageInput("preview-$id.png", "image/png", Base64.encode(png)) },
        )
    }

    /** Keeps [png] for a draft to use, by a new picture id. */
    private fun keepPicture(png: ByteArray): String =
        lock.withLock {
            val id = "p${nextPicture++}"
            pictures[id] = png
            while (pictures.size > MAX_PICTURES) pictures.remove(pictures.keys.first())
            id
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
        val pictureId = arguments.string("picture_id")?.trim()?.ifEmpty { null }
        val picture = pictureId?.let { pid -> lock.withLock { pictures[pid] } ?: return HostToolResult("No picture $pid: point at the label again with $POINT.", isError = true) }
        val source = source()
        val plan = source.plan(locale, edits)
        if (!plan.canPropose) {
            val why = plan.problems.ifEmpty { plan.unchanged.ifEmpty { listOf("Nothing would change.") } }
            return HostToolResult("Not a fix yet:\n" + why.joinToString("\n") { "- $it" }, isError = plan.problems.isNotEmpty())
        }
        val id =
            lock.withLock {
                val id = "t${nextDraft++}"
                drafts[id] = Draft(id, source, plan, unsure, picture)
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
                if (tryOut != null) append("If it is a label on screen, ").append(TRY).append(" shows it fixed in place, to check it fits. ")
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
        // The pictures go public with the pull request: the card showed them, and the user approved.
        val shown = picturesOf(draft)
        val pictures = shown.mapNotNull { (caption, png) -> publishPicture?.invoke(png)?.let { caption to it } }
        val notes =
            TranslationNotes(
                arguments.bool("native_speaker"),
                draft.unsure,
                draftedBy = "the Amethyst assistant",
                pictures = pictures,
            )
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

    private suspend fun pointAt(): HostToolResult {
        val ask = point ?: return HostToolResult("This app can't capture its own screen here: ask the user for a screenshot of the label instead, and read it.", isError = true)
        val pointed = withTimeoutOrNull(POINT_TIMEOUT_MS) { ask() } ?: return HostToolResult("The user didn't point at a label (they cancelled, or it took too long).", isError = true)
        val id = keepPicture(pointed.picture)
        val text =
            buildString {
                append("The user pointed at the label ringed in red in the first picture (picture_id \"").append(id).append("\"). ")
                append("The second picture is the same part of the screen with every label drawn as its key: read the key under the ring there. ")
                append("Every key the screen drew, with its text in the user's language:\n")
                pointed.drawn.entries
                    .take(MAX_LISTED_KEYS)
                    .forEach { (key, text) ->
                        append("- ")
                            .append(key)
                            .append(": \"")
                            .append(text.replace("\n", "\\n"))
                            .append("\"\n")
                    }
                if (pointed.drawn.size > MAX_LISTED_KEYS) append("- … and ").append(pointed.drawn.size - MAX_LISTED_KEYS).append(" more\n")
                append("Check the key against this list, then call ")
                    .append(DRAFT)
                    .append(" with picture_id \"")
                    .append(id)
                    .append("\" so the pull request shows where it is.")
            }
        return HostToolResult(
            text,
            images =
                listOf(
                    ImageInput("label-$id.png", "image/png", Base64.encode(pointed.picture)),
                    ImageInput("label-$id-keys.png", "image/png", Base64.encode(pointed.keyPicture)),
                ),
        )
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
        val pictures = if (publishPicture != null) picturesOf(draft) else emptyList()
        when (pictures.size) {
            0 -> {}

            1 -> {
                lines.add(phrase(CardKey.TRANSLATION_PICTURE))
            }

            else -> {
                lines.add(phrase(CardKey.TRANSLATION_PICTURES))
            }
        }
        return ApprovalCard(lines, pictures.map { it.second })
    }

    /** What the pull request shows of where the fix is: before and after when the user tried it, else the label. */
    private fun picturesOf(draft: Draft): List<Pair<String, ByteArray>> {
        val tried = lock.withLock { draft.tried }
        return when {
            tried != null -> listOf("Before: the label on the requester's screen" to tried.before, "After: the same screen with this fix" to tried.after)
            draft.picture != null -> listOf("The label on the requester's screen" to draft.picture)
            else -> emptyList()
        }
    }

    private suspend fun tryDraft(arguments: JsonObject): HostToolResult {
        val ask = tryOut ?: return HostToolResult("This app can't show a fix in place here.", isError = true)
        val draft = draftOf(arguments) ?: return HostToolResult("No draft ${arguments.string("draft_id")}: make one with $DRAFT first.", isError = true)
        val tried = withTimeoutOrNull(POINT_TIMEOUT_MS) { ask(draft.plan.changes) } ?: return HostToolResult("The user didn't capture the fix (they cancelled, or it took too long).", isError = true)
        lock.withLock { draft.tried = tried }
        return HostToolResult(
            "The user saw the fix in place and tapped its label: the first picture is that part of the screen now, the second with the fix " +
                "(centered where they tapped). Check the fixed text fits: not cut off, no extra line, nothing pushed out of place, and " +
                "tell the user what you see. The pull request will show both, if they send it with $PROPOSE.",
            images =
                listOf(
                    ImageInput("before-${draft.id}.png", "image/png", Base64.encode(tried.before)),
                    ImageInput("after-${draft.id}.png", "image/png", Base64.encode(tried.after)),
                ),
        )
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
        const val POINT = "translation_point"
        const val TRY = "translation_try"
        private const val TAG = "TranslationToolServer"

        private const val SOURCE_TTL_SECONDS = 600L
        private const val MAX_DRAFTS = 20
        private const val MAX_PICTURES = 10
        private const val MAX_LISTED_KEYS = 150

        /** How long the user has to go to the screen and point at the label. */
        private const val MAX_PREVIEWS = 3
        private const val POINT_TIMEOUT_MS = 10 * 60 * 1000L

        /** Sending the pull request publishes in the user's name, so it always asks. */
        val ALWAYS_ASK = setOf(PROPOSE)

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val LOCALE_ARG = """"locale":{"type":"string","description":"The language the user reads Amethyst in, as a code: pt, pt-BR, de, zh-TW…"}"""

        val TOOLS =
            listOf(
                HostTool(
                    FIND,
                    "Finds Amethyst's own interface strings (its translations, not notes) by key or by the text the user saw on screen, in " +
                        "English or in their language, with what `locale` shows for each now, and, where the app has one, a picture of where " +
                        "it shows. Read-only.",
                    schema("""{"type":"object","properties":{"query":{"type":"string","description":"A key, or a piece of the text as shown"},$LOCALE_ARG},"required":["query"]}"""),
                ),
                HostTool(
                    POINT,
                    "Asks the user to point at the label on Amethyst's own screen: the app asks them to go to it, capture the " +
                        "screen and tap the label. Returns a picture of it ringed and the same place with every label drawn as its key, " +
                        "with every key that screen drew. Use it when they want to fix a label and can show it. Read-only: nothing is sent.",
                    schema("""{"type":"object","properties":{}}"""),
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
                            """"unsure_terms":{"type":"array","items":{"type":"string"},"description":"Words you weren't sure how to translate, for a native speaker to check"},""" +
                            """"picture_id":{"type":"string","description":"From $POINT: the picture of the label, shown in the pull request"}},"required":["locale","strings"]}""",
                    ),
                ),
                HostTool(
                    TRY,
                    "Shows a draft from $DRAFT in place: the app draws the new text instead of the old one on every screen until the " +
                        "user goes to the label, captures the screen and taps it. Returns that part of the screen before and after the " +
                        "fix, to check the new text fits; the pull request shows both. Read-only: nothing is sent or changed.",
                    schema("""{"type":"object","properties":{"draft_id":{"type":"string"}},"required":["draft_id"]}"""),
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
                readOnly = listOf(FIND, DRAFT, POINT, TRY),
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "When the user says one of Amethyst's own labels or messages is badly translated, or still in English, in their " +
                        "language, offer to send the fix to the developers (amethyst-translations): $POINT to have them show it on screen " +
                        "(or read a screenshot they attach), $FIND to find the string, $DRAFT to " +
                        "check it, $TRY so they see it fixed in place, then $PROPOSE, which they approve. Keep the meaning of the English and its placeholders; use the " +
                        "words the rest of that language's translation already uses for Nostr terms (relay, note, zap) rather than " +
                        "coining new ones; ask when unsure rather than guess, and list what you weren't sure of in unsure_terms. " +
                        "Ask whether they are a native speaker before sending: a fix ideally comes from one. Only for Amethyst's own " +
                        "strings, never for notes or profiles.",
            )
    }
}
