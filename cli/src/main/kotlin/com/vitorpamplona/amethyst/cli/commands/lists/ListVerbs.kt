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
package com.vitorpamplona.amethyst.cli.commands.lists

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.commands.ActionSupport
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import com.vitorpamplona.amethyst.commons.lists.actions.ListDraft
import com.vitorpamplona.amethyst.commons.lists.actions.ListSide
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.Tag
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** One thing named on the command line: how the output names it, and the tags that would hold it. */
internal class ListTarget(
    val label: String,
    val tags: List<Tag>,
)

/**
 * What the shared verbs need to know about one kind of NIP-51 list. A *set* (30000-39999) is one of
 * many, named by its `d` tag; a plain list is the account's only one of its kind.
 */
internal class ListKind(
    /** As typed: `list`, `bookmark group`. */
    val command: String,
    /** In messages: `people list`. */
    val noun: String,
    val kind: Int,
    /** JSON keys: of the sets in `list`, of the entries in `show`, of the labels an edit names. */
    val listsKey: String,
    val entriesKey: String,
    val targetsKey: String,
    /** The tags that are entries; anything else in the list is kept but not listed. */
    val entryTags: Set<String>,
    /** Placeholder names in messages. */
    val setName: String,
    val entryName: String,
    /** Where an entry goes without a flag. */
    val defaultSide: ListSide = ListSide.PUBLIC,
    /** False for a kind with no encrypted half (follow packs, pins): `--private` is then an unknown flag. */
    val hasPrivate: Boolean = true,
    /** `d` tags of this kind that are something else, with what to say about them. */
    val reserved: Map<String, String> = emptyMap(),
    /** The entries [refs] name; [draft] is the list being edited when they are to be removed from it. */
    val resolve: suspend (ctx: Context, args: Args, refs: List<String>, draft: ListDraft?, timeoutMs: Long) -> List<ListTarget>,
    /** The JSON of one entry, without its `private`. */
    val describe: (Tag) -> Map<String, Any?>,
)

/** `list`, `show`, `create`, `edit`, `delete`, `clone`, `add`, `remove` and `move` over any [ListKind]. */
internal class ListVerbs(
    private val spec: ListKind,
) {
    private fun isEntry(tag: Tag) = tag.size > 1 && tag[0] in spec.entryTags && tag[1].isNotEmpty()

    private fun entries(shown: ListSupport.Shown): List<Map<String, Any?>> =
        shown.public.filter(::isEntry).map { spec.describe(it) + ("private" to false) } +
            shown.private.filter(::isEntry).map { spec.describe(it) + ("private" to true) }

    private fun header(
        event: Event,
        name: String,
    ): String? = event.tags.firstOrNull { it.size > 1 && it[0] == name && it[1].isNotBlank() }?.get(1)

    private fun names(event: Event): Map<String, Any?> {
        val address = (event as AddressableEvent).address()
        return mapOf(
            "address" to address.toValue(),
            "naddr" to ListSupport.naddr(address),
            "d" to address.dTag,
            "title" to (header(event, "title") ?: header(event, "name") ?: address.dTag),
        )
    }

    private fun summary(
        event: Event,
        shown: ListSupport.Shown,
        mine: Boolean,
    ): Map<String, Any?> =
        names(event) +
            mapOf(
                "author" to event.pubKey,
                "description" to header(event, "description"),
                "image" to header(event, "image"),
                "public_count" to shown.public.count(::isEntry),
                // Someone else's private half can't be counted, only seen to be there.
                "private_count" to if (mine && !shown.privateUnreadable) shown.private.count(::isEntry) else null,
                "event_id" to event.id,
                "created_at" to event.createdAt,
            ) + unreadable(shown)

    private fun unreadable(shown: ListSupport.Shown) = if (shown.privateUnreadable) mapOf("private_unreadable" to true) else emptyMap()

    /** `<sets> list [USER]`. */
    suspend fun listSets(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val userArg = args.positionalOrNull(0)
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val author = userArg?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val events = ListSupport.read(ctx, author, listOf(spec.kind), relays, timeoutMs).filter { (it as AddressableEvent).dTag() !in spec.reserved }
            val rows = events.map { summary(it, ListSupport.shown(ctx, it), author == ctx.identity.pubKeyHex) }
            Output.emit(mapOf("pubkey" to author, "count" to rows.size, spec.listsKey to rows.sortedBy { (it["title"] as String).lowercase() }))
            0
        }
    }

    /** `<sets> show SET`. */
    suspend fun showSet(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val ref = args.positional(0, spec.setName)
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val event = readable(ctx, ref, relays, timeoutMs) ?: return@reading notFound(ref)
            val shown = ListSupport.shown(ctx, event)
            val mine = event.pubKey == ctx.identity.pubKeyHex
            Output.emit(summary(event, shown, mine) + mapOf("mine" to mine, spec.entriesKey to entries(shown)))
            0
        }
    }

    private fun notFound(ref: String) = Output.error("not_found", "no ${spec.noun} $ref")

    private fun resolveAddress(
        ctx: Context,
        ref: String,
    ): RawEventSupport.AddressRef {
        val named =
            RawEventSupport.resolveAddress(ref, spec.kind, ctx.identity.pubKeyHex)
                ?: throw IllegalArgumentException("not a ${spec.noun}: '$ref' (expected your ${spec.noun}'s d tag or title, naddr1…, or ${spec.kind}:<pubkey>:<d>)")
        spec.reserved[named.address.dTag]?.let { throw IllegalArgumentException(it) }
        return named
    }

    /** One set of [ref], ours by `d` tag or title, or anyone's by address. */
    suspend fun readable(
        ctx: Context,
        ref: String,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Event? {
        val named = resolveAddress(ctx, ref)
        val address = named.address
        ListSupport.read(ctx, address.pubKeyHex, listOf(spec.kind), named.relays + relays, timeoutMs, address.dTag).firstOrNull()?.let { return it }
        if (address.pubKeyHex != ctx.identity.pubKeyHex || ActionSupport.address(ref) != null) return null
        return byTitle(ref, ListSupport.read(ctx, address.pubKeyHex, listOf(spec.kind), relays, timeoutMs))
    }

    private fun byTitle(
        ref: String,
        sets: List<Event>,
    ): Event? {
        val named = sets.filter { (it as AddressableEvent).dTag() !in spec.reserved && names(it)["title"].toString().equals(ref.trim(), ignoreCase = true) }
        require(named.size < 2) { "you have ${named.size} ${spec.noun}s titled '$ref'; name one by its d tag: ${named.joinToString(", ") { (it as AddressableEvent).dTag() }}" }
        return named.firstOrNull()
    }

    /** The account's own set [ref] at its newest version, as an edit must start from. */
    private suspend fun ownSet(
        ctx: Context,
        args: Args,
        ref: String,
        timeoutMs: Long,
    ): Event {
        val address = resolveAddress(ctx, ref).address
        require(address.pubKeyHex == ctx.identity.pubKeyHex) { "${address.toValue()} is not yours" }
        ListSupport.ownSet(ctx, args, spec.kind, address.dTag, timeoutMs)?.let { return it }
        if (ActionSupport.address(ref) == null) {
            ListSupport.read(ctx, address.pubKeyHex, listOf(spec.kind), RawEventSupport.relayFlag(args), timeoutMs)
            byTitle(ref, ListSupport.storedSets(ctx, spec.kind))?.let { return it }
        }
        throw ListSupport.notFound("you have no ${spec.noun} $ref")
    }

    private fun sideFlag(args: Args): ListSide? = if (spec.hasPrivate) ListSupport.sideFlag(args) else null

    /** `<sets> create TITLE [ENTRY…]`. */
    @OptIn(ExperimentalUuidApi::class)
    suspend fun createSet(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest)
        val title = args.positional(0, "title")
        val refs = ListSupport.words(args, 1)
        val description = args.flag("description")
        val image = args.flag("image")
        val dTag = args.flag("d")
        val side = sideFlag(args) ?: spec.defaultSide
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(title.isNotBlank()) { "the title cannot be blank" }
        require(dTag == null || dTag.isNotBlank()) { "--d cannot be blank" }
        spec.reserved[dTag]?.let { throw IllegalArgumentException(it) }
        return ListSupport.editing(dataDir) { ctx ->
            if (dTag != null && ListSupport.ownSet(ctx, args, spec.kind, dTag, timeoutMs) != null) {
                return@editing Output.error("exists", "you already have a ${spec.noun} with d tag '$dTag'")
            }
            val targets = spec.resolve(ctx, args, refs, null, timeoutMs)
            val address = Address(spec.kind, ctx.identity.pubKeyHex, dTag ?: Uuid.random().toString())
            val draft = ListDraft.newSet(address.dTag)
            draft.setHeaders(title, description, image)
            targets.forEach { target -> draft.add(target.tags.first(), side) }
            val signed = draft.sign<Event>(spec.kind, ctx.signer, notBefore = ListSupport.deletedAt(ctx, address)) ?: error("a new list always has something to sign")
            ActionSupport.sendSigned(ctx, signed, relays) { names(signed) + mapOf("members" to targets.size, "private" to (side == ListSide.PRIVATE)) }
        }
    }

    /** `<sets> edit SET --title --description --image`. */
    suspend fun editSet(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val ref = args.positional(0, spec.setName)
        val title = args.flag("title")
        val description = args.flag("description")
        val image = args.flag("image")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(title != null || description != null || image != null) { "${spec.command} edit needs --title, --description or --image" }
        require(title == null || title.isNotBlank()) { "--title cannot be blank" }
        return ListSupport.editing(dataDir) { ctx ->
            val earlier = ownSet(ctx, args, ref, timeoutMs)
            val draft = ListSupport.draft(ctx, earlier)
            draft.setHeaders(title, description, image)
            finish(ctx, earlier, draft, relays, emptyMap())
        }
    }

    /** `<sets> delete SET --yes`. */
    suspend fun deleteSet(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val ref = args.positional(0, spec.setName)
        val yes = args.bool("yes")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (!yes) return Output.error("bad_args", "${spec.command} delete removes the ${spec.noun} for good; pass --yes")
        return ListSupport.editing(dataDir) { ctx ->
            val event = ownSet(ctx, args, ref, timeoutMs)
            ListSupport.delete(ctx, event, relays) { names(event) + mapOf("deleted_event_id" to event.id) }
        }
    }

    /** `<sets> clone SET [--title T]`: anyone's public entries, and one's own private ones too. */
    @OptIn(ExperimentalUuidApi::class)
    suspend fun cloneSet(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val ref = args.positional(0, spec.setName)
        val title = args.flag("title")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(title == null || title.isNotBlank()) { "--title cannot be blank" }
        return ListSupport.editing(dataDir) { ctx ->
            val source = readable(ctx, ref, relays, timeoutMs) ?: return@editing notFound(ref)
            val shown = ListSupport.shown(ctx, source)
            if (shown.privateUnreadable) return@editing Output.error("decrypt_failed", "could not read the list's private entries; nothing was copied")
            val draft = ListDraft.newSet(Uuid.random().toString(), shown.public.filter(::isEntry), shown.private.filter(::isEntry))
            draft.setHeaders(title ?: names(source)["title"].toString(), header(source, "description"), header(source, "image"))
            val signed = draft.sign<Event>(spec.kind, ctx.signer) ?: error("a new list always has something to sign")
            ActionSupport.sendSigned(ctx, signed, relays) {
                names(signed) +
                    mapOf(
                        "cloned_from" to names(source)["address"],
                        "public_count" to draft.publicTags.count(::isEntry),
                        "private_count" to draft.privateTags.count(::isEntry),
                    )
            }
        }
    }

    /** `<sets> add|remove SET ENTRY…`, or `<list> add|remove ENTRY…` for a plain list. */
    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
        adding: Boolean,
        isSet: Boolean,
    ): Int {
        val args = ListSupport.args(rest)
        val ref = if (isSet) args.positional(0, spec.setName) else null
        val refs = ListSupport.words(args, if (isSet) 1 else 0)
        val side = sideFlag(args)
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(refs.isNotEmpty()) { "name at least one ${spec.entryName}" }
        return ListSupport.editing(dataDir) { ctx ->
            val earlier = if (ref != null) ownSet(ctx, args, ref, timeoutMs) else ListSupport.ownList(ctx, args, spec.kind, timeoutMs)
            if (earlier == null && !adding) return@editing Output.error("not_found", "you have no ${spec.noun}")
            val draft = ListSupport.draft(ctx, earlier)
            val targets = spec.resolve(ctx, args, refs, if (adding) null else draft, timeoutMs).distinctBy { it.label }
            val (changed, unchanged) =
                targets.partition { target ->
                    if (adding) {
                        draft.add(target.tags.first(), side ?: spec.defaultSide, move = side != null)
                    } else {
                        // Every tag that may hold it, not only the first: no short circuit.
                        target.tags.count { draft.remove(it, side) } > 0
                    }
                }
            val isPrivate = if (side != null) side == ListSide.PRIVATE else adding && spec.defaultSide == ListSide.PRIVATE
            finish(
                ctx,
                earlier,
                draft,
                relays,
                mapOf(
                    "added" to adding,
                    spec.targetsKey to targets.map { it.label },
                    "changed_${spec.targetsKey}" to changed.map { it.label },
                    "unchanged_${spec.targetsKey}" to unchanged.map { it.label },
                ) + (if (spec.hasPrivate) mapOf("private" to isPrivate) else emptyMap()) + (if (!isSet && targets.size == 1) mapOf("target" to targets[0].label) else emptyMap()),
            )
        }
    }

    /** `<sets> move SET ENTRY… --to public|private`. */
    suspend fun move(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest)
        val ref = args.positional(0, spec.setName)
        val refs = ListSupport.words(args, 1)
        val to = ListSide.entries.firstOrNull { it.name.equals(args.requireFlag("to"), ignoreCase = true) } ?: throw IllegalArgumentException("--to is public or private")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(refs.isNotEmpty()) { "name at least one ${spec.entryName}" }
        return ListSupport.editing(dataDir) { ctx ->
            val earlier = ownSet(ctx, args, ref, timeoutMs)
            val draft = ListSupport.draft(ctx, earlier)
            val targets = spec.resolve(ctx, args, refs, draft, timeoutMs).distinctBy { it.label }
            val absent = targets.filter { target -> target.tags.none { draft.sideOf(it) != null } }
            if (absent.isNotEmpty()) return@editing Output.error("not_found", "not in the ${spec.noun}: ${absent.joinToString { it.label }}")
            val changed = targets.filter { target -> target.tags.filter { draft.sideOf(it) != null }.count { draft.add(it, to, move = true) } > 0 }
            finish(
                ctx,
                earlier,
                draft,
                relays,
                mapOf("to" to to.name.lowercase(), spec.targetsKey to targets.map { it.label }, "changed_${spec.targetsKey}" to changed.map { it.label }),
            )
        }
    }

    /** `<list> list [USER]` of a plain list. */
    suspend fun listEntries(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val userArg = args.positionalOrNull(0)
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val author = userArg?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val event = ListSupport.read(ctx, author, listOf(spec.kind), relays, timeoutMs).maxByOrNull { it.createdAt }
            val shown = ListSupport.shown(ctx, event)
            val rows = entries(shown)
            Output.emit(
                mapOf(
                    "pubkey" to author,
                    "count" to rows.size,
                    spec.entriesKey to rows,
                    "event_id" to event?.id,
                    "created_at" to event?.createdAt,
                ) + unreadable(shown),
            )
            0
        }
    }

    /** Signs and sends [draft], or says that it changed nothing. */
    private suspend fun finish(
        ctx: Context,
        earlier: Event?,
        draft: ListDraft,
        relays: Set<NormalizedRelayUrl>,
        fields: Map<String, Any?>,
    ): Int {
        val signed = draft.sign<Event>(spec.kind, ctx.signer)
        val named = (signed ?: earlier)?.takeIf { it.kind in 30000..39999 }?.let { names(it) }.orEmpty()
        val all = named + fields + mapOf("based_on" to earlier?.id)
        if (signed == null) {
            Output.emit(mapOf("kind" to spec.kind, "event_id" to earlier?.id, "no_change" to true, "changed" to false) + all)
            return 0
        }
        return ActionSupport.sendSigned(ctx, signed, relays) { all + ("changed" to true) }
    }
}
