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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.communities.actions.CommunityTemplates
import com.vitorpamplona.amethyst.commons.publicChats.actions.PublicChatTemplates
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.base.ChannelDataNorm
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.ModeratorTag
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.RelayTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesEvent
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.KindRuleTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.PubkeyRuleTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A community's Feed and Mod queue, and the channel directories, read over a fake relay. */
class CommunityLoaderTest {
    private val owner = NostrSignerInternal(KeyPair())
    private val moderator = NostrSignerInternal(KeyPair())
    private val member = NostrSignerInternal(KeyPair())
    private val spammer = NostrSignerInternal(KeyPair())
    private val home = relay("home")
    private val access = FakeRelayAccess()

    private suspend fun community(): CommunityDefinitionEvent =
        owner
            .sign<CommunityDefinitionEvent>(CommunityTemplates.definition("Cats", "about", listOf(ModeratorTag(moderator.pubKey, null, "moderator")), relays = listOf(RelayTag(home)), dTag = "cats"))
            .also { access.publish(home, it) }

    private suspend fun NostrSignerInternal.post(
        community: CommunityDefinitionEvent,
        text: String,
    ): CommentEvent = sign<CommentEvent>(CommentEvent.replyBuilder(text, EventHintBundle(community, home))).also { access.publish(home, it) }

    @Test
    fun approvedPostsAreTheFeedAndTheRestTheQueue() =
        runTest {
            val community = community()
            val waiting = member.post(community, "hello")
            val approved = member.post(community, "approved")
            val own = moderator.post(community, "by a moderator")
            val approval: Event = moderator.sign(CommunityTemplates.approval(EventHintBundle<Event>(approved), EventHintBundle(community)))
            // An approval by someone who may not approve changes nothing.
            val fake: Event = spammer.sign(CommunityTemplates.approval(EventHintBundle<Event>(waiting), EventHintBundle(community)))
            access.publish(home, approval, fake)

            val loaded = CommunityLoader(access).load(community, null)
            assertEquals(setOf(approved.id, own.id), loaded.approved.mapTo(HashSet()) { it.idHex })
            assertEquals(listOf(waiting.id), loaded.pending.map { it.idHex })
            assertTrue(home in loaded.queriedRelays)
        }

    @Test
    fun aBannedAuthorIsDroppedUnlessViolationsAreAskedFor() =
        runTest {
            val community = community()
            val spam = spammer.post(community, "spam")
            val fine = member.post(community, "fine")
            val rules: CommunityRulesEvent =
                owner.sign(
                    CommunityTemplates.rules(owner.pubKey, "cats", listOf(KindRuleTag(CommentEvent.KIND, null, null)), listOf(PubkeyRuleTag(spammer.pubKey, PubkeyRuleTag.Policy.DENY, null))),
                )
            access.publish(home, rules)

            assertEquals(listOf(fine.id), CommunityLoader(access).load(community, null).pending.map { it.idHex })
            assertEquals(
                setOf(fine.id, spam.id),
                CommunityLoader(access).load(community, null, hideRulesViolations = false).pending.mapTo(HashSet()) { it.idHex },
            )
        }

    @Test
    fun rulesByAStrangerDontCount() =
        runTest {
            val community = community()
            val forged: CommunityRulesEvent = spammer.sign(CommunityTemplates.rules(owner.pubKey, "cats", listOf(KindRuleTag(1, null, null))))
            access.publish(home, forged)
            assertEquals(null, CommunityLoader(access).rules(community))
        }

    @Test
    fun discoveryListsChannelsAndCommunitiesOfTheScope() =
        runTest {
            val community = community()
            val channel: ChannelCreateEvent = member.sign(PublicChatTemplates.create(ChannelDataNorm("Room", "", "", listOf(home))))
            val other: ChannelCreateEvent = spammer.sign(PublicChatTemplates.create(ChannelDataNorm("Spam", "", "", listOf(home))))
            access.publish(home, channel, other)

            val everyone = ChannelDiscoveryLoader(access).publicChats(setOf(home), ChannelDiscoveryLoader.Scope.Everyone, null, 10)
            assertEquals(setOf(channel.id, other.id), everyone.mapTo(HashSet()) { it.idHex })
            val byMember = ChannelDiscoveryLoader(access).publicChats(setOf(home), ChannelDiscoveryLoader.Scope.Authors(setOf(member.pubKey)), null, 10)
            assertEquals(listOf("Room"), byMember.map { it.info.name })

            val communities = ChannelDiscoveryLoader(access).communities(setOf(home), ChannelDiscoveryLoader.Scope.Everyone, null, 10)
            assertEquals(listOf(community.addressTag()), communities.map { it.idHex })
        }

    @Test
    fun channelEditsAreAskedOnlyForTheChannelsShown() =
        runTest {
            val channels: List<ChannelCreateEvent> = (1..3).map { member.sign(PublicChatTemplates.create(ChannelDataNorm("Room $it", "", "", listOf(home)))) }
            access.publish(home, *channels.toTypedArray())
            val shown = ChannelDiscoveryLoader(access).publicChats(setOf(home), ChannelDiscoveryLoader.Scope.Everyone, null, 1)
            val asked =
                access.requests
                    .flatMap { it.values.flatten() }
                    .mapNotNull { it.tags?.get("e") }
                    .flatten()
            assertEquals(shown.map { it.idHex }, asked)
        }
}
