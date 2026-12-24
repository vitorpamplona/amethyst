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

import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlin.concurrent.Volatile
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * The app's tools that take back what another did: unfollow for follow, unmute for mute, remove
 * a reaction for a reaction. Which input takes a call back is up to the call itself, since only it
 * knows what it changed ([UndoLog]).
 */
object AssistantUndo {
    private val PAIRS: List<Pair<String, Pair<String, String>>> =
        listOf(
            SocialToolServer.NAME to (SocialToolServer.FOLLOW to SocialToolServer.UNFOLLOW),
            SocialToolServer.NAME to (SocialToolServer.FOLLOW_FEED to SocialToolServer.UNFOLLOW_FEED),
            SocialToolServer.NAME to (SocialToolServer.MUTE to SocialToolServer.UNMUTE),
            SocialToolServer.NAME to (SocialToolServer.MUTE_WORD to SocialToolServer.UNMUTE_WORD),
            SocialToolServer.NAME to (SocialToolServer.MUTE_THREAD to SocialToolServer.UNMUTE_THREAD),
            SocialToolServer.NAME to (SocialToolServer.REACT to SocialToolServer.UNREACT),
            SocialToolServer.NAME to (SocialToolServer.BOOKMARK to SocialToolServer.UNBOOKMARK),
            SocialToolServer.NAME to (SocialToolServer.PIN to SocialToolServer.UNPIN),
            ActivitiesToolServer.NAME to (ActivitiesToolServer.ADD_EMOJI_PACK to ActivitiesToolServer.REMOVE_EMOJI_PACK),
            ActivitiesToolServer.NAME to (ActivitiesToolServer.ACCEPT_BADGE to ActivitiesToolServer.REMOVE_BADGE),
        )

    /** By server, each tool and the one that takes it back. */
    private val INVERSE: Map<String, Map<String, String>> =
        PAIRS.groupBy({ it.first }, { it.second }).mapValues { (_, pairs) ->
            buildMap {
                pairs.forEach { (doIt, undoIt) ->
                    put(doIt, undoIt)
                    put(undoIt, doIt)
                }
            }
        }

    /** The tool of [server] that takes back [tool]; null when none does. */
    fun inverseOf(
        server: String,
        tool: String,
    ): String? = INVERSE[server]?.get(tool)
}

/** A tool and the input to call it with: what takes a call back. */
data class UndoStep(
    val tool: String,
    val input: JsonObject,
)

/** A tool server that remembers what its calls changed, for the chat to take back. */
interface UndoableTools {
    /** What takes back the call of [tool] with [arguments], or null when it changed nothing. */
    fun undoOf(
        tool: String,
        arguments: JsonObject,
    ): UndoStep?

    /** [undoOf], forgotten as it is handed out: a call is taken back once. */
    fun takeUndo(
        tool: String,
        arguments: JsonObject,
    ): UndoStep?
}

/** The call running in this coroutine, where its tool notes what it changed. */
internal class UndoCall(
    val arguments: JsonObject,
) : AbstractCoroutineContextElement(Key) {
    @Volatile
    var undoInput: JsonObject? = null

    companion object Key : CoroutineContext.Key<UndoCall>
}

/**
 * Notes that the running call changed something, taken back by its opposite tool with [input]
 * (the call's own input when null). A call that changed nothing says nothing, and offers no undo.
 */
internal suspend fun markChanged(input: JsonObject? = null) {
    val call = currentCoroutineContext()[UndoCall] ?: return
    call.undoInput = input ?: call.arguments
}

/**
 * What the calls of one server changed, by tool and input: a call that changed nothing, or
 * failed, leaves no step, so undoing never reverses what the user had before the call.
 */
class UndoLog(
    private val server: String,
) : UndoableTools {
    private val lock = KmpLock()
    private val steps = HashMap<String, UndoStep>()

    private fun key(
        tool: String,
        arguments: JsonObject,
    ) = "$tool $arguments"

    /** Runs [run] as the call of [tool], keeping what takes it back when it changed something. */
    suspend fun record(
        tool: String,
        arguments: JsonObject,
        run: suspend () -> HostToolResult,
    ): HostToolResult {
        val inverse = AssistantUndo.inverseOf(server, tool) ?: return run()
        val call = UndoCall(arguments)
        val result = withContext(call) { run() }
        val input = call.undoInput
        if (!result.isError && input != null) lock.withLock { steps[key(tool, arguments)] = UndoStep(inverse, input) }
        return result
    }

    override fun undoOf(
        tool: String,
        arguments: JsonObject,
    ): UndoStep? = lock.withLock { steps[key(tool, arguments)] }

    override fun takeUndo(
        tool: String,
        arguments: JsonObject,
    ): UndoStep? = lock.withLock { steps.remove(key(tool, arguments)) }
}
