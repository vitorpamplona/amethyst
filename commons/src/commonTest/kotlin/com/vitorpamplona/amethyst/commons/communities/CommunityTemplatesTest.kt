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
package com.vitorpamplona.amethyst.commons.communities

import com.vitorpamplona.amethyst.commons.communities.actions.CommunityTemplates
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.ModeratorTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesEvent
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.KindRuleTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The community events the app (through `Account`) and `amy community` both build. */
class CommunityTemplatesTest {
    private val owner = "1".repeat(64)
    private val mod = "2".repeat(64)
    private val author = "3".repeat(64)
    private val relayA = RelayUrlNormalizer.normalizeOrNull("wss://a.example")!!
    private val relayB = RelayUrlNormalizer.normalizeOrNull("wss://b.example")!!
    private val relayC = RelayUrlNormalizer.normalizeOrNull("wss://c.example")!!

    private val community =
        CommunityDefinitionEvent(
            "c".repeat(64),
            owner,
            1,
            arrayOf(arrayOf("d", "cats"), arrayOf("name", "Cats"), arrayOf("p", mod, "", "moderator"), arrayOf("relay", relayB.url)),
            "",
            "0".repeat(128),
        )

    @Test
    fun aDefinitionListsEachModeratorOnce() {
        val template = CommunityTemplates.definition(" Cats ", "about", listOf(ModeratorTag(mod, null, "moderator"), ModeratorTag(mod, null, "moderator")), dTag = "cats")
        assertEquals("cats", template.tags.first { it[0] == "d" }[1])
        assertEquals("Cats", template.tags.first { it[0] == "name" }[1])
        assertEquals(listOf(mod), template.tags.filter { it[0] == "p" }.map { it[1] })
        assertTrue(template.tags.none { it[0] == "image" || it[0] == "rules" })
    }

    @Test
    fun anApprovalCarriesThePostAndPointsAtTheCommunity() {
        val post = Event("e".repeat(64), author, 2, 1, arrayOf(arrayOf("a", "34550:$owner:cats")), "hello", "0".repeat(128))
        val template = CommunityTemplates.approval(EventHintBundle(post), EventHintBundle(community))
        assertTrue(template.content.contains("hello"))
        assertTrue(template.tags.any { it[0] == "a" && it[1] == "34550:$owner:cats" })
        assertTrue(template.tags.any { it[0] == "e" && it[1] == post.id })
        assertTrue(template.tags.any { it[0] == "p" && it[1] == author })
    }

    @Test
    fun anApprovalGoesToTheCommunitysRelaysAndTheAuthorsInbox() {
        assertEquals(setOf(relayA, relayB, relayC), CommunityTemplates.approvalRelays(setOf(relayA), community, emptyList(), listOf(relayC)))
    }

    @Test
    fun anEditKeepsWhatIsLeftOut() {
        val tags = arrayOf(arrayOf("d", "cats"), arrayOf("name", "Cats"), arrayOf("description", "about"), arrayOf("image", "https://i.example/c.png", "10x10"), arrayOf("p", mod, relayA.url, "moderator"), arrayOf("relay", relayB.url, "author"), arrayOf("custom", "x"))
        val current = CommunityDefinitionEvent("c".repeat(64), owner, 1, tags, "body", "0".repeat(128))

        val renamed = CommunityTemplates.editDefinition(current, name = "Dogs")
        assertEquals("body", renamed.content)
        assertTrue(renamed.createdAt > current.createdAt)
        assertEquals(listOf("name", "Dogs"), renamed.tags.single { it[0] == "name" }.toList())
        tags.filter { it[0] != "name" }.forEach { kept -> assertEquals(kept.toList(), renamed.tags.single { it[0] == kept[0] }.toList()) }

        val cleared = CommunityTemplates.editDefinition(current, image = "", moderators = emptyList())
        assertTrue(cleared.tags.none { it[0] == "image" || it[0] == "p" })
        assertEquals("Cats", cleared.tags.single { it[0] == "name" }[1])
    }

    @Test
    fun aQuotaWithoutASizeLimitIsNotReadAsOne() {
        val template = CommunityTemplates.rules(owner, "cats", listOf(KindRuleTag(1111, null, 5), KindRuleTag(30023, 900, null)))
        val rules = CommunityRulesEvent("c".repeat(64), owner, 1, template.tags, "", "0".repeat(128))
        assertEquals(listOf(Triple(1111, null, 5), Triple(30023, 900, null)), rules.kindRules().map { Triple(it.kind, it.maxBytes, it.maxPerAuthorPerDay) })
        assertEquals("cats", template.tags.first { it[0] == "d" }[1])
    }

    @Test
    fun newRulesKeepTheTagsTheyDoNotKnow() {
        val first = CommunityTemplates.rules(owner, "cats", listOf(KindRuleTag(1111, 10, null)), maxEventSize = 5)
        val previous = CommunityRulesEvent("1".repeat(64), owner, 1, first.tags + arrayOf(arrayOf("x-other", "1")), "", "")
        val next = CommunityTemplates.rules(owner, "cats", listOf(KindRuleTag(1111, 20, null)), previous = previous)
        assertEquals(listOf("20"), next.tags.filter { it[0] == "k" }.map { it[2] })
        assertEquals(1, next.tags.count { it[0] == "x-other" })
        assertEquals(1, next.tags.count { it[0] == "a" })
        assertTrue(next.tags.none { it[0] == "max_event_size" })
    }
}
