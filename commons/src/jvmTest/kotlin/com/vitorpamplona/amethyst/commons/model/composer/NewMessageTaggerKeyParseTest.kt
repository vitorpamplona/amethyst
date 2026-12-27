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
package com.vitorpamplona.amethyst.commons.model.composer

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Dao
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache.getOrCreateAddressableNoteInternal
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewMessageTaggerKeyParseTest {
    val dao: Dao =
        object : Dao {
            // One object per person, as the app's cache keeps them: users are compared by identity.
            private val users = mutableMapOf<String, User>()

            override fun getOrCreateUser(pubkey: String): User = users.getOrPut(pubkey) { User(pubkey) { addr -> getOrCreateAddressableNoteInternal(addr) } }

            override fun getOrCreateNote(hex: String) = Note(hex)

            override fun getOrCreateAddressableNote(address: Address) = AddressableNote(address)
        }

    private val noteBech = "note1z5e2m0smx6d7e2d0zaq8d3rnd7httm6j0uf8tf90yqqjrs842czshwtkmn"
    private val noteHex = "1532adbe1b369beca9af174076c4736faeb5ef527f1275a4af200121c0f55605"
    private val npubBech = "npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z"
    private val npubHex = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"

    @Test
    fun buzzComposersWriteMentionsAsNpub() {
        // Buzz only renders `nostr:npub1…` as a mention; an nprofile shows as raw text there.
        val npub = "npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z"
        val tagger = NewMessageTagger(message = "hi @$npub, look", dao = dao, npubMentions = true)
        runBlocking { tagger.run() }
        assertEquals("hi nostr:$npub, look", tagger.message)
        assertEquals("460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c", tagger.pTags?.single()?.pubkeyHex)
    }

    @Test
    fun otherComposersKeepNprofileMentions() {
        val npub = "npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z"
        val tagger = NewMessageTagger(message = "hi @$npub", dao = dao)
        runBlocking { tagger.run() }
        assertTrue(tagger.message, tagger.message.startsWith("hi nostr:nprofile1"))
    }

    /** A bare key, then trailing punctuation, an `@`, a `nostr:` prefix in any case. */
    @Test
    fun keyParseDirtyWords() {
        val cases =
            listOf(
                Triple(noteBech, noteHex, null),
                Triple(npubBech, npubHex, null),
                Triple("$noteBech,", noteHex, ","),
                Triple("$npubBech,", npubHex, ","),
                Triple("@$noteBech,", noteHex, ","),
                Triple("@$npubBech,", npubHex, ","),
                Triple("nostr:$noteBech,", noteHex, ","),
                Triple("nostr:$npubBech,", npubHex, ","),
                Triple("Nostr:$noteBech,", noteHex, ","),
                Triple("nOstr:$npubBech,", npubHex, ","),
            )
        cases.forEach { (word, hex, rest) ->
            val result = NewMessageTagger(message = "", dao = dao).parseDirtyWordForKey(word)
            val entity = result?.key?.entity
            val parsedHex =
                when (entity) {
                    is NNote -> entity.hex
                    is NPub -> entity.hex
                    else -> null
                }
            assertTrue(word, if (hex == noteHex) entity is NNote else entity is NPub)
            assertEquals(word, hex, parsedHex)
            assertEquals(word, rest, result?.restOfWord)
        }
    }

    @Test
    fun atMentionBecomesNostrUriAndTags() =
        runBlocking {
            val npub = "npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z"
            val hex = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
            dao.getOrCreateUser(hex)

            val tagger = NewMessageTagger(message = "hi @$npub, there", dao = dao)
            tagger.run()

            assertTrue(tagger.message.startsWith("hi nostr:nprofile1"))
            assertTrue(tagger.message.endsWith(", there"))
            assertEquals(listOf(hex), tagger.pTags?.map { it.pubkeyHex })
        }

    private fun tagged(message: String) = NewMessageTagger(message = message, dao = dao).also { runBlocking { it.run() } }

    private val nprofile = User(npubHex) { addr -> getOrCreateAddressableNoteInternal(addr) }.toNProfile()

    @Test
    fun aCodeNextToPunctuationIsAMention() {
        val cases =
            mapOf(
                "thanks ($npubBech)" to "thanks (nostr:$nprofile)",
                "\"$npubBech\"" to "\"nostr:$nprofile\"",
                "by:$npubBech." to "by:nostr:$nprofile.",
                "(@$npubBech)" to "(nostr:$nprofile)",
                "tab\t$npubBech" to "tab\tnostr:$nprofile",
                "$npubBech,$npubBech" to "nostr:$nprofile,nostr:$nprofile",
            )
        cases.forEach { (typed, expected) ->
            val tagger = tagged(typed)
            assertEquals(expected, tagger.message)
            assertEquals(typed, listOf(npubHex), tagger.pTags?.map { it.pubkeyHex })
        }
    }

    @Test
    fun aReferenceAlreadyWrittenIsTaggedWithoutASecondPrefix() {
        listOf("(nostr:$npubBech)" to "(nostr:$nprofile)", "[him](nostr:$npubBech)" to "[him](nostr:$nprofile)").forEach { (typed, expected) ->
            val tagger = tagged(typed)
            assertEquals(expected, tagger.message)
            assertEquals(listOf(npubHex), tagger.pTags?.map { it.pubkeyHex })
        }
    }

    @Test
    fun linksNamesAndCodeAreLeftAlone() {
        listOf(
            "https://njump.me/$npubBech",
            "njump.me/$npubBech",
            "[x](https://njump.me/$npubBech)",
            "see `$npubBech` there",
            "```\n$npubBech\n```",
            "file_$npubBech",
            "x$npubBech",
            "($npubBech@npub.cash)",
        ).forEach { typed ->
            val tagger = tagged(typed)
            assertEquals(typed, tagger.message)
            assertEquals(typed, null, tagger.pTags)
        }
        assertEquals("a backtick alone ` nostr:$nprofile", tagged("a backtick alone ` $npubBech").message)
    }

    @Test
    fun possessiveAtMentionBecomesNostrUri() =
        runBlocking {
            val npub = "npub19ma2w9dmk3kat0nt0k5dwuqzvmg3va9ezwup0zkakhpwv0vcwvcsg8axkl"
            val tagger = NewMessageTagger(message = "@$npub's ERP screens look good", dao = dao)
            tagger.run()

            val nprofile = tagger.pTags!!.single().toNProfile()
            assertEquals("nostr:$nprofile's ERP screens look good", tagger.message)
        }

    /** A private key stays as typed, for the leak guard to refuse; it used to become a mention of its owner. */
    @Test
    fun aSecretKeyIsNotTurnedIntoAMention() {
        val nsec = KeyPair().privKey!!.toNsec()
        listOf("$nsec, hi", "@$nsec", "nostr:$nsec", nsec.uppercase(), "($nsec)", "https://x.example/?k=$nsec&b=1", "`$nsec`", "key$nsec").forEach { text ->
            val tagger = NewMessageTagger(message = text, dao = dao)
            runBlocking { tagger.run() }
            assertEquals(text, tagger.message)
            assertTrue(tagger.pTags.isNullOrEmpty())
        }
    }
}
