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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.utils.Hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GitManagedRemotesTest {
    private val lead = "a".repeat(64)
    private val other = "b".repeat(64)

    private fun url(
        host: String,
        owner: String,
        scheme: String = "https",
    ) = "$scheme://$host/${Hex.decode(owner).toNpub()}/app.git"

    private fun announcement(
        owner: String,
        clones: List<String>,
        relays: List<String>,
    ) = GitRepositoryEvent("0".repeat(64), owner, 1, arrayOf(arrayOf("d", "app"), arrayOf("clone", *clones.toTypedArray()), arrayOf("relays", *relays.toTypedArray())), "", "")

    @Test
    fun aServerIsNamedAsNakDoesAndACoMaintainersApart() {
        val mine = announcement(lead, listOf(url("127.0.0.1:8204", lead, "http"), url("grasp.one", lead), "https://github.com/x/app.git"), listOf("ws://127.0.0.1:8204", "wss://grasp.one"))
        val theirs = announcement(other, listOf(url("grasp.one", other)), listOf("wss://grasp.one"))
        assertEquals(
            listOf("nip34/grasp/127.0.0.1__8204", "nip34/grasp/grasp.one", "nostr-maintainer/bbbbbbbb/grasp.one"),
            GitManagedRemotes.wanted(mine, listOf(mine, theirs)).map { it.name },
        )
    }

    @Test
    fun aRepositoryOnNoServerUsesItsPlainHosts() {
        val plain = announcement(lead, listOf("https://github.com/x/app.git", "ssh://git@github.com/x/app.git"), listOf("wss://relay.example"))
        assertEquals(listOf("nostr-clone/github.com" to "https://github.com/x/app.git"), GitManagedRemotes.wanted(plain, listOf(plain)).map { it.name to it.url })
    }

    /** An announcement is anyone's to write: none of these may reach git. */
    @Test
    fun aHostileUrlBecomesNoRemote() {
        val hostile =
            listOf(
                "ext::sh -c touch% /tmp/x",
                "file:///etc",
                "--upload-pack=touch /tmp/x",
                "https://user:pass@evil.example/app.git",
                "https://evil.example/app.git\n[core]",
                "/etc/passwd",
            )
        val event = announcement(lead, hostile, listOf("wss://relay.example"))
        assertEquals(emptyList(), GitManagedRemotes.wanted(event, listOf(event)).map { it.url })
    }

    @Test
    fun onlyManagedRemotesAreEverTouched() {
        val wanted = listOf(GitManagedRemote("nip34/grasp/one", "https://one/a.git"), GitManagedRemote("nip34/grasp/two", "https://two/a.git"))
        val plan =
            GitManagedRemotes.plan(
                wanted,
                mapOf("origin" to "https://github.com/x/a.git", "upstream" to "https://one/a.git", "nip34/grasp/one" to "https://old/a.git", "nip34/grasp/gone" to "https://gone/a.git", "nostr-maintainer/bb/x" to "https://x/a.git"),
            )
        assertEquals(listOf("nip34/grasp/two"), plan.add.map { it.name })
        assertEquals(listOf("nip34/grasp/one"), plan.setUrl.map { it.name })
        assertEquals(listOf("nip34/grasp/gone", "nostr-maintainer/bb/x"), plan.remove)
        assertTrue(GitManagedRemotes.plan(wanted, wanted.associate { it.name to it.url }).isEmpty)
    }

    @Test
    fun refsAndUrlsFromEventsAreChecked() {
        listOf("ext::x", "-x", "https://u@h/a", "file:///a", "https://h/a?x=1", "http:///a", "git@h:a").forEach { assertFalse(GitSafety.isHttpUrl(it), it) }
        listOf("https://h/a.git", "http://127.0.0.1:8080/npub1x/a.git", "http://[::1]:80/a.git").forEach { assertTrue(GitSafety.isHttpUrl(it), it) }
        listOf("--all", "HEAD", "abc", "g".repeat(40)).forEach { assertFalse(GitSafety.isCommitId(it), it) }
    }
}
