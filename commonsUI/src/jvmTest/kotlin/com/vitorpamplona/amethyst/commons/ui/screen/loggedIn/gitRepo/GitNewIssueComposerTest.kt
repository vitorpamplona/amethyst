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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.vitorpamplona.amethyst.commons.drafts.actions.DraftTemplates
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeEditDraftTo
import com.vitorpamplona.amethyst.commons.nip34Git.actions.gitIssueTemplate
import com.vitorpamplona.amethyst.commons.notices.PostNotSent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_create
import com.vitorpamplona.amethyst.commons.ui.components.toasts.NoticeToastMsg
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.previewAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.jetbrains.compose.resources.getString
import org.junit.Rule
import org.junit.rules.ExternalResource
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * An issue half written is kept as a draft and opens again in this composer, and Create sends it
 * once however often it is pressed while the signer thinks.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GitNewIssueComposerTest {
    // Outside the compose rule, so the dispatcher is still there when the scene closes.
    @get:Rule(order = 0)
    val mainDispatcher =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() {
                scope.cancel()
                Dispatchers.resetMain()
            }
        }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val signer = GatedSigner(KeyPair())
    private val accountViewModel = previewAccountViewModel(signer.keyPair, scope, signer)
    private val account = accountViewModel.account
    private val leftScreen = AtomicInteger()
    private val create = runBlocking { getString(Res.string.git_new_issue_create) }

    private val repo: AddressableNote =
        runBlocking {
            val event = NostrSignerInternal(KeyPair()).sign(GitRepositoryEvent.build("amethyst"))
            LocalCache.justConsume(event, null, true)
            LocalCache.getOrCreateAddressableNote(event.address())
        }

    private fun composer(
        subject: String = "",
        body: String = "",
        labels: String = "",
    ): GitNewIssueViewModel {
        val composer = GitNewIssueViewModel()
        composer.init(accountViewModel, repo)
        composer.subject = subject
        composer.body.setTextAndPlaceCursorAtEnd(body)
        composer.labels = labels
        return composer
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(10) }

    private fun draftOf(composer: GitNewIssueViewModel) = account.getOrCreateDraftNote(composer.draftTag.current)

    // [draft] itself keeps its event: a deletion takes the note out of the cache.
    private fun isDeleted(draft: AddressableNote) = LocalCache.getAddressableNoteIfExists(draft.address)?.event == null

    private suspend fun reopen(draft: AddressableNote) =
        composer().also { reopened ->
            reopened.load(draft)
            until { !reopened.isLoading }
        }

    @Test
    fun aDraftOpensInThisComposerAsItWasLeft() =
        runBlocking {
            val composer = composer("It crashes", "On **start**", "Bug, good first issue")
            composer.sendDraftSync()

            val draft = draftOf(composer)
            assertEquals(Route.GitRepositoryNewIssue(repo.address, draft = draft.idHex), routeEditDraftTo(draft, account))
            assertTrue(signer.issues.isEmpty(), "a draft is not an issue")

            val reopened = reopen(draft)
            assertEquals("It crashes", reopened.subject)
            assertEquals("On **start**", reopened.body.text.toString())
            assertEquals(listOf("Bug", "good first issue"), parseLabels(reopened.labels))

            // Leaving it untouched asks the signer for nothing.
            val saved = draft.event
            reopened.sendDraftSync()
            assertEquals(saved, draft.event)

            // An edit goes to the same draft; erasing it all deletes the draft.
            reopened.subject = "It crashes twice"
            reopened.sendDraftSync()
            assertEquals("It crashes twice", reopen(draft).subject)
            reopened.subject = ""
            reopened.body.setTextAndPlaceCursorAtEnd("")
            reopened.sendDraftSync()
            assertTrue(isDeleted(draft))

            // Gone once: a later save of the empty composer signs no second deletion.
            val signed = signer.signed.get()
            reopened.sendDraftSync()
            assertEquals(signed, signer.signed.get())
        }

    @Test
    fun aDraftStillBeingDecryptedCanNeitherBeSentNorSavedOver() =
        runBlocking {
            // Written on another device: this one has not decrypted it yet.
            val template = assertNotNull(gitIssueTemplate(repo, "Slow to open", "", emptyList(), emptyList()))
            val saved = DraftTemplates.wrap("other-device", template, signer).wrap
            LocalCache.justConsume(saved, null, true)
            val draft = account.getOrCreateDraftNote("other-device")
            assertEquals<Event?>(saved, draft.event)

            val gate = CompletableDeferred<Unit>()
            signer.decryptGate = gate
            val reopened = composer()
            reopened.load(draft)
            assertTrue(reopened.isLoading)
            assertFalse(reopened.canSend())
            reopened.sendDraftSync()
            assertEquals<Event?>(saved, draft.event)

            gate.complete(Unit)
            until { !reopened.isLoading }
            assertEquals("Slow to open", reopened.subject)
            assertTrue(reopened.canSend())
        }

    @Test
    fun aLabelTypedButNotAddedIsKept() =
        runBlocking {
            val composer = composer("Labelled", labels = "bug")
            composer.typedLabel = "ui, bug"
            composer.sendDraftSync()
            assertEquals(listOf("bug", "ui"), parseLabels(reopen(draftOf(composer)).labels))

            composer.create { leftScreen.incrementAndGet() }
            until { leftScreen.get() == 1 }
            assertEquals(listOf("bug", "ui"), signer.issues.single().topics())
        }

    @Test
    fun aBodyWithoutATitleIsKeptToo() =
        runBlocking {
            val composer = composer(body = "no title yet")
            composer.sendDraftSync()
            assertEquals("no title yet", reopen(draftOf(composer)).body.text.toString())
        }

    @Test
    fun leavingBeforeTheDraftIsReadDoesNotDeleteIt() =
        runBlocking {
            val composer = composer("Slow to open")
            composer.sendDraftSync()
            val draft = draftOf(composer)

            composer().sendDraftSync()
            assertFalse(isDeleted(draft))
        }

    @Test
    fun creatingTwiceSendsOneIssueAndDeletesTheDraft() =
        runBlocking {
            val composer = composer("Only once", "please")
            composer.sendDraftSync()
            val draft = draftOf(composer)

            signer.gate = CompletableDeferred()
            composer.create { leftScreen.incrementAndGet() }
            composer.create { leftScreen.incrementAndGet() }
            assertTrue(composer.isSending)
            until { signer.asked.get() > 0 }
            // An auto-save that comes due meanwhile waits for the outcome.
            composer.subject = "Only once!"
            composer.sendDraftSync()
            assertFalse(isDeleted(draft), "kept until the issue is signed")

            signer.gate?.complete(null)
            until { isDeleted(draft) }
            assertEquals(1, signer.asked.get())
            assertEquals("Only once", signer.issues.single().subject())
            assertEquals(1, leftScreen.get())
            assertFalse(composer.isSending)
        }

    @Test
    fun aSaveAfterTheIssueWasSentLeavesNoDraftBehind() =
        runBlocking {
            val composer = composer("Already out")
            composer.create { leftScreen.incrementAndGet() }
            until { leftScreen.get() == 1 }

            // Back pressed, or an auto-save due, while the screen animates away.
            composer.sendDraftSync()
            assertTrue(signer.drafts.isEmpty(), "the published issue came back as a draft")

            // Nor does a late second tap on Create send it again.
            composer.create { leftScreen.incrementAndGet() }
            until { !composer.isSending }
            assertEquals(1, signer.asked.get())
        }

    @Test
    fun theLastOfSeveralQuickSavesIsTheOneKept() =
        runBlocking {
            val composer = composer("0")
            repeat(4) {
                composer.subject = "edit $it"
                composer.sendDraftSync()
            }
            assertEquals("edit 3", reopen(draftOf(composer)).subject)
        }

    @Test
    fun writingAgainRightAfterErasingItAllIsKept() =
        runBlocking {
            val composer = composer("First try")
            composer.sendDraftSync()
            composer.subject = ""
            composer.sendDraftSync()
            composer.subject = "Second try"
            composer.sendDraftSync()
            assertEquals("Second try", reopen(draftOf(composer)).subject)
            // Under the old tag, a relay would take it for the deleted one.
            assertNotEquals(signer.drafts.first().dTag(), signer.drafts.last().dTag())
        }

    @Test
    fun aRefusedIssueKeepsItsTextAndCanBeSentAgain() =
        runBlocking {
            val composer = composer("Refused at first")
            signer.gate = CompletableDeferred(SignerExceptions.ManuallyUnauthorizedException("User has rejected the request."))
            composer.create { leftScreen.incrementAndGet() }
            until { !composer.isSending }

            assertEquals("Refused at first", composer.subject)
            assertEquals(0, leftScreen.get())
            val toast = assertIs<NoticeToastMsg>(assertNotNull(accountViewModel.toastManager.toasts.value))
            assertEquals(PostNotSent.Reason.SignerRefused, assertIs<PostNotSent>(toast.notice).reason)

            signer.gate = null
            composer.create { leftScreen.incrementAndGet() }
            until { leftScreen.get() == 1 }
            assertEquals(1, signer.issues.size)
        }

    @Test
    fun theScreenSavesWhatIsTypedAndHoldsCreateWhileSending() {
        val nav =
            object : INav by EmptyNav() {
                override fun popBack() {
                    leftScreen.incrementAndGet()
                }
            }
        compose.setContent {
            AmethystPreviewTheme(dark = true) { GitNewIssueForm(repo, null, accountViewModel, nav) }
        }
        compose.onNodeWithText(create).assertIsNotEnabled()
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Typed on screen")
        compose.waitForIdle()

        compose.waitUntil(10_000) { signer.drafts.isNotEmpty() }

        signer.gate = CompletableDeferred()
        compose.onNodeWithText(create).assertIsEnabled().performClick()
        compose.waitUntil(10_000) { signer.asked.get() > 0 }
        compose.waitForIdle()
        // The label gives way to the spinner.
        compose.onNodeWithText(create).assertDoesNotExist()
        assertEquals(0, leftScreen.get())

        signer.gate?.complete(null)
        compose.waitUntil(10_000) { leftScreen.get() > 0 }
        assertEquals("Typed on screen", signer.issues.single().subject())
    }
}

/** Signs with a local key; an issue only once [gate], when set, opens: null signs it, an exception is thrown. */
private class GatedSigner(
    val keyPair: KeyPair,
    private val inner: NostrSignerInternal = NostrSignerInternal(keyPair),
) : NostrSigner(inner.pubKey) {
    @Volatile var gate: CompletableDeferred<Exception?>? = null

    @Volatile var decryptGate: CompletableDeferred<Unit>? = null
    val asked = AtomicInteger()
    val signed = AtomicInteger()
    val issues = CopyOnWriteArrayList<GitIssueEvent>()
    val drafts = CopyOnWriteArrayList<DraftWrapEvent>()

    override fun isWriteable() = true

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        if (kind == GitIssueEvent.KIND) {
            asked.incrementAndGet()
            gate?.await()?.let { throw it }
        }
        val event = inner.sign<T>(createdAt, kind, tags, content)
        signed.incrementAndGet()
        if (event is GitIssueEvent) issues.add(event)
        if (event is DraftWrapEvent) drafts.add(event)
        return event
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
        decryptGate?.await()
        return inner.nip44Decrypt(ciphertext, fromPublicKey)
    }

    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

    override suspend fun deriveKey(nonce: HexKey): HexKey = inner.deriveKey(nonce)

    override suspend fun signPsbt(psbtHex: String): String = inner.signPsbt(psbtHex)

    override fun hasForegroundSupport() = false
}
