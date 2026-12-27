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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.uri.RouteUrlCodec
import com.vitorpamplona.amethyst.commons.qrcode.classifyScannedPayload
import com.vitorpamplona.amethyst.commons.qrcode.ui.scanner.BrowserQrScannerDialog
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.share_received_files_lost
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.ReceivedShare
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.ShareInbox
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SharedFiles
import com.vitorpamplona.amethyst.commons.ui.navigation.ShareTarget
import com.vitorpamplona.amethyst.commons.ui.navigation.ShareTargetChooser
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import com.vitorpamplona.amethyst.commons.ui.navigation.openShare
import com.vitorpamplona.amethyst.commons.ui.navigation.routes.consumesSharesInPlace
import com.vitorpamplona.amethyst.commons.ui.navigation.shareTargetsFor
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.ScanOutcome
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.routeForScannedPayload
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.js.ExperimentalWasmJsInterop

/**
 * Asks what to do with each thing another app shared, and opens it there. A web app has one entry in
 * the share sheet, so the choice Android offers in it is made here. It is also the consent: any site
 * can post to a share target's address, so nothing happens to a share before the user picks.
 *
 * Runs once an account is open, so a share waits for the login and for the key's password.
 */
@Composable
internal fun IncomingSharesEffect(nav: Nav) {
    val scope = rememberCoroutineScope()
    var share by remember { mutableStateOf<ReceivedShare?>(null) }
    // Answered, but its record may still be on its way out: another arrival must not ask again.
    var answered by remember { mutableStateOf<String?>(null) }

    suspend fun showNext() {
        if (share == null) share = ShareInbox.next()?.takeIf { it.id != answered }
    }

    LaunchedEffect(Unit) { ShareInbox.arrivals().collect { showNext() } }
    LaunchedEffect(nav) {
        ShareInbox.handedOver().collect { address -> RouteUrlCodec.decode(address)?.let(nav::newStack) }
    }

    share?.let { received ->
        fun done() {
            answered = received.id
            share = null
            scope.launch {
                ShareInbox.remove(received.id)
                showNext()
            }
        }

        // Empty when the browser had no room for the files and there was no text.
        val nothingLeft = received.text == null && received.fileNames.isEmpty()

        ShareTargetChooser(
            targets = if (nothingLeft) emptyList() else shareTargetsFor(received.mimeTypes),
            preview = (listOfNotNull(received.text) + received.fileNames).joinToString("\n").ifEmpty { null },
            warning = if (received.lostFiles) stringRes(Res.string.share_received_files_lost) else null,
            onChoose = { target ->
                // The files' addresses last until the next share, so the record behind them can go.
                val files = SharedFiles.open(received)
                if (target == ShareTarget.NEW_POST && consumesSharesInPlace(nav)) {
                    SharedFiles.addToOpenComposer(received)
                } else {
                    nav.openShare(target, received.text, files)
                }
                done()
            },
            onDismiss = ::done,
        )
    }
}

/** Reads the QR code in the shared picture at [address] and goes where it points, as on Android. */
@Composable
internal fun SharedQrImageScreen(
    address: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val picture = remember(address) { SharedFiles.fileAt(address) }
    // The scanner closes itself after a code it could open, by which time this screen is gone.
    var opened by remember { mutableStateOf(false) }

    BrowserQrScannerDialog(
        onDismiss = { if (!opened) nav.popBack() },
        onScan = { contents ->
            val route = sharedCodeRoute(contents, accountViewModel)
            if (route == null) {
                ScanOutcome.NotSupported
            } else {
                opened = true
                nav.newStack(route)
                ScanOutcome.Handled
            }
        },
        picture = picture,
    )
}

private fun sharedCodeRoute(
    contents: String,
    accountViewModel: AccountViewModel,
): Route? =
    try {
        routeForScannedPayload(classifyScannedPayload(contents), accountViewModel.account)
    } catch (e: Throwable) {
        if (e is CancellationException) throw e
        // Not the code itself: it may be a secret.
        Log.w("WebIncomingShares", "Could not open the code in a shared picture", e)
        null
    }

/**
 * This window can't run the app because another one does: gives that one what this one was opened for.
 * A share is in the inbox both read; a `web+nostr:` link, which the manifest's `protocol_handlers`
 * turns into an address, is sent. False when there was nothing to give.
 */
internal suspend fun handOverToRunningTab(): Boolean {
    val address = pageAddress()
    if (LINK_ADDRESS.containsMatchIn(address)) {
        ShareInbox.handOver(address)
        return true
    }
    return ShareInbox.next() != null
}

/** `web+nostr:` as a browser writes it into the handler's address. */
private val LINK_ADDRESS = Regex("^web(%2B|\\+)nostr(%3A|:)", RegexOption.IGNORE_CASE)
