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
package com.vitorpamplona.amethyst.ui.screen.loggedIn.embed

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.vitorpamplona.amethyst.napplethost.NappletEmbedContract

/**
 * Holds the `:napplet` host service bound while composed, so its process, the WebView engine and a
 * renderer are up before the user opens what this leads to: starting them takes seconds, the page
 * itself a fraction of one. The service builds a spare WebView as it starts (NappletHostService).
 * Nothing else is sent: the session is created when the surface is. The binding is let go
 * [RELEASE_MS] after the card leaves, so the tap that opens the page, which takes the card off screen
 * before the page binds, and a card scrolled out and back don't end the service and its spare.
 */
@Composable
fun WarmNappletHost() {
    val context = LocalContext.current.applicationContext
    DisposableEffect(context) {
        val connection = HostWarmUp(context)
        connection.bind()
        onDispose { connection.unbindLater() }
    }
}

private class HostWarmUp(
    private val context: Context,
) : ServiceConnection {
    private var bound = false

    fun bind() {
        val intent = Intent().setClassName(context, NappletEmbedContract.SERVICE_CLASS)
        bound = runCatching { context.bindService(intent, this, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
    }

    fun unbindLater() {
        if (bound) MAIN.postDelayed(::unbind, RELEASE_MS)
    }

    private fun unbind() {
        if (!bound) return
        bound = false
        val _ = runCatching { context.unbindService(this) }
    }

    override fun onServiceConnected(
        name: ComponentName?,
        service: IBinder?,
    ) {}

    override fun onServiceDisconnected(name: ComponentName?) {}
}

private val MAIN = Handler(Looper.getMainLooper())

/** How long the host stays bound after the card that warmed it leaves. */
private const val RELEASE_MS = 10_000L
