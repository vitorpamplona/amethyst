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
package com.vitorpamplona.amethyst.commons.nip34Git.settings

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip34Git.merge.GraspTarget
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.utils.Hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GitRepositorySettingsTest {
    private val owner: HexKey = "a".repeat(64)
    private val other: HexKey = "b".repeat(64)

    private fun signedLike(
        tags: Array<Array<String>>,
        createdAt: Long,
    ) = GitRepositoryEvent("0".repeat(64), owner, createdAt, tags, "", "")

    private val previous =
        signedLike(
            arrayOf(
                arrayOf("d", "repo"),
                arrayOf("name", "Repo"),
                arrayOf("r", "c".repeat(40), "euc"),
                arrayOf("relays", "wss://old.relay/"),
                arrayOf("maintainers", owner),
                arrayOf("M", owner),
                arrayOf("private", "true"),
                arrayOf("blossoms", "https://blossom.example/"),
            ),
            createdAt = 5_000,
        )

    @Test
    fun editKeepsWhatTheFormDoesNotShow() {
        val template =
            GitRepositorySettings.edit(
                previous,
                name = "Repo 2",
                description = "",
                webUrls = "",
                cloneUrls = "https://git.example/repo.git",
                relays = "relay.one\nwss://relay.two",
                maintainers = "${Hex.decode(owner).toNpub()}\n$other",
                topics = listOf("#kotlin"),
                now = 1_000,
            )
        val edited = signedLike(template.tags, template.createdAt)
        assertEquals(5_001, edited.createdAt)
        assertEquals("Repo 2", edited.name())
        assertEquals(listOf("wss://relay.one", "wss://relay.two"), edited.relays())
        // The owner keeps their place; the form only lists the others.
        assertEquals(listOf(owner, other), edited.maintainers())
        assertEquals("c".repeat(40), edited.earliestUniqueCommit())
        assertTrue(edited.isPrivate())
        assertTrue(edited.tags.any { it[0] == "M" && it[1] == owner })
        assertTrue(edited.tags.any { it[0] == "blossoms" })
        assertEquals(listOf("kotlin"), edited.hashtags())
    }

    @Test
    fun problemsNameTheEntries() {
        val problems = GitRepositorySettings.problems("wss://ok.relay\nnot a relay url", "npub1nope\n$other")
        assertEquals(listOf(GitSettingsProblem.Field.RELAYS, GitSettingsProblem.Field.MAINTAINERS), problems.map { it.field })
        assertEquals(listOf("npub1nope"), problems[1].entries)
    }

    @Test
    fun savingWhatIsThereChangesNothing() {
        fun save(
            from: GitRepositoryEvent,
            name: String,
        ) = GitRepositorySettings.edit(from, name, "", "", "https://git.example/repo.git", "wss://old.relay/", Hex.decode(other).toNpub(), listOf("kotlin"))
        val saved = save(previous, "Repo").let { signedLike(it.tags, it.createdAt) }
        assertTrue(GitRepositorySettings.isUnchanged(saved, save(saved, "Repo")))
        assertTrue(!GitRepositorySettings.isUnchanged(saved, save(saved, "Other")))
    }

    @Test
    fun aLoginInAUrlIsNotAnnounced() {
        val template =
            GitRepositorySettings.edit(
                previous,
                name = "Repo",
                description = "",
                webUrls = "https://SECRET@host/r",
                cloneUrls = "https://user:SECRET@host/r.git",
                relays = "wss://relay.one",
                maintainers = "",
                topics = emptyList(),
            )
        assertTrue(template.tags.none { tag -> tag.any { "SECRET" in it } })
        assertTrue(template.tags.any { it[0] == "clone" && "https://host/r.git" in it })
    }

    private val npub = Hex.decode(owner).toNpub()

    private val hosted =
        signedLike(
            arrayOf(
                arrayOf("d", "repo"),
                arrayOf("name", "Repo"),
                arrayOf("description", "What it is"),
                arrayOf("clone", "https://grasp.one/$npub/repo.git", "https://github.com/x/repo.git"),
                arrayOf("relays", "wss://grasp.one", "wss://relay.example"),
                arrayOf("web", "https://repo.example"),
                arrayOf("maintainers", owner, other),
                arrayOf("t", "kotlin"),
                arrayOf("t", "personal-fork"),
                arrayOf("blossoms", "https://blossom.example/"),
            ),
            createdAt = 10,
        )

    private fun edited(changes: GitRepositorySettings.Changes) = GitRepositorySettings.edit(hosted, changes, now = 20).let { signedLike(it.tags, it.createdAt) }

    @Test
    fun aChangeOfOneFieldKeepsTheRest() {
        val after = edited(GitRepositorySettings.Changes(description = "New"))
        assertEquals("New", after.description())
        assertEquals(hosted.name(), after.name())
        assertEquals(hosted.clones(), after.clones())
        assertEquals(hosted.relays(), after.relays())
        assertEquals(hosted.webs(), after.webs())
        assertEquals(hosted.maintainers(), after.maintainers())
        assertEquals(hosted.hashtags().toSet(), after.hashtags().toSet())
        assertTrue(after.isPersonalFork())
        assertTrue(after.tags.any { it[0] == "blossoms" })
    }

    /** A push finds its servers by pairing clone URLs with relays: losing one of a pair loses the server. */
    @Test
    fun relaysAndServersAreOnlyAdded() {
        val relayAdded = edited(GitRepositorySettings.Changes(addRelays = listOf("wss://new.example/", "wss://relay.example/")))
        assertEquals(listOf("wss://grasp.one", "wss://relay.example", "wss://new.example"), relayAdded.relays())
        assertEquals(GraspTarget.of(hosted).map { it.cloneUrl }, GraspTarget.of(relayAdded).map { it.cloneUrl })

        val serverAdded = edited(GitRepositorySettings.Changes(addGraspServers = listOf("grasp.two")))
        assertEquals(listOf("https://grasp.one/$npub/repo.git", "https://grasp.two/$npub/repo.git"), GraspTarget.of(serverAdded).map { it.cloneUrl })
    }

    @Test
    fun newCloneUrlsReplaceTheOthersButNotTheServers() {
        val after = edited(GitRepositorySettings.Changes(cloneUrls = listOf("https://codeberg.org/x/repo.git"), maintainers = emptyList(), topics = listOf("#Nostr")))
        assertEquals(listOf("https://codeberg.org/x/repo.git", "https://grasp.one/$npub/repo.git"), after.clones())
        assertEquals(listOf(owner), after.maintainers())
        assertEquals(setOf("nostr", "personal-fork"), after.hashtags().toSet())
    }

    @Test
    fun aLoginInAChangedUrlIsNotAnnounced() {
        val after = edited(GitRepositorySettings.Changes(webUrls = listOf("https://SECRET@host/r"), cloneUrls = listOf("https://user:SECRET@host/r.git")))
        assertTrue(after.tags.none { tag -> tag.any { "SECRET" in it } })
        assertTrue("https://host/r.git" in after.clones())
    }

    @Test
    fun askingForWhatIsPublishedChangesNothing() {
        assertTrue(GitRepositorySettings.changesNothing(hosted, GitRepositorySettings.Changes()))
        assertTrue(GitRepositorySettings.changesNothing(hosted, GitRepositorySettings.Changes(name = "Repo", addGraspServers = listOf("grasp.one"), addRelays = listOf("wss://relay.example/"))))
        assertFalse(GitRepositorySettings.changesNothing(hosted, GitRepositorySettings.Changes(description = "")))
        assertFalse(GitRepositorySettings.changesNothing(hosted, GitRepositorySettings.Changes(makePrivate = true)))
    }
}
