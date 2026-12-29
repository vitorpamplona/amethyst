// The audio thread's half of an audio room (nestsClient, WebAudioRoom.kt): one 'nest-player' per
// speaker, and 'nest-microphone' while the user speaks.

const REPORT_FRAMES = 960 // 20 ms
const REFILL_FRAMES = 2880 // 60 ms
const REFILL_WAIT_FRAMES = 4800 // 100 ms

// Plays the Int16Arrays it is sent, in order. 'play' starts it: what came before waits, so that a
// speaker starts with some audio in hand. { keep } drops all but the last frames. When it runs dry it waits for a little audio again, since
// playing each late packet as it comes would crackle. It answers with the frames it has played.
class NestPlayer extends AudioWorkletProcessor {
    constructor(options) {
        super()
        this.channels = options.processorOptions.channels
        this.chunks = []
        this.offset = 0 // frames of chunks[0] already played
        this.queued = 0
        this.playing = false
        this.refilling = false
        this.waited = 0
        this.played = 0
        this.stopped = false
        this.port.onmessage = event => {
            const message = event.data
            if (message === 'play') {
                this.playing = true
            } else if (message === 'stop') {
                this.stopped = true
            } else if (message === 'clear') {
                this.chunks = []
                this.offset = 0
                this.queued = 0
            } else if (message.keep) {
                this.trim(message.keep)
            } else {
                this.chunks.push(message)
                this.queued += message.length / this.channels
            }
        }
    }

    // Drops the oldest until `keep` frames are left, and answers as if they had been played.
    trim(keep) {
        while (this.queued > keep && this.chunks.length > 1) {
            const dropped = this.chunks.shift().length / this.channels - this.offset
            this.offset = 0
            this.queued -= dropped
            this.played += dropped
        }
        this.port.postMessage(this.played)
        this.played = 0
    }

    process(inputs, outputs) {
        if (this.stopped) return false
        const output = outputs[0]
        const frames = output[0].length
        if (!this.playing || this.queued === 0) {
            if (this.playing) this.refilling = true
            this.waited = 0
            return true
        }
        if (this.refilling) {
            this.waited += frames
            if (this.queued < REFILL_FRAMES && this.waited < REFILL_WAIT_FRAMES) return true
            this.refilling = false
            this.waited = 0
        }
        let written = 0
        while (written < frames && this.chunks.length > 0) {
            const chunk = this.chunks[0]
            const size = chunk.length / this.channels
            const count = Math.min(frames - written, size - this.offset)
            for (let channel = 0; channel < output.length; channel++) {
                const from = Math.min(channel, this.channels - 1)
                const target = output[channel]
                for (let i = 0; i < count; i++) target[written + i] = chunk[(this.offset + i) * this.channels + from] / 32768
            }
            written += count
            this.offset += count
            if (this.offset >= size) {
                this.chunks.shift()
                this.offset = 0
            }
        }
        this.queued -= written
        this.played += written
        if (this.played >= REPORT_FRAMES || this.queued === 0) {
            this.port.postMessage(this.played)
            this.played = 0
        }
        return true
    }
}

// Cuts the microphone into Int16Arrays of `frameSamples` at 48 kHz, converting where the device runs
// at another rate.
class NestMicrophone extends AudioWorkletProcessor {
    constructor(options) {
        super()
        this.frame = new Int16Array(options.processorOptions.frameSamples)
        this.filled = 0
        this.step = sampleRate / 48000
        this.position = 0 // of the next sample to take, counted from `last`
        this.last = 0
    }

    push(value) {
        this.frame[this.filled++] = Math.max(-32768, Math.min(32767, Math.round(value * 32768)))
        if (this.filled === this.frame.length) {
            const full = this.frame
            this.frame = new Int16Array(full.length)
            this.filled = 0
            this.port.postMessage(full, [full.buffer])
        }
    }

    process(inputs) {
        const input = inputs[0] && inputs[0][0]
        if (!input) return true
        if (this.step === 1) {
            for (let i = 0; i < input.length; i++) this.push(input[i])
            return true
        }
        // `last` is the sample before input[0], so a frame joins the one before it.
        while (this.position < input.length) {
            const index = Math.floor(this.position)
            const left = index === 0 ? this.last : input[index - 1]
            this.push(left + (input[index] - left) * (this.position - index))
            this.position += this.step
        }
        this.position -= input.length
        this.last = input[input.length - 1]
        return true
    }
}

registerProcessor('nest-player', NestPlayer)
registerProcessor('nest-microphone', NestMicrophone)
