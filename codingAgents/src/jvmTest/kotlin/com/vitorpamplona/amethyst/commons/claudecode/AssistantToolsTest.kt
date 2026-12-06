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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AssistantToolsTest {
    private val builtIn =
        AccountToolServer.TOOLS.map { it.name } + SettingsToolServer.TOOLS.map { it.name } + ScreenToolServer.TOOLS.map { it.name }

    @Test
    fun everyToolNameIsUniqueAcrossTheAssistant() {
        val names = builtIn + AssistantTools.SPECS.flatMap { spec -> spec.tools.map { it.name } }
        val repeated = names.groupBy { it }.filterValues { it.size > 1 }.keys
        assertTrue(repeated.isEmpty(), "Named twice: $repeated")
        assertEquals(
            AssistantTools.SPECS.size,
            AssistantTools.SPECS
                .map { it.name }
                .toSet()
                .size,
        )
    }

    @Test
    fun readOnlyAndAlwaysAskNameRealToolsAndNeverBoth() {
        AssistantTools.SPECS.forEach { spec ->
            val tools = spec.tools.map { it.name }.toSet()
            assertTrue(tools.containsAll(spec.readOnly), "${spec.name}: ${spec.readOnly - tools}")
            assertTrue(tools.containsAll(spec.alwaysAsk), "${spec.name}: ${spec.alwaysAsk - tools}")
            assertTrue(spec.readOnly.intersect(spec.alwaysAsk).isEmpty(), "${spec.name} both reads freely and always asks: ${spec.readOnly.intersect(spec.alwaysAsk)}")
        }
    }

    @Test
    fun theInstructionsDescribeEveryServer() {
        AssistantTools.SPECS.forEach { spec -> assertTrue(spec.brief in AssistantTools.SYSTEM_PROMPT, spec.name) }
        assertTrue(AssistantTools.isAssistantTool(MessagesToolServer.SPEC.qualifiedName("send_message")))
        assertTrue(!AssistantTools.isAssistantTool("mcp__amethyst-settings__change_setting"))
    }
}
