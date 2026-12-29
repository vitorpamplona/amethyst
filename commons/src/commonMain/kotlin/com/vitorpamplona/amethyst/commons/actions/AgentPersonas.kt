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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.quartz.buzz.apPersonas.PersonaContent
import com.vitorpamplona.quartz.buzz.apPersonas.PersonaEvent
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate

/**
 * Creating and editing a Buzz Agent Persona (NIP-AP `kind:30175`): one place for the persona form
 * and `amy buzz persona set`, so an edit never drops a field its editor doesn't show.
 */
object AgentPersonas {
    private val SLUG_REGEX = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")

    /** The persona slug grammar enforced by the relay (`validate_persona_envelope`). */
    fun isValidSlug(slug: String): Boolean = SLUG_REGEX.matches(slug)

    /** The fields an editor shows. */
    data class Fields(
        val displayName: String,
        val systemPrompt: String = "",
        val model: String = "",
        val runtime: String = "",
        val provider: String = "",
        val avatarUrl: String = "",
        /** Short public description, at most [PersonaContent.DESCRIPTION_MAX_CHARS] characters. */
        val description: String = "",
        /** Publish to the community catalog (`["shared","true"]`) instead of owner-only. */
        val shared: Boolean = false,
        /** A separate ACP conversation per channel thread (`session_policy: "thread"`). */
        val threadSessions: Boolean = false,
    )

    /** What [persona] says now, for an editor to start from; null when its content does not parse. */
    fun fieldsOf(persona: PersonaEvent): Fields? {
        val content = persona.personaOrNull() ?: return null
        return Fields(
            displayName = content.displayName,
            systemPrompt = content.systemPrompt.orEmpty(),
            model = content.model.orEmpty(),
            runtime = content.runtime.orEmpty(),
            provider = content.provider.orEmpty(),
            avatarUrl = content.avatarUrl.orEmpty(),
            description = content.description.orEmpty(),
            shared = persona.isShared(),
            threadSessions = content.isThreadSessionPolicy(),
        )
    }

    /**
     * Persona [slug] with [fields]. On an edit [existing] is the head being replaced: the fields an
     * editor does not show (ACP command, name pool, respond-to allowlist, parallelism) are kept, and
     * the new head is dated after it.
     */
    fun template(
        slug: String,
        fields: Fields,
        existing: PersonaEvent?,
    ): EventTemplate<PersonaEvent> {
        require(isValidSlug(slug)) { "a persona slug matches a-z, 0-9, '-' or '_' (max 64 chars)" }
        require(fields.displayName.isNotBlank()) { "a persona needs a display name" }
        val base = existing?.personaOrNull() ?: PersonaContent(displayName = fields.displayName)
        val content =
            base.copy(
                displayName = fields.displayName.trim(),
                // Buzz writes an empty prompt as "" (not absent) to keep the content hash
                // stable, so a blank field keeps whichever form the persona already had.
                systemPrompt = fields.systemPrompt.blankToNull() ?: base.systemPrompt?.takeIf { it.isBlank() },
                model = fields.model.blankToNull(),
                runtime = fields.runtime.blankToNull(),
                provider = fields.provider.blankToNull(),
                avatarUrl = fields.avatarUrl.blankToNull(),
                description = fields.description.blankToNull(),
                // Absent is the default `channel` policy; only `thread` is written.
                sessionPolicy = if (fields.threadSessions) PersonaContent.SESSION_POLICY_THREAD else null,
            )
        return PersonaEvent.build(content, slug, shared = fields.shared, priorHeadCreatedAt = existing?.createdAt)
    }

    private fun String.blankToNull(): String? = trim().takeIf { it.isNotBlank() }
}
