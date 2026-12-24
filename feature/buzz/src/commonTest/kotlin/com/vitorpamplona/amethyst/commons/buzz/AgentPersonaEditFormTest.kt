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
package com.vitorpamplona.amethyst.commons.buzz

import com.vitorpamplona.quartz.buzz.apPersonas.PersonaContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The persona form's rules, which decide what the editor lets the owner publish. */
class AgentPersonaEditFormTest {
    @Test
    fun slugFollowsTheRelaysGrammar() {
        listOf("helper", "a", "build-bot_2", "0agent", "x".repeat(64)).forEach {
            assertTrue(AgentPersonaEditViewModel.isValidSlug(it), "'$it' should be a valid slug")
        }
        listOf("", "Helper", "-leading", "_leading", "has space", "dot.ted", "x".repeat(65)).forEach {
            assertFalse(AgentPersonaEditViewModel.isValidSlug(it), "'$it' should not be a valid slug")
        }
    }

    @Test
    fun editsTrimKeysCapTheDescriptionAndClearTheError() {
        val vm = AgentPersonaEditViewModel()
        vm.onSlugChange("  helper  ")
        vm.onModelChange(" claude ")
        vm.onDescriptionChange("d".repeat(PersonaContent.DESCRIPTION_MAX_CHARS + 10))
        vm.onDisplayNameChange("  Helper  ")

        val state = vm.state.value
        assertEquals("helper", state.slug)
        assertEquals("claude", state.model)
        assertEquals(PersonaContent.DESCRIPTION_MAX_CHARS, state.description.length)
        // The name and prompt are free text: kept as typed.
        assertEquals("  Helper  ", state.displayName)
        assertNull(state.error)
    }

    @Test
    fun savingNeedsASlugAndANameAndNoSaveInFlight() {
        val empty = AgentPersonaEditViewModel.FormState()
        assertFalse(empty.canSave)
        assertFalse(empty.copy(slug = "helper").canSave)
        assertFalse(empty.copy(displayName = "Helper").canSave)
        assertTrue(empty.copy(slug = "helper", displayName = "Helper").canSave)
        assertFalse(empty.copy(slug = "helper", displayName = "Helper", isSaving = true).canSave)
    }

    @Test
    fun aWorkflowWithoutANameIsPickedByItsShortId() {
        assertEquals("Deploy", WorkflowDefOption("0f8fad5b-d9cb-469f-a165-70867728950e", "Deploy", "").label)
        assertEquals("Workflow 0f8fad5b", WorkflowDefOption("0f8fad5b-d9cb-469f-a165-70867728950e", null, "").label)
    }
}
