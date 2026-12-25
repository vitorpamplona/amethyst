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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.claude_code_pr_changes
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * A tab or window title for a coding-agent screen that names what it shows, or null to keep the
 * shared one. The shared title can't see the agent's sessions, so every changes tab read
 * "Changes" alone.
 */
@Composable
fun codingAgentScreenTitle(route: Route): String? =
    when (route) {
        is Route.ClaudeCodeChanges -> changesTitle(route)
        else -> null
    }

/** "Changes in amethyst · Fix the tab title": the repository, if one, and the session's title. */
@Composable
private fun changesTitle(route: Route.ClaudeCodeChanges): String? {
    val rows by ClaudeCodeService.shared.rows.collectAsStateWithLifecycle()
    val session =
        remember(rows, route.key) {
            rows
                .firstOrNull { it.key == route.key }
                ?.title
                ?.trim()
                ?.ifBlank { null }
        }
    val subject = listOfNotNull(route.repo, session).joinToString(" · ").ifBlank { return null }
    return stringRes(Res.string.claude_code_pr_changes, subject)
}
