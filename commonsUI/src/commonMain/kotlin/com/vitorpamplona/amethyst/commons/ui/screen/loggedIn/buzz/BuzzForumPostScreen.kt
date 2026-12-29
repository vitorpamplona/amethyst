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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.buzz.actions.ForumPostTemplates
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.composer.IExpiration
import com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.buzz_forum_body_label
import com.vitorpamplona.amethyst.commons.resources.buzz_forum_invalid_relay
import com.vitorpamplona.amethyst.commons.resources.buzz_forum_new_title
import com.vitorpamplona.amethyst.commons.resources.buzz_forum_post_action
import com.vitorpamplona.amethyst.commons.resources.buzz_forum_post_failed
import com.vitorpamplona.amethyst.commons.resources.composer_option_expiration
import com.vitorpamplona.amethyst.commons.resources.composer_options_section_reach
import com.vitorpamplona.amethyst.commons.resources.content_warning
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.contentWarning.ContentWarningOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.expiration.ExpirationOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptions
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionsSection
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolbar
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolsFormStartPadding
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.composerBody
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The forum post's options: a content warning (NIP-36) and an expiration (NIP-40), both off until
 * picked from the toolbar's options.
 */
@Stable
private class ForumPostOptions : IExpiration {
    var wantsToMarkAsSensitive by mutableStateOf(false)
    var contentWarningDescription by mutableStateOf("")

    var wantsExpirationDate by mutableStateOf(false)
    override var expirationDate by mutableLongStateOf(TimeUtils.oneDayAhead())

    fun toggleMarkAsSensitive() {
        wantsToMarkAsSensitive = !wantsToMarkAsSensitive
    }

    fun toggleExpirationDate() {
        wantsExpirationDate = !wantsExpirationDate
        if (wantsExpirationDate) expirationDate = TimeUtils.oneDayAhead()
    }

    fun activeCount(): Int = listOf(wantsToMarkAsSensitive, wantsExpirationDate).count { it }
}

/**
 * Composer for a Buzz **forum post** (NIP kind 45001) — the root of a forum thread in a
 * workspace channel. The post body is the event content (Buzz forum posts carry no
 * separate title). Published to the channel's host relay through [ForumPostTemplates.forumPost],
 * with an optional content warning and expiration. Reached from the Threads tab's compose FAB
 * on a Buzz-dialect relay.
 */
@Composable
fun BuzzForumPostScreen(
    channelId: String,
    relayUrl: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var body by remember { mutableStateOf("") }
    var isPosting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val options = remember { ForumPostOptions() }
    val invalidRelayText = stringRes(Res.string.buzz_forum_invalid_relay)
    val scope = rememberCoroutineScope()

    val post: () -> Unit = post@{
        val relay = RelayUrlNormalizer.normalizeOrNull(relayUrl)
        if (relay == null) {
            error = invalidRelayText
            return@post
        }
        isPosting = true
        error = null
        // Publish on IO, then pop back on the composition's main scope.
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    // Resolve any `@`/`nostr:` mention in the body into a `nostr:` ref and
                    // collect the cited users as `p` tags, so naming a member both notifies
                    // them and renders as a link — matching the chat/reply composers.
                    val tagger =
                        NewMessageTagger(
                            message = body,
                            pTags = emptyList(),
                            eTags = emptyList(),
                            dao = accountViewModel,
                            // Buzz's clients only render `nostr:npub1…` mentions.
                            npubMentions = true,
                        )
                    tagger.run()
                    val template =
                        ForumPostTemplates.forumPost(
                            channelId,
                            tagger.message,
                            mentions = tagger.pTags?.map { it.pubkeyHex }.orEmpty(),
                            contentWarning = if (options.wantsToMarkAsSensitive) options.contentWarningDescription else null,
                            expiration = if (options.wantsExpirationDate) options.expirationDate else null,
                        )
                    if (template != null) {
                        accountViewModel.account.signAndSendPrivatelyOrBroadcast(template) { listOf(relay) }
                    }
                }
                nav.popBack()
            } catch (e: Exception) {
                isPosting = false
                currentCoroutineContext().ensureActive()
                error = loadStringRes(Res.string.buzz_forum_post_failed, e.message ?: e::class.simpleName)
            }
        }
    }

    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = Res.string.buzz_forum_post_action,
                titleRes = Res.string.buzz_forum_new_title,
                isActive = { body.isNotBlank() },
                onCancel = { nav.popBack() },
                onPost = post,
                isBusy = { isPosting },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePaddingSafe()
                .fillMaxSize(),
        ) {
            // The body as one filled prose tile under the "New forum topic" top bar: the prompt is
            // the placeholder, so no label repeats the title; a failure shows as one red line under
            // it, and the options that are on follow as their cards.
            Column(
                modifier =
                    Modifier
                        .then(composerBody())
                        .fillMaxWidth()
                        .keyboardVerticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ComposerTextTile(
                    value = body,
                    onValueChange = {
                        body = it
                        error = null
                    },
                    placeholder = stringRes(Res.string.buzz_forum_body_label),
                    minLines = 8,
                    maxLines = Int.MAX_VALUE,
                    isError = error != null,
                    enabled = !isPosting,
                )
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                if (options.wantsToMarkAsSensitive) {
                    ContentWarningOptionCard(
                        description = options.contentWarningDescription,
                        onDescriptionChange = { options.contentWarningDescription = it },
                        onRemove = { options.toggleMarkAsSensitive() },
                    )
                }

                if (options.wantsExpirationDate) {
                    ExpirationOptionCard(options, onRemove = { options.toggleExpirationDate() })
                }
            }

            ComposerToolbar(startPadding = ComposerToolsFormStartPadding) { _ ->
                ForumPostOptionsButton(options)
            }
        }
    }
}

/** The post's options (content warning, expiration), one tap away in the options sheet. */
@Composable
private fun ForumPostOptionsButton(options: ForumPostOptions) {
    ComposerOptions(activeCount = options.activeCount()) {
        ComposerOptionsSection(stringRes(Res.string.composer_options_section_reach)) {
            ComposerOptionTile(
                label = stringRes(Res.string.content_warning),
                icon = MaterialSymbols.VisibilityOff,
                active = options.wantsToMarkAsSensitive,
                onToggle = { options.toggleMarkAsSensitive() },
            )
            ComposerOptionTile(
                label = stringRes(Res.string.composer_option_expiration),
                icon = MaterialSymbols.Timer,
                active = options.wantsExpirationDate,
                onToggle = { options.toggleExpirationDate() },
            )
        }
    }
}
