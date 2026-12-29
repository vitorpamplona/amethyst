// Every relay the page dials, answered from memory: no network, and the same events every time.
import { createHash } from 'node:crypto'
import { schnorr } from '@noble/curves/secp256k1.js'

const hex = bytes => Buffer.from(bytes).toString('hex')

export const publicKey = secret => hex(schnorr.getPublicKey(secret))

export function sign(secret, kind, content, tags = []) {
    const event = { pubkey: publicKey(secret), created_at: Math.floor(Date.now() / 1000) - 60, kind, tags, content }
    event.id = createHash('sha256').update(JSON.stringify([0, event.pubkey, event.created_at, kind, tags, content])).digest('hex')
    event.sig = hex(schnorr.sign(Buffer.from(event.id, 'hex'), secret))
    return event
}

const matches = (filter, event) =>
    (!filter.ids || filter.ids.includes(event.id)) &&
    (!filter.kinds || filter.kinds.includes(event.kind)) &&
    (!filter.authors || filter.authors.includes(event.pubkey)) &&
    (!filter.since || event.created_at >= filter.since) &&
    (!filter.until || event.created_at <= filter.until) &&
    Object.keys(filter).filter(key => key[0] === '#').every(key => event.tags.some(tag => tag[0] === key[1] && filter[key].includes(tag[1])))

export async function answerRelays(context, events) {
    await context.routeWebSocket(/.*/, socket => {
        socket.onMessage(message => {
            const [type, id, ...filters] = JSON.parse(message)
            if (type === 'REQ') {
                events.filter(event => filters.some(filter => matches(filter, event))).forEach(event => socket.send(JSON.stringify(['EVENT', id, event])))
                socket.send(JSON.stringify(['EOSE', id]))
            } else if (type === 'EVENT') {
                socket.send(JSON.stringify(['OK', id.id, true, '']))
            }
        })
    })
}

const ALPHABET = 'qpzry9x8gf2tvdw0s3jn54khce6mua7l'

/** `npub` or `nsec` for 32 bytes. */
export function bech32(prefix, bytes) {
    const bits = [...bytes].map(byte => byte.toString(2).padStart(8, '0')).join('')
    const data = (bits + '0000').match(/.{5}/g).map(group => parseInt(group, 2))
    const letters = [...prefix].map(letter => letter.charCodeAt(0))
    const checked = [...letters.map(code => code >> 5), 0, ...letters.map(code => code & 31), ...data, 0, 0, 0, 0, 0, 0]
    let sum = 1
    for (const value of checked) {
        const top = sum >>> 25
        sum = ((sum & 0x1ffffff) << 5) ^ value
        ;[0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3].forEach((generator, i) => { if ((top >> i) & 1) sum ^= generator })
    }
    const checksum = [0, 1, 2, 3, 4, 5].map(i => ((sum ^ 1) >>> (5 * (5 - i))) & 31)
    return prefix + '1' + [...data, ...checksum].map(value => ALPHABET[value]).join('')
}
