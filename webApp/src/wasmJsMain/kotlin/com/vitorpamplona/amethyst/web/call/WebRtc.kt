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

package com.vitorpamplona.amethyst.web.call

import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.js

/** The browser's `MediaStreamTrack`: a microphone, a camera, a shared screen, or what a peer sends. */
internal external interface MediaTrack : JsAny {
    /** A disabled track keeps its device and sends silence, or black. */
    var enabled: Boolean

    /** Lets go of the device; the browser's recording mark goes out. */
    fun stop()
}

/** An `RTCPeerConnection` with what [newRtcConnection] keeps beside it. */
internal external interface RtcConnection : JsAny

internal external interface IceServers : JsAny

/** A page has devices only over HTTPS (or on localhost), and a hardened browser may have no WebRTC. */
internal fun canCall(): Boolean =
    js(
        """typeof globalThis.RTCPeerConnection === 'function' && globalThis.isSecureContext === true &&
            !!globalThis.navigator.mediaDevices && typeof globalThis.navigator.mediaDevices.getUserMedia === 'function'""",
    )

internal fun canShareScreen(): Boolean = js("!!globalThis.navigator.mediaDevices && typeof globalThis.navigator.mediaDevices.getDisplayMedia === 'function'")

// ---- Devices ----

/**
 * Asks for the microphone and the camera, which shows the browser's own question the first time.
 * [onFailed] gets the error's name: `NotAllowedError` when the user, or an earlier answer, says no;
 * others when there is no such device or another app has it.
 */
internal fun openDevices(
    microphone: Boolean,
    camera: Boolean,
    width: Int,
    height: Int,
    fps: Int,
    onOpened: (microphone: MediaTrack?, camera: MediaTrack?) -> Unit,
    onFailed: (String) -> Unit,
): Unit =
    js(
        """{
            globalThis.navigator.mediaDevices.getUserMedia({
                audio: microphone ? { echoCancellation: true, noiseSuppression: true, autoGainControl: true } : false,
                video: camera ? { width: { ideal: width }, height: { ideal: height }, frameRate: { ideal: fps }, facingMode: { ideal: 'user' } } : false
            }).then(
                stream => onOpened(stream.getAudioTracks()[0] || null, stream.getVideoTracks()[0] || null),
                error => onFailed(String(error && error.name))
            )
        }""",
    )

/**
 * Closes [current] and opens the camera on the other side, or the next one where cameras have no
 * side (a computer's). It closes first because a phone opens one camera at a time; when the other
 * doesn't open, the same one is opened again.
 */
internal fun openOtherCamera(
    current: MediaTrack,
    width: Int,
    height: Int,
    fps: Int,
    onOpened: (MediaTrack) -> Unit,
    onFailed: (String) -> Unit,
): Unit =
    js(
        """{
            const devices = globalThis.navigator.mediaDevices
            const now = current.getSettings()
            const open = which => devices.getUserMedia({
                video: Object.assign({ width: { ideal: width }, height: { ideal: height }, frameRate: { ideal: fps } }, which)
            }).then(stream => onOpened(stream.getVideoTracks()[0]))
            devices.enumerateDevices().then(all => {
                const cameras = all.filter(device => device.kind === 'videoinput').map(device => device.deviceId)
                const next = { deviceId: { exact: cameras[(cameras.indexOf(now.deviceId) + 1) % cameras.length] } }
                const other = now.facingMode === 'user' ? 'environment' : 'user'
                current.stop()
                return now.facingMode ? open({ facingMode: { exact: other } }).catch(() => open(next)) : open(next)
            }).catch(() => {
                current.stop()
                return open(now.deviceId ? { deviceId: { exact: now.deviceId } } : {})
            }).catch(error => onFailed(String(error && error.name)))
        }""",
    )

/** Whether [camera] looks away from the user, which a preview must not mirror. */
internal fun looksAway(camera: MediaTrack): Boolean = js("camera.getSettings().facingMode === 'environment'")

/** Asks the user for a window, tab or screen to share. It must follow a click. */
internal fun openScreen(
    onOpened: (MediaTrack) -> Unit,
    onFailed: (String) -> Unit,
): Unit =
    js(
        """{
            globalThis.navigator.mediaDevices.getDisplayMedia({ video: true, audio: false }).then(
                stream => onOpened(stream.getVideoTracks()[0]),
                error => onFailed(String(error && error.name))
            )
        }""",
    )

/** The track's source is gone: the user stopped it from the browser's own controls, or unplugged it. Not called by `stop()`. */
internal fun onTrackEnded(
    track: MediaTrack,
    onEnded: () -> Unit,
): Unit = js("{ track.addEventListener('ended', () => onEnded(), { once: true }); }")

/** How many cameras there are, now and whenever one comes or goes, until [stopWatchingDevices]. */
internal fun watchCameras(onCount: (Int) -> Unit): JsAny =
    js(
        """(() => {
            const devices = globalThis.navigator.mediaDevices
            const count = () => devices.enumerateDevices()
                .then(all => onCount(all.filter(device => device.kind === 'videoinput').length))
                .catch(() => {})
            devices.addEventListener('devicechange', count)
            count()
            return count
        })()""",
    )

/**
 * The outputs a call can play on, one per line as `id<tab>name`, the one in use first; then again
 * whenever one comes or goes. Nothing where the page can't choose (Safari). Names need the
 * microphone's permission.
 */
internal fun watchAudioOutputs(onOutputs: (String) -> Unit): JsAny =
    js(
        """(() => {
            const devices = globalThis.navigator.mediaDevices
            const list = () => devices.enumerateDevices().then(all => {
                const outputs = all.filter(device => device.kind === 'audiooutput')
                const inUse = outputs.find(device => device.deviceId === 'default')
                const real = outputs.filter(device => device.deviceId && device.deviceId !== 'default' && device.deviceId !== 'communications')
                real.sort((a, b) => Number(!!inUse && b.groupId === inUse.groupId) - Number(!!inUse && a.groupId === inUse.groupId))
                onOutputs(real.map(device => device.deviceId + '\t' + device.label.replace(/\s+/g, ' ')).join('\n'))
            }).catch(() => {})
            if (!('setSinkId' in globalThis.HTMLMediaElement.prototype)) return list
            devices.addEventListener('devicechange', list)
            list()
            return list
        })()""",
    )

internal fun stopWatchingDevices(watch: JsAny): Unit = js("{ globalThis.navigator.mediaDevices.removeEventListener('devicechange', watch); }")

// ---- Connections ----

internal fun newIceServers(): IceServers = js("[]")

internal fun addIceServer(
    servers: IceServers,
    url: String,
    username: String?,
    credential: String?,
): Unit = js("{ servers.push(username || credential ? { urls: url, username: username || '', credential: credential || '' } : { urls: url }); }")

/**
 * Opens a connection that plays the peer's sound by itself, or null when the browser refuses. The
 * browser rejects the whole list for one malformed server, which the user may have typed: those are
 * left out.
 *
 * Every change of its descriptions goes through [later], one at a time in the order asked for, as
 * the native libraries do on their signaling thread.
 */
internal fun newRtcConnection(
    servers: IceServers,
    onIceCandidate: (sdp: String, mid: String, index: Int) -> Unit,
    onIceState: (String) -> Unit,
    onVideoTrack: (MediaTrack) -> Unit,
    onVideoFrames: () -> Unit,
    onNegotiationNeeded: () -> Unit,
): RtcConnection? =
    js(
        """(() => {
            const open = list => new RTCPeerConnection({ iceServers: list })
            const works = server => {
                try {
                    open([server]).close()
                    return true
                } catch (error) {
                    console.warn('The browser refuses the call server ' + server.urls + ':', String(error))
                    return false
                }
            }
            let pc
            try {
                pc = open(servers)
            } catch (error) {
                try {
                    pc = open(servers.filter(works))
                } catch (error) {
                    return null
                }
            }
            const connection = { pc: pc, last: Promise.resolve(), coming: null, video: null, audio: null, sink: '', receiver: null, timer: 0, frames: 0 }
            pc.onicecandidate = event => {
                const candidate = event.candidate
                if (candidate && candidate.candidate) onIceCandidate(candidate.candidate, candidate.sdpMid || '', candidate.sdpMLineIndex || 0)
            }
            /* Not iceConnectionState: Chromium leaves that at 'disconnected' when the other side is gone. */
            pc.onconnectionstatechange = () => onIceState(pc.connectionState)
            /* Before the first answer the offer under way already carries every track. */
            pc.onnegotiationneeded = () => { if (pc.remoteDescription) onNegotiationNeeded() }
            const countFrames = () => connection.receiver && connection.receiver.getStats().then(report => {
                let frames = 0
                report.forEach(entry => { if (entry.type === 'inbound-rtp') frames += (entry.framesDecoded || 0) + (entry.framesReceived || 0) })
                if (frames !== connection.frames) {
                    connection.frames = frames
                    onVideoFrames()
                }
            }, () => {})
            pc.ontrack = event => {
                if (event.track.kind === 'video') {
                    connection.receiver = event.receiver
                    if (!connection.timer) connection.timer = setInterval(countFrames, 500)
                    onVideoTrack(event.track)
                    return
                }
                if (!connection.audio) {
                    connection.audio = new Audio()
                    connection.audio.autoplay = true
                    if (connection.sink) connection.audio.setSinkId(connection.sink).catch(() => {})
                }
                connection.audio.srcObject = new MediaStream([event.track])
                connection.audio.play().catch(error => console.warn('The call has no sound:', String(error)))
            }
            return connection
        })()""",
    )

/** The `RTCPeerConnectionState`: `failed` once the other side can't be reached. */
internal fun connectionState(connection: RtcConnection): String = js("connection.pc.connectionState")

/** Calls [run] once, unless [cancelTimer] is called first. */
internal fun startTimer(
    millis: Int,
    run: () -> Unit,
): Int = js("setTimeout(() => run(), millis)")

internal fun cancelTimer(id: Int): Unit = js("{ clearTimeout(id); }")

/** The `RTCSignalingState` once what was asked for so far is done. */
internal fun signalingState(connection: RtcConnection): String = js("connection.coming || connection.pc.signalingState")

internal fun sendAudio(
    connection: RtcConnection,
    track: MediaTrack,
): Unit = js("{ connection.pc.addTrack(track); }")

/** Sends [track] in place of a microphone that went away. */
internal fun replaceAudio(
    connection: RtcConnection,
    track: MediaTrack,
): Unit =
    js(
        """{
            const sender = connection.pc.getSenders().find(it => it.track && it.track.kind === 'audio')
            if (sender) sender.replaceTrack(track).catch(error => console.warn('The microphone was not replaced:', String(error)))
        }""",
    )

/**
 * Sends [track] as the picture, or none. A second track takes the first one's place, so turning the
 * camera off and on again does not make the descriptions longer each time.
 */
internal fun sendVideo(
    connection: RtcConnection,
    track: MediaTrack?,
    maxBitrateBps: Int,
): Unit =
    js(
        """{
            const pc = connection.pc
            let video = connection.video
            if (video && video.stopped) video = connection.video = null
            if (!track) {
                if (!video) return
                video.sender.replaceTrack(null).catch(() => {})
                video.direction = video.direction === 'sendrecv' ? 'recvonly' : video.direction === 'sendonly' ? 'inactive' : video.direction
                return
            }
            if (video) {
                video.sender.replaceTrack(track).catch(error => console.warn('The picture was not replaced:', String(error)))
                video.direction = 'sendrecv'
            } else {
                const sender = pc.addTrack(track)
                video = connection.video = pc.getTransceivers().find(transceiver => transceiver.sender === sender)
            }
            if (maxBitrateBps > 0) {
                const parameters = video.sender.getParameters()
                if (!parameters.encodings || parameters.encodings.length === 0) parameters.encodings = [{}]
                parameters.encodings.forEach(encoding => { encoding.maxBitrate = maxBitrateBps })
                video.sender.setParameters(parameters).catch(() => {})
            }
        }""",
    )

/** Makes an offer or an answer, applies it here, and hands it over to send. */
internal fun describe(
    connection: RtcConnection,
    offer: Boolean,
    restartIce: Boolean,
    onDescribed: (String) -> Unit,
    onFailed: (String) -> Unit,
): Unit =
    js(
        """{
            const pc = connection.pc
            if (offer) connection.coming = 'have-local-offer'
            let made
            connection.last = connection.last
                .then(() => offer ? pc.createOffer({ offerToReceiveAudio: true, offerToReceiveVideo: true, iceRestart: restartIce }) : pc.createAnswer())
                .then(description => { made = description.sdp; return pc.setLocalDescription(description) })
                .then(() => { connection.coming = null; onDescribed(made) }, error => { connection.coming = null; onFailed(String(error)) })
        }""",
    )

internal fun applyRemote(
    connection: RtcConnection,
    offer: Boolean,
    sdp: String,
    onFailed: (String) -> Unit,
): Unit =
    js(
        """{
            const pc = connection.pc
            connection.coming = offer ? 'have-remote-offer' : 'stable'
            connection.last = connection.last
                .then(() => pc.setRemoteDescription({ type: offer ? 'offer' : 'answer', sdp: sdp }))
                .then(() => { connection.coming = null }, error => { connection.coming = null; onFailed(String(error)) })
        }""",
    )

internal fun rollBack(
    connection: RtcConnection,
    onDone: () -> Unit,
    onFailed: (String) -> Unit,
): Unit =
    js(
        """{
            const pc = connection.pc
            connection.last = connection.last
                .then(() => pc.signalingState === 'have-local-offer' ? pc.setLocalDescription({ type: 'rollback' }) : null)
                .then(() => { connection.coming = null; onDone() }, error => { connection.coming = null; onFailed(String(error)) })
        }""",
    )

/** A candidate that is refused only loses that route. */
internal fun addCandidate(
    connection: RtcConnection,
    sdp: String,
    mid: String,
    index: Int,
): Unit =
    js(
        """{
            connection.last = connection.last
                .then(() => connection.pc.addIceCandidate({ candidate: sdp, sdpMid: mid || null, sdpMLineIndex: index }))
                .catch(error => console.debug('Call route refused:', String(error)))
        }""",
    )

/** Plays the peer's sound on the output [id]. */
internal fun playOn(
    connection: RtcConnection,
    id: String,
): Unit =
    js(
        """{
            connection.sink = id
            if (connection.audio) connection.audio.setSinkId(id).catch(error => console.warn('The sound stays where it was:', String(error)))
        }""",
    )

internal fun closeRtcConnection(connection: RtcConnection): Unit =
    js(
        """{
            const pc = connection.pc
            pc.onicecandidate = pc.onconnectionstatechange = pc.onnegotiationneeded = pc.ontrack = null
            clearInterval(connection.timer)
            connection.receiver = null
            if (connection.audio) {
                connection.audio.pause()
                connection.audio.srcObject = null
            }
            pc.close()
        }""",
    )

// ---- Picture ----

/** A `<video>` in [stage] that shows [track], out of sight until it is placed. [onPicture] is called at its first frame. */
internal fun newCallPicture(
    stage: JsAny,
    track: MediaTrack,
    layer: Int,
    onPicture: () -> Unit,
): JsAny =
    js(
        """(() => {
            const video = document.createElement('video')
            video.muted = true
            video.autoplay = true
            video.playsInline = true
            video.disablePictureInPicture = true
            video.style.cssText = 'position:absolute;left:0;top:0;width:1px;height:1px;visibility:hidden;background:black;object-fit:cover'
            video.style.zIndex = String(layer)
            video.addEventListener('loadeddata', () => onPicture(), { once: true })
            video.srcObject = new MediaStream([track])
            stage.appendChild(video)
            video.play().catch(() => {})
            return video
        })()""",
    )

internal fun placeCallPicture(
    picture: JsAny,
    left: Double,
    top: Double,
    width: Double,
    height: Double,
    mirrored: Boolean,
    shown: Boolean,
): Unit =
    js(
        """{
            const style = picture.style
            style.left = left + 'px'
            style.top = top + 'px'
            style.width = width + 'px'
            style.height = height + 'px'
            style.transform = mirrored ? 'scaleX(-1)' : ''
            style.visibility = shown ? 'visible' : 'hidden'
        }""",
    )

internal fun removeCallPicture(picture: JsAny): Unit = js("{ picture.pause(); picture.srcObject = null; picture.remove(); }")

// ---- Ringing ----

/**
 * Rings for an [incoming] call, on a phone with its vibrator too, or plays the tone a caller hears
 * while it rings there, until [stopRinging]. A page may only make sound once the user has clicked
 * or typed in it, so until then it stays silent, and starts at the first click.
 */
internal fun startRinging(incoming: Boolean): JsAny =
    js(
        """(() => {
            const ringing = { context: null, timer: 0, wake: null }
            const vibrate = pattern => { if (globalThis.navigator.vibrate) globalThis.navigator.vibrate(pattern) }
            ringing.stop = () => {
                clearInterval(ringing.timer)
                globalThis.removeEventListener('pointerdown', ringing.wake, true)
                if (ringing.context) ringing.context.close().catch(() => {})
                if (incoming) vibrate(0)
            }
            const Context = globalThis.AudioContext || globalThis.webkitAudioContext
            const context = ringing.context = Context ? new Context() : null
            ringing.wake = () => { if (context) context.resume().catch(() => {}) }
            globalThis.addEventListener('pointerdown', ringing.wake, true)
            const tone = (frequencies, start, length, level) => {
                const from = context.currentTime + start
                const gain = context.createGain()
                gain.gain.setValueAtTime(0, from)
                gain.gain.linearRampToValueAtTime(level, from + 0.02)
                gain.gain.setValueAtTime(level, from + length - 0.05)
                gain.gain.linearRampToValueAtTime(0, from + length)
                gain.connect(context.destination)
                for (const frequency of frequencies) {
                    const oscillator = context.createOscillator()
                    oscillator.frequency.value = frequency
                    oscillator.connect(gain)
                    oscillator.start(from)
                    oscillator.stop(from + length)
                }
            }
            const ring = () => {
                if (incoming) vibrate([1000, 1000, 1000])
                if (!context) return
                ringing.wake()
                if (context.state !== 'running') return
                if (incoming) {
                    for (const at of [0, 1.1]) {
                        tone([659, 1318], at, 0.22, 0.12)
                        tone([784, 1568], at + 0.24, 0.22, 0.12)
                        tone([988, 1976], at + 0.48, 0.4, 0.12)
                    }
                } else {
                    tone([440, 480], 0, 2, 0.06)
                }
            }
            ring()
            /* Sound may be allowed a moment after it is asked for: the first ring does not wait for the second round. */
            if (context && context.state !== 'running') context.onstatechange = () => {
                if (context.state !== 'running') return
                context.onstatechange = null
                ring()
            }
            ringing.timer = setInterval(ring, incoming ? 4000 : 6000)
            return ringing
        })()""",
    )

internal fun stopRinging(ringing: JsAny): Unit = js("{ ringing.stop(); }")

/** Withdraws the notifications posted under [tag], through the service worker or by the page. */
internal fun closeNotificationsTagged(tag: String): Unit =
    js(
        """{
            for (const notification of Array.from(globalThis.amethystNotifications || [])) if (notification.tag === tag) notification.close()
            const workers = globalThis.navigator.serviceWorker
            if (workers) workers.getRegistration()
                .then(worker => worker && worker.getNotifications ? worker.getNotifications({ tag: tag }) : [])
                .then(posted => posted.forEach(notification => notification.close()))
                .catch(() => {})
        }""",
    )

/** The tab is closing, reloading or going to another site. */
internal fun onPageHide(run: () -> Unit): Unit = js("{ globalThis.addEventListener('pagehide', () => run()); }")
