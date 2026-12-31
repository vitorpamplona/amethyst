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
package com.vitorpamplona.amethyst.commons.relayClient.profile

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.CursorPlanner
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.FilterShape
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursorHolder
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursors
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The profile asks the relays only for what an open screen shows: its notes and who of the
 * account's follows follows this person, never every follower's list until the Followers screen.
 */
class UserProfileQueryGatingTest {
    private val relay = NormalizedRelayUrl("wss://relay.test/")
    private val cache = EventCache()
    private val client = EmptyNostrClient()
    private val keys = mutableSetOf<UserProfileQueryState>()

    private val posts = UserProfilePostsFilterSubAssembler(cache, client) { keys }
    private val media = UserProfileMediaFilterSubAssembler(cache, client) { keys }
    private val followers = UserProfileFollowersFilterSubAssembler(cache, client) { keys }
    private val zaps = UserProfileZapsFilterSubAssembler(cache, client) { keys }

    private val user = cache.getOrCreateUser(NostrSignerSync(KeyPair()).pubKey).also { cache.relayHints.addKey(it.pubkeyHex, relay) }
    private val friends = List(3) { NostrSignerSync(KeyPair()).pubKey }.toSet()

    @AfterTest
    fun tearDown() = listOf(posts, media, followers, zaps).forEach { it.destroy() }

    private fun profile() = UserProfileQueryState(user, loadFollowers = false, loadZapsReceived = false, loadMedia = false, knownFollowers = friends)

    @Test
    fun theProfileAsksOnlyForTheFollowsListsThatNameTheUser() {
        val key = profile().also { keys.add(it) }

        val asked = followers.updateFilter(key, null).orEmpty()

        assertTrue(asked.isNotEmpty(), "the known followers are asked")
        asked.forEach {
            assertEquals(friends.sorted(), it.filter.authors, "bounded by the follows")
            assertEquals(listOf(user.pubkeyHex), it.filter.tags?.get("p"))
        }
        assertTrue(media.updateFilter(key, null).orEmpty().isEmpty(), "no media")
        assertTrue(zaps.updateFilter(key, null).orEmpty().isEmpty(), "no zaps")
        assertTrue(posts.updateFilter(key, null).orEmpty().isNotEmpty(), "the notes")
    }

    @Test
    fun theFollowersScreenWidensTheProfilesQueryToEveryFollower() {
        val main = profile().also { keys.add(it) }
        val screen =
            UserProfileQueryState(user, loadFollowers = true, loadZapsReceived = false, loadPosts = false, loadMedia = false, knownFollowers = friends)
                .also { keys.add(it) }

        // One subscription per user, built from whichever key comes first: both see the full list.
        listOf(main, screen).forEach { key ->
            val asked = followers.updateFilter(key, null).orEmpty()
            assertTrue(asked.isNotEmpty())
            asked.forEach { assertEquals(null, it.filter.authors, "every follower") }
        }
    }

    @Test
    fun aScreenThatShowsNoNotesStillGetsThemWhileTheProfileIsOpen() {
        val main = profile().also { keys.add(it) }
        val zapsScreen = UserProfileQueryState(user, loadFollowers = false, loadZapsReceived = true, loadPosts = false, loadMedia = false).also { keys.add(it) }

        assertTrue(posts.updateFilter(zapsScreen, null).orEmpty().isNotEmpty())
        assertTrue(zaps.updateFilter(main, null).orEmpty().isNotEmpty())

        keys.remove(main)
        assertTrue(posts.updateFilter(zapsScreen, null).orEmpty().isEmpty(), "alone, the zaps screen asks for no notes")
    }

    @Test
    fun theAppsAndReposScreensAskForNoNotes() {
        val apps = UserProfileQueryState(user, loadFollowers = false, loadZapsReceived = false, loadPosts = false, loadMedia = false, loadApps = true).also { keys.add(it) }

        val asked = posts.updateFilter(apps, null).orEmpty()

        assertTrue(asked.isNotEmpty())
        asked.forEach { assertEquals(UserProfileAppKinds, it.filter.kinds, "only the apps and repos") }
    }

    @Test
    fun thousandsOfFollowsAreSplitIntoFiltersRelaysAccept() {
        val many = List(1200) { NostrSignerSync(KeyPair()).pubKey }.toSet()
        val key = UserProfileQueryState(user, loadFollowers = false, loadZapsReceived = false, knownFollowers = many).also { keys.add(it) }

        val asked = followers.updateFilter(key, null).orEmpty()

        assertEquals(3, asked.size)
        asked.forEach { assertTrue(it.filter.authors!!.size <= 500) }
        assertEquals(many, asked.flatMapTo(mutableSetOf()) { it.filter.authors!! })
    }

    @Test
    fun followingSomeoneAsksOnlyForThatPersonsList() {
        val holder =
            object : RelayCursorHolder {
                override val relayCursors = RelayCursors()
            }
        val before = UserProfileQueryState(user, loadFollowers = false, loadZapsReceived = false, knownFollowers = friends, followersHeldBy = holder)
        keys.add(before)
        val sent = followers.updateFilter(before, null).orEmpty()
        assertEquals(listOf(holder), followers.cursorHoldersOf(before), "the holder, not the key, keeps the cursors")
        holder.relayCursors.newEose(relay, sent.map { FilterShape.of(it.filter) }, time = 1000)

        // The account follows one more person: a new key, the same holder.
        val newFriend = NostrSignerSync(KeyPair()).pubKey
        val after = UserProfileQueryState(user, loadFollowers = false, loadZapsReceived = false, knownFollowers = friends + newFriend, followersHeldBy = holder)
        keys.remove(before)
        keys.add(after)
        val windowed = CursorPlanner.window(followers.updateFilter(after, null).orEmpty(), followers.cursorHoldersOf(after).map { it.relayCursors })

        val fromScratch = windowed.filter { it.filter.since == null }
        assertEquals(listOf(listOf(newFriend)), fromScratch.map { it.filter.authors }, "only the new follow from scratch")
        assertEquals(
            friends.sorted(),
            windowed
                .single { it.filter.since == 1000L }
                .filter.authors
                ?.sorted(),
        )
    }
}
