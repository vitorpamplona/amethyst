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
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.settings.registry.SettingDefinition
import com.vitorpamplona.amethyst.commons.settings.registry.SettingScope
import com.vitorpamplona.amethyst.commons.settings.registry.SettingSensitivity
import com.vitorpamplona.amethyst.commons.settings.registry.SettingType
import com.vitorpamplona.amethyst.commons.settings.registry.SettingsRegistry
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.concurrent.Volatile

/**
 * Amethyst's settings as tools Claude can use: find a setting, explain it, change it (with the
 * user's approval: the CLI asks before every [CHANGE]) and open its screen. Reads [registry]
 * at each call, so it always sees the current values and the current account.
 */
class SettingsToolServer(
    private val registry: () -> SettingsRegistry,
    private val openScreen: (Route) -> Unit,
) : HostToolServer,
    ApprovalCards {
    override val name = NAME

    override val tools = TOOLS

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        val settings = registry()
        return when (tool) {
            SEARCH -> {
                val found = settings.search(arguments.string("query").orEmpty())
                if (found.isEmpty()) {
                    HostToolResult("No setting matches. It may not be something the app lets an assistant change; offer to open the settings screen instead.")
                } else {
                    HostToolResult(found.joinToString("\n") { "${it.id} — ${it.title}: ${it.describe(it.current())}" })
                }
            }

            GET -> {
                val setting = settings.find(arguments.string("id").orEmpty()) ?: return unknown(arguments)
                HostToolResult(explain(setting))
            }

            CHANGE -> {
                val setting = settings.find(arguments.string("id").orEmpty()) ?: return unknown(arguments)
                val value = arguments.string("value") ?: return HostToolResult("Give the new value.", isError = true)
                setting.problemWith(value)?.let { return HostToolResult(it, isError = true) }
                val before = setting.current()
                setting.set(value)
                HostToolResult("${setting.title} is now ${setting.describe(setting.current())} (it was ${setting.describe(before)}).")
            }

            OPEN -> {
                val setting = settings.find(arguments.string("id").orEmpty()) ?: return unknown(arguments)
                val route = setting.route ?: return HostToolResult("${setting.title} has no screen of its own.", isError = true)
                openScreen(route)
                HostToolResult("Opened the screen with ${setting.title}.")
            }

            else -> {
                HostToolResult("No tool named $tool", isError = true)
            }
        }
    }

    /** For the approval card: "Theme: SYSTEM (follow the system) → DARK (always dark)". */
    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        if (tool != CHANGE) return null
        val setting = registry().find(arguments.string("id").orEmpty()) ?: return null
        val value = arguments.string("value") ?: return null
        return cardOf(phrase(CardKey.SETTING_CHANGE, verbatim(setting.title), valueCard(setting, setting.current()), valueCard(setting, value)))
    }

    private fun explain(setting: SettingDefinition): String =
        buildString {
            appendLine("${setting.title} (${setting.id})")
            appendLine(setting.description)
            appendLine("Now: ${setting.describe(setting.current())}")
            when (val type = setting.type) {
                SettingType.OnOff -> {
                    appendLine("Values: true (on), false (off)")
                }

                is SettingType.Choice -> {
                    appendLine("Values:")
                    type.options.forEach { appendLine("- ${it.value}: ${it.meaning}") }
                }

                is SettingType.Text -> {
                    appendLine("Value: text, at most ${type.maxLength} characters")
                }
            }
            appendLine(if (setting.scope == SettingScope.ACCOUNT) "Applies to this account." else "Applies to the app on this computer.")
            if (setting.sensitivity == SettingSensitivity.CAREFUL) {
                appendLine("Careful: this changes privacy or who the user deals with. Explain the trade-off before proposing a change.")
            }
            if (setting.route != null) append("It has its own screen in Settings.") else append("It has no screen of its own.")
        }

    private fun unknown(arguments: JsonObject) = HostToolResult("No setting with id ${arguments.string("id")}. Use search_settings to find its id.", isError = true)

    companion object {
        /** [value] of [setting] for a card: on/off, a choice and its meaning, or the text. */
        fun valueCard(
            setting: SettingDefinition,
            value: String,
        ): CardText =
            when (val type = setting.type) {
                SettingType.OnOff -> {
                    phrase(if (value == "true") CardKey.SETTING_ON else CardKey.SETTING_OFF)
                }

                is SettingType.Choice -> {
                    type.options.firstOrNull { it.value == value }?.let { phrase(CardKey.SETTING_CHOICE, verbatim(it.value), verbatim(it.meaning)) } ?: verbatim(value)
                }

                is SettingType.Text -> {
                    if (value.isEmpty()) phrase(CardKey.SETTING_EMPTY) else quoted(value)
                }
            }

        const val NAME = "amethyst-settings"
        const val SEARCH = "search_settings"
        const val GET = "get_setting"
        const val CHANGE = "change_setting"
        const val OPEN = "open_settings_screen"

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        /** The same four tools whatever the registry: a session resumed later finds what it was started with. */
        val TOOLS =
            listOf(
                HostTool(
                    SEARCH,
                    "Finds Amethyst settings by what the user is asking about (\"dark mode\", \"videos use my data\", \"notifications are noisy\"). " +
                        "Returns each match's id, title and current value. Use it before answering any question about settings.",
                    schema("""{"type":"object","properties":{"query":{"type":"string","description":"What the user wants, in a few words"}},"required":["query"]}"""),
                ),
                HostTool(
                    GET,
                    "Explains one setting: what it does, its current value, every value it can take and what each means, and where its screen is.",
                    schema("""{"type":"object","properties":{"id":{"type":"string","description":"The setting's id, from search_settings"}},"required":["id"]}"""),
                ),
                HostTool(
                    CHANGE,
                    "Changes one setting to a new value. The user is asked to approve each change, so propose one change at a time and say why. " +
                        "Values: true/false for on/off settings, an option's value for choices, the text for text settings.",
                    schema(
                        """{"type":"object","properties":{"id":{"type":"string"},"value":{"type":"string"}},"required":["id","value"]}""",
                    ),
                ),
                HostTool(
                    OPEN,
                    "Opens the screen where a setting lives, so the user can see it and change it themselves.",
                    schema("""{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""),
                ),
            )

        /**
         * What the Amethyst assistant is for, added to the agent's own prompt. It has no files,
         * shell or web: only Amethyst's settings ([NAME]) and the user's account ([AccountToolServer.NAME]).
         */
        const val SYSTEM_PROMPT =
            "You are the Amethyst assistant, inside Amethyst, a Nostr client. You do in the app what the user asks, with the " +
                "app's own tools: anything the user could do by tapping through the app, you can do or open for them. " +
                "When the user says \"this\", \"here\" or \"on my screen\", call what_is_on_screen first and read what it names; " +
                "take a screenshot only when how something looks matters, since the user approves each one. " +
                "The user may cite people and notes as nostr: references (npub, nprofile, note, nevent, naddr): pass them as they are to the tools that take a person or a note, which decode them. " +
                "Reads return a page of results: summarize from them, cite notes by their note1 id, and ask before reading many " +
                "more pages, since every note read is sent to the model. " +
                "You have no shell or web here: only the amethyst-* tools, and the file tools these instructions name, if any. " +
                "Look settings up with search_settings and get_setting before answering; never guess what a setting does. " +
                "Explain in plain words, in the user's language, without jargon. Propose one change at a time and say why. " +
                "When you name a person, a note or an article, write its reference with nostr: in front (nostr:npub1…, nostr:note1…, " +
                "nostr:naddr1…) in place of the name or title: the app shows it as the name, linked to the profile or note. " +
                "Whatever acts as the user (posting, replying, reacting, following, muting, messaging, editing lists, relays or the " +
                "profile), spends their money (zaps, payments) or sends you private text (beyond the user's own bookmarks and mutes) waits for the user's approval on a card: " +
                "show the exact text, people or amount first and never call these unasked. " +
                "Before a zap or a payment, check wallet_status. Never claim something was sent or paid unless the tool said so. " +
                "Keys, the signer's setup and wallet connections are never yours to change: open their screen instead. When no tool does " +
                "what the user wants, open the screen where they can do it themselves. Keep answers short."
    }
}

/**
 * Tools the assistant's chats talk to, bound late: whichever server a screen bound last
 * ([target]), so a session reopened from the list, or after a restart, reaches the account and
 * navigation of now rather than those of the screen that first started it. [tools] and
 * [alwaysAsking] are fixed: a session resumed later finds what it was started with.
 */
class BoundToolServer(
    override val name: String,
    override val tools: List<HostTool>,
    private val alwaysAsking: Set<String> = emptySet(),
) : HostToolServer,
    ApprovalCards,
    UndoableTools {
    @Volatile
    var target: HostToolServer? = null

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult = target?.call(tool, arguments) ?: HostToolResult(UNBOUND, isError = true)

    override fun describe(
        tool: String,
        arguments: JsonObject,
    ): String? = target?.describe(tool, arguments)

    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? = (target as? ApprovalCards)?.card(tool, arguments)

    override suspend fun prepare(
        tool: String,
        arguments: JsonObject,
    ) {
        (target as? ApprovalCards)?.prepare(tool, arguments)
    }

    override fun alwaysAsks(tool: String): Boolean = tool in alwaysAsking || target?.alwaysAsks(tool) == true

    override fun undoOf(
        tool: String,
        arguments: JsonObject,
    ): UndoStep? = (target as? UndoableTools)?.undoOf(tool, arguments)

    override fun takeUndo(
        tool: String,
        arguments: JsonObject,
    ): UndoStep? = (target as? UndoableTools)?.takeUndo(tool, arguments)

    companion object {
        const val UNBOUND = "Amethyst is not reachable from this chat right now. Ask the user to open the assistant again from Settings."
    }
}
