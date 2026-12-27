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
package com.vitorpamplona.amethyst.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The offline half of the group and public-chat verbs (`chat`, `geochat`, `community`, `relaygroup`,
 * `relay-member`): argument errors exit 2 before any account or relay is touched.
 */
class GroupAndChatVerbsTest {
    private val id = "a".repeat(64)
    private val relay = "wss://relay.example"

    private fun assertBadArgs(vararg argv: String) {
        val r = amy(*argv)
        assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
        assertTrue(r.stderr.contains("bad_args"), r.stderr)
    }

    @Test
    fun chatRefusesBadArguments() {
        assertBadArgs("chat")
        assertBadArgs("chat", "create")
        assertBadArgs("chat", "create", "--name", " ")
        assertBadArgs("chat", "create", "--name", "N", "--channel-relays", "not a url")
        assertBadArgs("chat", "create", "--name", "N", "stray")
        assertBadArgs("chat", "edit", id)
        assertBadArgs("chat", "edit", id, "--nme", "N")
        assertBadArgs("chat", "join")
        assertBadArgs("chat", "join", "nonsense")
        assertBadArgs("chat", "leave", id, "extra")
        assertBadArgs("chat", "mute", "room@$relay")
        assertBadArgs("chat", "listen", id, "--seconds", "0")
        assertBadArgs("chat", "list", id, "--since", "yesterday")
        assertBadArgs("chat", "browse", "--following", "--hashtag", "cats")
        assertBadArgs("chat", "browse", "--limit", "0")
        assertBadArgs("chat", "send", id, "hi", "--geohash", "ail")
        assertBadArgs("chat", "hide-message", id)
        assertBadArgs("chat", "mute-user", id)
    }

    @Test
    fun geochatRefusesBadArguments() {
        assertBadArgs("geochat", "join")
        assertBadArgs("geochat", "join", "ailo")
        assertBadArgs("geochat", "react", "u4pr")
        assertBadArgs("geochat", "react", "u4pr", "nope")
        assertBadArgs("geochat", "react", "u4pr", id, "+", "extra")
        assertBadArgs("geochat", "listen", "u4pr", "--secnds", "1")
        assertBadArgs("geochat", "presence")
        assertBadArgs("geochat", "relays", "ailo")
        assertBadArgs("geochat", "cells", "91,0")
        assertBadArgs("geochat", "cells", "1")
    }

    @Test
    fun geochatCellsGoFromContinentToBuilding() {
        val r = amy("--json", "geochat", "cells", "57.64911,10.40744")
        assertEquals(0, r.exit, r.stderr)
        val cells = JsonNode.parse(r.stdout.trim())["cells"]
        assertTrue(r.stdout.contains("\"u4pruydq\""), r.stdout)
        assertTrue(cells.toString().contains("continent"), r.stdout)
        assertEquals(0, amy("--json", "geochat", "cells", "-33.8,151.2").exit)
    }

    @Test
    fun communityRefusesBadArguments() {
        assertBadArgs("community")
        assertBadArgs("community", "define")
        assertBadArgs("community", "define", "--d", "x", "--name", " ")
        assertBadArgs("community", "define", "--d", "x", "--name", "N", "--community-relays", "$relay#moderators")
        assertBadArgs("community", "define", "--d", "x", "--name", "N", "--nojoin")
        assertBadArgs("community", "show")
        assertBadArgs("community", "feed", "cats", "--limit", "0")
        assertBadArgs("community", "queue", "cats", "extra")
        assertBadArgs("community", "join")
        assertBadArgs("community", "joined", "extra")
        assertBadArgs("community", "post", "cats")
        assertBadArgs("community", "post", "cats", " ")
        assertBadArgs("community", "approve", "cats")
        assertBadArgs("community", "approve", "cats", "nope")
        assertBadArgs("community", "rules")
        assertBadArgs("community", "rules", "cats", "--kind", "abc")
        assertBadArgs("community", "rules", "cats", "--kind", "1:2:3:4")
        assertBadArgs("community", "rules", "cats", "--wot", "npub1x")
        assertBadArgs("community", "rules", "cats", "--max-size", "-1")
    }

    @Test
    fun relaygroupRefusesBadArguments() {
        assertBadArgs("relaygroup", "list", "add", relay)
        assertBadArgs("relaygroup", "list", "stray")
        assertBadArgs("relaygroup", "browse")
        assertBadArgs("relaygroup", "tree", relay, "extra")
        assertBadArgs("relaygroup", "discover", "--hashtag", "cats", "--following")
        assertBadArgs("relaygroup", "discover", "--geohash", "ail")
        assertBadArgs("relaygroup", "create", relay, "--name", "N", "--geohash", "ail")
        assertBadArgs("relaygroup", "edit", relay, "g", "--private", "--public")
        assertBadArgs("relaygroup", "edit", relay, "g", "--hidden", "--visible")
        assertBadArgs("relaygroup", "edit", relay, "g", "--parent", "p", "--root")
        assertBadArgs("relaygroup", "edit", relay, "g", "--unlisted", "maybe")
        assertBadArgs("relaygroup", "thread", relay, "g", "text")
        assertBadArgs("relaygroup", "threads", relay, "g", "--limit", "0")
        assertBadArgs("relaygroup", "await")
        assertBadArgs("relaygroup", "await", "message", relay)
        assertBadArgs("relaygroup", "await", "member", relay, "g", "--timeout", "0")
        assertBadArgs("relaygroup", "move", relay, "g")
        assertBadArgs("relaygroup", "move", relay, "g", "$relay/")
        assertBadArgs("relaygroup", "moved", relay)
        assertBadArgs("relaygroup", "invite", relay, "g", "--code", " ")
        assertBadArgs("relaygroup", "put-user", relay, "g", " , ")
        assertBadArgs("relaygroup", "remove-user", relay, "g", "u", "extra")
        assertBadArgs("relaygroup", "log", relay, "g", "--limit", "0")
        assertBadArgs("relaygroup", "leave", relay, "g", "extra")
        assertBadArgs("relaygroup", "archive", relay)
    }

    @Test
    fun relayMemberRefusesBadArguments() {
        assertBadArgs("relay-member", "list")
        assertBadArgs("relay-member", "list", relay, "extra")
        assertBadArgs("relay-member", "leave", relay, "extra")
    }

    @Test
    fun helpListsEveryVerb() {
        val verbs =
            mapOf(
                "chat" to listOf("create", "edit", "join | leave", "joined", "listen", "browse", "mute | unmute", "hide-message", "mute-user"),
                "geochat" to listOf("react", "presence", "join | leave", "joined", "relays", "cells"),
                "community" to listOf("show", "feed", "queue", "browse", "join | leave", "joined", "post", "rules"),
                "relaygroup" to listOf("tree", "discover", "share", "thread ", "threads", "await message", "archive|unarchive", "requests", "log", "participants", "moved", "move ", "list add|remove"),
                "relay-member" to listOf("list"),
            )
        verbs.forEach { (group, names) ->
            val r = amy(group, "--help")
            assertEquals(0, r.exit, r.stderr)
            names.forEach { assertTrue((r.stdout + r.stderr).contains("$group $it"), "$group --help does not list $it") }
        }
    }
}
