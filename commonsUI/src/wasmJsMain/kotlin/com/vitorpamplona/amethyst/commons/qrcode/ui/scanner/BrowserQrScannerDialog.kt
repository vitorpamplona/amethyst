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
package com.vitorpamplona.amethyst.commons.qrcode.ui.scanner

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vitorpamplona.amethyst.commons.qrcode.ImageCodesOutcome
import com.vitorpamplona.amethyst.commons.qrcode.ScanBounds
import com.vitorpamplona.amethyst.commons.qrcode.ScanFrame
import com.vitorpamplona.amethyst.commons.qrcode.ScanPoint
import com.vitorpamplona.amethyst.commons.qrcode.ScanResult
import com.vitorpamplona.amethyst.commons.qrcode.assembleStructuredAppend
import com.vitorpamplona.amethyst.commons.qrcode.classifyScannedPayload
import com.vitorpamplona.amethyst.commons.qrcode.outcome
import com.vitorpamplona.amethyst.commons.qrcode.ui.QrImageCodeChooser
import com.vitorpamplona.amethyst.commons.qrcode.ui.ScanOutcomeSheet
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.pdf_loading
import com.vitorpamplona.amethyst.commons.resources.point_to_the_qr_code
import com.vitorpamplona.amethyst.commons.resources.qr_scanner_camera_blocked_web
import com.vitorpamplona.amethyst.commons.resources.qr_scanner_camera_rationale
import com.vitorpamplona.amethyst.commons.resources.qr_scanner_camera_unavailable_web
import com.vitorpamplona.amethyst.commons.resources.qr_scanner_clipboard_empty
import com.vitorpamplona.amethyst.commons.resources.qr_scanner_no_code_in_image
import com.vitorpamplona.amethyst.commons.resources.qr_scanner_partial_sequence_note
import com.vitorpamplona.amethyst.commons.resources.qr_scanner_sequence_progress
import com.vitorpamplona.amethyst.commons.ui.components.SetDialogToEdgeToEdge
import com.vitorpamplona.amethyst.commons.ui.loadPluralStringRes
import com.vitorpamplona.amethyst.commons.ui.platform.copyText
import com.vitorpamplona.amethyst.commons.ui.platform.pickBrowserFiles
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.QrDecoder
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.ScanOutcome
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.time.TimeSource

private const val NOTICE_DURATION_MS = 3_000L

/** The pause between two frames: at least this, and never less than the last one took to read. */
private const val MIN_PAUSE_MS = 60L

/** Every how many frames the slow, thorough search runs; the others only try the usual kind of code. */
private const val THOROUGH_EVERY = 4

/** A picked picture is searched at these sizes, the smallest first: reading a photo at its full size takes seconds. */
private val PICTURE_EDGES = listOf(1_200, 3_000)

/**
 * The full-screen QR scanner in a browser: the shared scanner (QrScannerState, QrScannerControls,
 * the "can't open this" sheet, the several-codes chooser) over the page's camera and [QrDecoder].
 * Without a camera, or with the camera refused, a picture of the code or a paste still works.
 *
 * With a [picture] (a `File`) it reads that one and leaves the camera off.
 */
@OptIn(ExperimentalWasmJsInterop::class)
@Composable
fun BrowserQrScannerDialog(
    onDismiss: () -> Unit,
    onScan: (String) -> ScanOutcome,
    picture: JsAny? = null,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        SetDialogToEdgeToEdge()
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Scanner(onDismiss, onScan, picture)
        }
    }
}

@OptIn(ExperimentalWasmJsInterop::class)
@Composable
private fun Scanner(
    onDismiss: () -> Unit,
    onScan: (String) -> ScanOutcome,
    picture: JsAny?,
) {
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val clock = remember { TimeSource.Monotonic.markNow() }
    val nowMs = { clock.elapsedNow().inWholeMilliseconds }

    val state = remember { QrScannerState() }
    val camera = remember { QrBrowserCamera() }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }

    // A picture or a paste being read: the buttons wait for it.
    var busy by remember { mutableStateOf(false) }

    // Callers expect one delivery: a frame read while the dialog leaves must not hand them another.
    var handled by remember { mutableStateOf(false) }

    val currentOnScan by rememberUpdatedState(onScan)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    val noCodeInImage = stringRes(Res.string.qr_scanner_no_code_in_image)
    val clipboardEmpty = stringRes(Res.string.qr_scanner_clipboard_empty)

    // One accept path for camera reads, a tapped candidate, a picked picture and a paste, as on Android.
    val submit: (String) -> Unit = submit@{ scanned ->
        if (handled) return@submit
        val text = scanned.trim()
        when (currentOnScan(text)) {
            ScanOutcome.Handled -> {
                handled = true
                currentOnDismiss()
            }

            ScanOutcome.NotSupported -> {
                state.onRejected(classifyScannedPayload(text))
            }
        }
    }

    suspend fun readPicture(file: JsAny) {
        when (val outcome = assembleStructuredAppend(codesIn(file)).outcome()) {
            ImageCodesOutcome.NothingFound -> {
                state.notice = noCodeInImage
            }

            is ImageCodesOutcome.OnlyPartial -> {
                state.notice = loadPluralStringRes(Res.plurals.qr_scanner_sequence_progress, outcome.total, outcome.captured, outcome.total)
            }

            is ImageCodesOutcome.Open -> {
                submit(outcome.text)
            }

            is ImageCodesOutcome.Choose -> {
                state.imageCodesNote =
                    outcome.partial?.let { (captured, total) ->
                        loadPluralStringRes(Res.plurals.qr_scanner_partial_sequence_note, total, captured, total)
                    }
                state.imageCodes = outcome.texts.map(::classifyScannedPayload)
            }
        }
    }

    fun whenIdle(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                work()
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(picture) {
        if (picture != null) whenIdle { readPicture(picture) }
    }

    DisposableEffect(camera, picture) {
        if (picture == null) camera.start()
        onDispose { camera.stop() }
    }

    val isRunning = camera.status == CameraStatus.RUNNING
    LaunchedEffect(camera, isRunning) {
        if (!isRunning) return@LaunchedEffect
        state.torchAvailable = camera.hasTorch
        state.maxZoomRatio = camera.maxZoom
        launch { snapshotFlow { state.torchOn }.collect { camera.setTorch(it) } }
        launch { snapshotFlow { state.zoomRatio }.collect { camera.setZoom(it) } }
        var frames = 0
        while (!handled) {
            val started = nowMs()
            // Reading runs on the page's one thread, so while a sheet waits for an answer it doesn't run at all.
            if (!state.isAwaitingUser && !busy) {
                camera.frame()?.let { picture ->
                    val thorough = frames++ % THOROUGH_EVERY == 0
                    val results = QrDecoder.decode(picture.luma, picture.width, picture.height, thorough)
                    val shown = if (camera.isMirrored) results.map { it.mirrored(picture.width) } else results
                    val scan = FrameScan(shown, ScanFrame(picture.width, picture.height), brightnessOf(picture), thorough)
                    state.onFrame(scan, nowMs())?.let(submit)
                }
            }
            delay(maxOf(MIN_PAUSE_MS, nowMs() - started))
        }
    }

    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(NOTICE_DURATION_MS)
            state.notice = null
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .onSizeChanged { viewSize = it }
                // The camera's picture is under the canvas: clearing the pixels shows it.
                .drawBehind { if (isRunning) drawRect(Color.Black, blendMode = BlendMode.Clear) }
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (zoom != 1f) state.zoomRatio = (state.zoomRatio * zoom).coerceIn(1f, maxOf(1f, state.maxZoomRatio))
                    }
                }.pointerInput(Unit) {
                    detectTapGestures { tap ->
                        pickCandidateAt(tap, state, viewSize)?.let { state.onCandidateTapped(it, nowMs()) }?.let(submit)
                    }
                },
    ) {
        val highlight = MaterialTheme.colorScheme.primary
        if (isRunning) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val mapping = ScanViewMapping.of(state.frame, viewSize)
                if (state.candidates.isEmpty()) {
                    drawViewfinderBrackets(Color.White.copy(alpha = 0.65f))
                } else if (mapping != null) {
                    state.candidates.forEach { candidate ->
                        candidate.bounds?.let { drawPath(path = it.toViewPath(mapping), color = highlight, style = Stroke(width = 4.dp.toPx())) }
                    }
                }
            }
            Text(
                text = stringRes(Res.string.point_to_the_qr_code),
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 96.dp).fillMaxWidth(0.8f),
            )
        } else {
            Text(
                text =
                    stringRes(
                        when (if (picture == null) camera.status else null) {
                            // The picture is being read, or had no code: another one can be picked.
                            null -> if (busy) Res.string.pdf_loading else Res.string.qr_scanner_no_code_in_image

                            CameraStatus.BLOCKED -> Res.string.qr_scanner_camera_blocked_web

                            CameraStatus.UNAVAILABLE -> Res.string.qr_scanner_camera_unavailable_web

                            else -> Res.string.qr_scanner_camera_rationale
                        },
                    ),
                color = Color.White,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.align(Alignment.Center).padding(32.dp).widthIn(max = 480.dp),
            )
        }

        QrScannerControls(
            state = state,
            onClose = onDismiss,
            onToggleTorch = { state.torchOn = !state.torchOn },
            onPickImage = { whenIdle { pickBrowserFiles(listOf("image/*"), multiple = false).firstOrNull()?.let { readPicture(it) } } },
            onPaste = {
                whenIdle {
                    when (val clip = readClipboardForQr()) {
                        is QrClip.Picture -> readPicture(clip.file)
                        is QrClip.Text -> submit(clip.text)
                        null -> state.notice = clipboardEmpty
                    }
                }
            },
        )
    }

    if (state.imageCodes.isNotEmpty()) {
        QrImageCodeChooser(
            codes = state.imageCodes,
            note = state.imageCodesNote,
            onPick = { picked ->
                state.imageCodes = emptyList()
                submit(picked.raw)
            },
            onDismiss = { state.imageCodes = emptyList() },
        )
    }

    state.rejected?.let { payload ->
        ScanOutcomeSheet(
            payload = payload,
            onDismiss = { state.dismissRejection(nowMs()) },
            onOpenLink = { url ->
                val _ = runCatching { uriHandler.openUri(url) }
                state.dismissRejection(nowMs())
                currentOnDismiss()
            },
            onCopy = { text ->
                copyText(text) {}
                state.dismissRejection(nowMs())
            },
            onOpenProfile = { npub ->
                state.dismissRejection(nowMs())
                submit(npub)
            },
        )
    }
}

@OptIn(ExperimentalWasmJsInterop::class)
private suspend fun codesIn(file: JsAny): List<ScanResult> {
    var searched = 0
    for (edge in PICTURE_EDGES) {
        val picture = readGray(file, edge) ?: return emptyList()
        // The picture was already searched whole.
        if (picture.width * picture.height == searched) break
        searched = picture.width * picture.height
        // Lets the page draw between two searches, and stops here if the scanner closed.
        delay(1)
        val found = QrDecoder.decode(picture.luma, picture.width, picture.height)
        if (found.isNotEmpty()) return found
    }
    return emptyList()
}

/** The mean of a few hundred pixels, 0 (black) to 1 (white). */
private fun brightnessOf(picture: GrayFrame): Float {
    val step = maxOf(1, picture.luma.size / 499)
    var sum = 0L
    var count = 0
    for (i in picture.luma.indices step step) {
        sum += picture.luma[i].toInt() and 0xFF
        count++
    }
    return if (count == 0) 1f else sum / (count * 255f)
}

/** Where the code is in the picture seen as a mirror. */
private fun ScanResult.mirrored(width: Int): ScanResult {
    val bounds = bounds ?: return this

    fun ScanPoint.mirrored() = ScanPoint(width - x, y)
    return copy(bounds = ScanBounds(bounds.topLeft.mirrored(), bounds.topRight.mirrored(), bounds.bottomRight.mirrored(), bounds.bottomLeft.mirrored()))
}
