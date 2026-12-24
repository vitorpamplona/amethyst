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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.commands.DmCommands
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DmSendArgsTest {
    @Test
    fun aReplyNeedsItsTextAndAPlainSendItsRecipient() {
        for (argv in listOf(
            arrayOf("dm", "send", "--reply-to", "ab".repeat(32)),
            arrayOf("dm", "send", "only-text"),
        )) {
            val r = amy(*argv)
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), r.stderr)
        }
    }

    @Test
    fun sendsUsageNamesTimeoutAndWhatHappensToRecipientsOfAReply() {
        val send = DmCommands.USAGE.substringAfter("dm send RECIPIENT").substringBefore("dm react")
        assertTrue(send.contains("[--timeout SECS]"), send)
        assertTrue(send.contains("must") && send.contains("be in that room"), send)
        assertTrue(send.contains("[--strict]"), send)
    }

    @Test
    fun deleteAndTheNip04ReadAreListed() {
        assertTrue(DmCommands.USAGE.contains("dm delete EVENT_ID"), DmCommands.USAGE)
        assertTrue(DmCommands.USAGE.contains("[--nip04]"), DmCommands.USAGE)
    }

    @Test
    fun aDeleteNeedsItsEventId() {
        val r = amy("dm", "delete")
        assertEquals(2, r.exit, r.stderr)
        assertTrue(r.stderr.contains("bad_args"), r.stderr)
    }
}
