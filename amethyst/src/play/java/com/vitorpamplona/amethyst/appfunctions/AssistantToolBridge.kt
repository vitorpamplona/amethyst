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
package com.vitorpamplona.amethyst.appfunctions

import androidx.appfunctions.AppFunctionSerializable
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.Amethyst
import com.vitorpamplona.amethyst.commons.claudecode.AccountToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ActivitiesToolServer
import com.vitorpamplona.amethyst.commons.claudecode.AssistantTools
import com.vitorpamplona.amethyst.commons.claudecode.BlossomToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer
import com.vitorpamplona.amethyst.commons.claudecode.MessagesToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ObserverToolServer
import com.vitorpamplona.amethyst.commons.claudecode.PostingToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ReadingToolServer
import com.vitorpamplona.amethyst.commons.claudecode.RelaySessions
import com.vitorpamplona.amethyst.commons.claudecode.RelayToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ServerToolServer
import com.vitorpamplona.amethyst.commons.claudecode.SettingsToolServer
import com.vitorpamplona.amethyst.commons.claudecode.SocialToolServer
import com.vitorpamplona.amethyst.commons.claudecode.SourceToolServer
import com.vitorpamplona.amethyst.commons.claudecode.TranslationToolServer
import com.vitorpamplona.amethyst.commons.claudecode.WalletToolServer
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.notices.ui.ResUserNoticeResolver
import com.vitorpamplona.amethyst.commons.settings.registry.AmethystSettings
import com.vitorpamplona.amethyst.commons.ui.components.toasts.ToastManager
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.labelPreviews
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.pointAtLabel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.tryLabelFix
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.amethyst.ui.platform.AndroidAppServices
import com.vitorpamplona.amethyst.ui.screen.loggedIn.AndroidAccountViewModelHost
import com.vitorpamplona.quartz.nip55AndroidSigner.client.NostrSignerExternal
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.Json as KJson

/** What one of the assistant's tools answered, for the App Functions that run them. */
@AppFunctionSerializable(isDescribedByKDoc = true)
class AssistantToolResult(
    /** The answer, as text: what was found or done, or why nothing was. */
    val text: String,
    /** True when the call failed or was refused; [text] says why. */
    val isError: Boolean,
)

/**
 * Runs the Amethyst assistant's own tools for the App Functions generated from them
 * (`AmethystAppFunctions`, the generated region), so Gemini and the in-app assistant do the same
 * thing with the same code. The tool servers are built for the signed-in account on a
 * [BaseAccountViewModel] of their own, without any screen, and rebuilt when the account changes.
 * Not the app's [com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel]: building one
 * registers it with the call and nest bridges, which belong to the screen's own.
 *
 * The assistant asks the user on a card before a tool that signs, pays or sends; an App Function
 * has no card, so it runs straight away, as the hand-written ones do. The exception is the tools
 * that change or bill the user's own server ([ServerToolServer.ALWAYS_ASK]): they have no App
 * Function and are refused here, so they only run after a yes on the assistant's card. An external NIP-55 signer
 * (Amber) can't show its approval from a background dispatch, so those tools refuse with it.
 */
object AssistantToolBridge {
    private const val TAG = "AssistantToolBridge"

    private val lock = Mutex()
    private var bound: Bound? = null

    /** Closes what Gemini left open (raw relay sockets) once it stops calling for a while. */
    private val idleScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var idle: Job? = null
    private const val IDLE_CLOSE_MS = 10 * 60 * 1000L

    private class Bound(
        val account: Account,
        val store: ViewModelStore,
        val sessions: RelaySessions,
        val servers: Map<String, HostToolServer>,
    )

    /** The tools that only read, which run whatever the signer: the rest sign, pay or decrypt. */
    private val readOnly: Set<String> by lazy { AssistantTools.ALL.flatMap { it.readOnly }.toSet() }

    /** Not read-only, but they sign nothing either: stopping a sync must work with any signer. */
    private val UNSIGNED = setOf(AccountToolServer.STOP_SYNC)

    /** Runs [tool] with the arguments [build] puts, for the signed-in account. */
    suspend fun call(
        tool: String,
        build: JsonObjectBuilder.() -> Unit = {},
    ): AssistantToolResult {
        val account = Amethyst.instance.sessionManager.loggedInAccount()
        if (account == null) {
            release()
            return AssistantToolResult("No account is signed in to Amethyst.", isError = true)
        }
        if (tool !in readOnly && tool !in UNSIGNED && account.signer is NostrSignerExternal) {
            return AssistantToolResult(
                "Amethyst signs with an external NIP-55 signer (Amber), whose approval can't open from Gemini. Open Amethyst to do this.",
                isError = true,
            )
        }
        val server = serversFor(account)[tool] ?: return AssistantToolResult("Amethyst has no tool named $tool.", isError = true)
        // The server's resize, storage, restart, domain and delete tools wait for the user's yes on a
        // card in the assistant; an App Function has none, so Gemini sends the user there.
        if (server is ServerToolServer && server.alwaysAsks(tool)) {
            return AssistantToolResult("This changes or bills the user's own server, so it needs their approval: open Amethyst's assistant, or Settings > Your own server, to do it.", isError = true)
        }
        idle?.cancel()
        idle =
            idleScope.launch {
                delay(IDLE_CLOSE_MS)
                lock.withLock { bound?.sessions?.closeAll() }
            }
        return try {
            val result = server.call(tool, buildJsonObject(build))
            val images = if (result.images.isNotEmpty()) "\n(${result.images.size} image(s) left out: App Functions return text only.)" else ""
            AssistantToolResult(result.text + images, result.isError)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$tool failed", e)
            AssistantToolResult("$tool failed: ${e.message ?: e::class.simpleName}", isError = true)
        }
    }

    private suspend fun serversFor(account: Account): Map<String, HostToolServer> =
        lock.withLock {
            bound?.takeIf { it.account === account }?.let { return it.servers }
            // A ViewModel is made and cleared on the main thread.
            val fresh =
                withContext(Dispatchers.Main) {
                    bound?.let(::unbind)
                    bind(account)
                }
            bound = fresh
            fresh.servers
        }

    /** Drops the tool servers of an account that signed out. */
    private suspend fun release() {
        lock.withLock {
            val old = bound ?: return
            bound = null
            withContext(Dispatchers.Main) { unbind(old) }
        }
    }

    private fun unbind(old: Bound) {
        old.sessions.closeAll()
        old.store.clear()
    }

    private fun bind(account: Account): Bound {
        val store = ViewModelStore()
        val factory =
            viewModelFactory {
                initializer {
                    BaseAccountViewModel(
                        account = account,
                        settings = Amethyst.instance.uiState,
                        torSettings = Amethyst.instance.torPrefs.value,
                        dataSources = Amethyst.instance.sources,
                        httpClientBuilder = Amethyst.instance.roleBasedHttpClientBuilder,
                        nip05ClientBuilder = { Amethyst.instance.nip05Client },
                        host = AndroidAccountViewModelHost(Amethyst.instance),
                        // Nothing shows these: the tools' answers say what happened.
                        notices = ToastManager(),
                        noticeResolver = ResUserNoticeResolver,
                    )
                }
            }
        val accountViewModel = ViewModelProvider.create(store, factory)[BaseAccountViewModel::class]
        val sessions = RelaySessions()
        val servers =
            listOf(
                SettingsToolServer(
                    registry = { AmethystSettings.registry(accountViewModel.settings.uiSettingsFlow, account.settings) },
                    openScreen = { },
                ),
                AccountToolServer(accountViewModel),
                SocialToolServer(accountViewModel),
                ActivitiesToolServer(accountViewModel),
                ConfigToolServer(accountViewModel),
                PostingToolServer(accountViewModel),
                WalletToolServer(accountViewModel),
                ObserverToolServer(accountViewModel, Amethyst.instance.frontPagePrinters),
                MessagesToolServer(accountViewModel),
                ReadingToolServer(accountViewModel),
                RelayToolServer(accountViewModel, sessions),
                BlossomToolServer(accountViewModel, Amethyst.instance::blossomClient),
                ServerToolServer(accountViewModel, AndroidAppServices),
                SourceToolServer(accountViewModel),
                TranslationToolServer(accountViewModel, ::pointAtLabel, Amethyst.instance::blossomClient, labelPreviews(AndroidAppServices.stringPreviews), ::tryLabelFix),
            )
        return Bound(account, store, sessions, servers.flatMap { server -> server.tools.map { it.name to server } }.toMap())
    }
}

/** A JSON argument an App Function takes as text (a filter, an event): parsed when it is JSON, kept as a string when not. */
internal fun JsonObjectBuilder.putJson(
    key: String,
    text: String?,
) {
    if (text == null) return
    put(key, runCatching { KJson.parseToJsonElement(text) }.getOrElse { JsonPrimitive(text) })
}

internal fun JsonObjectBuilder.putStrings(
    key: String,
    values: List<String>?,
) {
    if (values == null) return
    putJsonArray(key) { values.forEach { add(JsonPrimitive(it)) } }
}
