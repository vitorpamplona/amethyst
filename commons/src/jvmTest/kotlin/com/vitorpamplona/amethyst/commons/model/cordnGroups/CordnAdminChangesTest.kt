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
import kotlin.test.assertFailsWith

class CordnAdminChangesTest {
    private val me = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val carol = "c".repeat(64)

    @Test
    fun anyMemberOfAnEgalitarianGroupMayNameAdmins() {
        assertEquals(CordnAdminChanges.Change(listOf(me), costsMe = false), CordnAdminChanges.makeAdmin(emptyList(), me, me))
        // Naming only somebody else ends this account's say: the screen confirms first.
        assertEquals(CordnAdminChanges.Change(listOf(bob), costsMe = true), CordnAdminChanges.makeAdmin(emptyList(), bob, me))
    }

    @Test
    fun onlyAnAdminMayChangeTheListOnceItHasOne() {
        assertEquals(CordnAdminChanges.Change(listOf(me, bob), costsMe = false), CordnAdminChanges.makeAdmin(listOf(me), bob, me))
        assertEquals(CordnAdminChanges.NotAllowed, CordnAdminChanges.makeAdmin(listOf(bob), carol, me))
        assertEquals(CordnAdminChanges.NotAllowed, CordnAdminChanges.removeAdmin(listOf(bob, carol), carol, me))
        assertEquals(CordnAdminChanges.NotAllowed, CordnAdminChanges.makeAdmin(listOf(me, bob), bob, me))
    }

    @Test
    fun theLastAdminCannotBeRemoved() {
        assertEquals(CordnAdminChanges.LastAdmin, CordnAdminChanges.removeAdmin(listOf(me), me, me))
        assertEquals(CordnAdminChanges.LastAdmin, CordnAdminChanges.removeAdmin(listOf(bob), bob, bob))
    }

    @Test
    fun steppingDownIsConfirmedAndRemovingSomebodyElseIsNot() {
        assertEquals(CordnAdminChanges.Change(listOf(bob), costsMe = true), CordnAdminChanges.removeAdmin(listOf(me, bob), me, me))
        assertEquals(CordnAdminChanges.Change(listOf(me), costsMe = false), CordnAdminChanges.removeAdmin(listOf(me, bob), bob, me))
        assertEquals(CordnAdminChanges.NotAllowed, CordnAdminChanges.removeAdmin(listOf(me, bob), carol, me))
    }

    @Test
    fun aChangeIsAppliedToTheListTheGroupHasWhenItCommits() {
        // The screen offered "make Bob admin" off [me]; Carol was named meanwhile.
        val makeBob = CordnAdminChanges.Request(bob, making = true)
        assertEquals(listOf(me, carol, bob), makeBob.applyTo(listOf(me, carol), me, confirmedCost = false), "Carol kept")

        val removeBob = CordnAdminChanges.Request(bob, making = false)
        assertEquals(listOf(me, carol), removeBob.applyTo(listOf(me, bob, carol), me, confirmedCost = false))

        // Made by someone else already, or a list that would now cost this account a role
        // nobody confirmed giving up: nothing goes out.
        assertFailsWith<CordnAdminChanges.StaleChange> { makeBob.applyTo(listOf(me, bob), me, confirmedCost = false) }
        assertFailsWith<CordnAdminChanges.StaleChange> { makeBob.applyTo(emptyList(), me, confirmedCost = false) }
        assertEquals(listOf(bob), makeBob.applyTo(emptyList(), me, confirmedCost = true))
    }
}
