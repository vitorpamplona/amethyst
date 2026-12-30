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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ActivitiesToolServer
import com.vitorpamplona.amethyst.commons.claudecode.BlossomToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer
import com.vitorpamplona.amethyst.commons.claudecode.LabelPicture
import com.vitorpamplona.amethyst.commons.claudecode.MessagesToolServer
import com.vitorpamplona.amethyst.commons.claudecode.NavigationToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ObserverToolServer
import com.vitorpamplona.amethyst.commons.claudecode.PostingToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ReadingToolServer
import com.vitorpamplona.amethyst.commons.claudecode.RelaySessions
import com.vitorpamplona.amethyst.commons.claudecode.RelayToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ServerToolServer
import com.vitorpamplona.amethyst.commons.claudecode.SocialToolServer
import com.vitorpamplona.amethyst.commons.claudecode.SourceToolServer
import com.vitorpamplona.amethyst.commons.claudecode.TranslationToolServer
import com.vitorpamplona.amethyst.commons.claudecode.TriedLabel
import com.vitorpamplona.amethyst.commons.claudecode.WalletToolServer
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringCatalog
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringPreviewSource
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringPreviews
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringValue
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationChange
import com.vitorpamplona.amethyst.commons.ui.LabelOverride
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.translations.LabelPointer
import com.vitorpamplona.amethyst.commons.ui.translations.boxedPreview
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The assistant's tool servers beyond settings, the account basics and the screen
 * ([com.vitorpamplona.amethyst.commons.claudecode.AssistantTools.SPECS]), for this account,
 * opening screens through [nav].
 *
 * [owned] relay sessions belong to the caller, who ends them; without them, this screen keeps its
 * own, which end with it.
 */
@Composable
fun rememberAssistantExtraTools(
    accountViewModel: AccountViewModel,
    nav: INav,
    owned: RelaySessions? = null,
): List<HostToolServer> {
    val services = LocalAppServices.current
    val printers = services.frontPagePrinters
    // The raw relay sockets outlive a change of nav, but not the account or this screen.
    val relaySessions = owned ?: remember(accountViewModel) { RelaySessions() }
    if (owned == null) DisposableEffect(relaySessions) { onDispose { relaySessions.closeAll() } }
    return remember(accountViewModel, nav, services, relaySessions) {
        listOf(
            NavigationToolServer(
                accountViewModel = accountViewModel,
                // Tools run off the main thread; navigation happens on it.
                openScreen = { route -> navScope.launch { nav.nav(route) } },
                goBack = { withContext(Dispatchers.Main) { nav.popBack() } },
            ),
            SocialToolServer(accountViewModel),
            ActivitiesToolServer(accountViewModel),
            ConfigToolServer(accountViewModel),
            PostingToolServer(accountViewModel),
            WalletToolServer(accountViewModel),
            ObserverToolServer(accountViewModel, printers),
            MessagesToolServer(accountViewModel),
            ReadingToolServer(accountViewModel),
            RelayToolServer(accountViewModel, relaySessions),
            BlossomToolServer(accountViewModel, services::blossomClient),
            ServerToolServer(accountViewModel, services),
            SourceToolServer(accountViewModel),
            TranslationToolServer(accountViewModel, ::pointAtLabel, services::blossomClient, labelPreviews(services.stringPreviews), ::tryLabelFix),
        )
    }
}

private val navScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

/**
 * The label the user points at on the app's screen ([LabelPointer]), as the translation tools take
 * it; null when they cancel or no app window shows (an assistant reached from outside the app).
 */
suspend fun pointAtLabel(): LabelPicture? =
    LabelPointer.point()?.let { pointed ->
        LabelPicture(pointed.drawn.mapValues { it.value.template }, pointed.picture, pointed.keyPicture)
    }

/**
 * Where a string shows, from the string preview catalog of [source]: the preview's picture around
 * the label, boxed, as the translation tools take it; null when the app has no catalog.
 */
fun labelPreviews(source: StringPreviewSource): (suspend (key: String) -> ByteArray?)? {
    if (source === StringPreviewSource.None) return null
    val previews = StringPreviews(source)
    return { key -> previews.of(key)?.let { preview -> withContext(Dispatchers.Default) { boxedPreview(preview) } } }
}

/**
 * [changes] shown in place in the app until the user captures their label ([LabelPointer.tryOut]):
 * that part of the screen before and after, as the translation tools take it; null when they cancel.
 */
suspend fun tryLabelFix(changes: List<TranslationChange>): TriedLabel? = LabelPointer.tryOut(labelOverrides(changes))?.let { TriedLabel(it.before, it.after) }

/**
 * What each changed key draws instead. A plural's new form is the one of the same category as the
 * form the app picked for the count: that form is found among the old texts (the locale's, or the
 * English it showed), since the rule mapping a count to a category is the resource library's own.
 */
fun labelOverrides(changes: List<TranslationChange>): Map<String, LabelOverride> =
    changes
        .sortedBy { if (it.catalog == StringCatalog.COMPOSE) 0 else 1 }
        .distinctBy { it.key }
        .associate { change ->
            change.key to
                when (val after = change.after) {
                    is StringValue.Text -> {
                        LabelOverride { after.text }
                    }

                    is StringValue.Plural -> {
                        val categoryOf = HashMap<String, String>()
                        listOfNotNull(change.english, change.before).forEach { old -> (old as? StringValue.Plural)?.items?.forEach { (q, t) -> if (t !in categoryOf) categoryOf[t] = q } }
                        LabelOverride { current -> after.items[categoryOf[current]] ?: after.items["other"] ?: current }
                    }
                }
        }
