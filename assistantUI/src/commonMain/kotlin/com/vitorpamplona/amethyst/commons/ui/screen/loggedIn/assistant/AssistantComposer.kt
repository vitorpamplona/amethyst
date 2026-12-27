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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vitorpamplona.agents.ImageInput
import com.vitorpamplona.amethyst.commons.assistant.AssistantChatState
import com.vitorpamplona.amethyst.commons.assistant.AssistantDraft
import com.vitorpamplona.amethyst.commons.assistant.AssistantStatus
import com.vitorpamplona.amethyst.commons.chats.ui.ThinSendButton
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.assistant_message_hint
import com.vitorpamplona.amethyst.commons.resources.assistant_picture_location
import com.vitorpamplona.amethyst.commons.resources.assistant_picture_unreadable
import com.vitorpamplona.amethyst.commons.resources.assistant_remove_picture
import com.vitorpamplona.amethyst.commons.resources.claude_code_stop
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.ui.actions.rememberUrlUserTagOutputTransformation
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SelectFromGallery
import com.vitorpamplona.amethyst.commons.ui.components.EditFieldLeadingIcons
import com.vitorpamplona.amethyst.commons.ui.components.ThinPaddingTextField
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.text.MentionPreservingInputTransformation
import com.vitorpamplona.amethyst.commons.ui.text.currentWord
import com.vitorpamplona.amethyst.commons.ui.theme.EditFieldBorder
import com.vitorpamplona.amethyst.commons.ui.theme.EditFieldModifier
import com.vitorpamplona.amethyst.commons.ui.theme.EditFieldTrailingIconModifier
import com.vitorpamplona.amethyst.commons.ui.theme.PostKeyboard
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightChat
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.unicodeEmoji.ui.EmojiPickerButton
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.launch

/**
 * The assistant's draft: its text, its `@` mentions and the pictures picked to go with it. Picking a person writes a `nostr:` URI into the text,
 * never the `@npub1…` short form: the prompt goes to the model verbatim, with no send-time tagger
 * to resolve a short form, and the agent's tools take the URI as it is.
 */
@Stable
class AssistantComposerState(
    val message: TextFieldState,
    val userSuggestions: UserSuggestionState,
) {
    /** Pictures to send with the text, as picked. */
    val pictures = mutableStateListOf<SelectedMedia>()

    /** True while the pictures are read and shrunk for sending. */
    var preparing by mutableStateOf(false)

    /** Why the last pick or send left a picture out; cleared by the next pick or send. */
    var problem by mutableStateOf<PictureProblem?>(null)

    fun canSend(idle: Boolean) = idle && !preparing && (message.text.isNotBlank() || pictures.isNotEmpty())

    fun pick(media: List<SelectedMedia>) {
        val images = media.filter { it.isImage() == true }
        pictures.addAll(images)
        // A video or other file picked with them isn't sent: say so rather than drop it quietly.
        problem = if (images.size < media.size) PictureProblem.UNREADABLE else null
    }

    fun onMessageChanged() {
        if (!message.selection.collapsed) return
        val word = message.currentWord()
        if (word.startsWith("@")) {
            userSuggestions.processCurrentWord(word)
        } else {
            userSuggestions.reset()
        }
    }

    fun autocompleteWithUser(user: User) {
        userSuggestions.replaceCurrentWord(message, message.currentWord(), user, forceNostrUri = true)
        userSuggestions.reset()
    }

    /**
     * Reads the pictures and hands the draft to [onSend], then empties the composer. When a picture
     * can't be sent (unreadable, or it keeps its location), nothing is sent and the draft stays.
     */
    suspend fun send(
        uploader: MediaUploader,
        onSend: (text: String, images: List<ImageInput>, pictures: List<String>) -> Unit,
    ) {
        if (preparing) return
        preparing = true
        problem = null
        try {
            val text = message.text.toString()
            val picked = pictures.toList()
            val prepared = picked.map { uploader.assistantPicture(it) }
            problem =
                when {
                    prepared.any { it is AssistantPicture.KeepsLocation } -> PictureProblem.LOCATION
                    prepared.any { it is AssistantPicture.Unreadable } -> PictureProblem.UNREADABLE
                    else -> null
                }
            if (problem != null) return
            onSend(text, prepared.map { (it as AssistantPicture.Ready).image }, picked.map { it.uri.toString() })
            // Only what went: a picture pasted, or words added after it, while these were prepared stay.
            // A draft edited inside what went is left whole, for the user to see.
            pictures.removeAll(picked)
            val now = message.text.toString()
            if (now.startsWith(text)) message.setTextAndPlaceCursorAtEnd(now.substring(text.length).trimStart())
            userSuggestions.reset()
        } finally {
            preparing = false
        }
    }
}

/** Why a picture was left out of a message. */
enum class PictureProblem { UNREADABLE, LOCATION }

/** The composer, started from [draft] and written back to it when it leaves the screen. */
@Composable
fun rememberAssistantComposerState(
    accountViewModel: AccountViewModel,
    draft: AssistantDraft,
): AssistantComposerState {
    val message = rememberTextFieldState(draft.text)
    val composer =
        remember(accountViewModel, message) {
            AssistantComposerState(message, UserSuggestionState(accountViewModel.account, accountViewModel.nip05ClientBuilder())).apply {
                pictures.addAll(draft.pictures)
            }
        }
    DisposableEffect(composer) {
        onDispose {
            draft.text = composer.message.text.toString()
            draft.pictures = composer.pictures.toList()
        }
    }
    return composer
}

/** The chats' message field (as in DMs and channels), with Stop in place of Send while the agent works. */
@Composable
fun AssistantComposer(
    composer: AssistantComposerState,
    state: AssistantChatState,
    accountViewModel: AccountViewModel,
    onSend: (text: String, images: List<ImageInput>, pictures: List<String>) -> Unit,
    onStop: () -> Unit,
) {
    val busy = state.status == AssistantStatus.WORKING || state.status == AssistantStatus.NEEDS_APPROVAL
    val scope = rememberCoroutineScope()
    Column(modifier = EditFieldModifier) {
        ShowUserSuggestionList(
            composer.userSuggestions,
            composer::autocompleteWithUser,
            accountViewModel,
            SuggestionListDefaultHeightChat,
        )
        if (composer.pictures.isNotEmpty()) PictureStrip(composer)
        composer.problem?.let { problem ->
            Text(
                text =
                    stringRes(
                        when (problem) {
                            PictureProblem.UNREADABLE -> Res.string.assistant_picture_unreadable
                            PictureProblem.LOCATION -> Res.string.assistant_picture_location
                        },
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
            )
        }
        ThinPaddingTextField(
            state = composer.message,
            onTextChanged = { composer.onMessageChanged() },
            // A picture pasted, or sent from the keyboard's sticker and GIF panel.
            onContentReceived = { received ->
                composer.pick(received.map { if (it.mimeType == null) SelectedMedia(it.uri, accountViewModel.mediaUploader.mimeType(it.uri)) else it })
            },
            inputTransformation = MentionPreservingInputTransformation,
            keyboardOptions = PostKeyboard,
            shape = EditFieldBorder,
            modifier = Modifier.fillMaxWidth(),
            // Right-to-left prompts (Arabic, Persian, Hebrew) start from the right, as in the chats.
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
            placeholder = {
                Text(
                    text = stringRes(Res.string.assistant_message_hint),
                    color = MaterialTheme.colorScheme.placeholderText,
                )
            },
            trailingIcon = {
                if (busy) {
                    IconButton(onClick = onStop, modifier = EditFieldTrailingIconModifier) {
                        Icon(MaterialSymbols.Stop, contentDescription = stringRes(Res.string.claude_code_stop))
                    }
                } else {
                    ThinSendButton(
                        isActive = composer.canSend(state.status == AssistantStatus.IDLE),
                        modifier = EditFieldTrailingIconModifier,
                    ) {
                        scope.launch { composer.send(accountViewModel.mediaUploader, onSend) }
                    }
                }
            },
            leadingIcon = {
                EditFieldLeadingIcons {
                    SelectFromGallery(
                        isUploading = composer.preparing,
                        tint = MaterialTheme.colorScheme.placeholderText,
                        modifier = Modifier.height(32.dp).padding(start = 2.dp),
                        onImageChosen = composer::pick,
                    )
                    // Unicode only: a custom emoji would reach the model as `:shortcode:` text it can't see.
                    EmojiPickerButton(null, composer.message, tint = MaterialTheme.colorScheme.placeholderText)
                }
            },
            colors =
                TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            spellCheck = true,
            outputTransformation = rememberUrlUserTagOutputTransformation(),
        )
    }
}

/** The picked pictures above the field, each with an X to take it out. */
@Composable
private fun PictureStrip(composer: AssistantComposerState) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        composer.pictures.forEach { media ->
            Box(Modifier.size(64.dp)) {
                AsyncImage(
                    model = media.uri.toString(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(3.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                            .clickable(enabled = !composer.preparing) { composer.pictures.remove(media) },
                ) {
                    Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.assistant_remove_picture), modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}
