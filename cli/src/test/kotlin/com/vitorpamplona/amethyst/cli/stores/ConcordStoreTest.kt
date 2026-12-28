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
package com.vitorpamplona.amethyst.cli.stores

import com.vitorpamplona.amethyst.cli.CliFailure
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** These files hold the only copy of a community's keys, so one that does not read is never replaced. */
class ConcordStoreTest {
    private val dir = Files.createTempDirectory("concord-store").toFile()

    private fun refused(
        file: File,
        content: String,
        write: () -> Unit,
    ) {
        file.writeText(content)
        val failure = assertFailsWith<CliFailure> { write() }
        assertEquals("unreadable_file", failure.code)
        assertFalse("s3cret" in failure.message.orEmpty(), failure.message)
        assertEquals(content, file.readText())
    }

    @Test
    fun aDamagedCommunityFileIsLeftAlone() {
        val file = File(dir, "concord.json")
        val store = ConcordStore(file)
        assertEquals(emptyList(), store.load())
        for (content in listOf("", """[{"communityId":"c","root":"s3cret""", """{"root":"s3cret"}""")) {
            refused(file, content) { store.upsert(StoredCommunity(communityId = "d")) }
            refused(file, content) { store.remove("c") }
            refused(file, content) { store.find("c") }
        }
    }

    @Test
    fun aDamagedInviteFileIsLeftAlone() {
        val file = File(dir, "concord-invites.json")
        val store = ConcordInviteInboxStore(file)
        assertEquals(StoredInviteInbox(), store.load())
        refused(file, """{"declined":["s3cret"""") { store.decline("w") }
        refused(file, """{"declined":["s3cret"""") { store.setBlocked("c", true) }
    }
}
