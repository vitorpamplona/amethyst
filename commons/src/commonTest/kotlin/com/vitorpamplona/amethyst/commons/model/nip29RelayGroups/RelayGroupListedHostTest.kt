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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.GroupTag
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Joining a group seen only on a device-local address (the lab phone reads the relay through
 * `ws://127.0.0.1:7777`) wrote that loopback URL into kind 10009, where no other device can use it.
 */
class RelayGroupListedHostTest {
    private val loopback = RelayUrlNormalizer.normalize("ws://127.0.0.1:7777")
    private val lan = RelayUrlNormalizer.normalize("ws://192.168.0.12:7777")
    private val lab = RelayUrlNormalizer.normalize("ws://relay.interop-lab.test:7777")
    private val other = RelayUrlNormalizer.normalize("wss://groups.example.com")

    @Test
    fun aPublicHostIsListedAsItIs() {
        val group = GroupId("abc", lab)
        assertEquals(lab, listedHostFor(group, emptySet(), listOf(GroupId("abc", loopback), group)))
    }

    @Test
    fun aDeviceLocalHostGivesWayToTheHostOtherDevicesReach() {
        val seenOn = GroupId("abc", loopback)
        // An invite, a link or another member's list named the group on its public host.
        assertEquals(lab, listedHostFor(seenOn, emptySet(), listOf(seenOn, GroupId("abc", lab), GroupId("xyz", other))))
        // My own list (another device) already names it there.
        assertEquals(lab, listedHostFor(seenOn, setOf(GroupTag("abc", lab.url)), listOf(seenOn)))
        assertEquals(lab, listedHostFor(GroupId("abc", lan), emptySet(), listOf(GroupId("abc", lab))))
    }

    @Test
    fun aDeviceLocalHostStaysWhenNothingElseIsKnownOrItIsAmbiguous() {
        val seenOn = GroupId("abc", loopback)
        assertEquals(loopback, listedHostFor(seenOn, emptySet(), listOf(seenOn)))
        // Two public hosts with that id: which one is this group can't be told, so keep the one it was seen on.
        assertEquals(loopback, listedHostFor(seenOn, emptySet(), listOf(GroupId("abc", lab), GroupId("abc", other))))
        // The relay-wide group "_" exists on every relay: never another relay's.
        assertEquals(loopback, listedHostFor(GroupId("_", loopback), emptySet(), listOf(GroupId("_", lab))))
    }
}
