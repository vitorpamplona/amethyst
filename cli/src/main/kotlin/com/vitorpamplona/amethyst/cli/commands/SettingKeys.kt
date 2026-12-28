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

import com.vitorpamplona.amethyst.cli.AmyLocalSettings
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.HomeFeedType
import com.vitorpamplona.amethyst.commons.model.MAX_TOO_FAST_REPLY_SECONDS
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.concord.ConcordViewMode
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerType
import com.vitorpamplona.amethyst.commons.model.mediaServers.recommendedServer
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupViewMode
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.amethyst.commons.service.pow.PoWCategory
import com.vitorpamplona.amethyst.commons.service.pow.PoWPolicy
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.utils.Rfc3986
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow

/** The keys of `amy settings`: how each reads and changes the [Account]'s settings. */
internal object SettingKeys {
    private const val ON = "on"
    private const val OFF = "off"
    private const val SHOW = "show"
    private const val HIDE = "hide"
    private const val WARN = "warn"
    private const val NONE = "none"
    private const val ALL_OF_THEM = "all"
    const val MAX_HASHTAGS = 100
    private const val MAX_REPORT_THRESHOLD = 100

    class Key(
        val name: String,
        val synced: Boolean,
        val values: List<String>,
        val read: (Context, Account) -> String,
        /** Applies [value]; false when it was already set. */
        val write: (Context, Account, String) -> Boolean,
        /** Whether [value] is one this key takes; [values] by default. */
        val accepts: (String) -> Boolean = { it in values },
        /** False for free text and urls, whose letter case is the user's. */
        val lowercase: Boolean = true,
    )

    private fun allKeys(): List<Key> =
        listOf(
            Key(
                name = "client-tag",
                synced = true,
                values = listOf(ON, OFF),
                read = { _, a -> if (a.settings.syncedSettings.security.addClientTag.value) ON else OFF },
                write = { _, a, v ->
                    a.settings.syncedSettings.security
                        .updateAddClientTag(v == ON)
                },
            ),
            Key(
                name = "relay-auth-policy",
                synced = true,
                values = RelayAuthPolicy.entries.map { it.name.lowercase() },
                read = { _, a ->
                    a.settings.defaultRelayAuthPolicy.value.name
                        .lowercase()
                },
                // Not changeDefaultRelayAuthPolicy: that also queues the app's debounced publish, and
                // this verb publishes the blob itself before the run ends.
                write = { _, a, v ->
                    val policy = RelayAuthPolicy.valueOf(v.uppercase())
                    (a.settings.defaultRelayAuthPolicy.value != policy).also { if (it) a.settings.defaultRelayAuthPolicy.tryEmit(policy) }
                },
            ),
            Key(
                name = "nip17",
                synced = true,
                values = listOf(ON, OFF),
                read = { _, a -> if (ChatFeedType.NIP17 in a.settings.enabledChatFeeds.value) ON else OFF },
                // Not setChatFeedEnabled: that queues the app's debounced publish, and this verb publishes itself.
                write = { _, a, v ->
                    val now = a.settings.enabledChatFeeds.value
                    val next = if (v == ON) now + ChatFeedType.NIP17 else now - ChatFeedType.NIP17
                    (next != now).also { if (it) a.settings.enabledChatFeeds.tryEmit(next) }
                },
            ),
            Key(
                name = "pow-difficulty",
                synced = true,
                values = listOf("0..${PoWPolicy.MAX_DIFFICULTY}"),
                read = { _, a ->
                    a.settings.syncedSettings.proofOfWork.difficulty.value
                        .toString()
                },
                write = { _, a, v ->
                    a.settings.syncedSettings.proofOfWork
                        .updateDifficulty(v.toInt())
                },
                accepts = { v -> v.toIntOrNull()?.let { it in 0..PoWPolicy.MAX_DIFFICULTY } == true },
            ),
            Key(
                name = "pow-categories",
                synced = true,
                values = listOf(PoWCategory.entries.joinToString(",") { it.id }, "none"),
                read = { _, a ->
                    PoWCategory.entries
                        .filter { it in a.settings.syncedSettings.proofOfWork.enabledCategories.value }
                        .joinToString(",") { it.id }
                        .ifEmpty { "none" }
                },
                write = { _, a, v ->
                    val wanted = if (v == "none") emptySet() else PoWCategory.fromIds(v.split(',').map { it.trim() })
                    val prefs = a.settings.syncedSettings.proofOfWork
                    (prefs.enabledCategories.value != wanted).also { if (it) prefs.enabledCategories.tryEmit(wanted) }
                },
                accepts = { v ->
                    v == "none" || v.split(',').map { it.trim() }.let { ids -> ids.isNotEmpty() && ids.all { id -> PoWCategory.entries.any { it.id == id } } }
                },
            ),
            Key(
                name = "max-hashtags",
                synced = true,
                values = listOf("0..$MAX_HASHTAGS"),
                read = { _, a ->
                    a.settings.syncedSettings.security.maxHashtagLimit.value
                        .toString()
                },
                write = { _, a, v ->
                    a.settings.syncedSettings.security
                        .updateMaxHashtagLimit(v.toInt())
                },
                accepts = { v -> v.toIntOrNull()?.let { it in 0..MAX_HASHTAGS } == true },
            ),
            onOff("warn-reports", { it.settings.syncedSettings.security.warnAboutPostsWithReports }),
            onOff("filter-spam", { it.settings.syncedSettings.security.filterSpamFromStrangers }),
            onOff("hide-community-violations", { it.settings.hideCommunityRulesViolations }),
            onOff("relay-auth-trust-my-relays", { it.settings.relayAuthTrustMyRelaysAndVenues }),
            onOff("relay-auth-trust-read-follows", { it.settings.relayAuthTrustReadFollows }),
            onOff("relay-auth-trust-message-follows", { it.settings.relayAuthTrustMessageFollows }),
            onOff("relay-auth-trust-message-strangers", { it.settings.relayAuthTrustMessageStrangers }),
            onOff("upload-mirror", { it.settings.mirrorUploadsToAllServers }),
            onOff("upload-optimize", { it.settings.optimizeMediaOnUpload }),
            onOff("calls", { it.settings.callsEnabled }),
            onOff("captions", { it.settings.syncedSettings.videoPlayer.captionsEnabled }),
            Key(
                name = "upload-strip-location",
                synced = true,
                values = listOf(ON, OFF),
                read = { _, a -> if (a.settings.stripLocationOnUpload) ON else OFF },
                write = { _, a, v -> (a.settings.stripLocationOnUpload != (v == ON)).also { if (it) a.settings.stripLocationOnUpload = v == ON } },
            ),
            Key(
                name = "upload-server",
                synced = true,
                values = listOf("an https:// url of a Blossom server"),
                read = { _, a -> a.settings.defaultFileServer.baseUrl },
                write = { _, a, v ->
                    val host = Rfc3986.host(v)
                    val server = recommendedServer(host)?.takeIf { it.baseUrl.trimEnd('/') == v.trimEnd('/') } ?: ServerName(host, v, ServerType.Blossom)
                    (a.settings.defaultFileServer != server).also { if (it) a.settings.defaultFileServer = server }
                },
                accepts = { v -> (v.startsWith("https://") || v.startsWith("http://")) && v.substringAfter("://").trimEnd('/').isNotEmpty() && v.none { it.isWhitespace() } },
                lowercase = false,
            ),
            number("report-threshold", 1..MAX_REPORT_THRESHOLD, { it.settings.syncedSettings.security.reportWarningThreshold }),
            number("hide-fast-replies", 0..MAX_TOO_FAST_REPLY_SECONDS, { it.settings.syncedSettings.security.hideRepliesFasterThanSeconds }),
            number("min-trust-score", 0..100, { it.settings.syncedSettings.security.minTrustScore }),
            Key(
                name = "sensitive-content",
                synced = true,
                values = listOf(SHOW, HIDE, WARN),
                read = { _, a ->
                    when (a.settings.syncedSettings.security.showSensitiveContent.value) {
                        true -> SHOW
                        false -> HIDE
                        null -> WARN
                    }
                },
                write = { _, a, v ->
                    a.settings.syncedSettings.security.updateShowSensitiveContent(
                        when (v) {
                            SHOW -> true
                            HIDE -> false
                            else -> null
                        },
                    )
                },
            ),
            oneOf("zap-type", ZapReceiptEvent.ZapType.entries, { it.settings.syncedSettings.zaps.defaultZapType }),
            oneOf("relay-group-view", RelayGroupViewMode.entries, { it.settings.relayGroupViewMode }),
            oneOf("concord-view", ConcordViewMode.entries, { it.settings.concordViewMode }),
            Key(
                name = "zap-amounts",
                synced = true,
                values = listOf("SATS,SATS…"),
                read = { _, a ->
                    a.settings.syncedSettings.zaps.zapAmountChoices.value
                        .joinToString(",")
                },
                write = { _, a, v ->
                    a.settings.syncedSettings.zaps.zapAmountChoices
                        .change(items(v).map { it.toLong() }.distinct().toImmutableList())
                },
                accepts = { v -> items(v).let { all -> all.isNotEmpty() && all.all { (it.toLongOrNull() ?: 0L) > 0L } } },
            ),
            Key(
                name = "reactions",
                synced = true,
                values = listOf("+,🤙,:custom:https://…"),
                read = { _, a ->
                    a.settings.syncedSettings.reactions.reactionChoices.value
                        .joinToString(",")
                },
                write = { _, a, v ->
                    a.settings.syncedSettings.reactions.reactionChoices
                        .change(items(v).distinct().toImmutableList())
                },
                accepts = { v -> items(v).isNotEmpty() },
                lowercase = false,
            ),
            Key(
                name = "signature",
                synced = true,
                values = listOf("any text, or \"\" for none"),
                read = { _, a ->
                    a.settings.composeSignature.value
                        .orEmpty()
                },
                write = { _, a, v -> a.settings.composeSignature.change(v) },
                accepts = { true },
                lowercase = false,
            ),
            Key(
                name = "translate-to",
                synced = true,
                values = listOf("a language code (en, pt)"),
                read = { _, a -> a.settings.syncedSettings.languages.translateTo.value },
                write = { _, a, v ->
                    a.settings.syncedSettings.languages.translateTo
                        .change(v)
                },
                accepts = ::isLanguage,
            ),
            Key(
                name = "dont-translate",
                synced = true,
                values = listOf("CODE,CODE…", NONE),
                read = { _, a ->
                    a.settings.syncedSettings.languages.dontTranslateFrom.value
                        .sorted()
                        .joinToString(",")
                        .ifEmpty { NONE }
                },
                write = { _, a, v ->
                    a.settings.syncedSettings.languages.dontTranslateFrom
                        .change(if (v == NONE) emptySet() else items(v).toSet())
                },
                accepts = { v -> v == NONE || items(v).let { all -> all.isNotEmpty() && all.all(::isLanguage) } },
            ),
            codes("chat-feeds", ChatFeedType.entries, { it.code }, { it.settings.enabledChatFeeds }),
            codes("home-tabs", HomeFeedType.entries, { it.code }, { it.settings.enabledHomeFeedTypes }),
            Key(
                name = AmyLocalSettings.RELAY_AUTH_ASK,
                synced = false,
                values = listOf(AmyLocalSettings.ALLOW, AmyLocalSettings.DENY),
                read = { c, _ -> AmyLocalSettings(c.dataDir).relayAuthAsk },
                write = { c, _, v ->
                    val local = AmyLocalSettings(c.dataDir)
                    (local.relayAuthAsk != v).also { if (it) local.set(AmyLocalSettings.RELAY_AUTH_ASK, v) }
                },
            ),
        )

    val ALL: List<Key> = allKeys()

    fun named(name: String): Key? = ALL.firstOrNull { it.name == name }

    // The setters below write the account's own flows, never `AccountSettings.change*`: those also
    // queue the app's debounced publish, and `settings set` publishes the blob itself before the run ends.

    private fun <T> MutableStateFlow<T>.change(next: T): Boolean = (value != next).also { if (it) value = next }

    private fun items(csv: String): List<String> = csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun isLanguage(code: String) = code.length in 2..8 && code.all { it.isLetter() || it == '-' }

    private fun onOff(
        name: String,
        flow: (Account) -> MutableStateFlow<Boolean>,
    ) = Key(
        name = name,
        synced = true,
        values = listOf(ON, OFF),
        read = { _, a -> if (flow(a).value) ON else OFF },
        write = { _, a, v -> flow(a).change(v == ON) },
    )

    private fun number(
        name: String,
        range: IntRange,
        flow: (Account) -> MutableStateFlow<Int>,
    ) = Key(
        name = name,
        synced = true,
        values = listOf("${range.first}..${range.last}"),
        read = { _, a -> flow(a).value.toString() },
        write = { _, a, v -> flow(a).change(v.toInt()) },
        accepts = { v -> v.toIntOrNull()?.let { it in range } == true },
    )

    private fun <E : Enum<E>> oneOf(
        name: String,
        entries: List<E>,
        flow: (Account) -> MutableStateFlow<E>,
    ) = Key(
        name = name,
        synced = true,
        values = entries.map { it.name.lowercase() },
        read = { _, a -> flow(a).value.name.lowercase() },
        write = { _, a, v -> flow(a).change(entries.first { it.name.lowercase() == v }) },
    )

    /** A set of [entries], each known by its [code]: `CODE,CODE…`, `all` or `none`. */
    private fun <E> codes(
        name: String,
        entries: List<E>,
        code: (E) -> String,
        flow: (Account) -> MutableStateFlow<Set<E>>,
    ) = Key(
        name = name,
        synced = true,
        values = listOf(entries.joinToString(",") { code(it) }, ALL_OF_THEM, NONE),
        read = { _, a ->
            entries
                .filter { it in flow(a).value }
                .joinToString(",") { code(it) }
                .ifEmpty { NONE }
        },
        write = { _, a, v ->
            flow(a).change(
                when (v) {
                    NONE -> emptySet()
                    ALL_OF_THEM -> entries.toSet()
                    else -> items(v).toSet().let { wanted -> entries.filterTo(LinkedHashSet()) { code(it) in wanted } }
                },
            )
        },
        accepts = { v -> v == NONE || v == ALL_OF_THEM || items(v).let { all -> all.isNotEmpty() && all.all { id -> entries.any { code(it) == id } } } },
    )
}
