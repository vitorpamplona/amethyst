// Reads, re-encodes and rewrites the videos of an upload, off the page's only thread. Built as a
// script of its own (`amethyst-video-worker.js`, webpack.config.d/video-worker.js) that the page
// loads the first time it has a video to prepare; `BrowserVideoTranscoder.kt` is its only caller.
//
// Containers and codecs' plumbing are Mediabunny's, the codecs the browser's own (WebCodecs). A file
// is read in pieces from the disk, so a long video never sits in memory decoded. The one written does,
// until it is done: an MP4's index goes in front, and is known only then.
//
// In:  { id, op, file, ...options }
// Out: { id, progress } any number of times, then { id, result } or { id, error }. A result's `blob`
// is null when this browser can't do what was asked.

import {
    ADTS, AdtsOutputFormat, BlobSource, BufferTarget, CanvasSource, Conversion, EncodedPacketSink, FLAC,
    FlacOutputFormat, Input, InputTrack,
    MATROSKA, MkvOutputFormat, MovOutputFormat, MP3, MP4, Mp3OutputFormat, Mp4OutputFormat, OGG, OggOutputFormat,
    Output, QTFF, Quality, StreamTarget, WAVE, WavOutputFormat, WEBM, WebMOutputFormat, canEncodeAudio,
} from 'mediabunny'

// A track's own title is metadata too, and the only one a conversion takes along by itself.
InputTrack.prototype.getName = async () => null

const FORMATS = [MP4, QTFF, WEBM, MATROSKA, MP3, WAVE, OGG, FLAC, ADTS]

const KEY_FRAME_SECONDS = 2
const AUDIO_BITRATE = 128000

const isRaw = codec => !!codec && codec.startsWith('pcm')

const openInput = file => new Input({ formats: FORMATS, source: new BlobSource(file) })

/**
 * Where an output goes: a Blob put together from 16 MB pieces, which the browser may keep on disk.
 * Only for formats written front to back; the others need `BufferTarget`, which can go back.
 */
class BlobTarget {
    constructor() {
        this.parts = []
        this.target = new StreamTarget(
            new WritableStream({
                write: ({ data, position }) => {
                    if (position !== this.size) throw new Error('The output was not written in order')
                    this.parts.push(new Blob([data]))
                    this.size += data.byteLength
                },
            }),
            { chunked: true },
        )
        this.size = 0
    }

    toBlob(type) {
        return new Blob(this.parts, { type })
    }
}

/** An output of [format], and how to get its file once written. */
const newOutput = (format, mimeType) => {
    if (format instanceof Mp4OutputFormat || format instanceof MovOutputFormat) {
        const sink = new BlobTarget()
        return { output: new Output({ format, target: sink.target }), file: () => sink.toBlob(mimeType) }
    }
    const target = new BufferTarget()
    return { output: new Output({ format, target }), file: () => new Blob([target.buffer], { type: mimeType }) }
}

// The index in front, so a player starts before the whole file is there.
const mp4 = () => ({ format: new Mp4OutputFormat({ fastStart: 'in-memory' }), mimeType: 'video/mp4' })

/** What the file is: the picture as it displays (rotated, square pixels), its rate, length and range. */
const probe = async ({ file }) => {
    const input = openInput(file)
    try {
        const video = await input.getPrimaryVideoTrack()
        const seconds = await input.computeDuration()
        const result = { width: 0, height: 0, frameRate: 0, durationMs: Math.round(seconds * 1000), hdr: false }
        if (video) {
            result.width = await video.getDisplayWidth()
            result.height = await video.getDisplayHeight()
            // Averaged over the start: a phone's rate varies, and reading a whole index is slow.
            result.frameRate = (await video.computePacketStats(120)).averagePacketRate
            if (!Number.isFinite(result.frameRate)) result.frameRate = 0
            result.hdr = await video.hasHighDynamicRange()
        }
        return result
    } finally {
        input.dispose()
    }
}

/** Runs [conversion] to its end; false when it would lose the picture or all the sound of [input]. */
const run = async (input, conversion, onProgress) => {
    const videos = await input.getVideoTracks()
    const sounds = await input.getAudioTracks()
    const kept = conversion.utilizedTracks
    if (!conversion.isValid) return false
    if (videos.length > 0 && !kept.some(track => track.type === 'video')) return false
    if (sounds.length > 0 && !kept.some(track => track.type === 'audio')) return false
    if (onProgress) {
        let last = 0
        conversion.onProgress = progress => {
            const now = performance.now()
            if (now - last < 100) return
            last = now
            onProgress(progress)
        }
    }
    await conversion.execute()
    return true
}

/**
 * Re-encodes to an MP4 of [width] x [height] at [bitrate], with [codec] ('avc', 'hevc'). The rotation
 * is applied to the pixels, frames keep their own times (a phone's rate varies), AAC sound is copied
 * and other sound becomes AAC. Only the first video and sound go along, and no metadata.
 */
const compress = async ({ file, width, height, bitrate, codec }, onProgress) => {
    const input = openInput(file)
    try {
        const video = await input.getPrimaryVideoTrack()
        if (!video) return { blob: null }
        const size = width > 0 && height > 0 ? { width, height, fit: 'fill' } : {}
        const { format, mimeType } = mp4()
        const { output, file: written } = newOutput(format, mimeType)
        const options = {
            ...size,
            codec,
            quality: new Quality({ bitrate, bitrateMode: 'variable' }),
            keyFrameInterval: KEY_FRAME_SECONDS,
            allowTransformationMetadata: false,
        }
        if (await video.hasHighDynamicRange()) options.process = toStandardRange()
        const aac = await canEncodeAudio('aac', { quality: new Quality({ bitrate: AUDIO_BITRATE }) })
        const conversion = await Conversion.init({
            input,
            output,
            tracks: 'primary',
            tags: {},
            showWarnings: false,
            video: options,
            audio: async track => {
                const source = await track.getCodec()
                const quality = new Quality({ bitrate: AUDIO_BITRATE })
                if (source === 'aac') return {}
                if (aac) return { codec: 'aac', quality }
                // Without an AAC encoder (Firefox, Linux), compressed sound MP4 takes goes along as it is.
                return isRaw(source) ? { codec: 'opus', quality } : {}
            },
            // Sound that starts a little early (an encoder's lead-in) is moved, not re-encoded.
            copy: { shiftTolerance: Infinity },
        })
        if (!(await run(input, conversion, onProgress))) return { blob: null }
        const outWidth = size.width || (await video.getDisplayWidth())
        const outHeight = size.height || (await video.getDisplayHeight())
        return { blob: written(), mimeType, width: outWidth, height: outHeight }
    } finally {
        input.dispose()
    }
}

/**
 * Draws HLG and PQ frames on an 8-bit sRGB canvas, where the browser tone maps them. Handed to the
 * encoder as they are, they would be 8-bit video that still says it is HDR, washed out everywhere.
 */
const toStandardRange = () => {
    let canvas = null
    let context = null
    return sample => {
        const width = sample.displayWidth
        const height = sample.displayHeight
        if (!canvas || canvas.width !== width || canvas.height !== height) {
            canvas = new OffscreenCanvas(width, height)
            context = canvas.getContext('2d', { alpha: false, colorSpace: 'srgb' })
        }
        sample.draw(context, 0, 0, width, height)
        return canvas
    }
}

/** The containers a file's tracks may be copied into, best first, each with the type it is sent as. */
const copyFormats = async input => {
    const hasVideo = (await input.getPrimaryVideoTrack()) !== null
    const container = await input.getFormat()
    if (container === MP4 || container === QTFF) {
        if (!hasVideo) return [{ ...mp4(), mimeType: 'audio/mp4' }]
        const mov = { format: new MovOutputFormat({ fastStart: 'in-memory' }), mimeType: 'video/quicktime' }
        // A camera's raw sound plays in MOV, but in few players as MP4.
        const sound = await input.getPrimaryAudioTrack()
        return sound && isRaw(await sound.getCodec()) ? [mov, mp4()] : [mp4(), mov]
    }
    if (container === WEBM || container === MATROSKA) {
        const webm = { format: new WebMOutputFormat(), mimeType: hasVideo ? 'video/webm' : 'audio/webm' }
        if (!hasVideo) return [webm]
        return [webm, mp4(), { format: new MkvOutputFormat(), mimeType: 'video/x-matroska' }]
    }
    switch (container) {
        case MP3: return [{ format: new Mp3OutputFormat(), mimeType: 'audio/mpeg' }]
        case WAVE: return [{ format: new WavOutputFormat(), mimeType: 'audio/wav' }]
        case OGG: return [{ format: new OggOutputFormat(), mimeType: 'audio/ogg' }]
        case FLAC: return [{ format: new FlacOutputFormat(), mimeType: 'audio/flac' }]
        case ADTS: return [{ format: new AdtsOutputFormat(), mimeType: 'audio/aac' }]
        default: return []
    }
}

/**
 * Writes the picture and sound of the file to a new one as they are, without decoding: no location,
 * camera or other metadata goes along, since only what is copied is written. With [startMs] and
 * [endMs], only that part, from the key frame at or before its start.
 */
const copy = async ({ file, startMs, endMs }, onProgress) => {
    const input = openInput(file)
    try {
        const video = await input.getPrimaryVideoTrack()
        const trim = endMs > startMs ? { start: await keyFrameBefore(video, startMs / 1000), end: endMs / 1000 } : undefined
        for (const { format, mimeType } of await copyFormats(input)) {
            const { output, file: written } = newOutput(format, mimeType)
            const conversion = await Conversion.init({
                input,
                output,
                trim,
                tracks: 'all',
                tags: {},
                showWarnings: false,
                copy: { mode: 'forced', shiftTolerance: Infinity },
            })
            if (!(await run(input, conversion, onProgress))) continue
            return {
                blob: written(),
                mimeType,
                width: video ? await video.getDisplayWidth() : 0,
                height: video ? await video.getDisplayHeight() : 0,
            }
        }
        return { blob: null }
    } finally {
        input.dispose()
    }
}

/** The time of the key frame at or before [seconds], where a cut without decoding can start. */
const keyFrameBefore = async (video, seconds) => {
    if (!video) return seconds
    const packet = await new EncodedPacketSink(video).getKeyPacket(seconds, { verifyKeyPackets: true })
    return packet ? Math.max(0, packet.timestamp) : seconds
}

/** A GIF as an MP4 at its own size, every frame for as long as the GIF shows it, in sRGB over black. */
const gif = async ({ file, bitrate }, onProgress) => {
    if (typeof ImageDecoder === 'undefined') return { blob: null }
    const decoder = new ImageDecoder({ data: file.stream(), type: 'image/gif' })
    try {
        await decoder.completed
        const track = decoder.tracks.selectedTrack
        if (!track) return { blob: null }
        let canvas = null
        let context = null
        let source = null
        let written = null
        let output = null
        let seconds = 0
        const { format, mimeType } = mp4()
        for (let i = 0; i < track.frameCount; i++) {
            const { image } = await decoder.decode({ frameIndex: i })
            if (!canvas) {
                // An encoder takes even sizes only.
                canvas = new OffscreenCanvas(evenUp(image.displayWidth), evenUp(image.displayHeight))
                context = canvas.getContext('2d', { alpha: false })
                source = new CanvasSource(canvas, { codec: 'avc', quality: new Quality({ bitrate }), keyFrameInterval: KEY_FRAME_SECONDS })
                const made = newOutput(format, mimeType)
                output = made.output
                written = made.file
                output.addVideoTrack(source)
                await output.start()
            }
            const duration = image.duration > 0 ? image.duration / 1e6 : 0.1
            context.fillStyle = 'black'
            context.fillRect(0, 0, canvas.width, canvas.height)
            context.drawImage(image, 0, 0, canvas.width, canvas.height)
            image.close()
            await source.add(seconds, duration)
            seconds += duration
            onProgress((i + 1) / track.frameCount)
        }
        if (!output) return { blob: null }
        await output.finalize()
        return { blob: written(), mimeType, width: canvas.width, height: canvas.height }
    } finally {
        decoder.close()
    }
}

const evenUp = size => size + (size % 2)

const operations = { probe, compress, copy, gif }

self.onmessage = async ({ data }) => {
    const { id, op } = data
    try {
        const result = await operations[op](data, progress => self.postMessage({ id, progress }))
        self.postMessage({ id, result })
    } catch (error) {
        self.postMessage({ id, error: String((error && error.message) || error) })
    }
}
