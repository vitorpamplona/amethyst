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
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeFor
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeToMessage
import com.vitorpamplona.amethyst.commons.model.navigation.uri.uriToRoute
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Moves the user around the app: any screen Amethyst has, by the same names [ScreenToolServer]'s
 * what_is_on_screen reports, and shortcuts for the common ones (a note, a person, a link, a
 * composer filled in for the user to finish). It only opens screens: whatever the user then does
 * there, they do themselves, so these tools run without asking.
 */
class NavigationToolServer(
    private val accountViewModel: BaseAccountViewModel,
    private val openScreen: (Route) -> Unit,
    private val goBack: suspend () -> Unit,
) : HostToolServer {
    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountViewModel.account

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult =
        when (tool) {
            LIST -> {
                HostToolResult(listScreens(arguments.string("query")))
            }

            OPEN -> {
                openNamed(arguments)
            }

            OPEN_LINK -> {
                openLink(arguments.string("link"))
            }

            OPEN_NOTE -> {
                openNote(arguments.string("note"))
            }

            OPEN_PROFILE -> {
                openProfile(arguments.string("user"))
            }

            OPEN_HASHTAG -> {
                arguments
                    .string("hashtag")
                    ?.trim()
                    ?.removePrefix("#")
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { open(Route.Hashtag(it.lowercase()), "#$it") }
                    ?: HostToolResult("Give the hashtag.", isError = true)
            }

            OPEN_SEARCH -> {
                open(Route.Search(arguments.string("query")?.trim()?.takeIf { it.isNotEmpty() }), "search")
            }

            COMPOSE -> {
                compose(arguments)
            }

            BACK -> {
                goBack()
                HostToolResult("Went back, if there was a screen to go back to.")
            }

            else -> {
                HostToolResult("No tool named $tool", isError = true)
            }
        }

    private fun open(
        route: Route,
        what: String,
    ): HostToolResult {
        openScreen(route)
        return HostToolResult("Opened $what.")
    }

    private fun openNamed(arguments: JsonObject): HostToolResult {
        val screen = arguments.string("screen") ?: return HostToolResult("Give the screen's name, from list_screens.", isError = true)
        val args = (arguments["args"] as? JsonObject) ?: (arguments.string("args")?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }) ?: JsonObject(emptyMap())
        return when (val found = routeOf(screen, args)) {
            is Found.Screen -> open(found.route, found.name)
            is Found.Problem -> HostToolResult(found.message, isError = true)
        }
    }

    private fun openLink(link: String?): HostToolResult {
        val text = link?.trim()?.takeIf { it.isNotEmpty() } ?: return HostToolResult("Give the link.", isError = true)
        val uri = if (BECH32.matches(text)) "nostr:$text" else text
        val route = uriToRoute(uri, account) ?: return HostToolResult("Amethyst has no screen for $text.", isError = true)
        return open(route, text)
    }

    private fun openNote(text: String?): HostToolResult {
        val ref = noteRefOf(text) ?: return HostToolResult("Give the note's note1…, nevent1…, naddr1… or hex id.", isError = true)
        // checkGetOrCreateNote files an naddr under its address; getOrCreateNote takes hex only.
        val note = account.cache.checkGetOrCreateNote(ref.key) ?: return HostToolResult("Give the note's note1…, nevent1…, naddr1… or hex id.", isError = true)
        val route = note.event?.let { routeFor(note, account) } ?: Route.Note(ref.key)
        return open(route, "the note")
    }

    private fun openProfile(text: String?): HostToolResult {
        val pubkey = pubkeyOf(text) ?: return HostToolResult("Give the person's npub, nprofile or hex key. search_people finds it from a name.", isError = true)
        return open(Route.Profile(pubkey), "${account.cache.getOrCreateUser(pubkey).toBestDisplayName()}'s profile")
    }

    /** A composer with the text already in it: the user reads it, changes it and sends it, or not. */
    private fun compose(arguments: JsonObject): HostToolResult {
        val text = arguments.string("text")
        val noteId = arguments.string("note")?.let(AccountToolServer::idOf)
        val route =
            when (val type = arguments.string("type") ?: "note") {
                "note" -> {
                    Route.NewShortNote(message = text)
                }

                "reply" -> {
                    Route.NewShortNote(message = text, baseReplyTo = noteId ?: return HostToolResult("A reply needs the note it answers.", isError = true))
                }

                "quote" -> {
                    Route.NewShortNote(message = text, quote = noteId ?: return HostToolResult("A quote needs the note it quotes.", isError = true))
                }

                "comment" -> {
                    Route.GenericCommentPost(message = text, replyTo = noteId ?: return HostToolResult("A comment needs the note it is on.", isError = true))
                }

                "poll" -> {
                    Route.NewPoll(message = text)
                }

                "article" -> {
                    Route.NewLongFormPost()
                }

                "highlight" -> {
                    Route.NewHighlight(quote = text, url = arguments.string("url"), sourceEventId = noteId)
                }

                "hashtag" -> {
                    Route.HashtagPost(hashtag = arguments.string("hashtag")?.removePrefix("#"), message = text)
                }

                "message" -> {
                    val to =
                        (arguments["to"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.let(::pubkeyOf) }
                            ?: arguments.string("to")?.split(',')?.mapNotNull(::pubkeyOf)
                    if (to.isNullOrEmpty()) return HostToolResult("A message needs who it goes to: npubs or hex keys.", isError = true)
                    routeToMessage(to.toSet(), text, accountViewModel = accountViewModel)
                }

                else -> {
                    return HostToolResult("No composer of type $type.", isError = true)
                }
            }
        return open(route, "the composer with the text in it. The user sends it from there")
    }

    /** One screen: its name, and what it takes, as open_screen's args. */
    class Screen(
        val name: String,
        val params: List<Param>,
    ) {
        val searchText = (spell(name) + " " + params.joinToString(" ") { spell(it.name) }).lowercase()

        fun signature(): String = if (params.isEmpty()) name else "$name(" + params.joinToString(", ") { it.toString() } + ")"
    }

    class Param(
        val name: String,
        val type: String,
        val optional: Boolean,
    ) {
        override fun toString() = "$name: $type" + if (optional) "?" else ""
    }

    companion object {
        const val NAME = "amethyst-navigation"
        const val LIST = "list_screens"
        const val OPEN = "open_screen"
        const val OPEN_LINK = "open_link"
        const val OPEN_NOTE = "open_note"
        const val OPEN_PROFILE = "open_profile"
        const val OPEN_HASHTAG = "open_hashtag"
        const val OPEN_SEARCH = "open_search"
        const val COMPOSE = "open_composer"
        const val BACK = "go_back"

        private val ROUTE_PACKAGE = Route::class.qualifiedName + "."
        private val routeJson = Json { ignoreUnknownKeys = false }
        private val BECH32 = Regex("^(npub|nprofile|note|nevent|naddr)1[02-9ac-hj-np-z]+$")

        /** Every screen the app has, read from [Route]'s serializer: a new screen shows up here by itself. */
        @OptIn(ExperimentalSerializationApi::class)
        val screens: List<Screen> by lazy {
            Route
                .serializer()
                .descriptor
                .getElementDescriptor(1)
                .elementDescriptors
                .map { screen ->
                    Screen(
                        screen.serialName.removePrefix(ROUTE_PACKAGE),
                        (0 until screen.elementsCount).map { i ->
                            Param(screen.getElementName(i), typeOf(screen.getElementDescriptor(i)), screen.isElementOptional(i) || screen.getElementDescriptor(i).isNullable)
                        },
                    )
                }.sortedBy { it.name }
        }

        fun listScreens(query: String?): String {
            val words =
                query
                    ?.lowercase()
                    ?.split(Regex("[^a-z0-9]+"))
                    ?.filter { it.length > 1 }
                    .orEmpty()
            val matched =
                if (words.isEmpty()) {
                    screens
                } else {
                    screens
                        .map { it to words.count { word -> word in it.searchText } }
                        .filter { it.second > 0 }
                        .sortedByDescending { it.second }
                        .map { it.first }
                }
            if (matched.isEmpty()) return "No screen matches “$query”. Call list_screens without a query for all of them."
            return matched.joinToString("\n") { it.signature() }
        }

        sealed interface Found {
            class Screen(
                val route: Route,
                val name: String,
            ) : Found

            class Problem(
                val message: String,
            ) : Found
        }

        /** The screen [name] names (as list_screens or what_is_on_screen do), built from [args]. */
        fun routeOf(
            name: String,
            args: JsonObject,
        ): Found {
            val screen = name.trim().removePrefix(ROUTE_PACKAGE)
            val entry = screens.firstOrNull { it.name.equals(screen, ignoreCase = true) } ?: return Found.Problem("No screen named $screen. list_screens finds it.")
            val json =
                buildJsonObject {
                    put("type", JsonPrimitive(ROUTE_PACKAGE + entry.name))
                    args.forEach { (key, value) -> put(key, value) }
                }
            return try {
                Found.Screen(routeJson.decodeFromJsonElement(Route.serializer(), json), entry.name)
            } catch (e: SerializationException) {
                Found.Problem("Those arguments don't fit ${entry.signature()}: ${e.message?.lineSequence()?.firstOrNull()}")
            } catch (e: IllegalArgumentException) {
                Found.Problem("Those arguments don't fit ${entry.signature()}: ${e.message?.lineSequence()?.firstOrNull()}")
            }
        }

        @OptIn(ExperimentalSerializationApi::class)
        private fun typeOf(descriptor: SerialDescriptor): String =
            descriptor.serialName
                .removeSuffix("?")
                .substringAfterLast('.')
                .let { if (it == "ArrayList") "List" else it }

        /** `NewShortNote` → `New Short Note`, so "short note" finds it. */
        private fun spell(name: String) = name.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val NOTE_ARG = """"note":{"type":"string","description":"The note's id: note1…, nevent1…, nostr:… or hex"}"""

        val TOOLS =
            listOf(
                HostTool(
                    LIST,
                    "Lists Amethyst's screens that match what the user wants (\"bookmarks\", \"wallet\", \"relays\", \"marmot group\"), " +
                        "each with the arguments open_screen takes, as name(arg: Type, optional: Type?). Without a query it lists all of them.",
                    schema("""{"type":"object","properties":{"query":{"type":"string"}}}"""),
                ),
                HostTool(
                    OPEN,
                    "Opens any Amethyst screen by its name from list_screens (or as what_is_on_screen names it), with its arguments. " +
                        "Ids are hex unless the argument says otherwise.",
                    schema("""{"type":"object","properties":{"screen":{"type":"string","description":"The screen's name, like Bookmarks or Profile"},"args":{"type":"object","description":"The screen's arguments by name, like {\"id\":\"<hex>\"}"}},"required":["screen"]}"""),
                ),
                HostTool(
                    OPEN_LINK,
                    "Opens what a link points to, as tapping it in a note would: nostr: links, npub/note/nevent/naddr, relay groups, invites, web links.",
                    schema("""{"type":"object","properties":{"link":{"type":"string"}},"required":["link"]}"""),
                ),
                HostTool(OPEN_NOTE, "Opens a note where it belongs: its thread, or the chat, group or channel it was said in.", schema("""{"type":"object","properties":{$NOTE_ARG},"required":["note"]}""")),
                HostTool(OPEN_PROFILE, "Opens a person's profile.", schema("""{"type":"object","properties":{"user":{"type":"string","description":"npub1…, nprofile1… or hex key"}},"required":["user"]}""")),
                HostTool(OPEN_HASHTAG, "Opens a hashtag's feed.", schema("""{"type":"object","properties":{"hashtag":{"type":"string"}},"required":["hashtag"]}""")),
                HostTool(OPEN_SEARCH, "Opens the search screen, with the query filled in if given.", schema("""{"type":"object","properties":{"query":{"type":"string"}}}""")),
                HostTool(
                    COMPOSE,
                    "Opens a composer with a draft in it, for the user to change and send themselves: a note, a reply, a quote, a comment, " +
                        "a poll, an article, a highlight, a post on a hashtag, or a private message to people. Prefer it to posting when the " +
                        "user wants to edit, add media or pick options first.",
                    schema(
                        """{"type":"object","properties":{"type":{"type":"string","enum":["note","reply","quote","comment","poll","article","highlight","hashtag","message"]},"text":{"type":"string"},$NOTE_ARG,"to":{"type":"array","items":{"type":"string"},"description":"For a message: npubs or hex keys"},"hashtag":{"type":"string"},"url":{"type":"string","description":"For a highlight of a web page"}},"required":["type"]}""",
                    ),
                ),
                HostTool(BACK, "Goes back one screen, like the back button.", schema("""{"type":"object","properties":{}}""")),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = TOOLS.map { it.name },
                brief =
                    "You can open any screen of the app (amethyst-navigation): find it with list_screens, open it with open_screen, " +
                        "or use open_note, open_profile, open_link, open_hashtag and open_search. When the user wants to see something, " +
                        "open it rather than describing where it is. open_composer fills a composer for the user to finish and send.",
            )
    }
}
