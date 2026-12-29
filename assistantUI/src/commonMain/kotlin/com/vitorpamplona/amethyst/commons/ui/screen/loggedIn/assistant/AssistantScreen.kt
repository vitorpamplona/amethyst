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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vitorpamplona.agents.ContentBlock
import com.vitorpamplona.agents.PermissionRequest
import com.vitorpamplona.amethyst.commons.assistant.AssistantChatState
import com.vitorpamplona.amethyst.commons.assistant.AssistantItem
import com.vitorpamplona.amethyst.commons.assistant.AssistantRuntime
import com.vitorpamplona.amethyst.commons.assistant.AssistantStatus
import com.vitorpamplona.amethyst.commons.claudecode.AccountToolServer
import com.vitorpamplona.amethyst.commons.claudecode.OnlineAgentBackend
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.EmptyTagList
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.amethyst_assistant
import com.vitorpamplona.amethyst.commons.resources.amethyst_assistant_desc
import com.vitorpamplona.amethyst.commons.resources.assistant_add_key
import com.vitorpamplona.amethyst.commons.resources.assistant_asks_approval
import com.vitorpamplona.amethyst.commons.resources.assistant_new_conversation
import com.vitorpamplona.amethyst.commons.resources.assistant_no_agent_text
import com.vitorpamplona.amethyst.commons.resources.assistant_no_agent_text_desktop
import com.vitorpamplona.amethyst.commons.resources.assistant_no_agent_title
import com.vitorpamplona.amethyst.commons.resources.assistant_runs_on
import com.vitorpamplona.amethyst.commons.resources.assistant_thinking
import com.vitorpamplona.amethyst.commons.resources.assistant_undo
import com.vitorpamplona.amethyst.commons.resources.assistant_undone
import com.vitorpamplona.amethyst.commons.resources.claude_code_allow
import com.vitorpamplona.amethyst.commons.resources.claude_code_deny
import com.vitorpamplona.amethyst.commons.resources.claude_code_settings_starter_catch_up
import com.vitorpamplona.amethyst.commons.resources.claude_code_settings_starter_notifications
import com.vitorpamplona.amethyst.commons.resources.claude_code_settings_starter_privacy
import com.vitorpamplona.amethyst.commons.resources.claude_code_settings_starter_text
import com.vitorpamplona.amethyst.commons.ui.components.RichTextViewer
import com.vitorpamplona.amethyst.commons.ui.content.RenderPlainMarkdown
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.ApprovalCardBody
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.rememberAssistantExtraTools
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.rememberSettingsTools
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.fitness.formatDuration
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.io.encoding.Base64

/**
 * The Amethyst assistant as a screen of its own: what a phone opens from Settings, and what a
 * window too narrow for the dock opens instead of the panel. [question] is asked once, on arrival.
 */
@Composable
fun AssistantScreen(
    runtime: AssistantRuntime,
    question: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Scaffold(
        topBar = {
            TopBarWithBackButton(stringRes(Res.string.amethyst_assistant), nav) {
                NewConversationButton(runtime)
            }
        },
    ) { padding ->
        AssistantContent(runtime, question, accountViewModel, nav, Modifier.padding(padding))
    }
}

/** Starts the conversation over; the old one stays saved with the agent. */
@Composable
fun NewConversationButton(runtime: AssistantRuntime) {
    val state by runtime.chat.state.collectAsStateWithLifecycle()
    IconButton(onClick = { runtime.chat.startOver() }, enabled = state.items.isNotEmpty() && !state.isBusy) {
        Icon(MaterialSymbols.Add, contentDescription = stringRes(Res.string.assistant_new_conversation))
    }
}

/** The conversation and its composer, with no bar of its own: a screen's body, or a dock panel. */
@Composable
fun AssistantContent(
    runtime: AssistantRuntime,
    question: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    BindAssistant(runtime, accountViewModel, nav)
    LaunchedEffect(runtime) { runtime.chat.open() }
    val state by runtime.chat.state.collectAsStateWithLifecycle()

    // Asked once per visit: coming back to the screen must not ask again.
    var asked by rememberSaveable(question) { mutableStateOf(false) }
    LaunchedEffect(question, state.status) {
        if (!asked && !question.isNullOrBlank() && state.status == AssistantStatus.IDLE) {
            asked = true
            runtime.chat.send(question)
        }
    }

    Column(modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.status == AssistantStatus.NO_AGENT -> NoAgent(runtime.hasAgentPrograms) { nav.nav(Route.AgentKeysSettings) }
                state.items.isEmpty() && state.status == AssistantStatus.STARTING -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.items.isEmpty() && !state.isBusy -> Intro(state.agentName) { runtime.chat.send(it) }
                else -> Messages(state, runtime, accountViewModel, nav)
            }
        }
        if (state.status != AssistantStatus.NO_AGENT) {
            val composer = rememberAssistantComposerState(accountViewModel, runtime.draft)
            AssistantComposer(composer, state, accountViewModel, onSend = { text, images, pictures -> runtime.chat.send(text, images, pictures) }, onStop = { runtime.chat.interrupt() })
        }
    }
}

/** Points the assistant's tools at this account and this navigation while it shows. */
@Composable
private fun BindAssistant(
    runtime: AssistantRuntime,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val settings = rememberSettingsTools(accountViewModel, nav)
    val account = remember(accountViewModel) { AccountToolServer(accountViewModel) }
    val access = remember(accountViewModel) { OnlineAgentBackend.Access.of(accountViewModel) }
    // The runtime's sessions: a watch has to go on while the user is elsewhere in the app.
    val extra = rememberAssistantExtraTools(accountViewModel, nav, runtime.relaySessions)
    val accountKey = accountViewModel.account.signer.pubKey
    SideEffect { runtime.bind(settings, account, access, extra, accountKey = accountKey) }
    DisposableEffect(runtime) {
        runtime.shown()
        onDispose { runtime.hidden() }
    }
}

@Composable
private fun Messages(
    state: AssistantChatState,
    runtime: AssistantRuntime,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val listState = rememberLazyListState()
    val uriHandler = LocalUriHandler.current
    val onLink: (String) -> Unit = { uriHandler.openUri(it) }
    val count = state.items.size + (if (state.streaming.isNotEmpty()) 1 else 0) + state.pending.size
    LaunchedEffect(count, state.status) { if (count > 0) listState.animateScrollToItem(count) }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding =
            androidx.compose.foundation.layout
                .PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(state.items, key = { it.id }) { item ->
            when (item) {
                is AssistantItem.Prompt -> {
                    PromptBubble(item.text, item.pictures, accountViewModel, nav)
                }

                is AssistantItem.Reply -> {
                    AssistantReply(item.text, accountViewModel, nav)
                }

                is AssistantItem.ToolCall -> {
                    Column {
                        ToolCallRow(item, canUndo = runtime.chat.canUndo(item), onUndo = { runtime.chat.undo(item) })
                        // What a read found, as the app's own screens draw it.
                        if (item.done && !item.isError) AssistantNoteCards(item.tool, item.notes, accountViewModel, nav)
                        if (item.pictures.isNotEmpty()) ToolPictures(item.pictures)
                    }
                }

                is AssistantItem.Notice -> {
                    NoticeRow(item)
                }
            }
        }
        if (state.streaming.isNotEmpty()) {
            item(key = "streaming") { RenderPlainMarkdown(state.streaming, onLink, Modifier.fillMaxWidth(), cached = false) }
        }
        items(state.pending, key = { "ask-" + it.requestId }) { request ->
            ApprovalCardView(state, request, accountViewModel, nav, onAllow = { runtime.chat.approve(request) }, onDeny = { runtime.chat.deny(request) })
        }
        if (state.status == AssistantStatus.WORKING && state.streaming.isEmpty()) {
            item(key = "working") { Working() }
        }
    }
}

@Composable
private fun PromptBubble(
    text: String,
    pictures: List<String>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (pictures.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
            pictures.forEach { picture ->
                AsyncImage(
                    model = picture,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)),
                )
            }
        }
    }
    if (text.isBlank()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        val bubble = MaterialTheme.colorScheme.surfaceContainerHigh
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = bubble,
            modifier = Modifier.widthIn(max = 480.dp),
        ) {
            // As a chat message renders it: the nostr: URI an @ mention wrote shows as the person's name.
            val background = remember(bubble) { mutableStateOf(bubble) }
            RichTextViewer(
                content = text,
                canPreview = false,
                quotesLeft = 0,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                tags = EmptyTagList,
                backgroundColor = background,
                accountViewModel = accountViewModel,
                nav = nav,
            )
        }
    }
}

@Composable
private fun ToolCallRow(
    call: AssistantItem.ToolCall,
    canUndo: Boolean,
    onUndo: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            !call.done -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            call.isError -> Icon(MaterialSymbols.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
            else -> Icon(MaterialSymbols.Check, contentDescription = null, tint = muted, modifier = Modifier.size(16.dp))
        }
        // A call still running says how long it has taken, so a slow download reads as working.
        val running = if (call.done || call.startedAt == 0L) null else runningFor(call.startedAt)
        Text(
            listOfNotNull(call.tool.replace('_', ' '), call.summary, running).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        // A follow, a mute, a reaction that went through can be taken back here, without asking again.
        if (call.undone) {
            Text(stringRes(Res.string.assistant_undone), style = MaterialTheme.typography.bodySmall, color = muted)
        } else if (canUndo) {
            TextButton(onClick = onUndo, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(28.dp)) {
                Text(stringRes(Res.string.assistant_undo), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * How long a call that started at [startedAt] (seconds) has run, ticking each second, once it has
 * run a few; null before that. Counted from the start, so scrolling away and back keeps the time.
 */
@Composable
private fun runningFor(startedAt: Long): String? {
    var now by remember(startedAt) { mutableLongStateOf(TimeUtils.now()) }
    LaunchedEffect(startedAt) {
        while (true) {
            delay(1_000)
            now = TimeUtils.now()
        }
    }
    val seconds = now - startedAt
    return if (seconds < SHOW_RUNNING_AFTER_SECONDS) null else formatDuration(seconds)
}

/** A call shows how long it runs once it has taken this long. */
private const val SHOW_RUNNING_AFTER_SECONDS = 3L

@Composable
private fun NoticeRow(notice: AssistantItem.Notice) {
    Text(
        notice.text,
        style = MaterialTheme.typography.bodySmall,
        color = if (notice.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Working() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        Text(stringRes(Res.string.assistant_thinking), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What a tool call would do, and Allow / Deny. A post or a payment makes Deny the default. */
@Composable
private fun ApprovalCardView(
    state: AssistantChatState,
    request: PermissionRequest,
    accountViewModel: AccountViewModel,
    nav: INav,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
) {
    val card = state.cards[request.requestId]
    val what = if (card == null) state.notes[request.requestId] ?: request.summary else null
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringRes(Res.string.assistant_asks_approval), style = MaterialTheme.typography.titleSmall)
            if (card != null) ApprovalCardBody(card, accountViewModel, nav) else Text(what.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (request.defaultToNo) {
                    OutlinedButton(onClick = onAllow) { Text(stringRes(Res.string.claude_code_allow)) }
                    Button(onClick = onDeny) { Text(stringRes(Res.string.claude_code_deny)) }
                } else {
                    OutlinedButton(onClick = onDeny) { Text(stringRes(Res.string.claude_code_deny)) }
                    Button(onClick = onAllow) { Text(stringRes(Res.string.claude_code_allow)) }
                }
            }
        }
    }
}

@Composable
private fun Intro(
    agentName: String?,
    onStarter: (String) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Icon(MaterialSymbols.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        }
        Text(stringRes(Res.string.amethyst_assistant), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            stringRes(Res.string.amethyst_assistant_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        if (agentName != null) {
            Text(stringRes(Res.string.assistant_runs_on, agentName), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(4.dp))
        listOf(
            stringRes(Res.string.claude_code_settings_starter_catch_up),
            stringRes(Res.string.claude_code_settings_starter_text),
            stringRes(Res.string.claude_code_settings_starter_notifications),
            stringRes(Res.string.claude_code_settings_starter_privacy),
        ).forEach { text ->
            Surface(
                onClick = { onStarter(text) },
                shape = RoundedCornerShape(12.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            ) {
                Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }
    }
}

/** No agent here: what the assistant needs, and the way to the AI key. */
@Composable
private fun NoAgent(
    desktop: Boolean,
    onAddKey: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Icon(MaterialSymbols.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
        Text(stringRes(Res.string.assistant_no_agent_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            stringRes(if (desktop) Res.string.assistant_no_agent_text_desktop else Res.string.assistant_no_agent_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Button(onClick = onAddKey) { Text(stringRes(Res.string.assistant_add_key)) }
    }
}

/** The pictures a tool gave back, as the agent saw them. */
@Composable
private fun ToolPictures(pictures: List<ContentBlock.Image>) {
    val decoded = remember(pictures) { pictures.mapNotNull { picture -> picture.base64?.let { runCatching { Base64.decode(it).decodeToImageBitmap() }.getOrNull() } } }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        decoded.forEach { picture ->
            Image(
                picture,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.weight(1f).heightIn(max = 240.dp).clip(RoundedCornerShape(8.dp)),
            )
        }
    }
}
