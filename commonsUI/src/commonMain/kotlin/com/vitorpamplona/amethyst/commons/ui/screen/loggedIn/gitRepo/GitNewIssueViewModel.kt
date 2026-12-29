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

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.drawing.RenderedDrawing
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.composer.DraftTagState
import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates
import com.vitorpamplona.amethyst.commons.nip34Git.actions.gitIssueTemplate
import com.vitorpamplona.amethyst.commons.nip34Git.actions.publishGitIssue
import com.vitorpamplona.amethyst.commons.notices.PostNotSent
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.upload.MediaUploadTracker
import com.vitorpamplona.amethyst.commons.service.upload.SuspendableConfirmation
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.MultiOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMediaProcessing
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.AttachedMediaState
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.privateDM.send.IMetaAttachments
import com.vitorpamplona.amethyst.commons.ui.text.onUiThread
import com.vitorpamplona.amethyst.commons.ui.uploads.uploadDrawing
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.ownNotice
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip94FileMetadata.alt
import com.vitorpamplona.quartz.utils.Log
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

/**
 * State of the "New issue" composer: the subject, the markdown body, the labels, and the media
 * attached to the body. An upload works as in the comment composer ([CommentPostViewModel]): the
 * file goes to the chosen server, its link is added to the body, and the
 * issue carries an `imeta` tag for each link still in the body when it is sent.
 */
@Stable
class GitNewIssueViewModel : ViewModel() {
    private lateinit var accountViewModel: AccountViewModel
    private lateinit var account: Account
    private lateinit var repoNote: AddressableNote

    val draftTag = DraftTagState()

    // Strong reference to the live cache note of the draft, so LocalCache cannot weakly collect it
    // before a deletion needs it.
    @Volatile private var draftNote: AddressableNote? = null

    // What the draft holds, to not sign it again unchanged.
    @Volatile private var savedContent: Content? = null
    private val draftLock = Mutex()
    private var loadedDraft: String? = null

    /**
     * True from the moment Create is pressed until the issue is signed and on its way, or that
     * fails. Meanwhile the composer can be neither edited nor closed: what is shown is what is sent.
     */
    var isSending by mutableStateOf(false)
        private set

    /**
     * The issue is out. The screen still shows while it animates away: a late tap on Create must not
     * send it again, nor a save bring its draft back.
     */
    var isSent by mutableStateOf(false)
        private set

    /**
     * A draft is being opened, which a remote signer can take seconds to decrypt. The composer can't
     * be edited meanwhile: the draft's text would replace what was typed.
     */
    var isLoading by mutableStateOf(false)
        private set

    var subject by mutableStateOf("")
    val body = TextFieldState()
    var labels by mutableStateOf("")

    /** The label being typed. It counts without being added first, so none is lost by not pressing Add. */
    var typedLabel by mutableStateOf("")

    /** The media attached to [body]: picked, in the text as markers, uploaded when the issue is created. */
    val media = AttachedMediaState(body)

    /** The files just picked, open in the media studio. */
    var multiOrchestrator: MultiOrchestrator?
        get() = media.picking
        set(value) {
            media.picking = value
        }
    val mediaUploadTracker = MediaUploadTracker()
    val strippingFailureConfirmation = SuspendableConfirmation()

    private val iMetaAttachments = IMetaAttachments()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            draftTag.versions.collectLatest {
                // don't save the first
                if (it > 0) accountViewModel.launchSigner { sendDraftSync() }
            }
        }
    }

    fun init(
        accountViewModel: AccountViewModel,
        repoNote: AddressableNote,
    ) {
        this.accountViewModel = accountViewModel
        this.account = accountViewModel.account
        this.repoNote = repoNote
    }

    fun canSend() = !isSending && !isSent && !isLoading && subject.isNotBlank() && !mediaUploadTracker.isUploading && media.picking == null

    fun selectMedia(uris: ImmutableList<SelectedMedia>) {
        if (uris.isNotEmpty()) media.pick(uris, stripMetadata = account.settings.stripLocationOnUpload)
    }

    fun deleteMediaToUpload(selected: SelectedMediaProcessing) = media.removePicked(selected)

    /** Uploads a hand drawing ([uploadDrawing]) and links its GIF at the end of the body. */
    fun uploadDrawing(
        drawing: RenderedDrawing,
        alt: String?,
        onError: (title: String, message: String) -> Unit,
        uploader: MediaUploader,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val uploaded = uploadDrawing(drawing, alt, account, uploader, mediaUploadTracker, uploadStill = true, onError) ?: return@launch
            iMetaAttachments.replace(uploaded.iMeta.url, uploaded.iMeta)
            appendToBody(uploaded.link)
        }
    }

    /** A drawing's link goes on a line of its own at the end. */
    private suspend fun appendToBody(links: String) {
        onUiThread {
            body.edit {
                val text = asCharSequence()
                append(
                    when {
                        text.isBlank() -> links
                        text.endsWith("\n") -> links
                        else -> "\n" + links
                    },
                )
            }
        }
    }

    /**
     * Creates the issue. Does nothing while an earlier press is still being sent, so
     * a second tap cannot create it twice. [onSent] runs on the UI thread once it is on its way;
     * when it was not sent, the text stays, the user is told why and Create can be pressed again.
     * UI thread only.
     */
    fun create(onSent: () -> Unit) {
        if (!canSend()) return
        isSending = true
        // On the account's scope: it must finish after this screen is gone.
        accountViewModel.launchSigner {
            var sent = false
            try {
                sent = publish()
            } catch (e: SignerExceptions) {
                Log.w("GitNewIssueViewModel", "Issue not sent: the signer did not sign it", e)
                accountViewModel.notices.notify(e.ownNotice() ?: PostNotSent.of(e))
            } catch (e: UserNoticeException) {
                accountViewModel.notices.notify(e.notice)
            } finally {
                withContext(NonCancellable) {
                    onUiThread {
                        // Before isSending ends: no save may slip in between the two.
                        isSent = sent
                        isSending = false
                        if (sent) {
                            onSent()
                        } else {
                            // An auto-save that came due meanwhile was skipped.
                            draftTag.newVersion()
                        }
                    }
                }
            }
        }
    }

    /**
     * Uploads the attached files, then signs and broadcasts the issue, with an `imeta` tag for each
     * uploaded file still linked from the body, and deletes its draft. False when nothing was sent:
     * an upload failed (the file says why) or the repository's announcement has not loaded.
     */
    private suspend fun publish(): Boolean {
        if (repoNote.toEventHint<GitRepositoryEvent>() == null) return false
        val uploaded =
            media.uploadAll(
                defaultServer = account.settings.defaultFileServer,
                account = account,
                uploader = accountViewModel.mediaUploader,
                tracker = mediaUploadTracker,
                onStrippingFailed = strippingFailureConfirmation::awaitConfirmation,
                forcedSigner = null,
            ) { result, options ->
                iMetaAttachments.add(result, options.altOrNull, options.contentWarningReason)
                result.url
            }
        if (!uploaded) return false

        val content = content()
        account.publishGitIssue(repoNote, content.subject, content.body, content.labels, usedIMetas(content.body)) ?: return false

        // On the account's scope, and after any save already under way: one that ended later
        // would bring the draft of a published issue back.
        account.scope.launch(Dispatchers.IO) {
            draftLock.withLock { account.deleteDraftIgnoreErrors(draftNote) }
        }
        return true
    }

    /** Every field of [content] as typed: cheap enough to compare on each keystroke. */
    internal fun typed() = listOf(subject, body.text.toString(), labels, typedLabel)

    /** What the issue would say now, without the files still to upload. */
    internal fun content() =
        Content(
            subject = subject.trim(),
            body = AttachedMediaState.stripMarkers(body.text.toString()).trim(),
            labels = (parseLabels(labels) + parseLabels(typedLabel)).distinct(),
        )

    private fun usedIMetas(body: String) = iMetaAttachments.filterIsIn(findURLs(body).toSet())

    /**
     * Saves the issue as a draft, or deletes the draft when its text was erased. Does
     * nothing when it already holds this text, so opening a draft and leaving asks the signer nothing.
     */
    suspend fun sendDraftSync() {
        draftLock.withLock {
            // Create took over, the issue is out and its draft gone, or the draft is not open yet.
            if (isSending || isSent || isLoading) return
            val content = content()
            if (content.isBlank()) {
                account.deleteDraftIgnoreErrors(draftNote)
                savedContent = null
                // Once deleted, let go of it, so the next save does not sign another deletion, and of
                // its tag: relays refuse a version of a deleted draft dated up to its deletion.
                val old = draftNote
                if (old != null && account.cache.getAddressableNoteIfExists(old.address) !== old) {
                    draftNote = null
                    draftTag.set(draftTag.newTag())
                }
            } else if (content != savedContent && accountViewModel.settings.automaticallyCreateDrafts()) {
                val template = gitIssueTemplate(repoNote, content.subject, content.body, content.labels, usedIMetas(content.body)) ?: return
                val tag = draftTag.current
                val note = account.getOrCreateDraftNote(tag)
                draftNote = note
                val before = note.event
                account.createAndSendDraftIgnoreErrors(tag, template)
                // Unchanged when the signer refused: the next save tries again.
                if (note.event !== before) savedContent = content
            }
        }
    }

    /** Fills the composer from [draft], once: a later composition must not undo the edits since. UI thread only. */
    fun load(draft: Note) {
        val draftEvent = draft.event as? DraftWrapEvent ?: return
        if (loadedDraft == draft.idHex) return
        loadedDraft = draft.idHex
        isLoading = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val issue = accountViewModel.createTempDraftNote(draftEvent)?.event as? GitIssueEvent ?: return@launch
                val note = account.getOrCreateDraftNote(draftEvent.dTag())
                onUiThread {
                    draftTag.set(note.dTag())
                    draftNote = note
                    subject = issue.subject() ?: ""
                    body.setTextAndPlaceCursorAtEnd(issue.content)
                    // "Bug" is written as both "Bug" and "bug": back to the one that was picked.
                    labels = issue.topics().distinctBy { it.lowercase() }.joinToString(", ")
                    iMetaAttachments.addAll(issue.imetas())
                    savedContent = content()
                }
            } finally {
                // Last: until then, leaving must not take the empty composer for an erased draft.
                withContext(NonCancellable) { onUiThread { isLoading = false } }
            }
        }
    }

    internal data class Content(
        val subject: String,
        val body: String,
        val labels: List<String>,
    ) {
        /** Labels alone are not worth a draft. */
        fun isBlank() = subject.isBlank() && body.isBlank()
    }
}

/** Splits a free-text label field on commas and lines, stripping any leading `#` ([GitTemplates.parseLabels]). */
internal fun parseLabels(raw: String): List<String> = GitTemplates.parseLabels(raw)
