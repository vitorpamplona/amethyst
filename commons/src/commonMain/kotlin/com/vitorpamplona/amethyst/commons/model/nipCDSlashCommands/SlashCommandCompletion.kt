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
package com.vitorpamplona.amethyst.commons.model.nipCDSlashCommands

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.actions.ReplyActions
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip10Notes.tags.markedETags
import com.vitorpamplona.quartz.nip10Notes.tags.prepareETagsAsReplyTo
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgTag
import com.vitorpamplona.quartz.nipCDSlashCommands.invocation.SlashCommandInvocation

/**
 * The event a composer is about to send, as far as slash command scopes look at it. [relays] is
 * where it will go when that is fixed (a group's host relay), null when it is not known.
 */
@Immutable
data class SlashCommandTarget(
    val kind: Int,
    val tags: TagArray = emptyArray(),
    val relays: Set<NormalizedRelayUrl>? = null,
) {
    companion object {
        /** A post, or the reply to [replyingTo], with the kind and reply tags `NotePostBuilder` gives it. */
        fun ofPost(
            replyingTo: Note?,
            isFork: Boolean = false,
            isPrivate: Boolean = false,
        ): SlashCommandTarget {
            val parent = replyingTo?.toEventHint<Event>() ?: return SlashCommandTarget(TextNoteEvent.KIND)
            if (!isFork && !isPrivate && ReplyActions.repliesAsComment(parent.event)) {
                val comment = CommentEvent.replyBuilder("", parent) { parent.event.groupId()?.let { hTag(it) } }
                return SlashCommandTarget(CommentEvent.KIND, comment.tags)
            }
            val note = replyingTo.toEventHint<TextNoteEvent>() ?: return SlashCommandTarget(TextNoteEvent.KIND)
            val reply =
                TextNoteEvent.build("") {
                    markedETags(prepareETagsAsReplyTo(note, null))
                    note.event.groupId()?.let { hTag(it) }
                }
            return SlashCommandTarget(TextNoteEvent.KIND, reply.tags)
        }
    }
}

/** Completes a slash command's trigger while it is typed at the start of a message. */
object SlashCommandCompletion {
    /** The part of a trigger typed so far, or null when [text] is not one: it doesn't start with `/`, or the trigger has ended. */
    fun prefixOf(text: CharSequence): String? {
        if (text.isEmpty() || text[0] != '/') return null
        val prefix = text.substring(1)
        return prefix.takeIf { it.none { c -> c.isWhitespace() || c == '/' || c == '@' } }
    }

    /** The [installed] definitions that [text] may still become, among those in scope for [target]. */
    fun suggestions(
        text: CharSequence,
        installed: List<SlashCommandEvent>,
        author: HexKey,
        target: SlashCommandTarget,
    ): List<SlashCommandEvent> {
        val prefix = prefixOf(text) ?: return emptyList()
        return installed.filter { definition ->
            definition.command()?.startsWith(prefix, ignoreCase = true) == true &&
                definition.isInScope(target.kind, author, target.tags, target.relays)
        }
    }

    /**
     * What picking [definition] writes. Its author is named only when another of the [offered]
     * definitions has the same trigger: the user picked one of them, and the bare one runs all.
     */
    fun triggerFor(
        definition: SlashCommandEvent,
        offered: List<SlashCommandEvent>,
    ): String? {
        val command = definition.command() ?: return null
        val isShared = offered.any { it.pubKey != definition.pubKey && it.command() == command }
        return SlashCommandInvocation.trigger(command, if (isShared) definition.pubKey else null) + " "
    }
}

/** How the command is written: `/ban <target> [reason]`, optional arguments in brackets. */
fun SlashCommandEvent.usage(): String = (listOf("/${command().orEmpty()}") + args().map { it.placeholder() }).joinToString(" ")

private fun ArgTag.placeholder() = if (required) "<$name>" else "[$name]"
