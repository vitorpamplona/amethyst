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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.search

import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.NamecoinSettings
import com.vitorpamplona.amethyst.commons.search.SearchHistoryStorage
import com.vitorpamplona.amethyst.commons.search.SearchSource
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip05DnsIdentifiers.INip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.KeyInfoSet
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05KeyInfo
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNostrResult
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.AfterClass
import org.junit.BeforeClass
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SearchBarNamecoinViewModelAsyncTest {
    @Test
    fun disabledDirectBitQueriesNeverCallTheBackend() =
        withViewModel(false) {
            awaitCondition("initial direct result") { directResults.isNotEmpty() }

            var resultCount = directResults.size
            viewModel.updateSearchValue("alice.bit")
            awaitCondition("bare .bit direct result") { directResults.size > resultCount }
            assertNull(directResults.last())

            resultCount = directResults.size
            viewModel.updateSearchValue("m@alice.bit")
            awaitCondition("full .bit direct result") { directResults.size > resultCount }
            assertNull(directResults.last())

            assertTrue(nip05.calls.isEmpty())
            assertTrue(resolverCalls.isEmpty())
        }

    @Test
    fun disabledDirectBitDropsLateSuccessAndReenableResolves() =
        withViewModel(true) {
            val suspended = CompletableDeferred<Nip05KeyInfo?>()
            val backendFinished = CompletableDeferred<Unit>()
            pending += suspended
            nip05.handler = {
                val result = withContext(NonCancellable) { suspended.await() }
                backendFinished.complete(Unit)
                result
            }

            awaitCondition("initial direct result") { directResults.isNotEmpty() }
            viewModel.updateSearchValue("alice.bit")
            awaitCondition("suspended direct lookup") {
                nip05.calls == listOf(Nip05Id("_", "alice.bit"))
            }

            settings.value = settings.value.copy(enabled = false)
            delay(100)
            suspended.complete(Nip05KeyInfo(PUBKEY, emptyList()))
            awaitCondition("late direct backend completion") { backendFinished.isCompleted }
            delay(200)

            assertTrue(directResults.none { it?.pubkeyHex == PUBKEY })

            nip05.handler = { Nip05KeyInfo(PUBKEY, emptyList()) }
            settings.value = settings.value.copy(enabled = true)
            awaitCondition("fresh direct lookup after re-enable") { nip05.calls.size == 2 }
            awaitCondition("fresh direct result after re-enable") {
                directResults.lastOrNull()?.pubkeyHex == PUBKEY
            }

            assertEquals(
                listOf(Nip05Id("_", "alice.bit"), Nip05Id("_", "alice.bit")),
                nip05.calls,
            )
        }

    @Test
    fun disabledBitPetnameDropsLateSuccessAndReenableResolves() =
        withViewModel(true, prepare = { retainedNotes.add(loadPetnameFollowList()) }) {
            val suspended = CompletableDeferred<Nip05KeyInfo?>()
            val backendFinished = CompletableDeferred<Unit>()
            pending += suspended
            nip05.handler = {
                val result = withContext(NonCancellable) { suspended.await() }
                backendFinished.complete(Unit)
                result
            }

            awaitCondition("initial direct result") { directResults.isNotEmpty() }
            viewModel.updateSearchValue("~alice@example.bit/erin")
            awaitCondition("suspended petname lookup") {
                nip05.calls == listOf(Nip05Id("alice", "example.bit"))
            }

            settings.value = settings.value.copy(enabled = false)
            delay(100)
            suspended.complete(Nip05KeyInfo(PETNAME_ROOT_PUBKEY, emptyList()))
            awaitCondition("late petname backend completion") { backendFinished.isCompleted }
            delay(200)

            assertTrue(directResults.none { it?.pubkeyHex == PUBKEY }, "a late .bit petname user leaked while disabled")

            nip05.handler = { Nip05KeyInfo(PETNAME_ROOT_PUBKEY, emptyList()) }
            settings.value = settings.value.copy(enabled = true)
            awaitCondition("fresh petname lookup after re-enable") { nip05.calls.size == 2 }
            awaitCondition("fresh petname result after re-enable") {
                directResults.lastOrNull()?.pubkeyHex == PUBKEY
            }

            assertEquals(
                listOf(Nip05Id("alice", "example.bit"), Nip05Id("alice", "example.bit")),
                nip05.calls,
            )
        }

    @Test
    fun ordinaryAndCacheOnlyPetnamesWorkWhileDisabled() =
        withViewModel(false, prepare = { retainedNotes.add(loadPetnameFollowList()) }) {
            nip05.handler = { Nip05KeyInfo(PETNAME_ROOT_PUBKEY, emptyList()) }
            awaitCondition("initial direct result") { directResults.isNotEmpty() }

            assertEquals(PETNAME_ROOT_PUBKEY, viewModel.account.userProfile().pubkeyHex)
            viewModel.updateSearchValue("~/erin")
            awaitCondition("cache-only petname query") { viewModel.searchTerm.value == "~/erin" }
            awaitCondition("cache-only petname result while disabled") {
                directResults.lastOrNull()?.pubkeyHex == PUBKEY
            }
            assertTrue(nip05.calls.isEmpty(), "a cache-only petname must not call NIP-05")

            viewModel.updateSearchValue("~alice@example.com/erin")
            awaitCondition("ordinary petname lookup while disabled") {
                nip05.calls == listOf(Nip05Id("alice", "example.com"))
            }
            awaitCondition("ordinary petname result while disabled") {
                directResults.lastOrNull()?.pubkeyHex == PUBKEY
            }
            assertEquals(listOf(Nip05Id("alice", "example.com")), nip05.calls)
        }

    @Test
    fun disabledAuthorRewriteDropsLateSuccessAndReenableRewrites() =
        withViewModel(false) {
            val original = "from:d/alice to:id/bob"
            viewModel.updateSearchValue(original)
            awaitCondition("initial author query debounce") {
                viewModel.state.debounced.value.text == original
            }
            delay(200)

            assertEquals(original, viewModel.searchValue)
            assertTrue(resolverCalls.isEmpty())

            val suspended = CompletableDeferred<Unit>()
            val backendFinished = CompletableDeferred<Unit>()
            pending += suspended
            resolverHandler = { name ->
                withContext(NonCancellable) { suspended.await() }
                backendFinished.complete(Unit)
                namecoinResult(name)
            }

            settings.value = settings.value.copy(enabled = true)
            awaitCondition("suspended author lookup") { resolverCalls.isNotEmpty() }
            settings.value = settings.value.copy(enabled = false)
            delay(100)
            suspended.complete(Unit)
            awaitCondition("late author backend completion") { backendFinished.isCompleted }
            delay(200)

            assertEquals(original, viewModel.searchValue)

            resolverHandler = { name -> namecoinResult(name) }
            settings.value = settings.value.copy(enabled = true)
            val expected = "from:${NPub.create(PUBKEY)} to:${NPub.create(PUBKEY)}"
            awaitCondition("author rewrite after re-enable") { viewModel.searchValue == expected }

            assertEquals(expected, viewModel.searchValue)
            assertTrue("d/alice" in resolverCalls)
            assertTrue("id/bob" in resolverCalls)
            assertTrue(nip05.calls.isEmpty())
        }

    @Test
    fun ordinaryNip05DirectAndAuthorRewriteWorkAcrossToggles() =
        withViewModel(false) {
            nip05.handler = { Nip05KeyInfo(PUBKEY, emptyList()) }
            awaitCondition("initial direct result") { directResults.isNotEmpty() }

            viewModel.updateSearchValue("alice@example.com")
            awaitCondition("ordinary direct lookup while disabled") { nip05.calls.size == 1 }
            awaitCondition("ordinary direct result while disabled") {
                directResults.lastOrNull()?.pubkeyHex == PUBKEY
            }

            var resultCount = directResults.size
            settings.value = settings.value.copy(enabled = true)
            awaitCondition("ordinary direct lookup after enabling") { nip05.calls.size == 2 }
            awaitCondition("ordinary direct result after enabling") { directResults.size > resultCount }
            assertEquals(PUBKEY, directResults.last()?.pubkeyHex)

            resultCount = directResults.size
            settings.value = settings.value.copy(enabled = false)
            awaitCondition("ordinary direct lookup after disabling") { nip05.calls.size == 3 }
            awaitCondition("ordinary direct result after disabling") { directResults.size > resultCount }
            assertEquals(PUBKEY, directResults.last()?.pubkeyHex)

            viewModel.updateSearchValue("from:alice@example.com")
            val expectedFrom = "from:${NPub.create(PUBKEY)}"
            awaitCondition("ordinary author rewrite while disabled") { viewModel.searchValue == expectedFrom }

            viewModel.updateSearchValue("to:alice@example.com")
            settings.value = settings.value.copy(enabled = true)
            val expectedTo = "to:${NPub.create(PUBKEY)}"
            awaitCondition("ordinary author rewrite across toggles") { viewModel.searchValue == expectedTo }
            settings.value = settings.value.copy(enabled = false)
            delay(200)

            assertEquals(expectedTo, viewModel.searchValue)
            assertTrue(nip05.calls.size >= 5)
            assertTrue(nip05.calls.all { it == Nip05Id("alice", "example.com") })
            assertTrue(resolverCalls.isEmpty())
        }

    private fun loadPetnameFollowList(): AddressableNote {
        val event =
            ContactListEvent(
                id = "11".repeat(32),
                pubKey = PETNAME_ROOT_PUBKEY,
                createdAt = 10,
                tags = arrayOf(arrayOf("p", PUBKEY, "", "erin")),
                content = "",
                sig = "22".repeat(64),
            )
        val address = ContactListEvent.createAddress(PETNAME_ROOT_PUBKEY)
        val note = LocalCache.getOrCreateAddressableNote(address)
        note.loadEvent(event, LocalCache.getOrCreateUser(PETNAME_ROOT_PUBKEY), emptyList())
        val loaded =
            assertIs<ContactListEvent>(
                LocalCache.getAddressableNoteIfExists(address)?.event,
                "the petname root contact list was not cached",
            )
        assertEquals("erin", loaded.tags[0][3])
        assertEquals(PUBKEY, loaded.tags[0][1])
        return note
    }

    private class ViewModelFixture(
        enabled: Boolean,
    ) {
        val settings = MutableStateFlow(NamecoinSettings(enabled = enabled))
        val nip05 = DeferredNip05Client()
        val resolverCalls = CopyOnWriteArrayList<String>()
        val directResults = CopyOnWriteArrayList<User?>()
        val retainedNotes = mutableListOf<AddressableNote>()
        val pending = mutableListOf<CompletableDeferred<*>>()
        var resolverHandler: suspend (String) -> NamecoinNostrResult? = { null }

        private val resolver = mockk<NamecoinNameResolver>()
        val viewModel: SearchBarViewModel

        init {
            coEvery { resolver.resolve(any()) } coAnswers {
                val name = firstArg<String>()
                resolverCalls += name
                resolverHandler(name)
            }
            val account = mockk<Account>(relaxed = true)
            every { account.cache } returns LocalCache
            every { account.userProfile() } returns LocalCache.getOrCreateUser(PETNAME_ROOT_PUBKEY)
            every { account.searchRelayList.flow } returns MutableStateFlow(emptySet())
            every { account.indexerRelayList.flow } returns MutableStateFlow(emptySet())
            every { account.followPlusAllMineWithSearch.flow } returns MutableStateFlow(emptySet())
            viewModel =
                SearchBarViewModel(
                    account = account,
                    nip05Client = nip05,
                    namecoinResolver = resolver,
                    namecoinSettings = settings,
                    historyStorage = EmptySearchHistoryStorage,
                )
            // The production relay-source path scrolls a LazyList on every nonblank query.
            // Local source keeps the real query flows without requiring an attached list in JVM tests.
            viewModel.updateSource(SearchSource.LOCAL)
        }
    }

    private class DeferredNip05Client : INip05Client {
        val calls = CopyOnWriteArrayList<Nip05Id>()
        var handler: suspend (Nip05Id) -> Nip05KeyInfo? = { null }

        override suspend fun get(nip05: Nip05Id): Nip05KeyInfo? {
            calls += nip05
            return handler(nip05)
        }

        override suspend fun verify(
            nip05: Nip05Id,
            hexKey: HexKey,
        ): Boolean = get(nip05)?.pubkey == hexKey

        override suspend fun load(nip05: Nip05Id): KeyInfoSet? = null

        override suspend fun list(domain: String): KeyInfoSet = KeyInfoSet(emptyMap(), emptyMap())
    }

    private companion object {
        const val PUBKEY = "deadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef"
        const val PETNAME_ROOT_PUBKEY = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

        fun namecoinResult(name: String) =
            NamecoinNostrResult(
                pubkey = PUBKEY,
                relays = emptyList(),
                namecoinName = name,
                localPart = "_",
            )

        fun withViewModel(
            enabled: Boolean,
            prepare: ViewModelFixture.() -> Unit = {},
            block: suspend ViewModelFixture.() -> Unit,
        ) = runBlocking {
            val fixture = ViewModelFixture(enabled)
            fixture.prepare()
            val directCollector =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    fixture.viewModel.directNip05Resolver.collect { fixture.directResults += it }
                }
            try {
                withTimeout(20_000) { fixture.block() }
            } finally {
                fixture.pending.forEach { it.cancel() }
                directCollector.cancel()
                fixture.viewModel.viewModelScope.cancel()
            }
        }

        suspend fun awaitCondition(
            description: String,
            condition: () -> Boolean,
        ) {
            val completed =
                withTimeoutOrNull(5_000) {
                    while (!condition()) delay(25)
                    true
                }
            assertTrue(completed == true, "Timed out waiting for $description")
        }

        @JvmStatic
        @BeforeClass
        fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

        @JvmStatic
        @AfterClass
        fun resetMainDispatcher() = Dispatchers.resetMain()
    }

    private object EmptySearchHistoryStorage : SearchHistoryStorage {
        override suspend fun read(key: String): String? = null

        override suspend fun write(
            key: String,
            value: String?,
        ) = Unit
    }
}
