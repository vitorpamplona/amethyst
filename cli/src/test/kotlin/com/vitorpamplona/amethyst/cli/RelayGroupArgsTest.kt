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

import com.vitorpamplona.amethyst.cli.commands.GroupArg
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The arguments of `relaygroup`, `podcast` and `software`: everything here fails before an account or a relay is touched. */
class RelayGroupArgsTest {
    private val naddr = NAddress.create(39000, "ab".repeat(32), "gid", RelayUrlNormalizer.normalize("wss://groups.example.com"))

    /** The verb's own arguments start after one word or two, whatever they are. */
    @Test
    fun whatFollowsTheGroupIsFoundInEveryForm() {
        for ((words, next) in listOf(
            listOf("wss://groups.example.com", "gid", "pubkey") to 2,
            listOf(naddr, "pubkey") to 1,
            listOf("nostr:$naddr", "pubkey") to 1,
            listOf("groups.example.com'gid", "pubkey") to 1,
            listOf("wss://groups.example.com'gid", "pubkey") to 1,
            listOf("example.com/rootstock", "pubkey") to 1,
        )) {
            val args = Args(words.toTypedArray())
            val group = GroupArg.read(args, "usage")
            assertEquals(next, group.next, words.first())
            assertEquals("pubkey", args.positionalOrNull(group.next))
        }
        assertFailsWith<BadArgs> { GroupArg.read(Args(arrayOf("wss://groups.example.com")), "usage") }
        assertFailsWith<BadArgs> { GroupArg.read(Args(emptyArray()), "usage") }
    }

    @Test
    fun badArgumentsExit2() {
        for (argv in listOf(
            arrayOf("relaygroup", "message", naddr, "  "),
            arrayOf("relaygroup", "topics"),
            arrayOf("relaygroup", "topic", naddr),
            arrayOf("relaygroup", "topic", naddr, "abc"),
            arrayOf("relaygroup", "topic", naddr, "not-hex"),
            arrayOf("relaygroup", "topic-post", naddr, "body"),
            arrayOf("relaygroup", "topic-post", naddr, "--title", "T", "--zapraiser", "5"),
            arrayOf("relaygroup", "topic-comment", naddr, "abcd", "text", "--subject", "s"),
            // A verb of fixed arity names the word it can't use.
            arrayOf("relaygroup", "leave", naddr, "extra"),
            arrayOf("relaygroup", "delete", naddr, "extra"),
            arrayOf("relaygroup", "talk", naddr, "extra"),
            arrayOf("relaygroup", "topic-post", naddr, "--title", "T", "two", "words"),
            arrayOf("relaygroup", "create", "wss://groups.example.com"),
            arrayOf("relaygroup", "create", "wss://groups.example.com", "gid", "--id", "gid"),
            arrayOf("relaygroup", "edit", naddr, "--public", "--private"),
            arrayOf("podcast", "play", "--player", "true", "--print-url", "x"),
            arrayOf("podcast", "play", "npub1x", "abc", "--print-url"),
            arrayOf("podcast", "list", "npub1x", "--relay", "wss://a.example", "--also-relay", "wss://b.example"),
            arrayOf("software", "apps", "wss://"),
            arrayOf("software", "releases"),
            arrayOf("software", "apps", "npub1x", "--author", "npub1y"),
        )) {
            val r = amyPiped("", *argv)
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.exit} ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), r.stderr)
        }
    }
}
