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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.actions.DeletionActions
import com.vitorpamplona.amethyst.commons.actions.ReplyActions
import com.vitorpamplona.amethyst.commons.actions.notes.NotePoll
import com.vitorpamplona.amethyst.commons.actions.notes.NotePollOption
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.defaults.DefaultNIP65RelaySet
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ScopeTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The routing policy extracted from `EventBroadcaster`, driven over a plain [EventCache]
 * the way amy drives it — the app runs the same code over its `LocalCache`.
 */
class BroadcastRelayPlannerTest {
    private val me = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000008".hexToByteArray()))

    private fun relay(name: String): NormalizedRelayUrl = RelayUrlNormalizer.normalizeOrNull("wss://$name.example.com")!!

    private val myOutbox = setOf(relay("my-outbox"))
    private val myInbox = setOf(relay("my-inbox"))
    private val myBroadcast = setOf(relay("my-broadcast"))
    private val everywhere = setOf(relay("index"), relay("popular"))
    private val bobInbox = relay("bob-inbox")
    private val bobOutbox = relay("bob-outbox")
    private val bobDm = relay("bob-dm")
    private val seenOn = relay("seen-on")

    private fun planner(
        cache: EventCache,
        installed: List<SlashCommandEvent> = emptyList(),
        joinedGroups: Map<String, Set<NormalizedRelayUrl>> = emptyMap(),
    ): BroadcastRelayPlanner {
        // Held, as the Account holds its own User: the cache keeps users weakly on the JVM, so a GC
        // between the test's lookup and the planner's dropped it, and "our own event" became a
        // stranger's with no relays (the CI failure of personalEventsSkipTheBroadcastList).
        val myUser = cache.getOrCreateUser(me.pubKey)
        return BroadcastRelayPlanner(
            cache,
            object : BroadcastRelaySource {
                override fun userProfile() = myUser

                override fun notificationRelays() = myInbox

                override fun broadcastRelays() = myBroadcast

                override fun outboxRelays() = myOutbox + myBroadcast

                override fun personalOutboxRelays() = myOutbox

                override fun everywhereRelays() = everywhere

                override fun invokedSlashCommands(event: Event) = installed.filter { it.isInvokedBy(event) }

                override fun joinedGroupHosts(groupId: String) = joinedGroups[groupId] ?: emptySet()
            },
        )
    }

    /** A cache that knows Bob's NIP-65 and DM relay lists and holds one note of his, seen on [seenOn]. */
    private suspend fun cacheWithBob(): Pair<EventCache, Note> {
        val cache = EventCache()
        val nip65 =
            AdvertisedRelayListEvent.create(
                listOf(
                    AdvertisedRelayInfo(bobInbox, AdvertisedRelayType.READ),
                    AdvertisedRelayInfo(bobOutbox, AdvertisedRelayType.WRITE),
                ),
                bob,
            )
        cache.justConsume(nip65, null, true)
        cache.justConsume(DmRelayListEvent.create(listOf(bobDm), bob), null, true)
        val note = bob.sign(TextNoteEvent.build("hi"))
        cache.justConsume(note, null, true)
        val bobNote = cache.getNoteIfExists(note.id)!!
        bobNote.addRelay(seenOn)
        return cache to bobNote
    }

    @Test
    fun aReactionReachesTheAuthorsInboxAndOurOutbox() =
        runTest {
            val (cache, bobNote) = cacheWithBob()
            val planner = planner(cache)
            val like = me.sign(ReactionEvent.build("+", EventHintBundle<Event>(bobNote.event!!)))
            cache.justConsumeMyOwnEvent(like)

            val relays = planner.computeRelayListToBroadcast(like)
            assertTrue(relays.containsAll(myOutbox), "our outbox: $relays")
            assertTrue(bobInbox in relays, "the author's inbox: $relays")
            assertTrue(myBroadcast.all { it in relays }, "a public reaction also goes to the broadcast list: $relays")
        }

    @Test
    fun aRepostUsesTheReactionRouting() =
        runTest {
            val (cache, bobNote) = cacheWithBob()
            val repost = me.sign(RepostEvent.build(EventHintBundle<Event>(bobNote.event!!)))

            val relays = planner(cache).computeMyReactionToNote(bobNote, repost)
            assertTrue(seenOn in relays, "where the note was seen: $relays")
            assertTrue(bobInbox in relays, "the author's inbox: $relays")
            assertTrue(relays.containsAll(myOutbox + myBroadcast), "our full outbox: $relays")
        }

    @Test
    fun aDeletionGoesToOurOutboxAndWhereTheTargetsWereSeen() =
        runTest {
            val cache = EventCache()
            val mine = me.sign(TextNoteEvent.build("oops"))
            cache.justConsume(mine, null, true)
            val note = cache.getNoteIfExists(mine.id)!!
            note.addRelay(seenOn)

            assertEquals(myOutbox + myBroadcast + seenOn, planner(cache).computeDeletionRelays(listOf(note)))
        }

    @Test
    fun aDeletedReplyAlsoReachesTheInboxesItNotified() =
        runTest {
            val (cache, bobNote) = cacheWithBob()
            val reply = ReplyActions.reply(bobNote, "hi bob", me, cache)
            cache.justConsumeMyOwnEvent(reply)
            val replyNote = cache.getNoteIfExists(reply.id)!!

            val relays = planner(cache).computeDeletionRelays(listOf(replyNote))
            assertTrue(relays.containsAll(myOutbox + myBroadcast), "our outbox: $relays")
            assertTrue(bobInbox in relays, "the reply sits in Bob's inbox: so must its deletion: $relays")
        }

    @Test
    fun aDeletedListDoesNotReachEveryoneItNames() =
        runTest {
            val cache = EventCache()
            val crowd = (1..(BroadcastRelayPlanner.MAX_ADDRESSED_PEOPLE + 1)).map { it.toString().padStart(64, '0') }
            val list = me.sign(TextNoteEvent.build("a list") { crowd.forEach { add(arrayOf("p", it)) } })
            cache.justConsume(list, null, true)
            val note = cache.getNoteIfExists(list.id)!!
            note.addRelay(seenOn)

            assertEquals(myOutbox + myBroadcast + seenOn, planner(cache).computeDeletionRelays(listOf(note)))
        }

    /** The app sends a follow set to our outbox alone, so its deletion has nobody else to reach. */
    @Test
    fun aDeletedFollowSetDoesNotReachTheFewItNames() =
        runTest {
            val (cache, bobNote) = cacheWithBob()
            val set = me.sign<Event>(1_700_000_000, 30000, arrayOf(arrayOf("d", "friends"), arrayOf("p", bobNote.author!!.pubkeyHex)), "")
            cache.justConsume(set, null, true)
            assertEquals(listOf(me.pubKey), BroadcastRelayPlanner.addressedPeople(set))
            val note = cache.getAddressableNoteIfExists(Address(30000, me.pubKey, "friends"))!!
            assertTrue(bobInbox !in planner(cache).computeDeletionRelays(listOf(note)))
        }

    @Test
    fun deletingGroupContentGoesToTheHostAloneWithTheGroupsHTag() =
        runTest {
            val cache = EventCache()
            val host = relay("group-host")
            val inGroup = me.sign(TextNoteEvent.build("members only") { hTag("pals") })
            cache.getOrCreateRelayGroupChannel(GroupId("pals", host))
            cache.justConsume(inGroup, host, true)
            val public = me.sign(TextNoteEvent.build("for everyone"))
            cache.justConsume(public, null, true)
            val notes = listOf(public, inGroup).map { cache.getNoteIfExists(it.id)!! }

            // The app's Account.delete and amy's delete both batch and route this way.
            val batches = DeletionActions.batches(notes) { it.event!! }
            assertEquals(2, batches.size, "a group's content gets its own kind:5")
            val (publicBatch, groupBatch) = batches
            val groupDeletion = me.sign(DeletionActions.template(groupBatch.map { it.event!! }))
            assertEquals("pals", groupDeletion.groupId(), "the group relay only takes events naming the group")
            assertEquals(null, me.sign(DeletionActions.template(publicBatch.map { it.event!! })).groupId())

            val planner = planner(cache)
            assertEquals(setOf(host), planner.computeDeletionRelays(groupBatch))
            assertEquals(myOutbox + myBroadcast, planner.computeDeletionRelays(publicBatch))
            // amy's DeletionActions.delete splits the same way.
            assertEquals(listOf(null, "pals"), DeletionActions.delete(listOf(inGroup, public), me).map { it.groupId() })
        }

    @Test
    fun aGiftWrapGoesOnlyToTheRecipientsDmInbox() =
        runTest {
            val (cache, _) = cacheWithBob()
            val wrap = GiftWrapEvent.create(me.sign(TextNoteEvent.build("secret")), bob.pubKey)
            assertEquals(setOf(bobDm), planner(cache).computeRelayListToBroadcast(wrap))
        }

    @Test
    fun aRelayListGoesEverywhere() =
        runTest {
            val cache = EventCache()
            val list = AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(relay("x"), AdvertisedRelayType.BOTH)), me)
            val relays = planner(cache).computeRelayListToBroadcast(list)
            assertTrue(relays.containsAll(everywhere + myBroadcast), "$relays")
        }

    @Test
    fun personalEventsSkipTheBroadcastList() =
        runTest {
            val cache = EventCache()
            val planner = planner(cache)
            cache.getOrCreateUser(me.pubKey)
            val settings = me.sign<Event>(1_700_000_000, 30078, arrayOf(arrayOf("d", "app-settings")), "{}")
            cache.justConsumeMyOwnEvent(settings)

            assertEquals(myOutbox, planner.computeRelayListToBroadcast(settings))
        }

    @Test
    fun aNoteThatTagsUsReachesOurOwnInbox() =
        runTest {
            val (cache, bobNote) = cacheWithBob()
            val planner = planner(cache)
            val reply = bob.sign(TextNoteEvent.build("hey") { add(arrayOf("p", me.pubKey)) })
            cache.justConsume(reply, null, true)
            assertTrue(planner.computeRelayListToBroadcast(reply).containsAll(myInbox))
        }

    @Test
    fun aRepositoryAnnouncementAndItsIssuesReachTheRepositoryRelays() =
        runTest {
            val (cache, _) = cacheWithBob()
            val planner = planner(cache)
            val repo =
                me.sign(
                    GitRepositoryEvent.build(
                        name = "repo",
                        description = null,
                        webUrls = emptyList(),
                        cloneUrls = emptyList(),
                        relays = listOf("wss://grasp.example.com", "not a relay"),
                        maintainers = emptyList(),
                        hashtags = emptyList(),
                        earliestUniqueCommit = null,
                        dTag = "repo",
                    ),
                )
            cache.justConsumeMyOwnEvent(repo)
            // The cache holds notes weakly: without this one a garbage collection loses the repository.
            val repoNote = cache.getOrCreateAddressableNote(repo.address())

            val repoRelays = planner.computeRelayListToBroadcast(repo)
            assertTrue(relay("grasp") in repoRelays, "a GRASP server only hosts what it holds: $repoRelays")
            assertTrue(repoRelays.containsAll(myOutbox), "our outbox: $repoRelays")

            val issue = bob.sign(GitIssueEvent.build("bug", "it broke", EventHintBundle(repo), emptyList(), emptyList()))
            val issueRelays = planner.computeRelayListToBroadcast(issue)
            assertTrue(relay("grasp") in issueRelays, "the relays the repository monitors for issues: $issueRelays")
            assertEquals(repo.id, repoNote.event?.id)
        }

    /** Bob's private repository (GRASP-08), monitored only on its own relay. */
    private suspend fun privateRepository(cache: EventCache): GitRepositoryEvent {
        val repo =
            bob.sign(
                GitRepositoryEvent.build(
                    name = "secret",
                    description = null,
                    webUrls = emptyList(),
                    cloneUrls = emptyList(),
                    relays = listOf("wss://grasp.example.com"),
                    maintainers = emptyList(),
                    hashtags = emptyList(),
                    earliestUniqueCommit = null,
                    dTag = "secret",
                ) { add(arrayOf("private", "true")) },
            )
        cache.justConsume(repo, null, true)
        return repo
    }

    @Test
    fun aPrivateRepositorysEventsStayOnItsRelaysEvenFarFromIt() =
        runTest {
            val (cache, _) = cacheWithBob()
            val planner = planner(cache)
            val repo = privateRepository(cache)
            val only = setOf(relay("grasp"))

            val issue = bob.sign(GitIssueEvent.build("bug", "it broke", EventHintBundle(repo), emptyList(), emptyList()))
            cache.justConsume(issue, null, true)
            val like = me.sign(ReactionEvent.build("+", EventHintBundle<Event>(issue)))
            cache.justConsumeMyOwnEvent(like)
            // Two levels down: a reaction to the reaction names no repository itself.
            val likeOfLike = me.sign(ReactionEvent.build("+", EventHintBundle<Event>(like)))
            assertEquals(only, planner.computeRelayListToBroadcast(likeOfLike))

            // A repost goes through the reaction routing, and stays too.
            val issueNote = cache.getNoteIfExists(issue.id)!!
            assertEquals(only, planner.computeMyReactionToNote(issueNote, me.sign(RepostEvent.build(EventHintBundle<Event>(issue)))))

            // The signed state names no repository: it is the one with its own d-tag.
            val state = bob.sign(GitRepositoryStateEvent.build("secret", listOf(RefTag.branch("main", "a".repeat(40))), "main"))
            assertEquals(only, planner.computeRelayListToBroadcast(state))
        }

    @Test
    fun anEventUnderARepositoryNotYetLoadedStaysWhereThatRepositoryWasSeen() =
        runTest {
            val (cache, _) = cacheWithBob()
            val planner = planner(cache)
            // The announcement is signed but never reaches this cache: it could be private.
            val repo = privateRepository(EventCache())
            val issue = bob.sign(GitIssueEvent.build("bug", "it broke", EventHintBundle(repo, relay("grasp")), emptyList(), emptyList()))
            cache.justConsume(issue, null, true)
            cache.getNoteIfExists(issue.id)!!.addRelay(seenOn)

            val like = me.sign(ReactionEvent.build("+", EventHintBundle<Event>(issue)))
            cache.justConsumeMyOwnEvent(like)
            val relays = planner.computeRelayListToBroadcast(like)
            assertTrue(myOutbox.none { it in relays }, "not to the outbox while the repository may be private: $relays")
            assertTrue(seenOn in relays || relay("grasp") in relays, "where the repository's events were seen: $relays")

            // Once a public announcement arrives, the usual routing applies.
            val publicRepo =
                bob.sign(
                    GitRepositoryEvent.build(
                        name = "secret",
                        description = null,
                        webUrls = emptyList(),
                        cloneUrls = emptyList(),
                        relays = listOf("wss://grasp.example.com"),
                        maintainers = emptyList(),
                        hashtags = emptyList(),
                        earliestUniqueCommit = null,
                        dTag = "secret",
                        createdAt = repo.createdAt + 1,
                    ),
                )
            cache.justConsume(publicRepo, null, true)
            assertTrue(planner.computeRelayListToBroadcast(like).containsAll(myOutbox), "public: the outbox again")
        }

    @Test
    fun aNoteThatOnlyNamesARepositoryCannotSteerItsReplies() =
        runTest {
            val (cache, _) = cacheWithBob()
            val planner = planner(cache)
            // A plain note naming a repository nobody has loaded, with a relay hint of its choosing.
            val bait = bob.sign(TextNoteEvent.build("look") { add(arrayOf("a", "30617:${"f".repeat(64)}:x", "wss://evil.example.com")) })
            cache.justConsume(bait, null, true)
            cache.getNoteIfExists(bait.id)!!.addRelay(seenOn)
            val like = me.sign(ReactionEvent.build("+", EventHintBundle<Event>(bait)))
            cache.justConsumeMyOwnEvent(like)
            val relays = planner.computeRelayListToBroadcast(like)
            assertTrue(relays.containsAll(myOutbox), "the usual routing: $relays")
            assertTrue(relay("evil") !in relays || relays.size > 1, "never only the note's hint: $relays")
        }

    @Test
    fun deletingAPrivateRepositorysEventStaysOnItsRelays() =
        runTest {
            val (cache, _) = cacheWithBob()
            val planner = planner(cache)
            val repo = privateRepository(cache)
            val issue = me.sign(GitIssueEvent.build("bug", "it broke", EventHintBundle(repo), emptyList(), emptyList()))
            cache.justConsumeMyOwnEvent(issue)
            val relays = planner.computeDeletionRelays(listOf(cache.getNoteIfExists(issue.id)!!))
            assertTrue(myOutbox.none { it in relays } && myBroadcast.none { it in relays }, "not the outbox: $relays")
            assertTrue(relay("grasp") in relays, "the repository's relay: $relays")
        }

    @Test
    fun anInvocationReachesTheExecutorsInbox() =
        runTest {
            val (cache, _) = cacheWithBob()
            val host = relay("bot-host")
            val ban = bob.sign(SlashCommandEvent.build("ban", "Ban", "", scopes = listOf(ScopeTag.OnRelay(host))))
            val bobNpub = bob.pubKey.hexToByteArray().toNpub()

            suspend fun relaysFor(
                text: String,
                installed: List<SlashCommandEvent>,
            ): Set<NormalizedRelayUrl> = planner(cache, installed).computeRelayListToBroadcast(me.sign(TextNoteEvent.build(text)))

            val byInstalled = relaysFor("/ban someone", listOf(ban))
            assertTrue(bobInbox in byInstalled && host in byInstalled)

            assertTrue(bobInbox in relaysFor("/ban@nostr:$bobNpub someone", emptyList()), "a targeted executor is reached, installed or not")

            assertFalse(bobInbox in relaysFor("/ban someone", emptyList()))
            assertFalse(bobInbox in relaysFor("not a /ban", listOf(ban)))
        }

    @Test
    fun aReplyToMyOwnInvocationDoesNotGoToTheCommandsRelays() =
        runTest {
            val (cache, _) = cacheWithBob()
            val host = relay("bot-host")
            val ban = bob.sign(SlashCommandEvent.build("ban", "Ban", "", scopes = listOf(ScopeTag.OnRelay(host))))
            val invocation = me.sign(TextNoteEvent.build("/ban someone"))
            cache.justConsume(invocation, null, true)
            val reply = me.sign(TextNoteEvent.build("done", replyingTo = EventHintBundle(invocation)))

            val planner = planner(cache, listOf(ban))
            assertTrue(host in planner.computeRelayListToBroadcast(invocation))
            assertFalse(host in planner.computeRelayListToBroadcast(reply), "the invocation it links to was sent when it was written")
        }

    @Test
    fun aGroupsInvocationStaysInTheGroupEvenWhenItsHostIsUnknown() =
        runTest {
            val (cache, _) = cacheWithBob()
            val ban = bob.sign(SlashCommandEvent.build("ban", "Ban", "", scopes = listOf(ScopeTag.OnRelay(relay("bot-host")))))
            val inGroup = me.sign(TextNoteEvent.build("/ban someone") { add(arrayOf("h", "secret-group")) })

            val relays = planner(cache, listOf(ban)).computeRelayListToBroadcast(inGroup)

            assertFalse(relay("bot-host") in relays || bobInbox in relays, "sent to $relays")
        }

    /** What [event] and its text give away about us: our key, and every relay only we would have named. */
    private fun tracesOfUs(template: EventTemplate<*>): List<String> {
        val hints = findNostrUris(template.content).flatMap { ((it as? NEvent)?.relay ?: (it as? NProfile)?.relay).orEmpty() }.map { it.url }
        val values = template.tags.flatMap { it.toList() } + hints
        return values.filter { value -> me.pubKey in value || (myOutbox + myInbox + myBroadcast).any { it.url == value } }
    }

    @Test
    fun anAnonymousPollReadsItsAnswersFromNoRelayOfOurs() =
        runTest {
            val cache = EventCache()
            val poll = NotePoll.Choice(listOf(NotePollOption("a", "yes"), NotePollOption("b", "no")), null, myOutbox.toList())
            val template = NotePostBuilder(cache).build(NotePostOptions("who?", poll = poll))!!

            val anonymous = planner(cache).anonymous(template)

            assertEquals(emptyList(), tracesOfUs(anonymous))
            assertEquals(DefaultNIP65RelaySet.map { it.url }, anonymous.tags.filter { it[0] == "relay" }.map { it[1] })
            assertEquals(anonymous.tags.map { it.toList() }, planner(cache).anonymous(anonymous).tags.map { it.toList() })
        }

    @Test
    fun anAnonymousReplyDoesNotHintAtOurRelays() =
        runTest {
            val (cache, _) = cacheWithBob()
            // Seen only on our inbox, so that is the hint the composer writes.
            val seenHere = bob.sign(TextNoteEvent.build("seen here"))
            cache.justConsume(seenHere, null, true)
            val note = cache.getNoteIfExists(seenHere.id)!!
            note.addRelay(myInbox.first())
            val ownPack = "30030:${me.pubKey}:mine"
            val template =
                NotePostBuilder(cache, emojiTags = { listOf(EmojiUrlTag("wave", "https://example.com/w.png", Address.parse(ownPack))) })
                    .build(NotePostOptions(":wave: nostr:${NEvent.create(seenHere.id, bob.pubKey, 1, myInbox.first())}", replyingTo = note, threadNotes = listOf(note), audience = listOf(note.author!!)))!!
            assertTrue(tracesOfUs(template).size >= 3, "the composer's own: ${template.tags.map { it.toList() }}")

            val anonymous = planner(cache).anonymous(template)

            assertEquals(emptyList(), tracesOfUs(anonymous))
            assertTrue(anonymous.tags.any { it[0] == "e" && it[1] == seenHere.id && it[3] == "root" }, "still a reply: ${anonymous.tags.map { it.toList() }}")
            assertEquals(seenHere.id, (findNostrUris(anonymous.content).single() as NEvent).hex)
            assertEquals(listOf("emoji", "wave", "https://example.com/w.png"), anonymous.tags.single { it[0] == "emoji" }.toList())
        }

    @Test
    fun anAnonymousPostKeepsAHintToWhereItsAuthorWrites() =
        runTest {
            val (cache, bobNote) = cacheWithBob()
            val template = NotePostBuilder(cache).build(NotePostOptions("hi", replyingTo = bobNote, threadNotes = listOf(bobNote), audience = listOf(bobNote.author!!)))!!

            assertEquals(template.tags.map { it.toList() }, planner(cache).anonymous(template).tags.map { it.toList() })
        }

    private val groupHost = relay("group-host")
    private val groupIdHex = "99adeb10-8c2f-449e-bdfd-71c4db5bf1c5"

    /** A cache that knows Bob, his group message in [groupIdHex] hosted on [groupHost], and that group's channel. */
    private suspend fun cacheWithGroupMessage(): Pair<EventCache, Note> {
        val (cache, _) = cacheWithBob()
        cache.getOrCreateRelayGroupChannel(GroupId(groupIdHex, groupHost))
        val message = bob.sign(ChatEvent.build("in the room") { add(arrayOf("h", groupIdHex)) })
        cache.justConsume(message, groupHost, true)
        return cache to cache.getNoteIfExists(message.id)!!
    }

    @Test
    fun aGroupMessageGoesOnlyToTheGroupsHost() =
        runTest {
            val (cache, _) = cacheWithGroupMessage()
            val mine = me.sign(ChatEvent.build("hi") { add(arrayOf("h", groupIdHex)) })
            cache.justConsumeMyOwnEvent(mine)
            assertEquals(setOf(groupHost), planner(cache).computeRelayListToBroadcast(mine))
        }

    @Test
    fun aReactionToAGroupMessageGoesOnlyToTheGroupsHost() =
        runTest {
            val (cache, groupNote) = cacheWithGroupMessage()
            val like = me.sign(ReactionEvent.build("+", EventHintBundle<Event>(groupNote.event!!)) { add(arrayOf("h", groupIdHex)) })
            cache.justConsumeMyOwnEvent(like)
            assertEquals(setOf(groupHost), planner(cache).computeRelayListToBroadcast(like))
        }

    @Test
    fun aRepostOfAGroupMessageGoesOnlyToTheGroupsHost() =
        runTest {
            val (cache, groupNote) = cacheWithGroupMessage()
            val repost = me.sign(RepostEvent.build(EventHintBundle<Event>(groupNote.event!!)))
            assertEquals(setOf(groupHost), planner(cache).computeMyReactionToNote(groupNote, repost))
        }

    @Test
    fun aGroupMessageCanBeRepostedOnAHostThatTakesReposts() =
        runTest {
            BuzzRelayDialect.clearForTesting()
            val (cache, groupNote) = cacheWithGroupMessage()
            val planner = planner(cache)
            assertTrue(planner.canRepost(groupNote), "a plain NIP-29 host (geode, relay29) takes kind 16")
            val repost = me.sign(GenericRepostEvent.build(EventHintBundle<Event>(groupNote.event!!)) { hTag(groupIdHex) })
            assertFalse(planner.isRefusedByGroupHost(setOf(groupHost), repost))
            val (_, publicNote) = cacheWithBob()
            assertTrue(planner(cache).canRepost(publicNote), "a note outside any group")
        }

    @Test
    fun aBuzzChannelsMessageCanNotBeReposted() =
        runTest {
            BuzzRelayDialect.clearForTesting()
            try {
                val (cache, groupNote) = cacheWithGroupMessage()
                BuzzRelayDialect.mark(groupHost)
                val planner = planner(cache)
                assertFalse(planner.canRepost(groupNote), "Buzz refuses kinds 6 and 16")
                val repost = me.sign(GenericRepostEvent.build(EventHintBundle<Event>(groupNote.event!!)) { hTag(groupIdHex) })
                val relays = planner.computeMyReactionToNote(groupNote, repost)
                assertEquals(setOf(groupHost), relays)
                assertTrue(planner.isRefusedByGroupHost(relays, repost), "the broadcaster refuses it with a notice")
                val like = me.sign(ReactionEvent.build("+", EventHintBundle<Event>(groupNote.event!!)) { hTag(groupIdHex) })
                assertFalse(planner.isRefusedByGroupHost(relays, like), "Buzz takes reactions")
                // A stray copy of the channel on a plain relay (a member's outbox) changes nothing.
                assertTrue(planner.isRefusedByGroupHost(relays + relay("other-host"), repost))
                cache.getOrCreateRelayGroupChannel(GroupId(groupIdHex, relay("stray-copy")))
                assertFalse(planner.canRepost(groupNote), "the stray host doesn't make it repostable")
            } finally {
                BuzzRelayDialect.clearForTesting()
            }
        }

    @Test
    fun aGroupMessageWithNoKnownHostCanNotBeReposted() =
        runTest {
            val cache = EventCache()
            val message = bob.sign(ChatEvent.build("where?") { add(arrayOf("h", "nowhere")) })
            cache.justConsume(message, null, true)
            assertFalse(planner(cache).canRepost(cache.getNoteIfExists(message.id)!!))
        }

    @Test
    fun deletingAGroupMessageGoesOnlyToTheGroupsHost() =
        runTest {
            val (cache, _) = cacheWithGroupMessage()
            val mine = me.sign(ChatEvent.build("oops") { add(arrayOf("h", groupIdHex)) })
            cache.justConsume(mine, groupHost, true)
            val note = cache.getNoteIfExists(mine.id)!!
            // A copy seen elsewhere (a leaked one, say) does not widen where the deletion goes.
            note.addRelay(seenOn)
            assertEquals(setOf(groupHost), planner(cache).computeDeletionRelays(listOf(note)))
        }

    /** Bob's message in [groupIdHex], loaded with no relay and no channel: a store hit, say. */
    private suspend fun cacheWithUnhostedGroupMessage(): Pair<EventCache, Note> {
        val (cache, _) = cacheWithBob()
        val message = bob.sign(ChatEvent.build("in the room") { add(arrayOf("h", groupIdHex)) })
        cache.justConsume(message, null, true)
        return cache to cache.getNoteIfExists(message.id)!!
    }

    @Test
    fun aRepostOfAGroupMessageWithNoCachedRoomGoesToTheJoinedListsHost() =
        runTest {
            val (cache, groupNote) = cacheWithUnhostedGroupMessage()
            val repost = me.sign(RepostEvent.build(EventHintBundle<Event>(groupNote.event!!)))
            val planner = planner(cache, joinedGroups = mapOf(groupIdHex to setOf(groupHost)))
            assertEquals(setOf(groupHost), planner.computeMyReactionToNote(groupNote, repost))
        }

    @Test
    fun deletingAGroupMessageWithNoCachedRoomGoesToTheJoinedListsHost() =
        runTest {
            val (cache, _) = cacheWithBob()
            val mine = me.sign(ChatEvent.build("oops") { add(arrayOf("h", groupIdHex)) })
            cache.justConsume(mine, null, true)
            val note = cache.getNoteIfExists(mine.id)!!
            val planner = planner(cache, joinedGroups = mapOf(groupIdHex to setOf(groupHost)))
            assertEquals(setOf(groupHost), planner.computeDeletionRelays(listOf(note)))
        }

    @Test
    fun aGroupDeletionWithNoKnownHostIsUnroutable() =
        runTest {
            val (cache, _) = cacheWithBob()
            val mine = me.sign(ChatEvent.build("oops") { add(arrayOf("h", groupIdHex)) })
            cache.justConsume(mine, null, true)
            val note = cache.getNoteIfExists(mine.id)!!
            val planner = planner(cache)
            val relays = planner.computeDeletionRelays(listOf(note))
            assertEquals(emptySet(), relays)
            assertTrue(planner.isUnroutableGroupEvent(relays, null, listOf(note)))
        }

    @Test
    fun aReactionToAGroupMessageWithNoCachedRoomGoesWhereTheMessageWasSeen() =
        runTest {
            val (cache, groupNote) = cacheWithUnhostedGroupMessage()
            groupNote.addRelay(groupHost)
            val like = me.sign(ReactionEvent.build("+", EventHintBundle<Event>(groupNote.event!!)) { add(arrayOf("h", groupIdHex)) })
            cache.justConsumeMyOwnEvent(like)
            assertEquals(setOf(groupHost), planner(cache).computeRelayListToBroadcast(like))
        }

    @Test
    fun aReactionToAGroupMessageWithNoKnownHostNeverGoesToTheOutbox() =
        runTest {
            val (cache, groupNote) = cacheWithUnhostedGroupMessage()
            val like = me.sign(ReactionEvent.build("+", EventHintBundle<Event>(groupNote.event!!)) { add(arrayOf("h", groupIdHex)) })
            cache.justConsumeMyOwnEvent(like)
            val planner = planner(cache)
            val relays = planner.computeRelayListToBroadcast(like)
            assertEquals(emptySet(), relays)
            assertTrue(planner.isUnroutableGroupEvent(relays, like))
        }
}
