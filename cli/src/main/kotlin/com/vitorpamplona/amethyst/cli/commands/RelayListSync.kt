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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.amethyst.commons.relays.settings.RelayListDrafts
import com.vitorpamplona.amethyst.commons.relays.settings.RelayListPublishCheck
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.serialization.json.Json
import java.io.File

/** One of the account's own relay lists, as [RelayListSync] refreshes and publishes it. */
internal class OwnRelayList(
    /** Its key in the JSON reports (`nip65`, `dm`, `key_package`, …). */
    val key: String,
    val kind: Int,
    /** The relays of the version held now. */
    val relays: suspend (Context) -> List<String>,
    /** Remembers the version held now; the result makes it again on top of whatever is held then. */
    val capture: suspend (Context) -> (suspend (Context) -> Unit),
)

/** The account's unpublished relay-list edits, in its `app/` directory. */
internal class RelayListDraftFile(
    private val dataDir: DataDir,
) {
    private val file = File(dataDir.appDir, FILE_NAME)

    fun load(): RelayListDrafts =
        try {
            if (file.exists()) JSON.decodeFromString<RelayListDrafts>(file.readText()) else RelayListDrafts()
        } catch (e: IllegalArgumentException) {
            System.err.println("[relay] $file is unreadable (${e.message}); starting over")
            RelayListDrafts()
        }

    fun update(change: (RelayListDrafts) -> RelayListDrafts) {
        val before = load()
        val after = change(before)
        if (after == before) return
        if (!dataDir.appDir.exists() && !dataDir.appDir.mkdirs()) throw IllegalStateException("could not create ${dataDir.appDir}")
        SecureFileIO.writeTextAtomic(file, JSON.encodeToString(after))
    }

    companion object {
        const val FILE_NAME = "relay-list-drafts.json"
        private val JSON = Json { ignoreUnknownKeys = true }
    }
}

/**
 * Reads the account's own relay lists back from the relays before an edit or a publish, so an edit
 * is made on the published list and a publish never drops a version it has not seen
 * ([RelayListDrafts]). Every other amy verb that writes a replaceable event refuses without its
 * relays; a relay list is what names those relays, so an edit offline goes through and the check
 * waits for `publish-lists`.
 */
internal class RelayListSync(
    private val ctx: Context,
) {
    private val drafts = RelayListDraftFile(ctx.dataDir)

    class Refreshed(
        /** Whether any relay answered. */
        val answered: Boolean,
        /** The newest version of each kind the relays hold. */
        val published: Map<Int, Event>,
        /** Unpublished edits a newer published version took the place of: what they said, by key. */
        val replaced: Map<String, List<String>>,
        /** Makes each edit in [replaced] again, by key. */
        val redo: Map<String, suspend (Context) -> Unit>,
        /** Lists edited here on a version older than the published one, or on none, by key. */
        val unmerged: Set<String>,
    )

    /** Records that [next], made on [previous], is held but not published. */
    fun edited(
        previous: Event?,
        next: Event,
    ) = drafts.update { it.edited(previous, next) }

    fun settled(kind: Int) = drafts.update { it.settled(kind) }

    fun isDraft(kind: Int): Boolean = drafts.load().draftOf(kind) != null

    /** Where the account's own lists are looked for: what it writes to, and where such lists are indexed. */
    private suspend fun lookupRelays(): Set<NormalizedRelayUrl> = (Context.bootstrapOverride() ?: (ctx.bootstrapRelays() + ctx.indexRelays())) + ctx.nip65WriteRelays()

    /** Reads [lists] from the relays into the local store; best effort, [Refreshed.answered] says whether anyone did. */
    suspend fun refresh(
        lists: List<OwnRelayList>,
        timeoutMs: Long,
        also: Set<NormalizedRelayUrl> = emptySet(),
    ): Refreshed {
        ctx.prepare()
        val self = ctx.identity.pubKeyHex
        val before = drafts.load()
        val edits = lists.filter { before.draftOf(it.kind) != null }
        val said = edits.associate { it.key to it.relays(ctx) }
        val redo = edits.associate { it.key to it.capture(ctx) }

        val filter = Filter(authors = listOf(self), kinds = lists.map { it.kind }.distinct())
        val result = ctx.drainResult((lookupRelays() + also).associateWith { listOf(filter) }, idleTimeoutMs = timeoutMs)
        val published =
            result.events
                .map { it.second }
                .filter { it.pubKey == self }
                .groupBy { it.kind }
                .mapValues { (_, versions) -> versions.minWith(NEWEST_FIRST) }

        val checks = edits.associateWith { before.check(it.kind, ctx.latestReplaceable(self, it.kind), published[it.kind]) }
        val replaced = checks.filterValues { it == RelayListPublishCheck.REPLACED }.keys
        replaced.forEach { settled(it.kind) }
        return Refreshed(
            answered = result.anyRelayServed,
            published = published,
            replaced = replaced.associate { it.key to said.getValue(it.key) },
            redo = replaced.associate { it.key to redo.getValue(it.key) },
            unmerged = checks.filterValues { it == RelayListPublishCheck.UNMERGED }.keys.mapTo(LinkedHashSet()) { it.key },
        )
    }

    /** [refresh] before an edit: says on stderr what the edit is made on when that is not the published list. */
    suspend fun refreshForEdit(
        lists: List<OwnRelayList>,
        timeoutMs: Long,
    ): Refreshed =
        refresh(lists, timeoutMs).also { found ->
            if (!found.answered) System.err.println("[relay] no relay answered: editing the list as this machine holds it")
            found.replaced.forEach { (key, relays) ->
                System.err.println("[relay] a newer $key list was published elsewhere; it replaces your unpublished one (${relays.joinToString().ifEmpty { "empty" }})")
            }
            found.unmerged.forEach { key ->
                System.err.println("[relay] a different $key list is published; `relay refresh --theirs` takes it, `relay publish-lists --force` overwrites it")
            }
        }

    /** Drops the unpublished edits of [lists] for the version the relays hold. Returns the keys it changed. */
    suspend fun takePublished(
        lists: List<OwnRelayList>,
        found: Refreshed,
    ): Set<String> =
        lists
            .filter { it.key in found.unmerged }
            .mapNotNullTo(LinkedHashSet()) { list ->
                val theirs = found.published[list.kind] ?: return@mapNotNullTo null
                val mine = ctx.latestReplaceable(ctx.identity.pubKeyHex, list.kind) ?: return@mapNotNullTo null
                ctx.store.delete(Filter(ids = listOf(mine.id)))
                ctx.store.insert(theirs)
                settled(list.kind)
                list.key
            }

    companion object {
        /** NIP-01's order: of two versions from the same second, the lowest id is the current one. */
        private val NEWEST_FIRST = compareByDescending<Event> { it.createdAt }.thenBy { it.id }
    }
}
