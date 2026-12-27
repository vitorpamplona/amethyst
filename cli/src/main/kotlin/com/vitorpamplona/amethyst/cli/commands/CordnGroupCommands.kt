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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.CordnArgException
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.cordn.appGroupRef.CordnGroupRef
import com.vitorpamplona.cordn.client.CoordinatorConfig
import com.vitorpamplona.cordn.client.CordnGroupManager
import com.vitorpamplona.cordn.client.CordnShareMetadata
import com.vitorpamplona.cordn.groups.CordnCredential
import com.vitorpamplona.cordn.groups.CordnGroupPolicy
import com.vitorpamplona.cordn.spec00Coordinator.JoinRequest
import com.vitorpamplona.cordn.spec01GroupMetadata.CordnGroupMetadata
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * `amy cordn group …`, `invite`, `request`, `welcomes`, `join` — the group
 * lifecycle over a live coordinator. What is said in one is [CordnMessageCommands].
 *
 * ## What this is for
 *
 * A second implementation is the only thing that tests a protocol, and a
 * non-interactive client is the only way to drive one from a script. These
 * verbs exist so the cordn binding can be run end to end against the
 * reference coordinator without a phone, and so an interop scenario can be a
 * shell script rather than a description of one.
 *
 * ## A fetch is explicit here, and that is a real difference
 *
 * The Android app runs `CordnSyncLoop`, which catches up and then holds a
 * live subscription. A CLI invocation is a process: it cannot hold anything.
 * So `fetch` drains what the cursor has not seen and exits, and the cursor on
 * disk is the entire continuity mechanism between runs. `spec/02.md` §7 calls
 * a cursor a delivery primitive rather than message identity — here it is
 * also the only state that makes two separate invocations one conversation.
 *
 * A consequence worth stating: nothing arrives while amy is not running. A
 * message posted between two `fetch` calls is not lost — the coordinator holds
 * the ordered stream — but it is not seen until asked for. That is the correct
 * model for a script and the wrong one for a chat app, which is why both exist.
 */
internal object CordnGroupCommands {
    suspend fun group(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "cordn group",
            tail,
            "cordn group <create|list|info|edit|remove-member|forget>",
            help = CordnCommands.USAGE,
            routes =
                mapOf(
                    "create" to { rest -> create(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "info" to { rest -> info(dataDir, rest) },
                    "edit" to { rest -> edit(dataDir, rest) },
                    "remove-member" to { rest -> removeMember(dataDir, rest) },
                    "forget" to { rest -> forget(dataDir, rest) },
                ),
        )

    /**
     * `cordn group create --name NAME`
     *
     * The `gid` is ours to choose and the coordinator never interprets it
     * (`spec/00.md` §4). A random 128-bit hex value by default; `--gid` is
     * accepted because an interop script needs to name the group it is about
     * to assert things about. It must not be derived from the MLS `group_id`,
     * which is secret — here the relationship runs the other way, which is
     * what lets a joiner read the delivery id out of the Welcome alone.
     */
    private suspend fun create(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val name = args.flag("name") ?: return Output.error("bad_args", "cordn group create needs --name")
        val about = args.flag("about") ?: ""
        val icon = args.flag("icon") ?: ""
        val imageUrl = args.flag("image") ?: ""
        val gid = args.flag("gid") ?: CordnGroupManager.newGid()
        val adminsRaw = CordnMessageCommands.commaList(args.flag("admin"))
        val invitees = CordnMessageCommands.commaList(args.flag("invite"))
        args.rejectUnknown("coordinator", "relay")
        args.rejectExtraPositionals(0)

        return CordnRun.withSession(dataDir, args) { ctx, scope ->
            // Before the group exists, so a name that does not resolve leaves nothing behind.
            val admins = adminsRaw.map { ctx.requireUserHex(it) }.distinct()
            val invited = invitees.map { ctx.requireUserHex(it) }.distinct()
            if (scope.manager.accountPubKey in invited) return@withSession Output.error("bad_args", "you are already in the group you create")
            if (gid in scope.manager.gids.value) return@withSession Output.error("exists", "there is already a group $gid here")
            val metadata =
                try {
                    // Naming any admin makes the group administered, and then the creator has to be
                    // on the list too: without it they could not invite anyone into their own group.
                    val adminPubkeys = CordnGroupMetadata.adminsForNewGroup(scope.manager.accountPubKey, admins, egalitarian = admins.isEmpty())
                    CordnGroupMetadata(name = name, description = about, adminPubkeys = adminPubkeys, icon = icon, imageUrl = imageUrl)
                } catch (e: IllegalArgumentException) {
                    return@withSession Output.error("bad_args", e.message ?: "bad group metadata")
                }

            val group = scope.manager.createGroup(gid, metadata)
            val ref = scope.manager.shareRef(gid)
            val outcomes = if (invited.isEmpty()) emptyList() else inviteOutcomes(scope, gid, invited)

            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "gid" to gid,
                    "epoch" to (scope.manager.group(gid)?.epoch ?: group.epoch),
                    "ref" to ref.encode(),
                    "name" to name,
                    // Empty is not "no admins yet": every member administers the
                    // group (spec/01.md §5.3). Once anyone is named, only they
                    // can add, remove or edit, and every client enforces it.
                    "egalitarian" to admins.isEmpty(),
                    // Nothing has been posted: creating a group is local until
                    // the first message or the first invite.
                    "posted" to outcomes.any { it["sent"] == true },
                    "invitations" to outcomes,
                ),
            )
            // The group is there either way; a person who could not be added is in `invitations`.
            if (outcomes.all { it["sent"] == true }) 0 else 1
        }
    }

    /** Every group stored here with what an inbox row shows; asks nobody, so `fetch` first for what is new. */
    private suspend fun list(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        CordnRun.read(dataDir, Args(tail)) { scope ->
            mapOf(
                "coordinator" to scope.config.pubKey,
                "groups" to
                    scope.manager.gids.value
                        .sorted()
                        .map { listRow(scope, it) },
                // Stored groups whose state does not decode: here, but not usable, and otherwise missing without a word.
                "unrestorable" to
                    scope.manager.unrestorable.value.entries
                        .sortedBy { it.key }
                        .map { mapOf("gid" to it.key, "reason" to it.value) },
            )
        }

    private suspend fun listRow(
        scope: CordnRun.CordnSessionScope,
        gid: String,
    ): Map<String, Any?> {
        val group = scope.manager.group(gid)
        val metadata = group?.let { CordnGroupMetadata.fromExtensions(it.extensions) }
        val room = CordnMessageRows.load(scope, gid)
        return mapOf(
            "gid" to gid,
            "epoch" to group?.epoch,
            "name" to metadata?.name,
            "members" to group?.let { CordnCredential.memberIdentities(it).size },
            "description" to metadata?.description,
            "you_are_admin" to group?.let { CordnGroupPolicy.isLocalAdmin(it.view()) },
            "unread" to room.room.unreadCount.value,
            "newest" to room.messages.lastOrNull()?.let { room.row(it).filterKeys { key -> key in NEWEST_FIELDS } },
        )
    }

    private val NEWEST_FIELDS = setOf("id", "cursor", "sender", "kind", "created_at", "content", "deleted")

    /** Every invitation in one Commit: one row per person, in the order given. */
    private suspend fun inviteOutcomes(
        scope: CordnRun.CordnSessionScope,
        gid: String,
        targets: List<HexKey>,
    ): List<Map<String, Any?>> {
        val result = scope.manager.inviteAll(gid, targets)
        val sent = result.invited.associateBy { it.invited }
        return result.outcomes(targets).map { outcome ->
            val failure = outcome.failure
            mapOf(
                "pubkey" to outcome.pubKey,
                "sent" to outcome.sent,
                "kp_ref" to sent[outcome.pubKey]?.keyPackageRef,
                "commit_cursor" to sent[outcome.pubKey]?.commitCursor,
                "welcome_at" to sent[outcome.pubKey]?.welcomeAt,
                // In the member list, with no Welcome to open: they have to be removed and invited again.
                "added_without_welcome" to outcome.joinedWithoutWelcome,
                "error" to failure?.let { CordnRun.failure(it)?.first ?: "runtime" },
                "message" to failure?.message,
            )
        }
    }

    /**
     * `cordn group edit [--name N] [--about A] [--icon I] [--image URL] [--add-admin PK[,PK…]]
     * [--remove-admin PK[,PK…]]` — changes the fields given and keeps the rest.
     *
     * An empty value clears a field. Admins cannot be edited down to none: that is not "no admins",
     * it hands the group to every member for good.
     */
    private suspend fun edit(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val name = args.flag("name")
        val about = args.flag("about")
        val icon = args.flag("icon")
        val image = args.flag("image")
        val addRaw = CordnMessageCommands.commaList(args.flag("add-admin"))
        val removeRaw = CordnMessageCommands.commaList(args.flag("remove-admin"))
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)
        if (listOfNotNull(name, about, icon, image).isEmpty() && addRaw.isEmpty() && removeRaw.isEmpty()) {
            return Output.error("bad_args", "cordn group edit needs one of --name/--about/--icon/--image/--add-admin/--remove-admin")
        }
        if (name != null && name.isBlank()) return Output.error("bad_args", "a group needs a name")

        return CordnRun.withSession(dataDir, args) { ctx, scope ->
            val gid = CordnRun.gid(args, scope)
            CordnRun.requireAdmin(scope, gid)
            val group = scope.manager.group(gid) ?: return@withSession Output.error("not_found", "no group $gid here")
            val add = addRaw.map { ctx.requireUserHex(it) }
            val remove = removeRaw.map { ctx.requireUserHex(it) }.toSet()
            val members = CordnCredential.memberIdentities(group)
            add.firstOrNull { it !in members }?.let { return@withSession Output.error("not_a_member", "$it is not in this group") }

            fun change(now: CordnGroupMetadata): CordnGroupMetadata {
                val admins = (now.adminPubkeys + add).distinct().filterNot { it in remove }
                if (admins.isEmpty() && now.adminPubkeys.isNotEmpty()) throw CordnArgException("a group with admins has to keep one; name another with --add-admin")
                // Naming the first admins ends the group where everyone is one, so the caller has to stay on the list.
                if (now.adminPubkeys.isEmpty() && add.isNotEmpty() && scope.manager.accountPubKey !in admins) {
                    throw CordnArgException("naming admins takes everyone else's rights away, yours included; add yourself to --add-admin too")
                }
                return now.copy(
                    name = name ?: now.name,
                    description = about ?: now.description,
                    icon = icon ?: now.icon,
                    imageUrl = image ?: now.imageUrl,
                    adminPubkeys = admins,
                )
            }

            val before = CordnGroupMetadata.fromExtensions(group.extensions) ?: CordnGroupMetadata(name = "")
            // No Commit for a change that changes nothing: it would move everyone an epoch.
            val changed = change(before) != before
            val cursor = if (changed) scope.manager.updateGroupMetadata(gid, ::change).cursor else null
            val after =
                scope.manager
                    .group(gid)
                    ?.let { CordnGroupMetadata.fromExtensions(it.extensions) }
            Output.emit(
                mapOf(
                    "gid" to gid,
                    "changed" to changed,
                    "commit_cursor" to cursor,
                    "epoch" to scope.manager.group(gid)?.epoch,
                ) + metadataFields(after),
            )
            0
        }
    }

    private fun metadataFields(metadata: CordnGroupMetadata?) =
        mapOf(
            "name" to metadata?.name,
            "about" to metadata?.description,
            "icon" to metadata?.icon?.ifEmpty { null },
            "image" to metadata?.imageUrl?.ifEmpty { null },
            "admins" to metadata?.adminPubkeys.orEmpty(),
            "egalitarian" to metadata?.adminPubkeys.orEmpty().isEmpty(),
        )

    /** `cordn group remove-member --pubkey PK --yes` — they keep what they already read, and get nothing after. */
    private suspend fun removeMember(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val target = args.requireFlag("pubkey")
        val yes = args.bool("yes")
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)
        if (!yes) return Output.error("confirm", "removing someone needs a new invitation to undo; re-run with --yes")

        return CordnRun.withSession(dataDir, args) { ctx, scope ->
            val gid = CordnRun.gid(args, scope)
            val pubKey = ctx.requireUserHex(target)
            if (pubKey == scope.manager.accountPubKey) {
                return@withSession Output.error("bad_args", "cordn has no way to leave a group: someone else has to remove you")
            }
            CordnRun.requireAdmin(scope, gid)
            val result = scope.manager.removeMember(gid, pubKey)
            Output.emit(
                mapOf(
                    "gid" to result.gid,
                    "removed" to result.removed,
                    "commit_cursor" to result.cursor,
                    "epoch" to scope.manager.group(gid)?.epoch,
                    "members" to
                        scope.manager
                            .group(gid)
                            ?.let { CordnCredential.memberIdentities(it).toList() }
                            .orEmpty(),
                ),
            )
            0
        }
    }

    private suspend fun info(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val gid = CordnRun.gid(args, scope)
            val group = scope.manager.group(gid) ?: return@withSession Output.error("not_found", "no group $gid here")
            val metadata = CordnGroupMetadata.fromExtensions(group.extensions)
            val exposure = scope.session.exposure(gid)

            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "gid" to gid,
                    "epoch" to group.epoch,
                    "members" to CordnCredential.memberIdentities(group).toList(),
                    "you_are_admin" to CordnGroupPolicy.isLocalAdmin(group.view()),
                    // Something recent did not open, so a change made from here could split the
                    // group; the library refuses one until a payload of the current epoch is read.
                    "may_be_behind" to scope.manager.mayBeBehind(gid),
                    "ref" to scope.manager.shareRef(gid).encode(),
                    // The code Staircase shares: the ref plus `?m=` with the name and icon, so the
                    // other side can show the group before it joins.
                    "share_code" to CordnShareMetadata.code(scope.manager.shareRef(gid).encode(), metadata?.name, metadata?.icon),
                    // Which members' leaves carry a valid account identity proof (component
                    // 0x8009): the ones Staircase shows as confirmed rather than "key not confirmed".
                    "confirmed" to scope.manager.confirmedMembers(gid),
                    "exposure" to
                        mapOf(
                            "content" to exposure.content.name,
                            "membership" to exposure.membership.name,
                            "messaging" to exposure.messaging.name,
                            "notes" to exposure.notes().map { it.name },
                        ),
                ) + metadataFields(metadata),
            )
            0
        }
    }

    /**
     * `cordn group forget --gid GID [--goodbye TEXT]`
     *
     * Deletes the group from this account's store, as Staircase's "Delete…" does: the goodbye,
     * when given, goes out first as a normal message, nothing is committed, and the account stays
     * a member in everyone else's tree.
     */
    private suspend fun forget(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val goodbye = args.flag("goodbye")?.takeIf { it.isNotBlank() }
        args.rejectUnknown("coordinator", "relay", "gid", "goodbye")

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val gid = CordnRun.gid(args, scope)
            scope.manager.group(gid) ?: return@withSession Output.error("not_found", "no group $gid here")
            scope.manager.forgetGroup(gid, goodbye)
            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "gid" to gid,
                    "forgotten" to true,
                    "goodbye" to goodbye,
                ),
            )
            0
        }
    }

    /**
     * `cordn invite --pubkey PK[,PK…] [--gid GID]`
     *
     * Takes their KeyPackage from the coordinator, verifies the publication
     * payload binds it to that npub, commits, and leaves a Welcome. The
     * verification is not belt-and-braces: §9/§10 require the client to check
     * even though the coordinator does, because a coordinator that skipped it
     * could hand any account's name over any account's key material and we
     * would add the wrong person.
     *
     * Several people go in one Commit, so the group moves one epoch and not one each, and one of
     * them having no KeyPackage does not stop the others: `invitations` says how each went.
     */
    suspend fun invite(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val targets = CordnMessageCommands.commaList(args.flag("pubkey"))
        val keyPackageRef = args.flag("kp-ref")
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)
        if (targets.isEmpty()) return Output.error("bad_args", "cordn invite needs --pubkey")
        if (keyPackageRef != null && targets.size > 1) return Output.error("bad_args", "--kp-ref names one person's KeyPackage; invite them on their own")

        return CordnRun.withSession(dataDir, args) { ctx, scope ->
            val gid = CordnRun.gid(args, scope)
            CordnRun.requireAdmin(scope, gid)
            val people = targets.map { ctx.requireUserHex(it) }.distinct()
            val members =
                scope.manager
                    .group(gid)
                    ?.let { CordnCredential.memberIdentities(it) }
                    .orEmpty()
            // Refused before a KeyPackage of theirs is taken for nothing.
            people.firstOrNull { it in members }?.let { return@withSession Output.error("already_member", "$it is already in this group") }

            if (people.size > 1) {
                val outcomes = inviteOutcomes(scope, gid, people)
                Output.emit(mapOf("gid" to gid, "invitations" to outcomes, "epoch" to scope.manager.group(gid)?.epoch))
                return@withSession if (outcomes.all { it["sent"] == true }) 0 else 1
            }

            val result = scope.manager.invite(gid, people.single(), keyPackageRef)
            Output.emit(
                mapOf(
                    "gid" to result.gid,
                    "invited" to result.invited,
                    // Which of their one-time packages this spent. Their
                    // client needs it to find the Welcome; nobody else can
                    // use it again.
                    "kp_ref" to result.keyPackageRef,
                    "commit_cursor" to result.commitCursor,
                    "welcome_at" to result.welcomeAt,
                    "epoch" to scope.manager.group(gid)?.epoch,
                ),
            )
            0
        }
    }

    /**
     * `cordn request --gid GID | --ref cordn1…`
     *
     * A ref goes to the coordinator it names, whichever this home knows: a `gid` means nothing to
     * any other, and asking is attributable, so the wrong one would learn it for nothing. That
     * coordinator is remembered, as the app does with a shared link, since the answer comes there.
     *
     * Asks to join. Needs a published KeyPackage, because the request names
     * the exact one the inviter should use — a request with nothing to add is
     * a request nobody can accept. The asking itself is attributable (§8.1):
     * the coordinator learns this npub wants into this group whether or not
     * anyone ever answers, and that is unavoidable rather than an oversight.
     */
    suspend fun request(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val gid = args.flag("gid")
        val ref = args.flag("ref")
        val keyPackageRef = args.flag("kp-ref")
        args.rejectUnknown("coordinator", "relay")
        args.rejectExtraPositionals(0)
        if ((gid == null) == (ref == null)) return Output.error("bad_args", "cordn request needs one of --gid and --ref cordn1…")
        val decoded =
            try {
                ref?.let { CordnGroupRef.decode(it) }
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_ref", e.message ?: "not a cordn group reference")
            }
        val target = gid ?: decoded!!.gid

        return CordnRun.withSession(dataDir, args, coordinator = { ctx -> coordinatorFor(ctx, args, decoded) }) { ctx, scope ->
            val added = ctx.cordn.coordinators().none { it.pubKey == scope.config.pubKey }
            if (added) ctx.cordn.remember(scope.config)

            // A freshly published package unless one was named: a held one may already have been
            // taken by somebody's invitation, and asking with a spent key asks to be added with
            // nothing anyone can use (CordnSession.requestToJoin).
            val using = keyPackageRef ?: scope.keyPackages.publishNew().keyPackageRef
            val at = scope.session.requestToJoin(target, using)
            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "gid" to target,
                    "kp_ref" to using,
                    "at" to at,
                    // Holding a ref lets you ask. It does not make you a member,
                    // and nothing obliges anyone to answer.
                    "member" to false,
                    "attributable" to true,
                    // Remembered by this call, so `welcomes` can look there for the answer.
                    "coordinator_added" to added,
                ),
            )
            0
        }
    }

    /** Where a request goes: `--coordinator`/`--relay` as everywhere, else the ref's own. */
    private suspend fun coordinatorFor(
        ctx: Context,
        args: Args,
        ref: CordnGroupRef?,
    ): CoordinatorConfig {
        val requested = ctx.cordn.coordinatorFlag(args)
        val named = ref?.coordinatorPubKey
        if (requested != null && named != null && requested != named) {
            throw CordnArgException("the reference belongs to coordinator $named, not $requested")
        }
        if (requested == null && ref != null) ctx.cordn.fromRef(ref)?.let { return it }
        return ctx.cordn.resolve(args)
    }

    /**
     * `cordn requests` — everyone asking to join a group we hold.
     *
     * Accepting is an Add, so in a group that names admins only they can: every
     * client refuses anyone else's Commit. In one that names none, any member can.
     */
    suspend fun requests(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "cordn requests",
            tail,
            "cordn requests <list|accept|decline>",
            help = CordnCommands.USAGE,
            routes =
                mapOf(
                    "list" to { rest -> requestList(dataDir, rest) },
                    "accept" to { rest -> answerRequest(dataDir, rest, accept = true) },
                    "decline" to { rest -> answerRequest(dataDir, rest, accept = false) },
                ),
        )

    private suspend fun requestList(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        CordnRun.read(dataDir, Args(tail)) { scope ->
            mapOf(
                "coordinator" to scope.config.pubKey,
                "requests" to scope.manager.pendingJoinRequests().map { it.toMap() },
            )
        }

    private suspend fun answerRequest(
        dataDir: DataDir,
        tail: Array<String>,
        accept: Boolean,
    ): Int {
        val args = Args(tail)
        val whoRaw = args.flag("pubkey")
        args.rejectUnknown("coordinator", "relay", "gid", "all")
        args.rejectExtraPositionals(0)

        return CordnRun.withSession(dataDir, args) { ctx, scope ->
            val who = whoRaw?.let { ctx.requireUserHex(it) }
            val pending = scope.manager.pendingJoinRequests()
            val gidFilter = args.flag("gid")
            val chosen =
                pending.filter { (who == null || it.pubKey == who) && (gidFilter == null || it.gid == gidFilter) }

            if (chosen.isEmpty()) {
                Output.emit(mapOf("answered" to emptyList<String>(), "pending" to pending.size))
                return@withSession 1
            }
            if (who == null && "all" !in args.booleans && chosen.size > 1) {
                return@withSession Output.error(
                    "bad_args",
                    "${chosen.size} requests pending; name one with --pubkey or pass --all",
                )
            }

            // All of them before the first, so a refusal does not come halfway through.
            if (accept) chosen.map { it.gid }.distinct().forEach { CordnRun.requireAdmin(scope, it) }

            // Taken, so the loop cannot hand the same request to two calls.
            val answered =
                chosen.map { req ->
                    if (accept) {
                        val result = scope.manager.acceptJoinRequest(req)
                        mapOf("pubkey" to req.pubKey, "gid" to req.gid, "welcome_at" to result.welcomeAt)
                    } else {
                        scope.manager.declineJoinRequest(req)
                        mapOf("pubkey" to req.pubKey, "gid" to req.gid, "declined" to true)
                    }
                }

            Output.emit(mapOf("accepted" to accept, "answered" to answered))
            0
        }
    }

    /**
     * `cordn welcomes` — open every pending Welcome without joining anything.
     *
     * Opening and accepting are separate acts on purpose. A Welcome is opaque
     * until processed: the `gid`, the group's name and who is already in it all
     * live inside it, so a person cannot be asked about an invitation that has
     * not been opened. Printing them without joining is that split, in a shell.
     */
    suspend fun welcomes(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        CordnRun.read(dataDir, Args(tail)) { scope ->
            val inbox = scope.manager.pendingWelcomes(scope.keyPackages::bundleFor)
            mapOf(
                "coordinator" to scope.config.pubKey,
                "pending" to
                    inbox.pending.map {
                        mapOf(
                            "gid" to it.gid,
                            "kp_ref" to it.keyPackageRef,
                            "at" to it.at,
                            "epoch" to it.epoch,
                            "name" to it.metadata?.name,
                            "members" to it.members.toList(),
                        )
                    },
                // Not errors. A Welcome for a KeyPackage this device never
                // held belongs to another device of the same account, and
                // draining it here would destroy it.
                "skipped" to inbox.skipped.map { mapOf("kp_ref" to it.keyPackageRef, "reason" to it.reason) },
            )
        }

    /** `cordn join [--gid GID | --all]` — accept a pending Welcome. */
    suspend fun join(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = acceptOrDecline(dataDir, tail, accept = true)

    /** `cordn decline [--gid GID | --all]` — refuse one, and retire it. */
    suspend fun decline(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = acceptOrDecline(dataDir, tail, accept = false)

    private suspend fun acceptOrDecline(
        dataDir: DataDir,
        tail: Array<String>,
        accept: Boolean,
    ): Int {
        val args = Args(tail)
        val gid = args.flag("gid")
        val all = "all" in args.booleans
        args.rejectUnknown("coordinator", "relay", "all")
        args.rejectExtraPositionals(0)
        if (gid != null && all) return Output.error("bad_args", "--gid and --all are different answers; pass one")

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val inbox = scope.manager.pendingWelcomes(scope.keyPackages::bundleFor)
            val chosen = inbox.pending.filter { gid == null || it.gid == gid }

            if (chosen.isEmpty()) {
                val nothing = mapOf("joined" to emptyList<String>(), "skipped" to inbox.skipped.size)
                // `joined` stays on both verbs for a script that reads it; `declined` is decline's own.
                Output.emit(if (accept) nothing else nothing + mapOf("declined" to emptyList<String>()))
                return@withSession 1
            }
            if (gid == null && !all && chosen.size > 1) {
                return@withSession Output.error(
                    "bad_args",
                    "${chosen.size} invitations pending; name one with --gid or pass --all",
                )
            }

            val done =
                chosen.map {
                    if (accept) {
                        scope.manager.accept(it)
                    } else {
                        scope.manager.decline(it)
                        it.gid
                    }
                }

            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    (if (accept) "joined" else "declined") to done,
                    "epochs" to done.associateWith { scope.manager.group(it)?.epoch },
                    "skipped" to inbox.skipped.map { mapOf("kp_ref" to it.keyPackageRef, "reason" to it.reason) },
                ),
            )
            0
        }
    }

    private fun JoinRequest.toMap() =
        mapOf(
            "gid" to gid,
            "pubkey" to pubKey,
            "kp_ref" to keyPackageRef,
            "at" to at,
        )
}
