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

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Who the spam filter hides for an account, and what clearing them brings back. */
class SpamFlagsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = MuteSetScreenHarness.RecordingClient(scope = scope)
    private val me = KeyPair()
    private val now = TimeUtils.now()
    private val keep = mutableListOf<Any>()

    @BeforeTest
    fun on() {
        LocalCache.antiSpam.active = true
    }

    @AfterTest
    fun off() = scope.cancel()

    private fun hex() = KeyPair().pubKey.toHexKey()

    private fun text() = "buy this wonderful thing right now at https://example.com/" + hex()

    private fun note(
        author: HexKey,
        text: String,
        at: Long = now - 100,
    ) = TextNoteEvent(hex(), author, at, emptyArray(), text, "00".repeat(64))

    private fun article(
        author: HexKey,
        text: String,
    ) = LongFormContentEvent(hex(), author, now - 100, arrayOf(arrayOf("d", "intro")), text, "00".repeat(64))

    private fun flag(author: HexKey) {
        val t = text()
        repeat(5) { LocalCache.antiSpam.isSpam(note(author, t), null) }
    }

    private suspend fun until(
        ms: Long = 5000,
        check: () -> Boolean,
    ) = withTimeoutOrNull(ms) {
        while (!check()) delay(10)
        true
    } ?: false

    private fun hold(target: HexKey) = LocalCache.getOrCreateAddressableNote(UserAssertionEvent.createAddress(me.pubKey.toHexKey(), target)).also { keep.add(it) }

    // --- filter

    @Test
    fun copyDoesNotSuppressTheOriginal() {
        val t = text()
        val original = runBlocking { NostrSignerInternal(KeyPair()).sign<TextNoteEvent>(now - 200, 1, emptyArray(), t) }
        val copy = runBlocking { NostrSignerInternal(KeyPair()).sign<TextNoteEvent>(now - 100, 1, emptyArray(), t) }
        LocalCache.consumeRegularEvent(copy, null, false)
        LocalCache.consumeRegularEvent(original, null, false)
        assertNotNull(LocalCache.getOrCreateNote(original.id).event, "the original is dropped because someone else's copy came first")
    }

    @Test
    fun forgedArticlesDoNotFlagAnyone() {
        val victim = hex()
        val t = text()
        listOf(hex(), victim, hex(), hex(), hex()).forEach { LocalCache.consume(article(it, t), null, false) }
        val flagged =
            LocalCache.antiSpam.spamMessages
                .snapshot()
                .values
                .filter { it.shouldHide() }
                .map { it.pubkeyHex }
        assertFalse(victim in flagged, "flagged by events with invalid signatures")
    }

    @Test
    fun forgedArticleDoesNotSuppressTheRealOne() {
        val t = text()
        val real = runBlocking { NostrSignerInternal(KeyPair()).sign<LongFormContentEvent>(now - 100, 30023, arrayOf(arrayOf("d", "intro")), t) }
        val holder = LocalCache.getOrCreateAddressableNote(real.address())
        LocalCache.consume(article(hex(), t), null, false)
        LocalCache.consume(real, null, false)
        assertEquals(real.id, holder.event?.id, "the signed article is dropped because of an unsigned copy")
    }

    // --- account

    @Test
    fun controlFlagAndClear() =
        runBlocking {
            val account = testAccount(AccountSettings(me), NostrSignerInternal(me), client, scope)
            val who = hex()
            hold(who)
            flag(who)
            assertTrue(until { account.isHidden(who) })
            account.showUser(who)
            assertTrue(until { !account.isHidden(who) })
            flag(who)
            delay(500)
            assertFalse(account.isHidden(who))
        }

    @Test
    fun nicknameAndMarkAtTheSameTimeBothSurvive() =
        runBlocking {
            val account = testAccount(AccountSettings(me), ProbeSigner(NostrSignerInternal(me), signDelay = 300), client, scope)
            val who = hex()
            hold(who)
            flag(who)
            assertTrue(until { account.hiddenUsers.isHidden(who) })
            listOf(
                async(Dispatchers.Default) { account.showUser(who) },
                async(Dispatchers.Default) { account.updateUserAssertionPetName(who, "Bob", null) },
            ).awaitAll()
            assertEquals("Bob" to true, account.userAssertions.petName(who) to account.userAssertions.isNotSpam(who))
        }

    @Test
    fun nicknameThenMarkInOneSecondBothSurvive() =
        runBlocking {
            val account = testAccount(AccountSettings(me), NostrSignerInternal(me), client, scope)
            val lost = mutableListOf<String>()
            repeat(6) {
                val who = hex()
                hold(who)
                flag(who)
                until { account.hiddenUsers.isHidden(who) }
                account.updateUserAssertionPetName(who, "Bob", null)
                account.showUser(who)
                val got = account.userAssertions.petName(who) to account.userAssertions.isNotSpam(who)
                if (got != ("Bob" to true)) lost += got.toString()
            }
            assertEquals(emptyList(), lost)
        }

    @Test
    fun bulkClearWorksWithoutAKey() =
        runBlocking {
            val who = hex()
            val muteNote = LocalCache.getOrCreateAddressableNote(MuteListEvent.createAddress(me.pubKey.toHexKey()))
            keep += muteNote
            // This account has a mute list; it also names the flagged user.
            val list = NostrSignerInternal(me).sign<MuteListEvent>(now - 1000, 10000, arrayOf(arrayOf("p", who)), "")
            LocalCache.justConsumeMyOwnEvent(list)
            assertNotNull(muteNote.event)
            val readOnly = KeyPair(pubKey = me.pubKey)
            val account = testAccount(AccountSettings(readOnly), NostrSignerInternal(readOnly), client, scope)
            flag(who)
            assertTrue(until { account.hiddenUsers.isHidden(who) })
            val error = runCatching { account.showUsers(listOf(who)) }.exceptionOrNull()
            assertFalse(account.hiddenUsers.isHidden(who), "spam flag still set after bulk unblock; threw $error")
        }

    @Test
    fun oneRefusedCardDoesNotStopTheOthers() =
        runBlocking {
            val signer = ProbeSigner(NostrSignerInternal(me), refuseFirstCard = true)
            val account = testAccount(AccountSettings(me), signer, client, scope)
            val people = List(3) { hex() }
            people.forEach {
                hold(it)
                flag(it)
            }
            assertTrue(until { people.all { account.hiddenUsers.isHidden(it) } })
            assertTrue(runCatching { account.showUsers(people) }.isFailure, "the refusal is still reported")
            assertEquals(2, people.count { account.userAssertions.getCard(it) != null }, "cards saved out of 3 when the first was refused")
        }

    @Test
    fun followingAFlaggedUserShowsThem() =
        runBlocking {
            val account = testAccount(AccountSettings(me), NostrSignerInternal(me), client, scope)
            val who = LocalCache.getOrCreateUser(hex())
            keep += LocalCache.getOrCreateAddressableNote(ContactListEvent.createAddress(me.pubKey.toHexKey()))
            flag(who.pubkeyHex)
            assertTrue(until { account.isHidden(who) })
            account.follow(who)
            assertTrue(until { who.pubkeyHex in account.followingKeySet() }, "followed")
            flag(hex())
            assertTrue(until(1500) { !account.isHidden(who) }, "still hidden although followed")
        }

    @Test
    fun clearedUsersRepeatedPostsComeBack() =
        runBlocking {
            val account = testAccount(AccountSettings(me), NostrSignerInternal(me), client, scope)
            val author = NostrSignerInternal(KeyPair())
            hold(author.pubKey)
            val t = text()
            val posts = List(5) { author.sign<TextNoteEvent>(now - 100 + it, 1, emptyArray(), t) }
            val notes = posts.map { LocalCache.getOrCreateNote(it.id) }
            posts.forEach { LocalCache.consumeRegularEvent(it, null, false) }
            assertEquals(1, notes.count { it.event != null })
            assertTrue(until { account.isHidden(author.pubKey) })
            account.showUser(author.pubKey)
            // No relay sends them again: the filter kept them.
            assertTrue(until { notes.all { it.event != null } }, "${notes.count { it.event != null }} of 5 posts loaded")
        }

    @Test
    fun aCardThatFailsToDecryptOnceIsRetried() =
        runBlocking {
            val who = hex()
            hold(who)
            LocalCache.justConsumeMyOwnEvent(UserAssertionEvent.create(targetUser = who, signer = NostrSignerInternal(me), privateInitializer = { add(arrayOf("not_spam", "true")) }))
            val signer = ProbeSigner(NostrSignerInternal(me), failDecrypts = 1)
            val account = testAccount(AccountSettings(me), signer, client, scope)
            flag(who)
            assertTrue(until { account.hiddenUsers.isHidden(who) })
            // The decryption cache doesn't ask the signer again for ten seconds.
            assertTrue(until(20_000) { !account.hiddenUsers.isHidden(who) }, "saved as not spam, hidden for the session after one failed decrypt (decrypts asked: ${signer.decrypts})")
        }

    @Test
    fun aSlowDecryptDoesNotHoldBackOtherFlags() =
        runBlocking {
            val cleared = hex()
            hold(cleared)
            LocalCache.justConsumeMyOwnEvent(UserAssertionEvent.create(targetUser = cleared, signer = NostrSignerInternal(me), privateInitializer = { add(arrayOf("not_spam", "true")) }))
            val account = testAccount(AccountSettings(me), ProbeSigner(NostrSignerInternal(me), decryptDelay = 4000), client, scope)
            flag(cleared)
            delay(300)
            val spammer = hex()
            flag(spammer)
            assertTrue(until(1500) { account.hiddenUsers.isHidden(spammer) }, "a real spammer isn't hidden while another card decrypts")
        }

    private suspend fun load(who: String) {
        LocalCache.justConsumeMyOwnEvent(
            UserAssertionEvent.create(targetUser = who, signer = NostrSignerInternal(me), privateInitializer = { add(arrayOf("not_spam", "true")) }),
        )
    }

    @Test
    fun aSavedMarkSurvivesGarbageCollection() =
        runBlocking {
            val account = testAccount(AccountSettings(me), NostrSignerInternal(me), client, scope)
            val people = List(20) { KeyPair().pubKey.toHexKey() }
            people.forEach { load(it) }
            val before = people.count { account.userAssertions.isNotSpam(it) }
            delay(2000) // the cache's event bundles let go of the notes
            repeat(5) {
                System.gc()
                delay(100)
            }
            val after = people.count { account.userAssertions.isNotSpam(it) }
            assertTrue(before == 20 && after == 20, "before=$before after=$after")
        }

    @Test
    fun clearingAUserKeepsTheirNicknameAfterGarbageCollection() =
        runBlocking {
            val account = testAccount(AccountSettings(me), NostrSignerInternal(me), client, scope)
            val who = KeyPair().pubKey.toHexKey()
            LocalCache.justConsumeMyOwnEvent(UserAssertionEvent.create(targetUser = who, petName = "Bob", signer = NostrSignerInternal(me)))
            val before = account.userAssertions.petName(who)
            delay(2000)
            repeat(5) {
                System.gc()
                delay(100)
            }
            account.hiddenUsers.hideUser(who)
            account.showUser(who)
            val sent = client.published.filterIsInstance<UserAssertionEvent>().last { it.aboutUser() == who }
            val name = account.userAssertions.decryptionCache.petName(sent)
            assertTrue(before == "Bob" && name == "Bob", "nickname before=$before, in the card published by Unblock=$name")
        }

    class ProbeSigner(
        private val inner: NostrSignerInternal,
        private val signDelay: Long = 0,
        private val decryptDelay: Long = 0,
        private var failDecrypts: Int = 0,
        private var refuseFirstCard: Boolean = false,
    ) : NostrSigner(inner.pubKey) {
        var decrypts = 0

        override fun isWriteable() = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T {
            if (kind == UserAssertionEvent.KIND) {
                delay(signDelay)
                if (refuseFirstCard) {
                    refuseFirstCard = false
                    throw SignerExceptions.TimedOutException("refused")
                }
            }
            return inner.sign(createdAt, kind, tags, content)
        }

        override suspend fun nip04Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ) = inner.nip04Encrypt(plaintext, toPublicKey)

        override suspend fun nip04Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ) = inner.nip04Decrypt(ciphertext, fromPublicKey)

        override suspend fun nip44Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ) = inner.nip44Encrypt(plaintext, toPublicKey)

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ): String {
            decrypts++
            delay(decryptDelay)
            if (failDecrypts > 0) {
                failDecrypts--
                throw SignerExceptions.TimedOutException("slow")
            }
            return inner.nip44Decrypt(ciphertext, fromPublicKey)
        }

        override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

        override suspend fun deriveKey(nonce: HexKey) = inner.deriveKey(nonce)

        override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

        override fun hasForegroundSupport() = false
    }
}
