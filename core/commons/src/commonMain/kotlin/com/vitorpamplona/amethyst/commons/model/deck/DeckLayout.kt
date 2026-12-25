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
package com.vitorpamplona.amethyst.commons.model.deck

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** One deck column: the screen it starts on ([root], any [Route]) and its width in dp. */
@Immutable
@Serializable
data class DeckColumn(
    val id: String,
    val root: Route,
    val width: Float = DeckLayout.DEFAULT_COLUMN_WIDTH,
)

/** A named set of columns. A blank [name] shows as "Workspace N". */
@Immutable
@Serializable
data class DeckWorkspace(
    val id: String,
    val name: String,
    val columns: List<DeckColumn>,
)

/**
 * The deck as older builds kept it, per account: columns of screens beside the main screen, in
 * workspaces the user switched between. The deck is now the dock's screen columns
 * (`DockLayout.addScreenColumn`), so this is only read, once, to bring an account's columns and
 * workspaces into the dock ([importedToDock] marks that done). The legacy desktop app's deck
 * (`LegacyDeckParser`) lands here first and follows the same way.
 *
 * [importNotice] lists the legacy desktop columns that could not be brought over, told once.
 */
@Immutable
@Serializable
data class DeckLayout(
    val workspaces: List<DeckWorkspace> = listOf(DeckWorkspace(newId(), "", listOf(DeckColumn(newId(), Route.Notification())))),
    val active: Int = 0,
    val importNotice: List<String> = emptyList(),
    val importedToDock: Boolean = false,
) {
    val current: DeckWorkspace get() = workspaces[active.coerceIn(0, workspaces.lastIndex)]

    /**
     * Whether the user ever changed this deck: anything but the one Notifications column every
     * account started with. An untouched deck has nothing to bring into the dock.
     */
    val isCustomized: Boolean
        get() =
            workspaces.size > 1 ||
                workspaces.any { it.name.isNotBlank() } ||
                current.columns.map { it.root } != listOf<Route>(Route.Notification()) ||
                current.columns.any { it.width != DEFAULT_COLUMN_WIDTH }

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val MIN_COLUMN_WIDTH = 300f
        const val MAX_COLUMN_WIDTH = 800f
        const val DEFAULT_COLUMN_WIDTH = 400f
        const val MAX_WORKSPACES = 9

        private val json = Json { ignoreUnknownKeys = true }

        @OptIn(ExperimentalUuidApi::class)
        fun newId(): String = Uuid.random().toString()

        /**
         * What [toJson] wrote, or null when nothing can be read. Columns are read one by one: a
         * column whose screen this build does not know (renamed, or added by a newer version) is
         * dropped, not every workspace with it.
         */
        fun fromJson(value: String): DeckLayout? =
            runCatching {
                val root = json.parseToJsonElement(value).jsonObject
                val workspaces =
                    (root["workspaces"] as? JsonArray).orEmpty().mapNotNull { element ->
                        val workspace = element as? JsonObject ?: return@mapNotNull null
                        val columns =
                            (workspace["columns"] as? JsonArray).orEmpty().mapNotNull { column ->
                                runCatching { json.decodeFromJsonElement(DeckColumn.serializer(), column) }.getOrNull()
                            }
                        DeckWorkspace(workspace.string("id") ?: newId(), workspace.string("name").orEmpty(), columns)
                    }
                if (workspaces.isEmpty()) return@runCatching null
                val active = (root["active"] as? JsonPrimitive)?.intOrNull ?: 0
                val notice = (root["importNotice"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                val imported = (root["importedToDock"] as? JsonPrimitive)?.booleanOrNull ?: false
                DeckLayout(workspaces, active.coerceIn(0, workspaces.lastIndex), notice, imported)
            }.getOrNull()

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}
