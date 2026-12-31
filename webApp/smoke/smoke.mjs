// Opens the built site in Chromium and uses it, against relays answered from memory:
//
//   node smoke.mjs <folder of the site> [folder for the screenshots]
//
// It fails on a page error, on anything the Content-Security-Policy refused, and on a request to Google.
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { randomBytes } from 'node:crypto'
import { chromium } from 'playwright'
import { answerRelays, bech32, publicKey, sign } from './relays.mjs'
import { serve } from './site.mjs'

const [folder, screenshots = 'screenshots'] = process.argv.slice(2)
if (!folder) throw new Error('Which folder is the site in?')
mkdirSync(screenshots, { recursive: true })

const STARTED = 60_000
const SHOWN = 45_000
const PASSWORD = 'correct horse battery'

const reader = randomBytes(32)
const writer = randomBytes(32)
// An emoji and Japanese: the page must draw them with the site's own fonts.
const NOTE = 'Hello from the smoke test 🐎 こんにちは'
// What a stranger can put behind a link in the app.
const elsewhere = mkdtempSync(join(tmpdir(), 'amethyst-link-'))
writeFileSync(join(elsewhere, 'index.html'), '<!doctype html><title>Elsewhere</title>')
const elsewhereSite = await serve(elsewhere)
const SCRIPT_LINK = "javascript://a/%0Adocument.title='Got in'"
const hostile = randomBytes(32)
const events = [
    sign(reader, 0, JSON.stringify({ name: 'Smoke Reader' })),
    sign(reader, 3, '', [['p', publicKey(writer)]]),
    sign(reader, 10002, '', [['r', 'wss://relay.example.com']]),
    sign(writer, 0, JSON.stringify({ name: 'Smoke Writer', website: elsewhereSite.url })),
    sign(hostile, 0, JSON.stringify({ name: 'Smoke Hostile', website: SCRIPT_LINK })),
    sign(writer, 10002, '', [['r', 'wss://relay.example.com']]),
    sign(writer, 1, NOTE),
]

const site = await serve(folder)
// No other host exists for this browser. Not with Playwright's route(), which turns the browser's cache
// off, and the start without a network needs it.
const browserOptions = {
    args: ['--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1'],
    ...(process.env.CHROMIUM && { executablePath: process.env.CHROMIUM }),
}
const problems = []
const visitors = []

/** A visitor with their own storage. The app draws on a canvas; its accessibility tree is what a test reads. */
async function visit(name) {
    // A profile on disk, as a visitor's is: the cache of one in memory is too small for the app.
    const profile = mkdtempSync(join(tmpdir(), 'amethyst-smoke-'))
    const context = await chromium.launchPersistentContext(profile, { ...browserOptions, viewport: { width: 420, height: 860 } })
    // At the very end: the browser still writes to it for a moment after it closed.
    process.on('exit', () => {
        try { rmSync(profile, { recursive: true, force: true, maxRetries: 10, retryDelay: 200 }) } catch { /* the system clears its temporary folder */ }
    })
    visitors.push(context)
    await answerRelays(context, events)
    const page = context.pages()[0]
    page.on('requestfailed', request => { if (request.url().startsWith(site.url)) console.log(`  ${name} did not get ${request.url()}: ${request.failure()?.errorText}`) })
    const requested = new Set()
    page.on('pageerror', error => problems.push(`${name}: ${error}`))
    page.on('console', message => {
        if (/Content Security Policy/i.test(message.text())) problems.push(`${name}: ${message.text()}`)
    })
    context.on('request', request => {
        requested.add(request.url())
        const host = new URL(request.url()).hostname
        if (/(google|gstatic|googleapis)\.com$/.test(host)) problems.push(`${name} asked Google for ${request.url()}`)
    })
    await page.goto(site.url)

    const node = (text, exact = true) => page.getByText(text, { exact }).or(page.getByLabel(text, { exact })).first()
    return {
        context,
        page,
        requested,
        async sees(text, timeout = SHOWN) {
            await node(text, false).waitFor({ state: 'attached', timeout }).catch(async () => {
                await page.screenshot({ path: `${screenshots}/${name}-failed.png` })
                throw new Error(`${name} never saw "${text}"`)
            })
        },
        async press(text, below = 0) {
            await node(text).waitFor({ state: 'attached', timeout: SHOWN })
            const box = await node(text).boundingBox()
            await page.mouse.click(box.x + box.width / 2, box.y + box.height / 2 + below, { delay: 60 })
            await page.waitForTimeout(600)
        },
        /** Waits until [text] stays put: a screen that is still loading moves it, and a press would miss it. */
        async settles(text) {
            await node(text).waitFor({ state: 'attached', timeout: SHOWN })
            const until = Date.now() + SHOWN
            let last = null
            let still = 0
            while (Date.now() < until && still < 3) {
                const box = JSON.stringify(await node(text).boundingBox())
                still = box === last ? still + 1 : 0
                last = box
                await page.waitForTimeout(300)
            }
        },
        // The canvas takes keys at a person's pace.
        type: text => page.keyboard.type(text, { delay: 40 }),
        screenshot: step => page.screenshot({ path: `${screenshots}/${name}-${step}.png` }),
    }
}

async function npubLogin() {
    const visitor = await visit('npub')
    await visitor.sees('Login', STARTED)
    await visitor.press('nsec, npub or bunker://')
    await visitor.type(bech32('npub', Buffer.from(publicKey(reader), 'hex')))
    await visitor.press('Login')
    await visitor.sees('Hello from the smoke test')
    await visitor.page.waitForTimeout(3_000)
    await visitor.screenshot('feed')
    // Which of the Noto Sans families draws kana is Compose's choice.
    for (const font of ['notocoloremoji/', 'notosans']) {
        if (![...visitor.requested].some(url => url.startsWith(`${site.url}fallback-fonts/${font}`))) throw new Error(`The site's own ${font} font was never asked for`)
    }

    console.log('npub: a link opens in a tab that cannot reach this one')
    const open = async secret => visitor.page.evaluate(address => { location.hash = address }, `#/${bech32('npub', Buffer.from(publicKey(secret), 'hex'))}`)
    await open(writer)
    await visitor.settles(new URL(elsewhereSite.url).host)
    const [tab] = await Promise.all([visitor.context.waitForEvent('page', { timeout: SHOWN }), visitor.press(new URL(elsewhereSite.url).host)])
    await tab.waitForLoadState()
    if (await tab.title() !== 'Elsewhere') throw new Error(`The link opened ${tab.url()}`)
    if (await tab.evaluate(() => opener !== null)) throw new Error('A page opened from a link holds the app\'s tab')
    await tab.close()

    console.log('npub: a javascript: link opens nothing')
    await open(hostile)
    await visitor.settles(SCRIPT_LINK)
    await visitor.press(SCRIPT_LINK)
    await visitor.sees('No app installed to open this link')
    // Clicked again and again it is still one notice, gone after its four seconds.
    for (let click = 0; click < 3; click++) await visitor.press(SCRIPT_LINK)
    await visitor.page.getByText('No app installed to open this link').waitFor({ state: 'detached', timeout: 7_000 })
    if (visitor.context.pages().length !== 1) throw new Error('A javascript: link opened a tab')
    await visitor.page.evaluate(() => { location.hash = '#/home' })

    console.log('npub: opens without a network, still logged in')
    await visitor.page.waitForTimeout(3_000)
    await visitor.context.setOffline(true)
    await visitor.page.reload()
    await visitor.sees('All Follows', STARTED)
    await visitor.screenshot('offline')
    await visitor.context.close()
}

async function keyLogin() {
    const visitor = await visit('nsec')
    await visitor.sees('Login', STARTED)
    await visitor.press('nsec, npub or bunker://')
    await visitor.type(bech32('nsec', reader))
    await visitor.press('Login')
    await visitor.sees('Set a password for your key')
    await visitor.type(PASSWORD)
    // The field is under its label.
    await visitor.press('Confirm password', 44)
    await visitor.type(PASSWORD)
    await visitor.screenshot('password')
    await visitor.press('Save key')
    await visitor.sees('Hello from the smoke test')

    console.log('nsec: the stored files do not hold the key')
    const stored = await visitor.page.evaluate(async () => {
        const text = value => (value instanceof ArrayBuffer || ArrayBuffer.isView(value) ? new TextDecoder().decode(value) : value && typeof value === 'object' ? Object.values(value).map(text).join(' ') : String(value))
        let all = JSON.stringify(localStorage) + JSON.stringify(sessionStorage)
        for (const { name } of await indexedDB.databases()) {
            const db = await new Promise((resolve, reject) => Object.assign(indexedDB.open(name), { onsuccess: event => resolve(event.target.result), onerror: reject }))
            for (const store of db.objectStoreNames) {
                const request = db.transaction(store).objectStore(store).getAll()
                all += text(await new Promise((resolve, reject) => Object.assign(request, { onsuccess: () => resolve(request.result), onerror: reject })))
            }
            db.close()
        }
        return all
    })
    if (!stored.includes('ncryptsec1')) throw new Error('No encrypted key was stored')
    if (stored.includes(reader.toString('hex')) || stored.includes(bech32('nsec', reader)) || stored.includes(PASSWORD)) throw new Error('The key or its password is stored in the clear')

    console.log('nsec: the next visit asks for the password only')
    await visitor.page.reload()
    await visitor.sees('Unlock your keys', STARTED)
    await visitor.type('not this one, no')
    await visitor.press('Unlock')
    await visitor.sees('Wrong password')
    await visitor.screenshot('wrong-password')
    // The field is empty again, and has the cursor.
    await visitor.type(PASSWORD)
    await visitor.press('Unlock')
    await visitor.sees('Hello from the smoke test')
    await visitor.screenshot('unlocked')
    await visitor.context.close()
}

/** Another site that shows the app in a frame gets a link to it, and nothing to click on. */
async function framed() {
    const other = mkdtempSync(join(tmpdir(), 'amethyst-frame-'))
    writeFileSync(join(other, 'index.html'), `<!doctype html><iframe src="${site.url}"></iframe>`)
    const otherSite = await serve(other)
    const browser = await chromium.launch(browserOptions)
    try {
        const page = await browser.newPage()
        const requested = []
        page.on('request', request => requested.push(request.url()))
        await page.goto(otherSite.url)
        await page.frameLocator('iframe').getByRole('link', { name: new URL(site.url).host }).waitFor({ timeout: SHOWN })
        await page.waitForTimeout(3_000)
        if (requested.some(url => url.endsWith('.wasm'))) throw new Error('The app started inside the frame of another site')
    } finally {
        await browser.close()
        otherSite.close()
        rmSync(other, { recursive: true, force: true })
    }
}

try {
    for (const check of [framed, npubLogin, keyLogin].filter(check => !process.env.ONLY || check.name === process.env.ONLY)) {
        console.log(check.name)
        await check()
    }
    if (problems.length) throw new Error(problems.join('\n'))
    console.log('Passed')
} finally {
    await Promise.all(visitors.map(visitor => visitor.close()))
    site.close()
    elsewhereSite.close()
    rmSync(elsewhere, { recursive: true, force: true })
}
