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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.vitorpamplona.amethyst.commons.assistant.AssistantChatState
import com.vitorpamplona.amethyst.commons.assistant.AssistantStatus
import com.vitorpamplona.amethyst.commons.chats.ui.ThinSendButton
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.assistant_message_hint
import com.vitorpamplona.amethyst.commons.resources.claude_code_stop
import com.vitorpamplona.amethyst.commons.ui.actions.rememberUrlUserTagOutputTransformation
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
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * The assistant's draft and its `@` mentions. Picking a person writes a `nostr:` URI into the text,
 * never the `@npub1…` short form: the prompt goes to the model verbatim, with no send-time tagger
 * to resolve a short form, and the agent's tools take the URI as it is.
 */
@Stable
class AssistantComposerState(
    val message: TextFieldState,
    val userSuggestions: UserSuggestionState,
) {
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

    /** The draft to send, leaving the field empty. */
    fun take(): String {
        val text = message.text.toString()
        message.clearText()
        userSuggestions.reset()
        return text
    }
}

@Composable
fun rememberAssistantComposerState(accountViewModel: AccountViewModel): AssistantComposerState {
    val message = rememberTextFieldState()
    return remember(accountViewModel, message) {
        AssistantComposerState(message, UserSuggestionState(accountViewModel.account, accountViewModel.nip05ClientBuilder()))
    }
}

/** The chats' message field (as in DMs and channels), with Stop in place of Send while the agent works. */
@Composable
fun AssistantComposer(
    composer: AssistantComposerState,
    state: AssistantChatState,
    accountViewModel: AccountViewModel,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
) {
    val busy = state.status == AssistantStatus.WORKING || state.status == AssistantStatus.NEEDS_APPROVAL
    Column(modifier = EditFieldModifier) {
        ShowUserSuggestionList(
            composer.userSuggestions,
            composer::autocompleteWithUser,
            accountViewModel,
            SuggestionListDefaultHeightChat,
        )
        ThinPaddingTextField(
            state = composer.message,
            onTextChanged = { composer.onMessageChanged() },
            inputTransformation = MentionPreservingInputTransformation,
            keyboardOptions = PostKeyboard,
            shape = EditFieldBorder,
            modifier = Modifier.fillMaxWidth(),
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
                        isActive = composer.message.text.isNotBlank() && state.status == AssistantStatus.IDLE,
                        modifier = EditFieldTrailingIconModifier,
                    ) {
                        onSend(composer.take())
                    }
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
