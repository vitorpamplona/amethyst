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

package com.vitorpamplona.amethyst.web.playback

import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.JsArray
import kotlin.js.js

/** hls.js, and the address of its worker's script, once [loadHlsLibrary] has fetched them. */
internal external interface HlsLibrary : JsAny

/** One quality of a stream. [width] and [height] are 0 when the playlist doesn't say. */
internal external interface HlsLevel : JsAny {
    val width: Int
    val height: Int
    val bitrate: Int
    val codecs: String
    val frameRate: Double
}

/** One subtitle track of a stream; empty texts when the playlist doesn't say. */
internal external interface HlsSubtitles : JsAny {
    val name: String
    val language: String
    val isDefault: Boolean
}

/** A stream that hls.js downloads and feeds to a media element. */
internal external interface HlsStream : JsAny {
    /** Every quality this browser can play, the lowest first; empty until the playlist is read. */
    fun levels(): JsArray<HlsLevel>

    /** The index in [levels] of the quality on screen, or being loaded; negative when neither. */
    fun currentLevel(): Int

    /** Whether one quality is pinned. */
    fun isPinned(): Boolean

    /** Plays only the quality at [index], or picks again by itself when negative. */
    fun pin(index: Int)

    /** The best quality it may pick by itself; negative for any. */
    fun capAt(index: Int)

    fun subtitles(): JsArray<HlsSubtitles>

    /** Loads the subtitles at [index], or none when negative. */
    fun selectSubtitles(index: Int)

    /** The lines of the selected subtitles to show now, one per line of text. */
    fun cues(): String

    fun hasAudio(): Boolean

    /** Where to join a live stream, in seconds; negative for a recording. */
    fun liveEdge(): Double

    /** Loads ahead, as something about to play or playing does. */
    fun play()

    /** Loads no more than a paused player needs: a live stream stops, once it has a picture. */
    fun rest()

    /** A paused live stream loads again for as long as it takes to show the new position. */
    fun wake()

    /** Starts the element over at the same position, after it failed. */
    fun recover()

    /** The measured speed of the connection in bits per second, 0 before anything was measured. */
    fun bandwidth(): Double

    /** Stops the downloads and takes the stream off the element. */
    fun destroy()
}

/** Told about a stream that can't go on. The parameters are hls.js's type, detail and message, the HTTP status or 0, and whether the server forbids web pages to read the file. */
internal typealias OnHlsError = (String, String, String, Int, Boolean) -> Unit

/**
 * Whether to leave HLS to the browser: Safari's own player reaches AirPlay, HDR and the picture in
 * picture window best, and a browser without Media Source Extensions has nothing else. Others that
 * can play it, as Chrome, offer no choice of quality, so they come after hls.js.
 */
internal fun prefersNativeHls(): Boolean =
    js(
        """(() => {
            if (document.createElement('video').canPlayType('application/vnd.apple.mpegurl') === '') return false
            return 'webkitSetPresentationMode' in HTMLVideoElement.prototype || !('MediaSource' in window || 'ManagedMediaSource' in window)
        })()""",
    )

/**
 * Fetches hls.js, a file of this site apart from the app's own, the first time a stream needs it.
 * Its worker is a file too: the one it would make from a `blob:` is refused by the page's
 * Content-Security-Policy.
 */
internal fun loadHlsLibrary(
    onLoaded: (HlsLibrary) -> Unit,
    onFailed: (String) -> Unit,
): Unit =
    js(
        """{
            import('hls.js').then(
                module => ({ Hls: module.default, worker: new URL('hls.js/dist/hls.worker.js', import.meta.url).href })
            ).then(
                library => library.Hls.isSupported() ? onLoaded(library) : onFailed('No Media Source Extensions'),
                error => onFailed(String(error))
            )
        }""",
    )

/**
 * Plays the playlist at [url] on [media], from [position] seconds on, or from the live edge when 0.
 * It loads one segment, enough for a picture, until [HlsStream.play].
 *
 * [bandwidth] is what an earlier stream measured, or 0. [onAttached] says the element is ready to be
 * played (again, after a [HlsStream.recover]), and [onChange] that the qualities, subtitles or sound
 * may have changed.
 *
 * Low-latency parts are skipped, as on Android, and ads and DRM are off. An http stream is asked for
 * over https when the page is: a browser refuses the first.
 */
internal fun openHls(
    library: HlsLibrary,
    media: MediaElement,
    url: String,
    position: Double,
    bandwidth: Double,
    onAttached: () -> Unit,
    onChange: () -> Unit,
    onError: OnHlsError,
): HlsStream =
    js(
        """(() => {
            const Hls = library.Hls
            const secured = address => {
                if (location.protocol !== 'https:') return address
                const target = new URL(address, location.href)
                if (target.protocol !== 'http:' || target.hostname === 'localhost' || target.hostname === '127.0.0.1') return address
                target.protocol = 'https:'
                return target.href
            }
            const settings = {
                autoStartLoad: false,
                startPosition: position > 0 ? position : -1,
                workerPath: library.worker,
                lowLatencyMode: false,
                liveDurationInfinity: true,
                liveMaxUnchangedPlaylistRefresh: 8,
                maxBufferLength: 1,
                maxMaxBufferLength: 1,
                maxBufferSize: 0,
                backBufferLength: 30,
                enableCEA708Captions: false,
                enableID3MetadataCues: false,
                enableEmsgMetadataCues: false,
                enableDateRangeMetadataCues: false,
                interstitialsController: undefined,
                iframeController: undefined,
                emeController: undefined,
                cmcdController: undefined,
                xhrSetup: (request, address) => {
                    const target = secured(address)
                    if (target !== address) request.open('GET', target, true)
                }
            }
            if (bandwidth > 0) settings.abrEwmaDefaultEstimate = bandwidth
            const hls = new Hls(settings)

            let gone = false
            let playing = false
            let parsed = false
            let loading = false
            let begun = false
            let gotData = false
            let sound = false
            let suspected = false
            let told = false

            const tell = () => {
                if (told) return
                told = true
                queueMicrotask(() => {
                    told = false
                    if (!gone) onChange()
                })
            }
            const isLive = () => {
                const details = hls.latestLevelDetails
                return details !== null && details.live
            }
            const begin = () => {
                if (gone || !parsed || loading) return
                loading = true
                hls.startLoad(begun && media.readyState > 0 ? media.currentTime : position > 0 ? position : -1)
                begun = true
            }
            const settle = () => {
                if (playing || !loading || media.readyState < 2 || media.seeking || !isLive()) return
                loading = false
                hls.stopLoad()
            }
            // A page isn't told why a request failed. When the server answers one that asks for no
            // reading rights and fails one that does, it is the server that forbids it.
            const isRefused = async address => {
                if (!address || navigator.onLine === false) return false
                const ask = mode => {
                    const stop = new AbortController()
                    const timer = setTimeout(() => stop.abort(), 8000)
                    return fetch(secured(address), { mode: mode, credentials: 'omit', cache: 'no-store', signal: stop.signal })
                        .then(() => true, () => false)
                        .finally(() => { clearTimeout(timer); stop.abort() })
                }
                return !(await ask('cors')) && await ask('no-cors')
            }
            const addressOf = data => {
                if (data.frag && data.frag.url) return data.frag.url
                return (data.context && data.context.url) || data.url
            }
            const report = (data, refused) => {
                if (gone) return
                const message = String((data.error && data.error.message) || data.reason || data.details)
                onError(String(data.type), String(data.details), message, data.response ? data.response.code || 0 : 0, refused)
            }

            const isAboutSubtitles = data =>
                data.parent === 'subtitle' || (!!data.frag && data.frag.type === 'subtitle') || (!!data.context && data.context.type === 'subtitleTrack')

            const Events = Hls.Events
            hls.on(Events.MEDIA_ATTACHED, () => { if (!gone) onAttached() })
            hls.on(Events.MANIFEST_PARSED, () => {
                parsed = true
                onChange()
                begin()
            })
            hls.on(Events.LEVELS_UPDATED, tell)
            hls.on(Events.LEVEL_SWITCHED, tell)
            hls.on(Events.SUBTITLE_TRACKS_UPDATED, tell)
            hls.on(Events.BUFFER_CREATED, (event, data) => {
                sound = !!(data.tracks.audio || data.tracks.audiovideo)
                tell()
            })
            hls.on(Events.LEVEL_UPDATED, settle)
            hls.on(Events.FRAG_BUFFERED, () => {
                gotData = true
                settle()
            })
            hls.on(Events.ERROR, (event, data) => {
                const unreadable = !!data.response && data.response.code === 0
                if (isAboutSubtitles(data)) {
                    // The picture goes on without them.
                    if (!data.fatal) return
                    hls.subtitleTrack = -1
                    loading = false
                    begin()
                    return
                }
                if (data.fatal) {
                    if (unreadable) isRefused(addressOf(data)).then(refused => report(data, refused))
                    else report(data, false)
                } else if (data.details === 'playlistUnchangedError') {
                    // A broadcast that went away and left its last playlist behind.
                    report(data, false)
                } else if (unreadable && data.details === 'fragLoadError' && !gotData && !suspected) {
                    // Says so now, rather than after every retry of every quality.
                    suspected = true
                    isRefused(addressOf(data)).then(refused => { if (refused) report(data, true) })
                }
            })

            hls.subtitleDisplay = false
            hls.loadSource(url)
            hls.attachMedia(media)

            return {
                levels: () => hls.levels.map(level => ({
                    width: level.width || 0,
                    height: level.height || 0,
                    bitrate: level.maxBitrate || level.bitrate || 0,
                    codecs: [level.videoCodec, level.audioCodec].filter(codec => codec).join(','),
                    frameRate: level.frameRate || -1
                })),
                currentLevel: () => hls.currentLevel >= 0 ? hls.currentLevel : hls.loadLevel,
                isPinned: () => !hls.autoLevelEnabled,
                pin: index => {
                    if (index < 0) hls.loadLevel = -1
                    else if (begun) hls.nextLevel = index
                    else hls.loadLevel = index
                },
                capAt: index => {
                    const before = hls.autoLevelCapping
                    if (before === index) return
                    hls.autoLevelCapping = index
                    // More room: what is buffered in a lower quality is replaced now, not played out.
                    const rises = before !== -1 && (index === -1 || index > before)
                    if (rises && begun && hls.autoLevelEnabled) hls.nextLevel = -1
                },
                subtitles: () => hls.subtitleTracks.map(track => ({
                    name: track.name || '',
                    language: track.lang || '',
                    isDefault: !!track.default
                })),
                selectSubtitles: index => { if (hls.subtitleTrack !== index) hls.subtitleTrack = index },
                cues: () => {
                    const lines = []
                    for (const track of media.textTracks) {
                        if (track.mode === 'disabled' || !track.activeCues) continue
                        for (const cue of track.activeCues) lines.push(cue.getCueAsHTML ? cue.getCueAsHTML().textContent : cue.text)
                    }
                    return lines.join('\n')
                },
                hasAudio: () => sound,
                liveEdge: () => isLive() && hls.liveSyncPosition !== null ? hls.liveSyncPosition : -1,
                play: () => {
                    if (!playing && hls.config.maxBufferLength < 10) {
                        hls.config.maxBufferSize = 30 * 1000 * 1000
                        hls.config.maxBufferLength = 10
                        hls.config.maxMaxBufferLength = 15
                    }
                    playing = true
                    begin()
                },
                rest: () => {
                    playing = false
                    settle()
                },
                wake: begin,
                recover: () => {
                    loading = true
                    hls.recoverMediaError()
                },
                bandwidth: () => {
                    const measured = gotData ? hls.bandwidthEstimate : 0
                    return measured > 0 ? measured : 0
                },
                destroy: () => {
                    gone = true
                    hls.destroy()
                }
            }
        })()""",
    )
