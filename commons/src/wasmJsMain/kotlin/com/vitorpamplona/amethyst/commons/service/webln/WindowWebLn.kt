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

package com.vitorpamplona.amethyst.commons.service.webln

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.ExperimentalWasmJsInterop

/** The page's own `window.webln`, looked up on every call, since extensions inject it late and some replace it. */
object WindowWebLn : WebLnBridge {
    override fun isAvailable(): Boolean = hasWebLn()

    override suspend fun enable() {
        call { onAnswer, onFailure -> enableWebLn(onAnswer, onFailure) }
    }

    override suspend fun sendPayment(invoice: String): String = call { onAnswer, onFailure -> sendWebLnPayment(invoice, onAnswer, onFailure) }

    private suspend fun call(start: (onAnswer: (String) -> Unit, onFailure: (String) -> Unit) -> Unit): String =
        suspendCancellableCoroutine { continuation ->
            // Resuming a cancelled continuation is ignored, but resuming one twice throws.
            start(
                { if (continuation.isActive) continuation.resume(it) },
                { if (continuation.isActive) continuation.resumeWithException(WebLnException(it)) },
            )
        }
}

private fun hasWebLn(): Boolean =
    js(
        """(function () {
            var webln = globalThis.webln;
            return !!webln && typeof webln.enable === 'function' && typeof webln.sendPayment === 'function';
        })()""",
    )

// Exactly one callback runs in each, whether the extension throws, rejects or answers. The functions
// are called as methods of the object that holds them, which extensions rely on.
private fun enableWebLn(
    onAnswer: (String) -> Unit,
    onFailure: (String) -> Unit,
): Unit =
    js(
        """(function () {
            var fail = function (error) {
                var message;
                try {
                    message = error ? String(error.message || error) : '';
                } catch (e) {
                    message = 'unknown error';
                }
                onFailure(message);
            };
            try {
                Promise.resolve(globalThis.webln.enable()).then(function (result) {
                    if (result === false || (result && result.enabled === false)) onFailure('not enabled');
                    else onAnswer('');
                }, fail);
            } catch (e) {
                fail(e);
            }
        })()""",
    )

private fun sendWebLnPayment(
    invoice: String,
    onAnswer: (String) -> Unit,
    onFailure: (String) -> Unit,
): Unit =
    js(
        """(function () {
            var fail = function (error) {
                var message;
                try {
                    message = error ? String(error.message || error) : '';
                } catch (e) {
                    message = 'unknown error';
                }
                onFailure(message);
            };
            try {
                Promise.resolve(globalThis.webln.sendPayment(invoice)).then(function (result) {
                    var preimage = result ? result.preimage : null;
                    onAnswer(typeof preimage === 'string' ? preimage : '');
                }, fail);
            } catch (e) {
                fail(e);
            }
        })()""",
    )
