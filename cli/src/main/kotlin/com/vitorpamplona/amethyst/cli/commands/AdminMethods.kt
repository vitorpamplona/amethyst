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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.KindInput
import com.vitorpamplona.amethyst.cli.closest
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip43RelayMembers.roles.RelayRole
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Method
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.buildJsonArray
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * The methods `amy admin` knows, each with the arguments and flags it takes: whatever else is given
 * is an error, and every value is checked before anything is signed or sent. A relay that stores what
 * it is told would otherwise keep a ban on a name that is nobody's pubkey, and answer `true`.
 */
internal object AdminMethods {
    /** What a positional argument must be. */
    enum class Kind { USER, EVENT_ID, KIND, IP, TEXT }

    class Argument(
        /** As in "ban-pubkey requires a pubkey argument". */
        val name: String,
        val kind: Kind,
        /** The key of the reply that says what was named, as the relay got it. */
        val key: String? = null,
        /** What stands in for one that is left out; without it the argument is required. */
        val default: (() -> String)? = null,
    )

    /** The checked values of one call, users already as pubkeys. */
    class Values(
        val words: List<String>,
        val reason: String? = null,
        val label: String? = null,
        val description: String? = null,
        val color: Int? = null,
        val order: Int? = null,
        val methods: List<String> = emptyList(),
    )

    class Method(
        val name: String,
        /** The RPC's own name, which `amy admin` also accepts (it is what nak calls it). */
        val wire: String,
        val arguments: List<Argument> = emptyList(),
        val flags: Set<String> = emptySet(),
        val build: (Values) -> Nip86Request,
    )

    /** A call read from the command line. [build] takes each [Kind.USER] word as the pubkey it stands for. */
    class Call(
        val name: String,
        val words: List<String>,
        val arguments: List<Argument>,
        /** Something the caller should know although the call is fine. */
        val warning: String? = null,
        private val build: (List<String>) -> Nip86Request,
    ) {
        /** The words that name people. */
        val users: List<String> get() = words.filterIndexed { i, _ -> arguments[i].kind == Kind.USER }

        fun request(pubkeys: List<HexKey>): Nip86Request {
            val next = pubkeys.iterator()
            return build(words.mapIndexed { i, word -> if (arguments[i].kind == Kind.USER) next.next() else word })
        }

        /** What the call names, for the reply: a hex pubkey or event id, or the code of a new claim. */
        fun target(pubkeys: List<HexKey>): Map<String, String> {
            val next = pubkeys.iterator()
            val target = linkedMapOf<String, String>()
            words.forEachIndexed { i, word ->
                val value = if (arguments[i].kind == Kind.USER) next.next() else word
                arguments[i].key?.let { target[it] = value }
            }
            return target
        }
    }

    private const val REASON = "reason"
    private const val LABEL = "label"
    private const val DESCRIPTION = "description"
    private const val COLOR = "color"
    private const val ORDER = "order"
    private const val METHODS = "methods"
    private const val PARAMS = "params"
    private const val CALL = "call"

    // khatru's methods, which are not in NIP-86: a relay on another stack answers that it has none of them.
    private const val STATS = "stats"
    private const val GRANT_ADMIN = "grantadmin"
    private const val REVOKE_ADMIN = "revokeadmin"
    private const val ASSIGN_METHOD = "assignmethod"
    private const val UNASSIGN_METHOD = "unassignmethod"

    private val pubkey = Argument("pubkey", Kind.USER, key = "pubkey")
    private val eventId = Argument("event-id", Kind.EVENT_ID, key = "event_id")
    private val role = Argument("role-id", Kind.TEXT)
    private val claim = Argument("claim", Kind.TEXT)

    /** As long as the code the app offers for a new invite. */
    private const val CLAIM_LENGTH = 12
    private val newClaim = Argument("claim", Kind.TEXT, key = "claim") { RandomInstance.randomChars(CLAIM_LENGTH) }
    private val kind = Argument("kind", Kind.KIND)
    private val ip = Argument("ip", Kind.IP)
    private val methodName = Argument("method", Kind.TEXT)
    private val roleFlags = setOf(LABEL, DESCRIPTION, COLOR, ORDER)
    private val why = setOf(REASON)

    val all: List<Method> =
        listOf(
            Method("supported-methods", Nip86Method.SUPPORTED_METHODS) { Nip86Request.supportedMethods() },
            Method("ban-pubkey", Nip86Method.BAN_PUBKEY, listOf(pubkey), why) { Nip86Request.banPubkey(it.words[0], it.reason) },
            Method("unban-pubkey", Nip86Method.UNBAN_PUBKEY, listOf(pubkey), why) { Nip86Request.unbanPubkey(it.words[0], it.reason) },
            Method("list-banned-pubkeys", Nip86Method.LIST_BANNED_PUBKEYS) { Nip86Request.listBannedPubkeys() },
            Method("allow-pubkey", Nip86Method.ALLOW_PUBKEY, listOf(pubkey), why) { Nip86Request.allowPubkey(it.words[0], it.reason) },
            Method("unallow-pubkey", Nip86Method.UNALLOW_PUBKEY, listOf(pubkey), why) { Nip86Request.unallowPubkey(it.words[0], it.reason) },
            Method("list-allowed-pubkeys", Nip86Method.LIST_ALLOWED_PUBKEYS) { Nip86Request.listAllowedPubkeys() },
            Method("ban-event", Nip86Method.BAN_EVENT, listOf(eventId), why) { Nip86Request.banEvent(it.words[0], it.reason) },
            Method("unban-event", Nip86Method.UNBAN_EVENT, listOf(eventId), why) { Nip86Request.unbanEvent(it.words[0], it.reason) },
            Method("list-banned-events", Nip86Method.LIST_BANNED_EVENTS) { Nip86Request.listBannedEvents() },
            Method("allow-event", Nip86Method.ALLOW_EVENT, listOf(eventId), why) { Nip86Request.allowEvent(it.words[0], it.reason) },
            Method("unallow-event", Nip86Method.UNALLOW_EVENT, listOf(eventId), why) { Nip86Request.unallowEvent(it.words[0], it.reason) },
            Method("list-allowed-events", Nip86Method.LIST_ALLOWED_EVENTS) { Nip86Request.listAllowedEvents() },
            Method("list-needing-moderation", Nip86Method.LIST_EVENTS_NEEDING_MODERATION) { Nip86Request.listEventsNeedingModeration() },
            // khatru refuses a role without an order, and a new role has none to lose.
            Method("create-role", Nip86Method.CREATE_ROLE, listOf(role), roleFlags) { Nip86Request.createRole(it.words[0], it.label, it.description, it.color, it.order ?: 0) },
            Method("edit-role", Nip86Method.EDIT_ROLE, listOf(role), roleFlags) { Nip86Request.editRole(it.words[0], it.label, it.description, it.color, it.order) },
            Method("delete-role", Nip86Method.DELETE_ROLE, listOf(role)) { Nip86Request.deleteRole(it.words[0]) },
            Method("assign-role", Nip86Method.ASSIGN_ROLE, listOf(pubkey, role)) { Nip86Request.assignRole(it.words[0], it.words[1]) },
            Method("unassign-role", Nip86Method.UNASSIGN_ROLE, listOf(pubkey, role)) { Nip86Request.unassignRole(it.words[0], it.words[1]) },
            Method("list-claims", Nip86Method.LIST_CLAIMS) { Nip86Request.listClaims() },
            Method("create-claim", Nip86Method.CREATE_CLAIM, listOf(newClaim)) { Nip86Request.createClaim(it.words[0]) },
            Method("delete-claim", Nip86Method.DELETE_CLAIM, listOf(claim)) { Nip86Request.deleteClaim(it.words[0]) },
            Method("change-name", Nip86Method.CHANGE_RELAY_NAME, listOf(Argument("name", Kind.TEXT))) { Nip86Request.changeRelayName(it.words[0]) },
            Method("change-description", Nip86Method.CHANGE_RELAY_DESCRIPTION, listOf(Argument("description", Kind.TEXT))) { Nip86Request.changeRelayDescription(it.words[0]) },
            Method("change-icon", Nip86Method.CHANGE_RELAY_ICON, listOf(Argument("icon-url", Kind.TEXT))) { Nip86Request.changeRelayIcon(it.words[0]) },
            Method("allow-kind", Nip86Method.ALLOW_KIND, listOf(kind)) { Nip86Request.allowKind(it.words[0].toInt()) },
            Method("disallow-kind", Nip86Method.DISALLOW_KIND, listOf(kind)) { Nip86Request.disallowKind(it.words[0].toInt()) },
            Method("list-allowed-kinds", Nip86Method.LIST_ALLOWED_KINDS) { Nip86Request.listAllowedKinds() },
            Method("list-disallowed-kinds", Nip86Method.LIST_DISALLOWED_KINDS) { Nip86Request.listDisallowedKinds() },
            Method("block-ip", Nip86Method.BLOCK_IP, listOf(ip), why) { Nip86Request.blockIp(it.words[0], it.reason) },
            Method("unblock-ip", Nip86Method.UNBLOCK_IP, listOf(ip), why) { unblockIp(it.words[0], it.reason) },
            Method("list-blocked-ips", Nip86Method.LIST_BLOCKED_IPS) { Nip86Request.listBlockedIps() },
            Method(STATS, STATS) { Nip86Request(STATS) },
            Method("grant-admin", GRANT_ADMIN, listOf(pubkey), setOf(METHODS)) { adminRights(GRANT_ADMIN, it) },
            Method("revoke-admin", REVOKE_ADMIN, listOf(pubkey), setOf(METHODS)) { adminRights(REVOKE_ADMIN, it) },
            Method("assign-method", ASSIGN_METHOD, listOf(pubkey, methodName)) { Nip86Request(ASSIGN_METHOD, strings(it.words)) },
            Method("unassign-method", UNASSIGN_METHOD, listOf(pubkey, methodName)) { Nip86Request(UNASSIGN_METHOD, strings(it.words)) },
        )

    private val byName: Map<String, Method> = all.associateBy { it.name } + all.associateBy { it.wire }

    /** Reads the call that starts at positional [from] of [args], then rejects whatever it does not take. */
    fun read(
        args: Args,
        from: Int,
    ): Call {
        val name = args.positionalOrNull(from) ?: throw BadArgs("missing method; e.g. supported-methods")
        if (name == CALL) return readRaw(args, from + 1)
        val method = byName[name] ?: throw unknown(name)
        val words = method.arguments.mapIndexed { i, argument -> checked(argument, args.positionalOrNull(from + 1 + i) ?: argument.default?.invoke() ?: throw BadArgs("$name requires a ${argument.name} argument")) }

        fun <T> ifTaken(
            flag: String,
            read: () -> T?,
        ): T? = if (flag in method.flags) read() else null

        val reason = ifTaken(REASON) { args.flag(REASON) }
        val label = ifTaken(LABEL) { args.flag(LABEL) }
        val description = ifTaken(DESCRIPTION) { args.flag(DESCRIPTION) }
        val color = ifTaken(COLOR) { args.intFlagOrNull(COLOR) }
        if (color != null && !RelayRole.isValidHue(color)) throw BadArgs("--color must be a hue between 0 and 360")
        val order = ifTaken(ORDER) { args.intFlagOrNull(ORDER) }
        val methods = ifTaken(METHODS) { args.listFlag(METHODS) }.orEmpty()
        args.rejectUnknown()
        if (METHODS in method.flags && methods.isEmpty()) throw BadArgs("$name requires --methods A,B")

        val cleared = if (method.wire == Nip86Method.EDIT_ROLE) mapOf(LABEL to label, DESCRIPTION to description, COLOR to color, ORDER to order).filterValues { it == null }.keys else emptySet()
        val warning = if (cleared.isEmpty()) null else "edit-role replaces the whole role: ${cleared.joinToString(", ")} was not given, so the relay clears it"
        return Call(method.name, words, method.arguments, warning) { resolved -> method.build(Values(resolved, reason, label, description, color, order, methods)) }
    }

    private fun readRaw(
        args: Args,
        from: Int,
    ): Call {
        val name = args.positionalOrNull(from) ?: throw BadArgs("$CALL requires a method argument")
        val params = args.flag(PARAMS)?.let { CliJson.parseOrNull(it) as? JsonArray ?: throw BadArgs("--$PARAMS expects a JSON array") }
        args.rejectUnknown()
        return Call(name, emptyList(), emptyList()) { Nip86Request(name, params ?: JsonArray(emptyList())) }
    }

    private fun unknown(name: String): BadArgs {
        // The second of two relays lands where the method belongs.
        val relay = RawEventSupport.relayArgument(name)
        if (relay != null) return BadArgs("$name is a relay, not a method: several relays are one comma-separated argument (admin wss://a,wss://b METHOD)")
        return BadArgs("unknown method: $name", closest(name, byName.keys + CALL))
    }

    /** [raw] in the form the relay gets it. A person's name is left for later: it may take a lookup. */
    private fun checked(
        argument: Argument,
        raw: String,
    ): String =
        when (argument.kind) {
            Kind.USER -> raw
            Kind.TEXT -> raw
            Kind.EVENT_ID -> RawEventSupport.eventIdOrNull(raw) ?: throw BadArgs("not an event id (64 hex characters, note or nevent): ${shortened(raw)}")
            Kind.KIND -> KindInput.numberOrNull(raw)?.toString() ?: throw BadArgs("kind must be a number from 0 to 65535, got '${shortened(raw)}'")
            Kind.IP -> ipOrNull(raw) ?: throw BadArgs("not an IP address: ${shortened(raw)}")
        }

    private fun shortened(word: String) = if (word.length > MAX_SHOWN) "${word.take(8)}…" else word

    private const val MAX_SHOWN = 40
    private val IPV4 = Regex("^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.|$)){4}")
    private val IPV6_CHARACTERS = Regex("^[0-9a-fA-F:.]*:[0-9a-fA-F:.]*$")

    /** [raw] when it is an IPv4 or IPv6 address. Never a name: asking DNS would block whatever it says today. */
    internal fun ipOrNull(raw: String): String? {
        val text = raw.trim()
        if (IPV4.matches(text) && !text.endsWith(".")) return text
        if (!IPV6_CHARACTERS.matches(text)) return null
        return try {
            // With a colon in it Java parses the address and never resolves it.
            val _ = InetAddress.getByName("[$text]")
            text
        } catch (_: UnknownHostException) {
            null
        }
    }

    /** quartz 2.41.0's `unblockIp` takes no reason, though relays do. */
    private fun unblockIp(
        ip: String,
        reason: String?,
    ) = if (reason == null) Nip86Request.unblockIp(ip) else Nip86Request(Nip86Method.UNBLOCK_IP, strings(listOf(ip, reason)))

    private fun strings(values: List<String>) = JsonArray(values.map { JsonPrimitive(it) })

    private fun adminRights(
        method: String,
        values: Values,
    ) = Nip86Request(
        method,
        buildJsonArray {
            add(values.words[0])
            addJsonArray { values.methods.forEach { add(it) } }
        },
    )
}
