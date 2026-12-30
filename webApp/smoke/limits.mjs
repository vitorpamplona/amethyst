// Opens the built site in a browser that limits how many relays a page may be connected to, and checks
// that the app lives with it. The relays are real ones on this machine: Playwright's own answers
// (answerRelays with a page) stand in for the browser's sockets, and so never meet the browser's limit.
//
//   node limits.mjs <folder of the site> [folder for the screenshots]
//
//   BROWSER=chromium|firefox|webkit   which of Playwright's browsers to use (chromium)
//   BROWSER_PATH=/usr/bin/brave       another browser made from Chromium: Brave, Chrome, Edge
//   SHIELDS=down                      in Brave, opens the site with its Shields off
//   MAX_SOCKETS=40                    in Firefox, lowers its limit (200) to this
//   NOTICE='some text'                what the app says about the limit, when it isn't Brave's sentence
//   WRITERS=55  MINUTES=4             how many people the reader follows, and how long the relays are watched
//   HEADED=1                          shows the window. Firefox on Linux needs it, for WebGL: HEADED=1 xvfb-run -a node …
//
// The reader follows people who each write to a relay of their own. In a browser with a limit the app must
// say so, keep the reader's own relays connected, give the others their turn, and stop dialing into the
// limit. In one without, it must connect to all of them and say nothing.
import { execFileSync } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { createServer as createSecureServer } from 'node:https'
import { connect, createServer as createSocketServer } from 'node:net'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import * as playwright from 'playwright'
import { WebSocketServer } from 'ws'
import { answerRelays, bech32, publicKey, sign } from './relays.mjs'
import { serve } from './site.mjs'

const [folder, screenshots = 'screenshots'] = process.argv.slice(2)
if (!folder) throw new Error('Which folder is the site in?')
mkdirSync(screenshots, { recursive: true })

const { BROWSER = 'chromium', BROWSER_PATH, SHIELDS, MAX_SOCKETS, NOTICE, HEADED } = process.env
const WRITERS = Number(process.env.WRITERS ?? 55)
const MINUTES = Number(process.env.MINUTES ?? 4)
if (!(MINUTES >= 1.5)) throw new Error('MINUTES must be 1.5 or more')
const STARTED = 90_000
const SHOWN = 90_000
const LOOK_EVERY = 5_000
// The app may try its luck now and then: Shields can be turned off while the page is open.
const REFUSALS_A_MINUTE = 10
const BRAVE_NOTICE = 'Brave Shields lets Amethyst connect to only'

const sleep = milliseconds => new Promise(resolve => setTimeout(resolve, milliseconds))
const scratch = mkdtempSync(join(tmpdir(), 'amethyst-limits-'))
process.on('exit', () => {
    try { rmSync(scratch, { recursive: true, force: true, maxRetries: 10, retryDelay: 200 }) } catch { /* the system clears its temporary folder */ }
})

// ---- The relays

/** Every relay that got a connection: how many it had in all, and how many are open. */
const relays = new Map()
const relay = name => {
    if (!relays.has(name)) relays.set(name, { name, dials: 0, open: 0 })
    return relays.get(name)
}

/** Lets `server` answer as the relay `nameOf(request)`, with the events `eventsOf(request)`. */
function answerSockets(server, nameOf, eventsOf) {
    server.on('request', (request, response) => {
        const about = /nostr\+json/.test(request.headers.accept ?? '')
        response.writeHead(about ? 200 : 404, { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*', 'Content-Type': 'application/nostr+json' })
        response.end(about ? JSON.stringify({ name: nameOf(request), supported_nips: [1, 11] }) : '')
    })
    new WebSocketServer({ server }).on('connection', (socket, request) => {
        const entry = relay(nameOf(request))
        entry.dials++
        entry.open++
        socket.on('close', () => entry.open--)
        socket.on('error', () => {})
        const page = {
            onMessage: answer => socket.on('message', message => answer(String(message))),
            send: message => socket.send(message),
        }
        answerRelays({ routeWebSocket: (_, answer) => answer(page) }, eventsOf(request))
    })
}

const listen = (server, host = '127.0.0.1') => new Promise(resolve => server.listen(0, host, () => resolve(server.address().port)))

/** A relay of its own, on its own port. The app ignores other people's relays on 127.0.0.1, so it has a name. */
async function startRelay(name, events) {
    const server = createServer()
    answerSockets(server, () => name, () => events)
    return { name, url: `ws://${name}.example.com:${await listen(server)}`, events }
}

// ---- The people

const reader = randomBytes(32)
const mine = {
    outbox: await startRelay('reader-outbox', []),
    inbox: await startRelay('reader-inbox', []),
    messages: await startRelay('reader-messages', []),
}
const writers = await Promise.all(Array.from({ length: WRITERS }, async (_, i) => {
    const secret = randomBytes(32)
    const home = await startRelay(`writer-${i + 1}`, [])
    const profile = [sign(secret, 0, JSON.stringify({ name: `Writer ${i + 1}` })), sign(secret, 10002, '', [['r', home.url]])]
    // The note is nowhere else: whoever wants to read it has to go there.
    home.events.push(...profile, sign(secret, 1, `Note of writer ${i + 1}`))
    return { secret, home, profile }
}))
const known = [
    sign(reader, 0, JSON.stringify({ name: 'Limits Reader' })),
    sign(reader, 3, '', writers.map(({ secret }) => ['p', publicKey(secret)])),
    sign(reader, 10002, '', [['r', mine.outbox.url, 'write'], ['r', mine.inbox.url, 'read']]),
    sign(reader, 10050, '', [['relay', mine.messages.url]]),
    ...writers.flatMap(({ profile }) => profile),
]
for (const { events } of Object.values(mine)) events.push(...known)

// Any other relay the app dials (the ones it knows itself) is this one, over TLS. It has the profiles and
// relay lists, none of the notes.
execFileSync('openssl', ['req', '-x509', '-newkey', 'ec', '-pkeyopt', 'ec_paramgen_curve:prime256v1', '-nodes', '-days', '2', '-subj', '/CN=relays',
    '-keyout', join(scratch, 'key.pem'), '-out', join(scratch, 'cert.pem')], { stdio: 'ignore' })
const others = createSecureServer({ key: readFileSync(join(scratch, 'key.pem')), cert: readFileSync(join(scratch, 'cert.pem')) })
answerSockets(others, request => request.headers.host, () => known)
const othersPort = await listen(others)

// ---- The browser

/** Takes Firefox and WebKit, which have no --host-resolver-rules, to the relays. */
async function startSocksProxy() {
    const read = (socket, length) => new Promise((resolve, reject) => {
        const attempt = () => {
            const bytes = socket.read(length)
            if (bytes) resolve(bytes)
            else socket.once('readable', attempt)
        }
        socket.once('close', () => reject(new Error('closed')))
        attempt()
    })
    const server = createSocketServer(async socket => {
        socket.on('error', () => {})
        try {
            const [, methods] = await read(socket, 2)
            await read(socket, methods)
            socket.write(Buffer.from([5, 0]))
            const [, , , type] = await read(socket, 4)
            const address = await read(socket, type === 3 ? (await read(socket, 1))[0] : type === 4 ? 16 : 4)
            const asked = (await read(socket, 2)).readUInt16BE()
            const own = type === 3 && String(address).endsWith('.example.com')
            const target = connect(own ? asked : othersPort, '127.0.0.1', () => {
                socket.write(Buffer.from([5, 0, 0, 1, 127, 0, 0, 1, 0, 0]))
                socket.pipe(target).pipe(socket)
            })
            target.on('error', () => socket.destroy())
            socket.on('close', () => target.destroy())
        } catch { socket.destroy() }
    })
    return `socks5://127.0.0.1:${await listen(server)}`
}

async function openBrowser(siteUrl) {
    // On disk, as a visitor's is: the cache of one in memory is too small for the app.
    const profile = join(scratch, 'profile')
    const options = { headless: !HEADED, viewport: { width: 420, height: 860 }, ignoreHTTPSErrors: true }
    if (BROWSER !== 'chromium' && !BROWSER_PATH) {
        return playwright[BROWSER].launchPersistentContext(profile, {
            ...options,
            proxy: { server: await startSocksProxy(), bypass: '127.0.0.1' },
            ...(BROWSER === 'firefox' && {
                firefoxUserPrefs: {
                    // The app draws with WebGL, which Firefox keeps off without a graphics card.
                    'webgl.force-enabled': true,
                    ...(MAX_SOCKETS && { 'network.websocket.max-connections': Number(MAX_SOCKETS) }),
                },
            }),
        })
    }
    if (SHIELDS === 'down') {
        const exceptions = { braveShields: { [`${new URL(siteUrl).origin},*`]: { last_modified: '13400000000000000', setting: 2 } } }
        mkdirSync(join(profile, 'Default'), { recursive: true })
        writeFileSync(join(profile, 'Default', 'Preferences'), JSON.stringify({ profile: { content_settings: { exceptions } } }))
    }
    return playwright.chromium.launchPersistentContext(profile, {
        ...options,
        executablePath: BROWSER_PATH ?? process.env.CHROMIUM,
        args: [
            `--host-resolver-rules=MAP *.example.com 127.0.0.1, MAP * 127.0.0.1:${othersPort}, EXCLUDE 127.0.0.1`,
            '--no-proxy-server',
            // Chrome refuses to run as root in its sandbox, as containers do.
            ...(process.getuid?.() === 0 ? ['--no-sandbox'] : []),
        ],
    })
}

/** Runs in the page, before the app: writes down every socket that failed though its relay was there. */
function watchSockets() {
    const Real = globalThis.WebSocket
    globalThis.refusedSockets = []
    globalThis.WebSocket = class extends Real {
        constructor(...given) {
            super(...given)
            let opened = false
            const started = performance.now()
            this.addEventListener('open', () => { opened = true })
            this.addEventListener('close', () => {
                if (!opened && !this.closedByApp) globalThis.refusedSockets.push({ url: this.url, at: Date.now(), after: Math.round(performance.now() - started) })
            })
        }

        close(...given) {
            this.closedByApp = true
            super.close(...given)
        }
    }
}

// ---- The test

const site = await serve(folder)
const problems = []
const failures = []
const check = (what, ok, seen = '') => {
    console.log((ok ? 'ok      ' : 'FAILED  ') + what + (seen === '' ? '' : ` (${seen})`))
    if (!ok) failures.push(what)
}
const context = await openBrowser(site.url)
let passed = false
try {
    await context.addInitScript(watchSockets)
    const page = context.pages()[0] ?? await context.newPage()
    page.on('pageerror', error => problems.push(String(error)))
    page.on('console', message => { if (/Content Security Policy/i.test(message.text())) problems.push(message.text()) })
    await page.goto(site.url)

    const brave = await page.evaluate(async () => !!(await globalThis.navigator.brave?.isBrave()))
    const limited = brave ? SHIELDS !== 'down' : !!MAX_SOCKETS
    const notice = NOTICE ?? BRAVE_NOTICE
    console.log(`${brave ? 'Brave' : BROWSER_PATH ?? BROWSER} ${context.browser()?.version() ?? ''}, ${limited ? 'with a limit' : 'without a limit'}; ${WRITERS + 3} relays in the reader's lists`)

    const node = (text, exact) => page.getByText(text, { exact }).or(page.getByLabel(text, { exact })).first()
    const press = async text => {
        await node(text, true).waitFor({ state: 'attached', timeout: STARTED })
        const box = await node(text, true).boundingBox()
        await page.mouse.click(box.x + box.width / 2, box.y + box.height / 2, { delay: 60 })
        await page.waitForTimeout(600)
    }
    // Watched for from the start: it may be a notice that is gone again after a few seconds.
    let noticed = 0
    node(notice, false).waitFor({ state: 'attached', timeout: 0 }).then(() => {
        noticed = Date.now()
        return page.screenshot({ path: `${screenshots}/limits-notice.png` })
    }).catch(() => { /* the browser was closed before it came */ })

    await press('nsec, npub or bunker://')
    await page.keyboard.type(bech32('npub', Buffer.from(publicKey(reader), 'hex')), { delay: 40 })
    await press('Login')
    const loggedIn = Date.now()
    await node('Note of writer', false).waitFor({ state: 'attached', timeout: SHOWN }).catch(() => failures.push('No note of anybody was shown'))

    const wanted = [...Object.values(mine), ...writers.map(({ home }) => home)]
    const reached = () => wanted.filter(({ name }) => relays.get(name)?.dials).length
    const absent = new Map(Object.values(mine).map(({ name }) => [name, 0]))
    const watching = Date.now()
    let longestAbsence = 0
    let mostOpen = 0
    let reachedWhenNoticed = 0
    let lastLine = 0
    while (Date.now() - watching < MINUTES * 60_000) {
        if (noticed && !reachedWhenNoticed) reachedWhenNoticed = reached()
        const open = [...relays.values()].reduce((sum, entry) => sum + entry.open, 0)
        mostOpen = Math.max(mostOpen, open)
        // They have half a minute to connect. After that a relay may drop for a moment, not stay away.
        if (Date.now() - watching > 30_000) {
            for (const [name, times] of absent) {
                absent.set(name, relays.get(name)?.open ? 0 : times + 1)
                longestAbsence = Math.max(longestAbsence, absent.get(name))
            }
        }
        if (Date.now() - lastLine > 30_000) {
            lastLine = Date.now()
            const refused = await page.evaluate(() => globalThis.refusedSockets.length)
            console.log(`  ${Math.round((Date.now() - loggedIn) / 1000)} s: ${open} connections open, ${reached()} of ${wanted.length} relays reached, ${refused} sockets refused`)
        }
        // A browser without a limit has nothing more to show.
        if (!limited && reached() === wanted.length && Date.now() - watching > 60_000) break
        await sleep(LOOK_EVERY)
    }
    await page.screenshot({ path: `${screenshots}/limits-end.png` })

    const refused = await page.evaluate(() => globalThis.refusedSockets)
    if (limited) {
        check(`the app says "${notice}"`, noticed > 0, noticed ? `${Math.round((noticed - loggedIn) / 1000)} s after the login` : '')
        // The browser's own count, against a limit the test only knows from the outside.
        check('the browser did refuse sockets', refused.length > 0, refused.length)
        // The dials already on their way when the app finds out are not its fault.
        const late = refused.filter(({ at }) => noticed && at > noticed + 5_000)
        const minutes = noticed ? Math.max(1, (Date.now() - noticed - 5_000) / 60_000) : 0
        check(`at most ${REFUSALS_A_MINUTE} refused sockets a minute after that`, noticed > 0 && late.length <= REFUSALS_A_MINUTE * minutes, `${late.length} in ${minutes.toFixed(1)} minutes, ${refused.length} in all`)
        check('relays held back got their turn', reached() > Math.max(mostOpen, Number(MAX_SOCKETS ?? 30)), `${reachedWhenNoticed} relays reached at the notice, ${reached()} of ${wanted.length} at the end, at most ${mostOpen} open at once`)
    } else {
        check(`the app does not say "${notice}"`, !noticed)
        check('no socket was refused', refused.length === 0, refused.length ? JSON.stringify(refused.slice(0, 3)) : '')
        check('every relay was reached', reached() === wanted.length, `${reached()} of ${wanted.length}`)
    }
    check('the reader\'s own relays stayed connected', longestAbsence < 2, `longest absence: ${longestAbsence} looks in a row, ${LOOK_EVERY / 1000} s apart`)
    check('no errors in the page', problems.length === 0, problems.join('\n'))
    if (failures.length) throw new Error(failures.join('\n'))
    passed = true
    console.log('Passed')
} finally {
    if (!passed) await context.pages()[0]?.screenshot({ path: `${screenshots}/limits-failed.png` }).catch(() => {})
    await context.close()
    site.close()
}
// The relays would keep it running.
process.exit(0)
