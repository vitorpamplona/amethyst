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
package com.vitorpamplona.amethyst.commons.browser

import com.vitorpamplona.amethyst.commons.browser.BrowserSitePermission.Decision

/**
 * How the in-app browser answers a site's request for the camera, the microphone or the location,
 * the same on every front end: the user's remembered answers first ([BrowserSitePermissionStore], per
 * origin, the same on Tor and the open web), a question only for what was never answered, and the
 * answer to that question remembered unless it was "only this time" or a dismissal. The platform's
 * own device permission is asked after, for what is granted.
 */
object BrowserSitePermissionPolicy {
    class Resolution(
        /** Allowed before: granted without asking. */
        val allowed: Set<BrowserSitePermission>,
        /** Never answered: the user is asked. */
        val ask: Set<BrowserSitePermission>,
        /** Blocked before: never granted, and not asked again. */
        val blocked: Set<BrowserSitePermission>,
    ) {
        /** What the site gets once the user answered the question about [ask] with [allowAsked]. */
        fun granted(allowAsked: Boolean): Set<BrowserSitePermission> = if (allowAsked) allowed + ask else allowed
    }

    /** Splits [wanted] by what the user answered before, as [decisionOf] reads it. */
    fun resolve(
        wanted: Collection<BrowserSitePermission>,
        decisionOf: (BrowserSitePermission) -> Decision,
    ): Resolution {
        val allowed = LinkedHashSet<BrowserSitePermission>()
        val ask = LinkedHashSet<BrowserSitePermission>()
        val blocked = LinkedHashSet<BrowserSitePermission>()
        wanted.forEach { permission ->
            when (decisionOf(permission)) {
                Decision.ALLOW -> allowed += permission
                Decision.ASK -> ask += permission
                Decision.BLOCK -> blocked += permission
            }
        }
        return Resolution(allowed, ask, blocked)
    }

    /** What is stored for the asked permissions after an answer the user wants remembered. */
    fun remembered(allow: Boolean): Decision = if (allow) Decision.ALLOW else Decision.BLOCK
}
