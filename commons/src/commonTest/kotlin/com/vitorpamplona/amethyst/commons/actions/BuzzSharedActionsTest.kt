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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.model.buzz.BuzzHeldAttestations
import com.vitorpamplona.amethyst.commons.model.buzz.ParsedAttestation
import com.vitorpamplona.amethyst.commons.model.mediaServers.buzzWorkspaceServer
import com.vitorpamplona.quartz.buzz.apPersonas.PersonaContent
import com.vitorpamplona.quartz.buzz.apPersonas.PersonaEvent
import com.vitorpamplona.quartz.buzz.oaOwnerAttestation.AttestationConditions
import com.vitorpamplona.quartz.buzz.oaOwnerAttestation.OwnerAttestation
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendEvent
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.GroupTag
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Buzz actions the app's screens and amy share: personas, attestations, jobs and the group list. */
class BuzzSharedActionsTest {
    private val me = NostrSignerInternal(KeyPair())

    @Test
    fun aPersonaEditKeepsWhatTheEditorDoesNotShow() =
        runTest {
            val first: PersonaEvent =
                me.sign(PersonaEvent.build(PersonaContent(displayName = "Ada", systemPrompt = "", model = "m1", respondToAllowlist = listOf("a".repeat(64))), "ada"))
            val fields = assertNotNull(AgentPersonas.fieldsOf(first))
            val edited: PersonaEvent = me.sign(AgentPersonas.template("ada", fields.copy(model = "m2", threadSessions = true), first))
            val content = edited.persona()
            assertEquals("m2", content.model)
            assertEquals("Ada", content.displayName)
            assertEquals(listOf("a".repeat(64)), content.respondToAllowlist)
            assertEquals("", content.systemPrompt, "a blank prompt keeps the form it had")
            assertTrue(content.isThreadSessionPolicy())
            assertTrue(edited.createdAt > first.createdAt)
            assertFailsWith<IllegalArgumentException> { AgentPersonas.template("Not A Slug", fields, null) }
        }

    @Test
    fun anAttestationIsHeldOnlyByTheKeyItNames() {
        val owner = KeyPair()
        val tag = OwnerAttestation.sign(me.pubKey, AttestationConditions(), owner).toTag()
        val json = tag.joinToString(",", "[", "]") { "\"$it\"" }
        assertIs<ParsedAttestation.Valid>(BuzzHeldAttestations.parse(json, me.pubKey))
        assertEquals(ParsedAttestation.NotForThisKey, BuzzHeldAttestations.parse(json, NostrSignerInternal(KeyPair()).pubKey))
        assertEquals(ParsedAttestation.NotAuthTag, BuzzHeldAttestations.parse("""["p","x"]""", me.pubKey))
        assertEquals(ParsedAttestation.NotJson, BuzzHeldAttestations.parse("auth", me.pubKey))
        assertEquals(ParsedAttestation.NotJson, BuzzHeldAttestations.parse("""{"auth":1}""", me.pubKey))
    }

    /** Buzz refuses a kind 30360 with any other tag ("invalid: malformed instruction"), the client tag included. */
    @Test
    fun aScheduledSendAndItsCancelCarryOnlyNipSlTags() =
        runTest {
            val tagging = NostrSignerWithClientTag(me, "Amethyst")
            val scheduled = BuzzActions.scheduleSend(tagging, eventTemplate<ChatEvent>(ChatEvent.KIND, "later") {}, at = 2_000_000_000L)
            assertEquals(
                listOf("alt", "d", "generation", "not_before"),
                scheduled.instruction.tags
                    .map { it[0] }
                    .sorted(),
            )
            assertEquals("Amethyst", scheduled.message.tags.single { it[0] == "client" }[1], "the message itself still names the client")
            assertEquals(scheduled.message.id, assertIs<ScheduledSendEvent>(scheduled.instruction).message()?.id)

            val stored = assertIs<ScheduledSendEvent>(scheduled.instruction)
            val cancel = BuzzActions.cancelSend(tagging, scheduled.sendId, stored)
            assertEquals(2L, cancel.generation())
            assertTrue(cancel.createdAt > stored.createdAt, "a cancel in the same second still replaces it")
            assertEquals(listOf("alt", "d", "generation"), cancel.tags.map { it[0] }.sorted())
            assertTrue(cancel.isCancel())
        }

    @Test
    fun anUpvoteNamesTheJobItsAuthorAndTheChannel() {
        val template = BuzzActions.jobUpvote("g1", "e".repeat(64), "b".repeat(64))
        assertEquals("+", template.content)
        assertEquals(setOf("e", "p", "k", "h"), template.tags.map { it[0] }.toSet())
        assertEquals("43001", template.tags.single { it[0] == "k" }[1])
    }

    @Test
    fun addingGroupsKeepsTheListAndSkipsTheOnesOnIt() =
        runTest {
            val current = SimpleGroupListEvent.create(listOf(GroupTag("a", "wss://r.example", "A")), listOf(GroupTag("b", "wss://r.example/", null)), me, createdAt = 1L)
            val added = assertNotNull(RelayGroupListActions.add(current, listOf(GroupTag("a", "wss://r.example/", null), GroupTag("b", "wss://r.example", null), GroupTag("c", "wss://r.example/", "C")), me))
            assertEquals(listOf("a", "c"), added.publicGroups().map { it.groupId })
            assertEquals(listOf("b"), added.privateGroups(me)?.map { it.groupId })
            assertNull(RelayGroupListActions.add(added, listOf(GroupTag("c", "wss://r.example/", null)), me))
        }

    @Test
    fun aWorkspacesMediaServerFollowsItsScheme() {
        assertEquals("https://w.example", buzzWorkspaceServer("wss://w.example/").baseUrl)
        assertEquals("http://127.0.0.1:7777", buzzWorkspaceServer("ws://127.0.0.1:7777/").baseUrl)
    }
}
