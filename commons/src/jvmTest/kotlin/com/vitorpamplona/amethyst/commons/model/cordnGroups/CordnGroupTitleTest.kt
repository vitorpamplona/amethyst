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
package com.vitorpamplona.amethyst.commons.model.cordnGroups

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CordnGroupTitleTest {
    private val me = "a".repeat(64)
    private val alice = "b".repeat(64)
    private val bob = "c".repeat(64)

    @Test
    fun anExplicitNameWins() {
        assertEquals(CordnGroupTitle.Named("Book club"), CordnGroupTitle.of("Book club", listOf(me, alice), me))
    }

    @Test
    fun aNamelessTwoMemberGroupIsTheOtherMember() {
        // cordn-web's "Start chat" makes a group with name '' and invites one person.
        assertEquals(CordnGroupTitle.Person(alice), CordnGroupTitle.of("", listOf(me, alice), me))
        assertEquals(CordnGroupTitle.Person(alice), CordnGroupTitle.of(null, listOf(alice, me), me))
        assertEquals(CordnGroupTitle.Person(alice), CordnGroupTitle.of("   ", listOf(alice, me), me))
    }

    @Test
    fun theOtherMemberIsCaseInsensitiveAndDeduplicated() {
        assertEquals(CordnGroupTitle.Person(alice), CordnGroupTitle.of(null, listOf(me.uppercase(), alice, alice), me))
    }

    @Test
    fun aLegacyDirectChatNameNamesItsTarget() {
        // Older cordn-web DMs carried ":direct_chat:<pubkey>" as the group name.
        assertEquals(CordnGroupTitle.Person(bob), CordnGroupTitle.of(":direct_chat:$bob", listOf(me), me))
        // Its roster still wins once it has one other member, as in cordn-web.
        assertEquals(CordnGroupTitle.Person(alice), CordnGroupTitle.of(":direct_chat:$bob", listOf(me, alice), me))
    }

    @Test
    fun aNamelessBiggerGroupIsTitledByItsFirstOtherMemberPlusTheRest() {
        // cordn-web's "Alice +2" (chatGroupDisplay.ts, resolveMemberDisplayName): the first other
        // member in member order, then how many others.
        assertEquals(CordnGroupTitle.People(alice, 1), CordnGroupTitle.of(null, listOf(me, alice, bob), me))
        assertEquals(CordnGroupTitle.People(bob, 1), CordnGroupTitle.of("", listOf(bob, me, alice), me))
        assertEquals(CordnGroupTitle.People(alice, 1), CordnGroupTitle.of(":direct_chat:$bob", listOf(me, alice, bob), me))
        assertNull(CordnGroupTitle.of(null, listOf(me, alice, bob), me).personOrNull())
    }

    @Test
    fun aNamelessGroupWithNoOneElseIsUntitled() {
        assertEquals(CordnGroupTitle.Untitled, CordnGroupTitle.of(null, listOf(me), me))
        assertEquals(CordnGroupTitle.Untitled, CordnGroupTitle.of(":direct_chat:nothex", emptyList(), me))
    }

    @Test
    fun isDirectIsExactlyTwoMembers() {
        assertEquals(true, CordnGroupTitle.isDirect(listOf(me, alice)))
        assertEquals(false, CordnGroupTitle.isDirect(listOf(me, alice, bob)))
        assertNull(CordnGroupTitle.of("x", listOf(me), me).personOrNull())
    }
}
